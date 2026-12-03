package com.untangle.app.domain.vector

import com.untangle.app.data.local.db.ContextVectorEntity
import com.untangle.app.data.local.db.EmbeddingCacheEntity
import com.untangle.app.data.local.db.EpisodeVectorEntity
import com.untangle.app.data.local.db.MessageVectorEntity
import com.untangle.app.data.local.db.VectorDao
import com.untangle.app.data.local.db.VerifiedFindingEntity
import com.untangle.app.domain.model.BehavioralEpisode
import com.untangle.app.domain.model.BehaviorTaxonomy
import com.untangle.app.domain.model.ChatMessage
import com.untangle.app.domain.model.EmbeddingStats
import com.untangle.app.domain.model.VerifiedEvidence
import com.untangle.app.domain.parser.ChatMetrics
import java.time.Duration
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

interface VectorIndexStore {
    suspend fun getCacheEntry(cacheKey: String): EmbeddingCacheEntity?
    suspend fun insertCacheEntries(items: List<EmbeddingCacheEntity>)
    suspend fun upsertMessageVectors(items: List<MessageVectorEntity>)
    suspend fun upsertContextVectors(items: List<ContextVectorEntity>)
    suspend fun upsertEpisodeVectors(items: List<EpisodeVectorEntity>)
    suspend fun upsertVerifiedFindings(items: List<VerifiedFindingEntity>)
    suspend fun getMessageVectors(userId: String, analysisId: String, model: String, version: String): List<MessageVectorEntity>
    suspend fun getContextVectors(userId: String, analysisId: String, model: String, version: String): List<ContextVectorEntity>
    suspend fun getEpisodeVectors(userId: String, analysisId: String, model: String, version: String): List<EpisodeVectorEntity>
    suspend fun getVerifiedFindings(userId: String, analysisId: String): List<VerifiedFindingEntity>
    suspend fun deleteStaleVectors(userId: String, analysisId: String, model: String, version: String)
    suspend fun deleteAllForAnalysis(userId: String, analysisId: String)
}

@Singleton
class RoomVectorIndexStore @Inject constructor(
    private val dao: VectorDao
) : VectorIndexStore {
    override suspend fun getCacheEntry(cacheKey: String) = dao.getCacheEntry(cacheKey)
    override suspend fun insertCacheEntries(items: List<EmbeddingCacheEntity>) = dao.insertCacheEntries(items)
    override suspend fun upsertMessageVectors(items: List<MessageVectorEntity>) = dao.upsertMessageVectors(items)
    override suspend fun upsertContextVectors(items: List<ContextVectorEntity>) = dao.upsertContextVectors(items)
    override suspend fun upsertEpisodeVectors(items: List<EpisodeVectorEntity>) = dao.upsertEpisodeVectors(items)
    override suspend fun upsertVerifiedFindings(items: List<VerifiedFindingEntity>) = dao.upsertVerifiedFindings(items)
    override suspend fun getMessageVectors(userId: String, analysisId: String, model: String, version: String) =
        dao.getMessageVectors(userId, analysisId, model, version)
    override suspend fun getContextVectors(userId: String, analysisId: String, model: String, version: String) =
        dao.getContextVectors(userId, analysisId, model, version)
    override suspend fun getEpisodeVectors(userId: String, analysisId: String, model: String, version: String) =
        dao.getEpisodeVectors(userId, analysisId, model, version)
    override suspend fun getVerifiedFindings(userId: String, analysisId: String) =
        dao.getVerifiedFindings(userId, analysisId)

    override suspend fun deleteStaleVectors(userId: String, analysisId: String, model: String, version: String) {
        dao.deleteStaleMessageVectors(userId, analysisId, model, version)
        dao.deleteStaleContextVectors(userId, analysisId, model, version)
        dao.deleteStaleEpisodeVectors(userId, analysisId, model, version)
    }

    override suspend fun deleteAllForAnalysis(userId: String, analysisId: String) {
        dao.deleteMessagesForAnalysis(userId, analysisId)
        dao.deleteContextsForAnalysis(userId, analysisId)
        dao.deleteEpisodesForAnalysis(userId, analysisId)
        dao.deleteFindingsForAnalysis(userId, analysisId)
    }
}

class InMemoryVectorIndexStore : VectorIndexStore {
    private val cache = LinkedHashMap<String, EmbeddingCacheEntity>()
    private val messages = LinkedHashMap<String, MessageVectorEntity>()
    private val contexts = LinkedHashMap<String, ContextVectorEntity>()
    private val episodes = LinkedHashMap<String, EpisodeVectorEntity>()
    private val findings = LinkedHashMap<String, VerifiedFindingEntity>()

    override suspend fun getCacheEntry(cacheKey: String) = cache[cacheKey]
    override suspend fun insertCacheEntries(items: List<EmbeddingCacheEntity>) {
        items.forEach { cache.putIfAbsent(it.cacheKey, it) }
    }
    override suspend fun upsertMessageVectors(items: List<MessageVectorEntity>) {
        items.forEach { messages[it.id] = it }
    }
    override suspend fun upsertContextVectors(items: List<ContextVectorEntity>) {
        items.forEach { contexts[it.id] = it }
    }
    override suspend fun upsertEpisodeVectors(items: List<EpisodeVectorEntity>) {
        items.forEach { episodes[it.id] = it }
    }
    override suspend fun upsertVerifiedFindings(items: List<VerifiedFindingEntity>) {
        items.forEach { findings[it.id] = it }
    }
    override suspend fun getMessageVectors(userId: String, analysisId: String, model: String, version: String) =
        messages.values.filter {
            it.userId == userId && it.analysisId == analysisId && it.embeddingModel == model && it.embeddingVersion == version
        }.sortedBy { it.messageIndex }

    override suspend fun getContextVectors(userId: String, analysisId: String, model: String, version: String) =
        contexts.values.filter {
            it.userId == userId && it.analysisId == analysisId && it.embeddingModel == model && it.embeddingVersion == version
        }.sortedBy { it.windowIndex }

    override suspend fun getEpisodeVectors(userId: String, analysisId: String, model: String, version: String) =
        episodes.values.filter {
            it.userId == userId && it.analysisId == analysisId && it.embeddingModel == model && it.embeddingVersion == version
        }.sortedByDescending { it.confidence }

    override suspend fun getVerifiedFindings(userId: String, analysisId: String) =
        findings.values.filter { it.userId == userId && it.analysisId == analysisId }.sortedBy { it.messageIndex }

    override suspend fun deleteStaleVectors(userId: String, analysisId: String, model: String, version: String) {
        messages.entries.removeIf { (_, v) -> v.userId == userId && v.analysisId == analysisId && (v.embeddingModel != model || v.embeddingVersion != version) }
        contexts.entries.removeIf { (_, v) -> v.userId == userId && v.analysisId == analysisId && (v.embeddingModel != model || v.embeddingVersion != version) }
        episodes.entries.removeIf { (_, v) -> v.userId == userId && v.analysisId == analysisId && (v.embeddingModel != model || v.embeddingVersion != version) }
    }

    override suspend fun deleteAllForAnalysis(userId: String, analysisId: String) {
        messages.entries.removeIf { (_, v) -> v.userId == userId && v.analysisId == analysisId }
        contexts.entries.removeIf { (_, v) -> v.userId == userId && v.analysisId == analysisId }
        episodes.entries.removeIf { (_, v) -> v.userId == userId && v.analysisId == analysisId }
        findings.entries.removeIf { (_, v) -> v.userId == userId && v.analysisId == analysisId }
    }
}

data class ContextWindowSegment(
    val windowIndex: Int,
    val startMessageIndex: Int,
    val endMessageIndex: Int,
    val speakerSet: String,
    val timeRange: String,
    val formattedText: String,
    val sourceIndices: List<Int>
)

/**
 * Three-level on-device semantic vector indexer (Message, Overlapping Session Context, Validated Episodes)
 * with idempotent keys, model/version tracking, content-hash caching, and strict (userId, analysisId) isolation.
 */
object KotlinVectorPipeline {

    fun buildContextWindows(
        messages: List<ChatMessage>,
        windowSize: Int = 6,
        stride: Int = 3,
        sessionGapHours: Long = 4L
    ): List<ContextWindowSegment> {
        if (messages.isEmpty()) return emptyList()

        val times = messages.map { ChatMetrics.parseTimestamp(it.timestamp) }

        // Split into conversation sessions when gap exceeds sessionGapHours
        val sessions = mutableListOf<List<ChatMessage>>()
        var current = mutableListOf<ChatMessage>()
        for (i in messages.indices) {
            if (current.isNotEmpty() && i > 0) {
                val prevT = times[i - 1]
                val currT = times[i]
                val gapH = if (prevT != null && currT != null) Duration.between(prevT, currT).toHours() else 0L
                if (gapH >= sessionGapHours) {
                    sessions.add(current)
                    current = mutableListOf()
                }
            }
            current.add(messages[i])
        }
        if (current.isNotEmpty()) sessions.add(current)

        val windows = mutableListOf<ContextWindowSegment>()
        var winIdx = 0
        for (session in sessions) {
            var pos = 0
            while (pos < session.size) {
                val end = min(session.size, pos + windowSize)
                val slice = session.subList(pos, end)
                val speakers = slice.map { it.speaker }.distinct().joinToString(", ")
                val startTs = slice.first().timestamp.ifBlank { "Turn ${slice.first().index}" }
                val endTs = slice.last().timestamp.ifBlank { "Turn ${slice.last().index}" }
                val formatted = slice.joinToString("\n") { m ->
                    val ts = m.timestamp.ifBlank { "#${m.index}" }
                    "[$ts] ${m.speaker}: ${m.text}"
                }
                windows += ContextWindowSegment(
                    windowIndex = winIdx++,
                    startMessageIndex = slice.first().index,
                    endMessageIndex = slice.last().index,
                    speakerSet = speakers,
                    timeRange = if (startTs == endTs) startTs else "$startTs -> $endTs",
                    formattedText = formatted,
                    sourceIndices = slice.map { it.index }
                )
                if (end >= session.size) break
                pos += stride.coerceAtLeast(1)
            }
        }
        return windows
    }

    suspend fun indexAnalysis(
        userId: String,
        analysisId: String,
        messages: List<ChatMessage>,
        episodes: List<BehavioralEpisode>,
        verifiedEvidence: List<VerifiedEvidence>,
        store: VectorIndexStore,
        embedder: EmbeddingProvider = OnDeviceSemanticEmbedder(),
        backendLabel: String = "room-sqlite-vector"
    ): EmbeddingStats {
        val now = System.currentTimeMillis()
        val model = embedder.modelName
        val version = embedder.embeddingVersion
        val dim = embedder.dimension

        // Clean stale vectors if model or version changed
        store.deleteStaleVectors(userId, analysisId, model, version)

        // Cap indexed messages at 1200 most informative turns if extraordinarily huge chat, preserving recency + anchors
        val cappedMessages = if (messages.size <= 1200) {
            messages
        } else {
            val head = messages.take(400)
            val tail = messages.takeLast(800)
            (head + tail).distinctBy { it.index }.sortedBy { it.index }
        }

        // Level A: Message-level embeddings
        val msgTexts = cappedMessages.map { "[${it.speaker}] ${it.text}" }
        val msgEmbeddings = embedWithPersistentCache(msgTexts, store, embedder, now)
        val msgEntities = cappedMessages.mapIndexed { i, m ->
            val cls = BehaviorTaxonomy.classifyMessageMultiLabel(
                message = m,
                prevMessage = cappedMessages.getOrNull(i - 1),
                nextMessage = cappedMessages.getOrNull(i + 1)
            )
            MessageVectorEntity(
                id = "$userId|$analysisId|${m.index}",
                userId = userId,
                analysisId = analysisId,
                messageIndex = m.index,
                senderId = m.speaker,
                timestampLabel = m.timestamp,
                messageText = m.text,
                embeddingBlob = OnDeviceSemanticEmbedder.encodeFloatArray(msgEmbeddings[i]),
                embeddingModel = model,
                embeddingDim = dim,
                embeddingVersion = version,
                tonesCsv = cls.tones.joinToString(","),
                behaviorsCsv = cls.behaviors.joinToString(","),
                createdAtMillis = now
            )
        }
        if (msgEntities.isNotEmpty()) {
            store.upsertMessageVectors(msgEntities)
        }

        // Level B: Overlapping session-aware Context-level embeddings
        val windows = buildContextWindows(cappedMessages)
        val ctxTexts = windows.map { it.formattedText }
        val ctxEmbeddings = embedWithPersistentCache(ctxTexts, store, embedder, now)
        val ctxEntities = windows.mapIndexed { i, w ->
            ContextVectorEntity(
                id = "$userId|$analysisId|ctx|${w.windowIndex}",
                userId = userId,
                analysisId = analysisId,
                windowIndex = w.windowIndex,
                startMessageIndex = w.startMessageIndex,
                endMessageIndex = w.endMessageIndex,
                speakerSet = w.speakerSet,
                timeRange = w.timeRange,
                contextText = w.formattedText,
                sourceIndicesCsv = w.sourceIndices.joinToString(","),
                embeddingBlob = OnDeviceSemanticEmbedder.encodeFloatArray(ctxEmbeddings[i]),
                embeddingModel = model,
                embeddingDim = dim,
                embeddingVersion = version,
                createdAtMillis = now
            )
        }
        if (ctxEntities.isNotEmpty()) {
            store.upsertContextVectors(ctxEntities)
        }

        // Level C: Validated Behavioral Episode embeddings
        val epTexts = episodes.map { "${it.episodeType}: ${it.summary} | alt: ${it.alternativeExplanation}" }
        val epEmbeddings = embedWithPersistentCache(epTexts, store, embedder, now)
        val epEntities = episodes.mapIndexed { i, ep ->
            EpisodeVectorEntity(
                id = "$userId|$analysisId|ep|${ep.episodeId}",
                userId = userId,
                analysisId = analysisId,
                episodeId = ep.episodeId,
                episodeType = ep.episodeType,
                summary = ep.summary,
                tonesCsv = ep.tones.joinToString(","),
                behaviorsCsv = ep.behaviors.joinToString(","),
                confidence = ep.confidence,
                severity = ep.severity,
                sourceIndicesCsv = ep.sourceMessageIndices.joinToString(","),
                timestampsCsv = ep.timestamps.joinToString(" | "),
                alternativeExplanation = ep.alternativeExplanation,
                embeddingBlob = OnDeviceSemanticEmbedder.encodeFloatArray(epEmbeddings[i]),
                embeddingModel = model,
                embeddingDim = dim,
                embeddingVersion = version,
                createdAtMillis = now
            )
        }
        if (epEntities.isNotEmpty()) {
            store.upsertEpisodeVectors(epEntities)
        }

        // Verified Findings storage
        val findingEntities = verifiedEvidence.mapIndexed { idx, ev ->
            val key = "${ev.messageIndex}_${ev.behaviorId.ifBlank { "ev$idx" }}"
            VerifiedFindingEntity(
                id = "$userId|$analysisId|find|$key",
                userId = userId,
                analysisId = analysisId,
                flagId = BehaviorTaxonomy.DEFINITIONS[ev.behaviorId]?.flagId.orEmpty(),
                behaviorId = ev.behaviorId,
                speaker = ev.speaker,
                quote = ev.quote,
                messageIndex = ev.messageIndex,
                timestampLabel = ev.timestamp,
                tonesCsv = ev.tones.joinToString(","),
                behaviorsCsv = ev.behaviors.joinToString(","),
                confidence = ev.confidence,
                reason = ev.reasonBehindBehavior.ifBlank { ev.whyItMatters },
                innocentAlternative = ev.innocentAlternative,
                createdAtMillis = now
            )
        }
        if (findingEntities.isNotEmpty()) {
            store.upsertVerifiedFindings(findingEntities)
        }

        return EmbeddingStats(
            backend = backendLabel,
            embeddingModel = model,
            embeddingDim = dim,
            embeddingVersion = version,
            messageVectors = msgEntities.size,
            contextVectors = ctxEntities.size,
            episodeVectors = epEntities.size,
            verifiedFindingsCount = findingEntities.size
        )
    }

    private suspend fun embedWithPersistentCache(
        texts: List<String>,
        store: VectorIndexStore,
        embedder: EmbeddingProvider,
        nowMillis: Long
    ): List<FloatArray> {
        if (texts.isEmpty()) return emptyList()
        val resolved = arrayOfNulls<FloatArray>(texts.size)
        val uncachedIndices = mutableListOf<Int>()
        val uncachedTexts = mutableListOf<String>()
        val keys = Array(texts.size) { "" }
        val hashes = Array(texts.size) { "" }

        for (i in texts.indices) {
            val hash = OnDeviceSemanticEmbedder.sha256(OnDeviceSemanticEmbedder.normalizeForRetrieval(texts[i]))
            val key = "${embedder.modelName}|${embedder.embeddingVersion}|${embedder.dimension}|$hash"
            keys[i] = key
            hashes[i] = hash
            val cached = store.getCacheEntry(key)
            if (cached != null) {
                resolved[i] = OnDeviceSemanticEmbedder.decodeFloatArray(cached.embeddingBlob)
            } else {
                uncachedIndices.add(i)
                uncachedTexts.add(texts[i])
            }
        }

        if (uncachedTexts.isNotEmpty()) {
            val fresh = embedder.embedBatch(uncachedTexts, "RETRIEVAL_DOCUMENT")
            val toInsert = mutableListOf<EmbeddingCacheEntity>()
            for (k in uncachedIndices.indices) {
                val origIdx = uncachedIndices[k]
                val vec = fresh[k]
                resolved[origIdx] = vec
                toInsert += EmbeddingCacheEntity(
                    cacheKey = keys[origIdx],
                    contentHash = hashes[origIdx],
                    model = embedder.modelName,
                    version = embedder.embeddingVersion,
                    dim = embedder.dimension,
                    embeddingBlob = OnDeviceSemanticEmbedder.encodeFloatArray(vec),
                    createdAtMillis = nowMillis
                )
            }
            store.insertCacheEntries(toInsert)
        }

        return resolved.map { it ?: FloatArray(embedder.dimension) }
    }
}
