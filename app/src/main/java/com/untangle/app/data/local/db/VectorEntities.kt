package com.untangle.app.data.local.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "message_vectors",
    indices = [
        Index(value = ["userId", "analysisId"]),
        Index(value = ["embeddingModel", "embeddingVersion"])
    ]
)
data class MessageVectorEntity(
    @PrimaryKey val id: String, // "$userId|$analysisId|$messageIndex"
    val userId: String,
    val analysisId: String,
    val messageIndex: Int,
    val senderId: String,
    val timestampLabel: String,
    val messageText: String,
    val embeddingBlob: ByteArray,
    val embeddingModel: String,
    val embeddingDim: Int,
    val embeddingVersion: String,
    val tonesCsv: String,
    val behaviorsCsv: String,
    val createdAtMillis: Long
) {
    override fun equals(other: Any?): Boolean = other is MessageVectorEntity && id == other.id
    override fun hashCode(): Int = id.hashCode()
}

@Entity(
    tableName = "context_vectors",
    indices = [
        Index(value = ["userId", "analysisId"]),
        Index(value = ["embeddingModel", "embeddingVersion"])
    ]
)
data class ContextVectorEntity(
    @PrimaryKey val id: String, // "$userId|$analysisId|ctx|$windowIndex"
    val userId: String,
    val analysisId: String,
    val windowIndex: Int,
    val startMessageIndex: Int,
    val endMessageIndex: Int,
    val speakerSet: String,
    val timeRange: String,
    val contextText: String,
    val sourceIndicesCsv: String,
    val embeddingBlob: ByteArray,
    val embeddingModel: String,
    val embeddingDim: Int,
    val embeddingVersion: String,
    val createdAtMillis: Long
) {
    override fun equals(other: Any?): Boolean = other is ContextVectorEntity && id == other.id
    override fun hashCode(): Int = id.hashCode()
}

@Entity(
    tableName = "episode_vectors",
    indices = [
        Index(value = ["userId", "analysisId"]),
        Index(value = ["embeddingModel", "embeddingVersion"])
    ]
)
data class EpisodeVectorEntity(
    @PrimaryKey val id: String, // "$userId|$analysisId|ep|$episodeId"
    val userId: String,
    val analysisId: String,
    val episodeId: String,
    val episodeType: String,
    val summary: String,
    val tonesCsv: String,
    val behaviorsCsv: String,
    val confidence: Double,
    val severity: String,
    val sourceIndicesCsv: String,
    val timestampsCsv: String,
    val alternativeExplanation: String,
    val embeddingBlob: ByteArray,
    val embeddingModel: String,
    val embeddingDim: Int,
    val embeddingVersion: String,
    val createdAtMillis: Long
) {
    override fun equals(other: Any?): Boolean = other is EpisodeVectorEntity && id == other.id
    override fun hashCode(): Int = id.hashCode()
}

@Entity(
    tableName = "verified_findings",
    indices = [Index(value = ["userId", "analysisId"])]
)
data class VerifiedFindingEntity(
    @PrimaryKey val id: String, // "$userId|$analysisId|find|$findingKey"
    val userId: String,
    val analysisId: String,
    val flagId: String,
    val behaviorId: String,
    val speaker: String,
    val quote: String,
    val messageIndex: Int,
    val timestampLabel: String,
    val tonesCsv: String,
    val behaviorsCsv: String,
    val confidence: Double,
    val reason: String,
    val innocentAlternative: String,
    val createdAtMillis: Long
)

@Entity(tableName = "embedding_cache")
data class EmbeddingCacheEntity(
    @PrimaryKey val cacheKey: String, // "$model|$version|$dim|$contentHash"
    val contentHash: String,
    val model: String,
    val version: String,
    val dim: Int,
    val embeddingBlob: ByteArray,
    val createdAtMillis: Long
) {
    override fun equals(other: Any?): Boolean = other is EmbeddingCacheEntity && cacheKey == other.cacheKey
    override fun hashCode(): Int = cacheKey.hashCode()
}
