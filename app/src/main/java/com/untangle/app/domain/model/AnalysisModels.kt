package com.untangle.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class HealthResponse(
    val ok: Boolean = false,
    @SerialName("gemini_key_set") val geminiKeySet: Boolean = false,
    val model: String = "",
    @SerialName("embedding_model") val embeddingModel: String = "",
    @SerialName("embedding_dim") val embeddingDim: Int = 768,
    @SerialName("vector_backend") val vectorBackend: String = "",
    @SerialName("supported_relationship_types") val supportedRelationshipTypes: List<String> = emptyList()
)

@Serializable
data class ChatPreviewMessage(
    val ts: String = "",
    val sender: String = "",
    val text: String = ""
)

@Serializable
data class UploadResponse(
    @SerialName("upload_id") val uploadId: String,
    val participants: List<String> = emptyList(),
    val count: Int = 0,
    val preview: List<ChatPreviewMessage> = emptyList()
)

@Serializable
data class ProgressResponse(
    @SerialName("job_id") val jobId: String = "",
    val status: String = "idle",
    val stage: String = "",
    val message: String = "",
    val percent: Int = 0,
    @SerialName("total_messages") val totalMessages: Int = 0,
    @SerialName("total_batches") val totalBatches: Int = 0,
    @SerialName("completed_batches") val completedBatches: Int = 0,
    @SerialName("report_id") val reportId: String? = null,
    @SerialName("error_detail") val errorDetail: String? = null,
    val reused: Boolean = false
)

@Serializable
data class AnalyzeRequest(
    @SerialName("upload_id") val uploadId: String,
    @SerialName("person_a") val personA: String,
    @SerialName("person_b") val personB: String,
    @SerialName("name_a") val nameA: String? = null,
    @SerialName("name_b") val nameB: String? = null,
    @SerialName("relationship_type") val relationshipType: String = "situationship",
    @SerialName("context_note") val contextNote: String? = null,
    @SerialName("force_new") val forceNew: Boolean = false
)

@Serializable
data class AnalysisSummaryItem(
    val id: String,
    @SerialName("person_a") val personA: String,
    @SerialName("person_b") val personB: String,
    @SerialName("relationship_type") val relationshipType: String,
    @SerialName("created_at") val createdAt: String
)

@Serializable
data class VerifiedEvidence(
    @SerialName("message_index") val messageIndex: Int = 0,
    val timestamp: String = "",
    val speaker: String = "",
    @SerialName("behavior_id") val behaviorId: String = "",
    val quote: String = "",
    @SerialName("context_note") val contextNote: String = "",
    val tone: String = "",
    val tones: List<String> = emptyList(),
    val behaviors: List<String> = emptyList(),
    val confidence: Double = 0.75,
    @SerialName("reason_behind_behavior") val reasonBehindBehavior: String = "",
    @SerialName("why_it_matters") val whyItMatters: String = "",
    @SerialName("innocent_alternative") val innocentAlternative: String = "",
    val translation: String = ""
)

@Serializable
data class BehavioralEpisode(
    @SerialName("episode_id") val episodeId: String = "",
    @SerialName("episode_type") val episodeType: String = "",
    val summary: String = "",
    val tones: List<String> = emptyList(),
    val behaviors: List<String> = emptyList(),
    val confidence: Double = 0.75,
    val severity: String = "low",
    @SerialName("source_message_indices") val sourceMessageIndices: List<Int> = emptyList(),
    val timestamps: List<String> = emptyList(),
    @SerialName("alternative_explanation") val alternativeExplanation: String = ""
)

@Serializable
data class EmbeddingStats(
    val backend: String = "",
    @SerialName("embedding_model") val embeddingModel: String = "",
    @SerialName("embedding_dim") val embeddingDim: Int = 768,
    @SerialName("embedding_version") val embeddingVersion: String = "v1",
    @SerialName("message_vectors") val messageVectors: Int = 0,
    @SerialName("context_vectors") val contextVectors: Int = 0,
    @SerialName("episode_vectors") val episodeVectors: Int = 0,
    @SerialName("verified_findings_count") val verifiedFindingsCount: Int = 0
)

@Serializable
data class TimelinePoint(
    val bucket: String = "",
    @SerialName("friction_score") val frictionScore: Int = 0,
    @SerialName("message_count") val messageCount: Int = 0
)

@Serializable
data class DeterministicStats(
    @SerialName("total_messages") val totalMessages: Int = 0,
    @SerialName("share_a") val shareA: Double = 0.0,
    @SerialName("share_b") val shareB: Double = 0.0,
    @SerialName("initiation_a") val initiationA: Double = 0.0,
    @SerialName("initiation_b") val initiationB: Double = 0.0,
    @SerialName("avg_reply_delay_a") val avgReplyDelayA: Double = 0.0,
    @SerialName("avg_reply_delay_b") val avgReplyDelayB: Double = 0.0,
    @SerialName("median_reply_delay_a") val medianReplyDelayA: Double = 0.0,
    @SerialName("median_reply_delay_b") val medianReplyDelayB: Double = 0.0,
    @SerialName("question_count_a") val questionCountA: Int = 0,
    @SerialName("question_count_b") val questionCountB: Int = 0,
    @SerialName("apology_count_a") val apologyCountA: Int = 0,
    @SerialName("apology_count_b") val apologyCountB: Int = 0,
    @SerialName("i_vs_you_a") val iVsYouA: Double = 0.0,
    @SerialName("i_vs_you_b") val iVsYouB: Double = 0.0,
    @SerialName("late_night_a") val lateNightA: Double = 0.0,
    @SerialName("late_night_b") val lateNightB: Double = 0.0,
    @SerialName("double_text_a") val doubleTextA: Int = 0,
    @SerialName("double_text_b") val doubleTextB: Int = 0,
    @SerialName("unanswered_a") val unansweredA: Int = 0,
    @SerialName("unanswered_b") val unansweredB: Int = 0,
    @SerialName("unanswered_rate_a") val unansweredRateA: Double = 0.0,
    @SerialName("unanswered_rate_b") val unansweredRateB: Double = 0.0,
    @SerialName("conflict_timeline") val conflictTimeline: List<TimelinePoint> = emptyList()
)

@Serializable
data class TraitEvaluation(
    @SerialName("trait_key") val traitKey: String = "",
    val level: String = "not_observed",
    @SerialName("event_count") val eventCount: Int = 0,
    val confidence: String = "low",
    val explanation: String = ""
)

@Serializable
data class TopPattern(
    @SerialName("behavior_label") val behaviorLabel: String = "",
    @SerialName("behavior_id") val behaviorId: String = "",
    val count: Int = 0,
    val evidence: List<VerifiedEvidence> = emptyList()
)

@Serializable
data class PersonProfileV2(
    val name: String = "",
    @SerialName("trait_evaluations") val traitEvaluations: List<TraitEvaluation> = emptyList(),
    @SerialName("top_patterns") val topPatterns: List<TopPattern> = emptyList(),
    @SerialName("green_flags") val greenFlags: List<String> = emptyList(),
    @SerialName("red_flags") val redFlags: List<String> = emptyList(),
    @SerialName("communication_style") val communicationStyle: String = "",
    @SerialName("what_to_improve") val whatToImprove: List<String> = emptyList()
)

@Serializable
data class RelationshipDynamics(
    @SerialName("initiation_dynamic") val initiationDynamic: String = "",
    @SerialName("pursue_withdraw_dynamic") val pursueWithdrawDynamic: String = "",
    @SerialName("effort_and_power_balance") val effortAndPowerBalance: String = "",
    @SerialName("escalation_cycle") val escalationCycle: String = "",
    @SerialName("conflict_timeline_summary") val conflictTimelineSummary: String = ""
)

@Serializable
data class RiskScreen(
    val level: String = "low",
    val reasons: List<String> = emptyList(),
    @SerialName("safety_notice") val safetyNotice: String = ""
)

@Serializable
data class ActionPlanV2(
    @SerialName("person_a") val personA: List<String> = emptyList(),
    @SerialName("person_b") val personB: List<String> = emptyList(),
    val together: List<String> = emptyList(),
    @SerialName("if_treated_this_way_guidance") val ifTreatedThisWayGuidance: List<String> = emptyList()
)

@Serializable
data class LensInsightItem(
    val title: String = "",
    val observation: String = "",
    @SerialName("evidence_quote") val evidenceQuote: String = ""
)

@Serializable
data class LensAlignmentNotice(
    val score: Int = 100,
    @SerialName("is_fit") val isFit: Boolean = true,
    @SerialName("suggested_lens") val suggestedLens: String = "",
    val rationale: String = ""
)

@Serializable
data class ForensicChapter(
    val chapter: Int = 1,
    val period: String = "",
    @SerialName("total_messages") val totalMessages: Int = 0,
    @SerialName("share_a_pct") val shareAPct: Int = 50,
    @SerialName("share_b_pct") val shareBPct: Int = 50,
    @SerialName("median_reply_a_min") val medianReplyAMin: Int = 0,
    @SerialName("median_reply_b_min") val medianReplyBMin: Int = 0,
    @SerialName("escalation_signals") val escalationSignals: Int = 0,
    @SerialName("friction_signals") val frictionSignals: Int = 0,
    @SerialName("warmth_signals") val warmthSignals: Int = 0
)

@Serializable
data class ConflictLoop(
    val date: String = "",
    val escalator: String = "",
    @SerialName("escalator_name") val escalatorName: String = "",
    @SerialName("msg_id") val msgId: Int = 0,
    val quote: String = "",
    @SerialName("response_person") val responsePerson: String? = null,
    @SerialName("response_msg_id") val responseMsgId: Int? = null,
    @SerialName("response_quote") val responseQuote: String? = null,
    @SerialName("gap_hours") val gapHours: Double = 0.0
)

@Serializable
data class PowerDynamic(
    val pursuer: String = "balanced",
    val withholder: String = "balanced",
    @SerialName("loop_summary") val loopSummary: String = "",
    val trajectory: String = ""
)

@Serializable
data class ForensicTimeline(
    val chapters: List<ForensicChapter> = emptyList(),
    @SerialName("conflict_loops") val conflictLoops: List<ConflictLoop> = emptyList(),
    @SerialName("power_dynamic") val powerDynamic: PowerDynamic = PowerDynamic()
)

@Serializable
data class CoverageInfo(
    @SerialName("total_messages") val totalMessages: Int = 0,
    @SerialName("messages_analyzed_deeply") val messagesAnalyzedDeeply: Int = 0,
    @SerialName("batches_processed") val batchesProcessed: Int = 0,
    @SerialName("coverage_percent") val coveragePercent: Double = 0.0,
    val mode: String = "full_hybrid",
    val note: String = ""
)

@Serializable
data class RelationshipSnapshot(
    @SerialName("overall_dynamic") val overallDynamic: String = "",
    @SerialName("primary_pattern") val primaryPattern: String = "",
    @SerialName("healthy_dynamic") val healthyDynamic: String = "",
    @SerialName("main_concern") val mainConcern: String = "",
    @SerialName("short_summary") val shortSummary: String = "",
    @SerialName("confidence_note") val confidenceNote: String = ""
)

@Serializable
data class HiddenBehaviorFinding(
    val title: String = "",
    @SerialName("behavior_id") val behaviorId: String = "",
    val speaker: String = "",
    val quote: String = "",
    @SerialName("message_index") val messageIndex: Int = 0,
    val timestamp: String = "",
    val explanation: String = "",
    @SerialName("recurrence_count") val recurrenceCount: Int = 1,
    @SerialName("recurrence_label") val recurrenceLabel: String = "isolated",
    val severity: String = "moderate",
    val confidence: String = "medium",
    @SerialName("surrounding_exchange") val surroundingExchange: List<String> = emptyList(),
    @SerialName("counter_evidence") val counterEvidence: List<String> = emptyList(),
    @SerialName("related_indices") val relatedIndices: List<Int> = emptyList()
)

@Serializable
data class RecurringCycle(
    @SerialName("cycle_id") val cycleId: String = "",
    @SerialName("pattern_name") val patternName: String = "",
    val steps: List<String> = emptyList(),
    val occurrences: Int = 2,
    @SerialName("participants_involved") val participantsInvolved: List<String> = emptyList(),
    val summary: String = "",
    @SerialName("supporting_incident_ids") val supportingIncidentIds: List<String> = emptyList(),
    @SerialName("counter_evidence") val counterEvidence: String = ""
)

@Serializable
data class WordsVsActionsItem(
    val speaker: String = "",
    val status: String = "inconclusive",
    @SerialName("claim_or_promise") val claimOrPromise: String = "",
    @SerialName("claim_quote") val claimQuote: String = "",
    @SerialName("claim_index") val claimIndex: Int = 0,
    @SerialName("claim_ts") val claimTs: String = "",
    @SerialName("subsequent_behavior") val subsequentBehavior: String = "",
    @SerialName("follow_up_quote") val followUpQuote: String = "",
    @SerialName("follow_up_index") val followUpIndex: Int = 0,
    @SerialName("repetition_count") val repetitionCount: Int = 0,
    val interpretation: String = ""
)

@Serializable
data class KeyMoment(
    @SerialName("incident_id") val incidentId: String = "",
    val title: String = "",
    @SerialName("incident_type") val incidentType: String = "",
    val participants: List<String> = emptyList(),
    val timestamp: String = "",
    @SerialName("message_indices") val messageIndices: List<Int> = emptyList(),
    @SerialName("supporting_quotes") val supportingQuotes: List<String> = emptyList(),
    @SerialName("surrounding_exchange") val surroundingExchange: List<String> = emptyList(),
    @SerialName("short_interpretation") val shortInterpretation: String = "",
    @SerialName("linked_patterns") val linkedPatterns: List<String> = emptyList(),
    @SerialName("counter_evidence") val counterEvidence: String = "",
    val severity: String = "moderate",
    val confidence: String = "medium"
)

@Serializable
data class CounterEvidenceSummary(
    @SerialName("claims_challenged") val claimsChallenged: List<String> = emptyList(),
    @SerialName("healthy_counter_signals") val healthyCounterSignals: List<String> = emptyList(),
    @SerialName("uncertain_or_inconclusive") val uncertainOrInconclusive: List<String> = emptyList(),
    @SerialName("alternative_interpretations") val alternativeInterpretations: List<String> = emptyList()
)

@Serializable
data class RealityCheck(
    @SerialName("whats_happening") val whatsHappening: String = "",
    @SerialName("strongest_evidence") val strongestEvidence: List<String> = emptyList(),
    @SerialName("whats_uncertain") val whatsUncertain: List<String> = emptyList(),
    @SerialName("what_to_watch_next") val whatToWatchNext: List<String> = emptyList()
)

@Serializable
data class Report(
    @SerialName("schema_version") val schemaVersion: Int = 2,
    @SerialName("relationship_type") val relationshipType: String = "other",
    @SerialName("lens_used") val lensUsed: String = "",
    @SerialName("headline_verdict") val headlineVerdict: String = "",
    @SerialName("person_a_profile") val personAProfile: PersonProfileV2 = PersonProfileV2(),
    @SerialName("person_b_profile") val personBProfile: PersonProfileV2 = PersonProfileV2(),
    val dynamics: RelationshipDynamics = RelationshipDynamics(),
    val stats: DeterministicStats = DeterministicStats(),
    @SerialName("lens_insights") val lensInsights: List<LensInsightItem> = emptyList(),
    @SerialName("risk_screen") val riskScreen: RiskScreen = RiskScreen(),
    @SerialName("action_plan") val actionPlan: ActionPlanV2 = ActionPlanV2(),
    val limitations: String = "AI-generated indicative assessment, not a clinical diagnosis. Text chats cannot capture voice tone, in-person context, or phone calls.",
    val summary: String = "",
    val assessment: String = "",
    val challenges: List<String> = emptyList(),
    @SerialName("overall_indicative_score") val overallIndicativeScore: Int = 70,
    @SerialName("lens_alignment") val lensAlignment: LensAlignmentNotice? = null,
    @SerialName("coverage_info") val coverageInfo: CoverageInfo = CoverageInfo(),
    @SerialName("relationship_snapshot") val relationshipSnapshot: RelationshipSnapshot = RelationshipSnapshot(),
    @SerialName("hidden_behaviors") val hiddenBehaviors: List<HiddenBehaviorFinding> = emptyList(),
    @SerialName("recurring_cycles") val recurringCycles: List<RecurringCycle> = emptyList(),
    @SerialName("words_vs_actions") val wordsVsActions: List<WordsVsActionsItem> = emptyList(),
    @SerialName("key_moments") val keyMoments: List<KeyMoment> = emptyList(),
    @SerialName("counter_evidence") val counterEvidence: CounterEvidenceSummary = CounterEvidenceSummary(),
    @SerialName("reality_check") val realityCheck: RealityCheck = RealityCheck(),
    @SerialName("behavioral_episodes") val behavioralEpisodes: List<BehavioralEpisode> = emptyList(),
    @SerialName("embedding_stats") val embeddingStats: EmbeddingStats? = null,
    val forensics: ForensicTimeline? = null,
    @SerialName("is_offline_preview") val isOfflinePreview: Boolean = false
)

@Serializable
data class AnalysisDetail(
    val id: String,
    @SerialName("person_a") val personA: String,
    @SerialName("person_b") val personB: String,
    @SerialName("relationship_type") val relationshipType: String,
    @SerialName("created_at") val createdAt: String,
    val report: Report
)

@Serializable
data class OkResponse(
    val ok: Boolean = true
)

enum class FlagSeverity {
    GREEN, WATCH, RED
}

data class BehaviorFlagItem(
    val severity: FlagSeverity,
    val speaker: String,
    val title: String,
    val description: String,
    val receiptQuote: String = "",
    val tone: String = "",
    val reasonBehindBehavior: String = "",
    val innocentAlternative: String = "",
    val flagId: String = "",
    val priority: String = "",
    val confidence: Double = 0.75,
    val tones: List<String> = emptyList(),
    val behaviors: List<String> = emptyList()
)

data class ToneIntentFinding(
    val classificationId: String,
    val classificationLabel: String,
    val isHostileOrAbusive: Boolean,
    val isProtectiveOrBenign: Boolean,
    val speaker: String,
    val tone: String,
    val reasonBehindBehavior: String,
    val innocentAlternative: String,
    val quote: String,
    val translation: String = "",
    val timestamp: String = "",
    val messageIndex: Int = 0,
    val tones: List<String> = emptyList(),
    val behaviors: List<String> = emptyList(),
    val confidence: Double = 0.75,
    val flagId: String = ""
)

@Serializable
data class AdvisorEvidence(
    val speaker: String = "",
    val quote: String = "",
    val timestamp: String = ""
)

@Serializable
data class AdvisorHistoryTurn(
    val role: String,
    val text: String
)

@Serializable
data class AdvisorRequest(
    val question: String,
    @SerialName("analysis_id") val analysisId: String = "",
    @SerialName("person_a") val personA: String = "",
    @SerialName("person_b") val personB: String = "",
    @SerialName("relationship_type") val relationshipType: String = "",
    val analysis: Report? = null,
    val chatText: String = "",
    val conversationHistory: List<AdvisorHistoryTurn> = emptyList()
)

@Serializable
data class AdvisorResponse(
    val directResponse: String = "",
    val recommendation: String = "",
    val understanding: String = "",
    val suggestedDraft: String = "",
    val followUpQuestion: String = "",
    val alternativeExplanations: List<String> = emptyList(),
    val evidenceQuotes: List<AdvisorEvidence> = emptyList(),
    @SerialName("retrieval_used") val retrievalUsed: Boolean = false,
    @SerialName("retrieved_counts") val retrievedCounts: Map<String, Int> = emptyMap()
)

data class AdvisorChatMessage(
    val id: Long = 0L,
    val analysisId: String,
    val role: String, // "user" or "advisor"
    val text: String,
    val timestampLabel: String,
    val evidence: List<AdvisorEvidence> = emptyList(),
    val suggestedDraft: String = "",
    val followUpQuestion: String = "",
    val alternativeExplanations: List<String> = emptyList(),
    val retrievalUsed: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class UserAccount(
    val name: String,
    val email: String,
    val role: String = "UnTangle Member",
    val bio: String = "Decoding chat patterns & spotting mixed signals.",
    val userChar: String = "none",
    val themChar: String = "none",
    val localFirstProcessing: Boolean = true,
    val autoAnonymizeNames: Boolean = false
)
