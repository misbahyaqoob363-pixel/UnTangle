package com.untangle.app.domain.vector

import com.untangle.app.data.local.db.ContextVectorEntity
import com.untangle.app.data.local.db.EpisodeVectorEntity
import com.untangle.app.data.local.db.MessageVectorEntity
import com.untangle.app.data.local.db.VerifiedFindingEntity
import java.util.Locale
import kotlin.math.min

data class ScoredMessageHit(
    val entity: MessageVectorEntity,
    val score: Double
)

data class ScoredContextHit(
    val entity: ContextVectorEntity,
    val score: Double
)

data class ScoredEpisodeHit(
    val entity: EpisodeVectorEntity,
    val score: Double
)

data class HybridRetrievalBundle(
    val messages: List<ScoredMessageHit>,
    val contexts: List<ScoredContextHit>,
    val episodes: List<ScoredEpisodeHit>,
    val verifiedFindings: List<VerifiedFindingEntity>
) {
    fun retrievedCounts(): Map<String, Int> = mapOf(
        "messages" to messages.size,
        "contexts" to contexts.size,
        "episodes" to episodes.size,
        "findings" to verifiedFindings.size
    )
}

/**
 * Hybrid Semantic + Lexical + Metadata RAG Retriever strictly scoped to (userId, analysisId).
 */
object KotlinHybridRetriever {

    private val INTENT_BEHAVIOR_HINTS: Map<String, List<String>> = mapOf(
        "guilt" to listOf("guilt_induction", "blame_shifting"),
        "apolog" to listOf("accountability", "repair_attempts", "guilt_induction"),
        "sorry" to listOf("accountability", "repair_attempts", "guilt_induction"),
        "maaf" to listOf("accountability", "repair_attempts", "guilt_induction"),
        "care" to listOf("emotional_support", "reassurance"),
        "protect" to listOf("emotional_support"),
        "health" to listOf("emotional_support"),
        "control" to listOf("controlling_behavior", "boundary_setting"),
        "threat" to listOf("threatening_behavior", "controlling_behavior"),
        "silen" to listOf("stonewalling", "emotional_withdrawal", "avoidance"),
        "ignor" to listOf("stonewalling", "avoidance", "emotional_withdrawal"),
        "blame" to listOf("blame_shifting", "deflection"),
        "gaslight" to listOf("invalidation", "blame_shifting"),
        "boundar" to listOf("boundary_setting"),
        "effort" to listOf("reciprocity", "avoidance")
    )

    suspend fun retrieve(
        userId: String,
        analysisId: String,
        query: String,
        store: VectorIndexStore,
        embedder: EmbeddingProvider = OnDeviceSemanticEmbedder(),
        speakerFilter: String? = null,
        topMessagesK: Int = 5,
        topContextsK: Int = 3,
        topEpisodesK: Int = 3
    ): HybridRetrievalBundle {
        val queryVec = embedder.embedBatch(listOf(query), "RETRIEVAL_QUERY").firstOrNull() ?: FloatArray(embedder.dimension)
        val queryTokens = OnDeviceSemanticEmbedder.tokenize(query).toSet()
        val inferredBehaviors = inferBehaviorHints(query)

        val rawMsgs = store.getMessageVectors(userId, analysisId, embedder.modelName, embedder.embeddingVersion)
        val rawCtxs = store.getContextVectors(userId, analysisId, embedder.modelName, embedder.embeddingVersion)
        val rawEps = store.getEpisodeVectors(userId, analysisId, embedder.modelName, embedder.embeddingVersion)
        val rawFindings = store.getVerifiedFindings(userId, analysisId)

        val filteredMsgs = if (speakerFilter.isNullOrBlank()) {
            rawMsgs
        } else {
            rawMsgs.filter { it.senderId.equals(speakerFilter, ignoreCase = true) }
        }

        val scoredMsgs = filteredMsgs.map { entity ->
            val vec = OnDeviceSemanticEmbedder.decodeFloatArray(entity.embeddingBlob)
            val cos = OnDeviceSemanticEmbedder.cosineSimilarity(queryVec, vec)
            val lex = lexicalOverlap(queryTokens, entity.messageText + " " + entity.senderId)
            val meta = metadataBoost(query, inferredBehaviors, entity.tonesCsv, entity.behaviorsCsv, entity.senderId)
            val combined = (0.62 * cos) + (0.23 * lex) + (0.15 * meta)
            ScoredMessageHit(entity, combined)
        }.sortedByDescending { it.score }
            .distinctBy { OnDeviceSemanticEmbedder.normalizeForRetrieval(it.entity.messageText) }
            .take(topMessagesK)

        val scoredCtxs = rawCtxs.filter { ctx ->
            speakerFilter.isNullOrBlank() || ctx.speakerSet.contains(speakerFilter, ignoreCase = true)
        }.map { ctx ->
            val vec = OnDeviceSemanticEmbedder.decodeFloatArray(ctx.embeddingBlob)
            val cos = OnDeviceSemanticEmbedder.cosineSimilarity(queryVec, vec)
            val lex = lexicalOverlap(queryTokens, ctx.contextText)
            val speakerBoost = if (!speakerFilter.isNullOrBlank() && ctx.speakerSet.contains(speakerFilter, ignoreCase = true)) 0.1 else 0.0
            ScoredContextHit(ctx, (0.68 * cos) + (0.24 * lex) + (0.08 * speakerBoost))
        }.sortedByDescending { it.score }
            .take(topContextsK)

        val scoredEps = rawEps.map { ep ->
            val vec = OnDeviceSemanticEmbedder.decodeFloatArray(ep.embeddingBlob)
            val cos = OnDeviceSemanticEmbedder.cosineSimilarity(queryVec, vec)
            val lex = lexicalOverlap(queryTokens, "${ep.episodeType} ${ep.summary}")
            val meta = metadataBoost(query, inferredBehaviors, ep.tonesCsv, ep.behaviorsCsv, ep.summary)
            val confWeight = 0.08 * ep.confidence
            ScoredEpisodeHit(ep, (0.58 * cos) + (0.20 * lex) + (0.14 * meta) + confWeight)
        }.sortedByDescending { it.score }
            .take(topEpisodesK)

        val matchedFindings = rawFindings.filter { f ->
            val text = "${f.speaker} ${f.quote} ${f.behaviorId} ${f.reason} ${f.behaviorsCsv}"
            queryTokens.any { tok -> text.lowercase(Locale.ROOT).contains(tok) } ||
                inferredBehaviors.any { b -> f.behaviorsCsv.contains(b, ignoreCase = true) }
        }.ifEmpty { rawFindings.take(4) }.take(5)

        return HybridRetrievalBundle(
            messages = scoredMsgs,
            contexts = scoredCtxs,
            episodes = scoredEps,
            verifiedFindings = matchedFindings
        )
    }

    private fun inferBehaviorHints(query: String): Set<String> {
        val lower = query.lowercase(Locale.ROOT)
        val out = mutableSetOf<String>()
        for ((needle, behaviors) in INTENT_BEHAVIOR_HINTS) {
            if (needle in lower) out.addAll(behaviors)
        }
        return out
    }

    private fun lexicalOverlap(queryTokens: Set<String>, candidateText: String): Double {
        if (queryTokens.isEmpty()) return 0.0
        val docTokens = OnDeviceSemanticEmbedder.tokenize(candidateText).toSet()
        if (docTokens.isEmpty()) return 0.0
        val hits = queryTokens.count { it in docTokens }
        return hits.toDouble() / min(queryTokens.size, 8).toDouble()
    }

    private fun metadataBoost(
        query: String,
        inferredBehaviors: Set<String>,
        tonesCsv: String,
        behaviorsCsv: String,
        speakerOrText: String
    ): Double {
        var score = 0.0
        val lowerQ = query.lowercase(Locale.ROOT)
        if (speakerOrText.isNotBlank() && speakerOrText.length <= 40 && speakerOrText.lowercase(Locale.ROOT) in lowerQ) {
            score += 0.45
        }
        val behaviors = behaviorsCsv.split(',').filter { it.isNotBlank() }.toSet()
        if (inferredBehaviors.isNotEmpty() && behaviors.any { it in inferredBehaviors }) {
            score += 0.45
        }
        val tones = tonesCsv.split(',').filter { it.isNotBlank() }
        if (tones.any { t -> t.replace('_', ' ') in lowerQ || t in lowerQ }) {
            score += 0.25
        }
        return min(1.0, score)
    }
}
