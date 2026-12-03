package com.untangle.app.data.local.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "analyses")
data class AnalysisEntity(
    @PrimaryKey val id: String,
    val personA: String,
    val personB: String,
    val relationshipType: String,
    val createdAt: String,
    val healthScore: Int,
    val headlineVerdict: String,
    val reportJson: String,
    val rawChatText: String,
    val contextNote: String,
    val duration: String,
    val actionChecksJson: String = "{}",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "advisor_messages")
data class AdvisorMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val analysisId: String,
    val role: String,
    val text: String,
    val timestampLabel: String,
    val evidenceJson: String = "[]",
    val suggestedDraft: String = "",
    val followUpQuestion: String = "",
    val createdAtMillis: Long = System.currentTimeMillis()
)
