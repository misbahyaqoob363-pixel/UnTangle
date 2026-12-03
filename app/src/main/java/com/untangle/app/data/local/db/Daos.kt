package com.untangle.app.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AnalysisDao {
    @Query("SELECT * FROM analyses ORDER BY createdAtMillis DESC")
    fun observeAll(): Flow<List<AnalysisEntity>>

    @Query("SELECT * FROM analyses WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): AnalysisEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AnalysisEntity)

    @Query("UPDATE analyses SET actionChecksJson = :checksJson WHERE id = :id")
    suspend fun updateActionChecks(id: String, checksJson: String)

    @Query("DELETE FROM analyses WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM analyses")
    suspend fun deleteAll()
}

@Dao
interface AdvisorDao {
    @Query("SELECT * FROM advisor_messages WHERE analysisId = :analysisId ORDER BY createdAtMillis ASC, id ASC")
    fun observeThread(analysisId: String): Flow<List<AdvisorMessageEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: AdvisorMessageEntity): Long

    @Query("DELETE FROM advisor_messages WHERE analysisId = :analysisId")
    suspend fun clearThread(analysisId: String)

    @Query("DELETE FROM advisor_messages")
    suspend fun clearAll()
}
