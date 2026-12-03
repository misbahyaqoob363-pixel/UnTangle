package com.untangle.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface VectorDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessageVectors(items: List<MessageVectorEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertContextVectors(items: List<ContextVectorEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEpisodeVectors(items: List<EpisodeVectorEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVerifiedFindings(items: List<VerifiedFindingEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCacheEntries(items: List<EmbeddingCacheEntity>)

    @Query("SELECT * FROM embedding_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getCacheEntry(cacheKey: String): EmbeddingCacheEntity?

    @Query(
        "SELECT * FROM message_vectors WHERE userId = :userId AND analysisId = :analysisId " +
            "AND embeddingModel = :model AND embeddingVersion = :version ORDER BY messageIndex ASC"
    )
    suspend fun getMessageVectors(
        userId: String,
        analysisId: String,
        model: String,
        version: String
    ): List<MessageVectorEntity>

    @Query(
        "SELECT * FROM context_vectors WHERE userId = :userId AND analysisId = :analysisId " +
            "AND embeddingModel = :model AND embeddingVersion = :version ORDER BY windowIndex ASC"
    )
    suspend fun getContextVectors(
        userId: String,
        analysisId: String,
        model: String,
        version: String
    ): List<ContextVectorEntity>

    @Query(
        "SELECT * FROM episode_vectors WHERE userId = :userId AND analysisId = :analysisId " +
            "AND embeddingModel = :model AND embeddingVersion = :version ORDER BY confidence DESC"
    )
    suspend fun getEpisodeVectors(
        userId: String,
        analysisId: String,
        model: String,
        version: String
    ): List<EpisodeVectorEntity>

    @Query("SELECT * FROM verified_findings WHERE userId = :userId AND analysisId = :analysisId ORDER BY messageIndex ASC")
    suspend fun getVerifiedFindings(userId: String, analysisId: String): List<VerifiedFindingEntity>

    @Query("SELECT COUNT(*) FROM message_vectors WHERE userId = :userId AND analysisId = :analysisId AND embeddingModel = :model AND embeddingVersion = :version")
    suspend fun countMessageVectors(userId: String, analysisId: String, model: String, version: String): Int

    @Query("SELECT COUNT(*) FROM context_vectors WHERE userId = :userId AND analysisId = :analysisId AND embeddingModel = :model AND embeddingVersion = :version")
    suspend fun countContextVectors(userId: String, analysisId: String, model: String, version: String): Int

    @Query("SELECT COUNT(*) FROM episode_vectors WHERE userId = :userId AND analysisId = :analysisId AND embeddingModel = :model AND embeddingVersion = :version")
    suspend fun countEpisodeVectors(userId: String, analysisId: String, model: String, version: String): Int

    @Query("DELETE FROM message_vectors WHERE userId = :userId AND analysisId = :analysisId AND (embeddingModel != :model OR embeddingVersion != :version)")
    suspend fun deleteStaleMessageVectors(userId: String, analysisId: String, model: String, version: String)

    @Query("DELETE FROM context_vectors WHERE userId = :userId AND analysisId = :analysisId AND (embeddingModel != :model OR embeddingVersion != :version)")
    suspend fun deleteStaleContextVectors(userId: String, analysisId: String, model: String, version: String)

    @Query("DELETE FROM episode_vectors WHERE userId = :userId AND analysisId = :analysisId AND (embeddingModel != :model OR embeddingVersion != :version)")
    suspend fun deleteStaleEpisodeVectors(userId: String, analysisId: String, model: String, version: String)

    @Query("DELETE FROM message_vectors WHERE userId = :userId AND analysisId = :analysisId")
    suspend fun deleteMessagesForAnalysis(userId: String, analysisId: String)

    @Query("DELETE FROM context_vectors WHERE userId = :userId AND analysisId = :analysisId")
    suspend fun deleteContextsForAnalysis(userId: String, analysisId: String)

    @Query("DELETE FROM episode_vectors WHERE userId = :userId AND analysisId = :analysisId")
    suspend fun deleteEpisodesForAnalysis(userId: String, analysisId: String)

    @Query("DELETE FROM verified_findings WHERE userId = :userId AND analysisId = :analysisId")
    suspend fun deleteFindingsForAnalysis(userId: String, analysisId: String)
}
