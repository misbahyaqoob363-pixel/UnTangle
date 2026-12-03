package com.untangle.app.domain.vector

import com.untangle.app.data.local.prefs.UserPreferencesRepository
import com.untangle.app.domain.model.BehaviorTaxonomy
import com.untangle.app.domain.model.ChatMessage
import com.untangle.app.domain.model.EmbeddingStats
import com.untangle.app.domain.model.Report
import com.untangle.app.domain.parser.KotlinForensicsEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orchestrates per-analysis isolated 3-level vector indexing in Room and Hybrid RAG retrieval
 * for both local offline analysis and remote online analysis enrichment.
 */
@Singleton
class LocalVectorRagCoordinator @Inject constructor(
    private val vectorStore: RoomVectorIndexStore,
    private val prefs: UserPreferencesRepository
) {
    private val embedder = OnDeviceSemanticEmbedder()

    suspend fun indexAndEnrichReport(
        analysisId: String,
        messages: List<ChatMessage>,
        report: Report
    ): Report = withContext(Dispatchers.Default) {
        if (messages.isEmpty()) return@withContext report
        val userId = prefs.userId.first()
        val personA = report.personAProfile.name.ifBlank { "Person A" }
        val personB = report.personBProfile.name.ifBlank { "Person B" }

        val enrichedEpisodes = report.behavioralEpisodes.ifEmpty {
            KotlinForensicsEngine.extractValidatedEpisodes(messages, personA, personB)
        }
        val enrichedForensics = report.forensics ?: KotlinForensicsEngine.buildForensics(
            messages = messages,
            personA = personA,
            personB = personB,
            stats = report.stats
        )

        val verifiedEvidence = (report.personAProfile.topPatterns + report.personBProfile.topPatterns)
            .flatMap { pattern ->
                pattern.evidence.mapNotNull { ev ->
                    val matched = BehaviorTaxonomy.verifyVerbatimQuote(ev.quote, ev.speaker, ev.messageIndex, messages)
                    if (matched != null) {
                        val normId = BehaviorTaxonomy.normalizeBehaviorId(
                            rawBehaviorId = ev.behaviorId.ifBlank { pattern.behaviorId },
                            quote = ev.quote,
                            tone = ev.tone,
                            reasonBehindBehavior = ev.reasonBehindBehavior
                        )
                        ev.copy(behaviorId = normId)
                    } else null
                }
            }

        val localStats: EmbeddingStats = KotlinVectorPipeline.indexAnalysis(
            userId = userId,
            analysisId = analysisId,
            messages = messages,
            episodes = enrichedEpisodes,
            verifiedEvidence = verifiedEvidence,
            store = vectorStore,
            embedder = embedder
        )

        val mergedStats = report.embeddingStats?.takeIf {
            it.messageVectors > 0 && it.backend.isNotBlank()
        } ?: localStats

        report.copy(
            behavioralEpisodes = enrichedEpisodes,
            forensics = enrichedForensics,
            embeddingStats = mergedStats
        )
    }

    suspend fun retrieveForAdvisor(
        analysisId: String,
        question: String,
        messages: List<ChatMessage>,
        report: Report
    ): HybridRetrievalBundle = withContext(Dispatchers.Default) {
        val userId = prefs.userId.first()
        val existingCount = vectorStore.getMessageVectors(
            userId = userId,
            analysisId = analysisId,
            model = embedder.modelName,
            version = embedder.embeddingVersion
        ).size

        if (existingCount == 0 && messages.isNotEmpty()) {
            indexAndEnrichReport(analysisId, messages, report)
        }

        val speakerHint = listOf(report.personAProfile.name, report.personBProfile.name)
            .firstOrNull { name -> name.isNotBlank() && question.contains(name, ignoreCase = true) }

        KotlinHybridRetriever.retrieve(
            userId = userId,
            analysisId = analysisId,
            query = question,
            store = vectorStore,
            embedder = embedder,
            speakerFilter = speakerHint
        )
    }

    suspend fun deleteForAnalysis(analysisId: String) = withContext(Dispatchers.IO) {
        val userId = prefs.userId.first()
        vectorStore.deleteAllForAnalysis(userId, analysisId)
    }
}
