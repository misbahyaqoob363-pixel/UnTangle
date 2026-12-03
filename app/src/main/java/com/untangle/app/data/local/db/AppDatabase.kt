package com.untangle.app.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        AnalysisEntity::class,
        AdvisorMessageEntity::class,
        MessageVectorEntity::class,
        ContextVectorEntity::class,
        EpisodeVectorEntity::class,
        VerifiedFindingEntity::class,
        EmbeddingCacheEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun analysisDao(): AnalysisDao
    abstract fun advisorDao(): AdvisorDao
    abstract fun vectorDao(): VectorDao
}
