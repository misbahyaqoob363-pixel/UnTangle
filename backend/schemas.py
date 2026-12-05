from typing import Any, Literal
from pydantic import BaseModel, Field, field_validator


# -------------------------------------------------------------
# PASS A: Structured Behavior Event returned by Gemini chunk
# -------------------------------------------------------------
class BehaviorEvent(BaseModel):
    message_index: int = Field(description="Stable 1-based index of the message")
    speaker: str = Field(description="Name of the person who sent the message")
    behavior_id: str = Field(
        description="Taxonomy behavior ID, e.g. manip_guilt_tripping, disrespect_contempt_insults, support_protective_scolding, accountability_genuine_repair"
    )
    quote: str = Field(description="Exact, short verbatim excerpt from the cited message")
    context_note: str = Field(default="", description="Surrounding context or trigger for this message")
    tone: str = Field(
        default="",
        description="Primary speaker tone (e.g., caring/protective, supportive, playful, frustrated, sarcastic, dismissive, contemptuous)",
    )
    tones: list[str] = Field(
        default_factory=list,
        description="Multi-label tones: affectionate, supportive, protective, reassuring, neutral, frustrated, angry, sarcastic, dismissive, defensive, contemptuous, hurt, anxious, passive_aggressive, playful, apologetic",
    )
    behaviors: list[str] = Field(
        default_factory=list,
        description="Multi-label candidate behaviors: emotional_support, active_listening, reassurance, reciprocity, accountability, boundary_setting, avoidance, stonewalling, blame_shifting, guilt_induction, invalidation, controlling_behavior, threatening_behavior, repair_attempts, deflection, emotional_withdrawal",
    )
    reason_behind_behavior: str = Field(
        default="",
        description="Underlying intent or reason behind the message (e.g., protecting recipient's wellbeing vs belittling)",
    )
    intensity: int = Field(default=1, ge=1, le=3, description="1 = mild, 2 = clear/moderate, 3 = severe/acute")
    confidence: float = Field(default=0.75, ge=0.0, le=1.0, description="Contextual confidence score")
    innocent_alternative: str = Field(default="", description="Plausible non-malicious reading or alternative perspective")
    translation: str = Field(default="", description="English translation if quote is in Roman Urdu, Urdu, Hindi, Hinglish, etc.")


class ChunkBehaviorEvents(BaseModel):
    events: list[BehaviorEvent] = Field(default_factory=list)
    section_summary: str = Field(default="", description="Brief factual summary of communication in this section")


# -------------------------------------------------------------
# SCHEMA V2: EVIDENCE, EPISODES & STATS
# -------------------------------------------------------------
class VerifiedEvidence(BaseModel):
    message_index: int = 0
    timestamp: str = ""
    speaker: str = ""
    behavior_id: str = ""
    quote: str = ""
    context_note: str = ""
    tone: str = ""
    tones: list[str] = Field(default_factory=list)
    behaviors: list[str] = Field(default_factory=list)
    confidence: float = 0.75
    reason_behind_behavior: str = ""
    why_it_matters: str = ""
    innocent_alternative: str = ""
    translation: str = ""


class BehavioralEpisode(BaseModel):
    episode_id: str = ""
    episode_type: str = ""
    summary: str = ""
    tones: list[str] = Field(default_factory=list)
    behaviors: list[str] = Field(default_factory=list)
    confidence: float = 0.75
    severity: str = "low"
    source_message_indices: list[int] = Field(default_factory=list)
    timestamps: list[str] = Field(default_factory=list)
    alternative_explanation: str = ""


class EmbeddingStats(BaseModel):
    backend: str = ""
    embedding_model: str = ""
    embedding_dim: int = 768
    embedding_version: str = "v1"
    message_vectors: int = 0
    context_vectors: int = 0
    episode_vectors: int = 0
    verified_findings_count: int = 0


class TimelinePoint(BaseModel):
    bucket: str = ""
    friction_score: int = 0
    message_count: int = 0


class DeterministicStats(BaseModel):
    total_messages: int = 0
    share_a: float = 0.0
    share_b: float = 0.0
    initiation_a: float = 0.0
    initiation_b: float = 0.0
    avg_reply_delay_a: float = 0.0
    avg_reply_delay_b: float = 0.0
    median_reply_delay_a: float = 0.0
    median_reply_delay_b: float = 0.0
    question_count_a: int = 0
    question_count_b: int = 0
    apology_count_a: int = 0
    apology_count_b: int = 0
    i_vs_you_a: float = 0.0
    i_vs_you_b: float = 0.0
    late_night_a: float = 0.0
    late_night_b: float = 0.0
    double_text_a: int = 0
    double_text_b: int = 0
    unanswered_a: int = 0
    unanswered_b: int = 0
    unanswered_rate_a: float = 0.0
    unanswered_rate_b: float = 0.0
    conflict_timeline: list[TimelinePoint] = Field(default_factory=list)


# -------------------------------------------------------------
# SCHEMA V2: PERSON EVALUATION & TRAITS
# -------------------------------------------------------------
TraitLevel = Literal["not_observed", "occasional", "recurring", "pervasive"]
ConfidenceLevel = Literal["low", "medium", "high"]


class TraitEvaluation(BaseModel):
    trait_key: str = Field(
        description="One of: manipulation_patterns, disrespect_rudeness, control_jealousy, loyalty_reliability, honesty_transparency, emotional_support, accountability, conflict_style"
    )
    level: TraitLevel = Field(default="not_observed")
    event_count: int = Field(default=0)
    confidence: ConfidenceLevel = Field(default="low")
    explanation: str = Field(default="", description="One concise sentence explaining the finding based on evidence")


class TopPattern(BaseModel):
    behavior_label: str = Field(description="Human readable name of the observed pattern")
    behavior_id: str = Field(default="")
    count: int = Field(default=0)
    evidence: list[VerifiedEvidence] = Field(default_factory=list, description="2 to 4 verified evidence citations")


class PersonProfileV2(BaseModel):
    name: str = ""
    trait_evaluations: list[TraitEvaluation] = Field(
        default_factory=list,
        description="Evaluations for all 8 categories",
    )
    top_patterns: list[TopPattern] = Field(default_factory=list)
    green_flags: list[str] = Field(default_factory=list)
    red_flags: list[str] = Field(default_factory=list)
    communication_style: str = Field(default="")
    what_to_improve: list[str] = Field(default_factory=list)


class RelationshipDynamics(BaseModel):
    initiation_dynamic: str = Field(default="", description="Who initiates and how threads begin")
    pursue_withdraw_dynamic: str = Field(default="", description="Who pursues connection vs withdraws or delays")
    effort_and_power_balance: str = Field(default="", description="Factual assessment of balance in effort and investment")
    escalation_cycle: str = Field(default="", description="Step-by-step description of how disagreements escalate")
    conflict_timeline_summary: str = Field(default="")


class RiskScreen(BaseModel):
    level: Literal["low", "moderate", "high"] = Field(default="low")
    reasons: list[str] = Field(default_factory=list)
    safety_notice: str = Field(default="")


class ActionPlanV2(BaseModel):
    person_a: list[str] = Field(default_factory=list)
    person_b: list[str] = Field(default_factory=list)
    together: list[str] = Field(default_factory=list)
    if_treated_this_way_guidance: list[str] = Field(
        default_factory=list,
        description="Empowering guidance if the user is on the receiving end of manipulative or disrespectful patterns",
    )


class LensInsightItem(BaseModel):
    title: str = ""
    observation: str = ""
    evidence_quote: str = ""


class CoverageInfo(BaseModel):
    total_messages: int = 0
    messages_analyzed_deeply: int = 0
    batches_processed: int = 0
    coverage_percent: float = 0.0
    mode: str = "full_hybrid"
    note: str = ""


class RelationshipSnapshot(BaseModel):
    overall_dynamic: str = ""
    primary_pattern: str = ""
    healthy_dynamic: str = ""
    main_concern: str = ""
    short_summary: str = ""
    confidence_note: str = ""


class HiddenBehaviorFinding(BaseModel):
    title: str = ""
    behavior_id: str = ""
    speaker: str = ""
    quote: str = ""
    message_index: int = 0
    timestamp: str = ""
    explanation: str = ""
    recurrence_count: int = 1
    recurrence_label: str = "isolated"
    severity: Literal["healthy", "low", "moderate", "high"] = "moderate"
    confidence: Literal["uncertain", "low", "medium", "high"] = "medium"
    surrounding_exchange: list[str] = Field(default_factory=list)
    counter_evidence: list[str] = Field(default_factory=list)
    related_indices: list[int] = Field(default_factory=list)


class RecurringCycle(BaseModel):
    cycle_id: str = ""
    pattern_name: str = ""
    steps: list[str] = Field(default_factory=list)
    occurrences: int = 2
    participants_involved: list[str] = Field(default_factory=list)
    summary: str = ""
    supporting_incident_ids: list[str] = Field(default_factory=list)
    counter_evidence: str = ""


class WordsVsActionsItem(BaseModel):
    speaker: str = ""
    status: Literal["contradicted", "mixed", "consistent", "inconclusive"] = "inconclusive"
    claim_or_promise: str = ""
    claim_quote: str = ""
    claim_index: int = 0
    claim_ts: str = ""
    subsequent_behavior: str = ""
    follow_up_quote: str = ""
    follow_up_index: int = 0
    repetition_count: int = 0
    interpretation: str = ""


class KeyMoment(BaseModel):
    incident_id: str = ""
    title: str = ""
    incident_type: str = ""
    participants: list[str] = Field(default_factory=list)
    timestamp: str = ""
    message_indices: list[int] = Field(default_factory=list)
    supporting_quotes: list[str] = Field(default_factory=list)
    surrounding_exchange: list[str] = Field(default_factory=list)
    short_interpretation: str = ""
    linked_patterns: list[str] = Field(default_factory=list)
    counter_evidence: str = ""
    severity: Literal["healthy", "low", "moderate", "high"] = "moderate"
    confidence: Literal["uncertain", "low", "medium", "high"] = "medium"


class CounterEvidenceSummary(BaseModel):
    claims_challenged: list[str] = Field(default_factory=list)
    healthy_counter_signals: list[str] = Field(default_factory=list)
    uncertain_or_inconclusive: list[str] = Field(default_factory=list)
    alternative_interpretations: list[str] = Field(default_factory=list)


class RealityCheck(BaseModel):
    whats_happening: str = ""
    strongest_evidence: list[str] = Field(default_factory=list)
    whats_uncertain: list[str] = Field(default_factory=list)
    what_to_watch_next: list[str] = Field(default_factory=list)


class SynthesisCoreOutput(BaseModel):
    """Lean Pass C Gemini synthesis schema keeping structured-output grammar states small & fast."""

    headline_verdict: str = ""
    relationship_snapshot: RelationshipSnapshot = Field(default_factory=RelationshipSnapshot)
    person_a_profile: PersonProfileV2 = Field(default_factory=PersonProfileV2)
    person_b_profile: PersonProfileV2 = Field(default_factory=PersonProfileV2)
    dynamics: RelationshipDynamics = Field(default_factory=RelationshipDynamics)
    lens_insights: list[LensInsightItem] = Field(default_factory=list)
    risk_screen: RiskScreen = Field(default_factory=RiskScreen)
    action_plan: ActionPlanV2 = Field(default_factory=ActionPlanV2)
    reality_check: RealityCheck = Field(default_factory=RealityCheck)
    limitations: str = (
        "AI-generated indicative assessment, not a scientifically validated measurement or clinical diagnosis. "
        "Text chats cannot reveal voice tone, phone calls, in-person interactions, or uncaptured context."
    )


# -------------------------------------------------------------
# MASTER REPORT SCHEMA (V2 with 5-level intelligence + RAG fields)
# -------------------------------------------------------------
class Report(BaseModel):
    schema_version: int = Field(default=3, description="3 for 5-level deep conversation engine, 2 for critical engine")
    relationship_type: str = "other"
    lens_used: str = ""
    headline_verdict: str = Field(default="", description="2-3 plain, direct sentences summarizing overall dynamic")

    person_a_profile: PersonProfileV2 = Field(default_factory=PersonProfileV2)
    person_b_profile: PersonProfileV2 = Field(default_factory=PersonProfileV2)

    dynamics: RelationshipDynamics = Field(default_factory=RelationshipDynamics)
    stats: DeterministicStats = Field(default_factory=DeterministicStats)
    lens_insights: list[LensInsightItem] = Field(default_factory=list)
    risk_screen: RiskScreen = Field(default_factory=RiskScreen)
    action_plan: ActionPlanV2 = Field(default_factory=ActionPlanV2)
    limitations: str = Field(
        default="AI-generated indicative assessment, not a scientifically validated measurement or clinical diagnosis. Text chats cannot reveal voice tone, phone calls, in-person interactions, or uncaptured context."
    )

    # New 5-level deep conversation intelligence fields (backwards-compatible defaults)
    coverage_info: CoverageInfo = Field(default_factory=CoverageInfo)
    relationship_snapshot: RelationshipSnapshot = Field(default_factory=RelationshipSnapshot)
    hidden_behaviors: list[HiddenBehaviorFinding] = Field(default_factory=list)
    recurring_cycles: list[RecurringCycle] = Field(default_factory=list)
    words_vs_actions: list[WordsVsActionsItem] = Field(default_factory=list)
    key_moments: list[KeyMoment] = Field(default_factory=list)
    counter_evidence: CounterEvidenceSummary = Field(default_factory=CounterEvidenceSummary)
    reality_check: RealityCheck = Field(default_factory=RealityCheck)

    # New semantic & episode intelligence metadata (backwards-compatible defaults)
    behavioral_episodes: list[BehavioralEpisode] = Field(default_factory=list)
    embedding_stats: EmbeddingStats | None = None

    # Legacy V1 Compatibility Fields
    summary: str = ""
    assessment: str = ""
    challenges: list[str] = Field(default_factory=list)
    overall_indicative_score: int = 70
    categories: list[Any] = Field(default_factory=list)
    person_a: Any = None
    person_b: Any = None
    key_issues: Any = None
    plan: Any = None

    @field_validator("limitations", mode="before")
    @classmethod
    def coerce_limitations(cls, v: Any) -> str:
        if isinstance(v, str):
            return v
        if isinstance(v, dict):
            if "description" in v:
                return str(v["description"])
            return "; ".join(f"{k}: {val}" for k, val in v.items() if val)
        if isinstance(v, list):
            return "; ".join(str(item) for item in v)
        return str(v)


# -------------------------------------------------------------
# AI ADVISOR SCHEMAS (/api/advisor)
# -------------------------------------------------------------
class AdvisorEvidence(BaseModel):
    speaker: str = ""
    quote: str = ""
    timestamp: str = ""
    message_index: int = 0
    relevance_score: float = 0.0


class AdvisorHistoryTurn(BaseModel):
    role: str
    text: str


class AdvisorRequest(BaseModel):
    question: str
    analysis_id: str = ""
    user_id: str = "default_user"
    person_a: str = ""
    person_b: str = ""
    relationship_type: str = "other"
    analysis: Report | dict[str, Any] | None = None
    chatText: str = ""
    conversationHistory: list[AdvisorHistoryTurn] = Field(default_factory=list)


class AdvisorLlmOutput(BaseModel):
    directResponse: str = ""
    recommendation: str = ""
    understanding: str = ""
    suggestedDraft: str = ""
    followUpQuestion: str = ""
    alternativeExplanations: list[str] = Field(default_factory=list)
    evidenceQuotes: list[AdvisorEvidence] = Field(default_factory=list)


class AdvisorResponse(BaseModel):
    directResponse: str = ""
    recommendation: str = ""
    understanding: str = ""
    suggestedDraft: str = ""
    followUpQuestion: str = ""
    alternativeExplanations: list[str] = Field(default_factory=list)
    evidenceQuotes: list[AdvisorEvidence] = Field(default_factory=list)
    retrieval_used: bool = False
    retrieved_counts: dict[str, int] = Field(default_factory=dict)


# Backward-compat ChunkNotes
class Evidence(BaseModel):
    timestamp: str = ""
    speaker: str = ""
    excerpt: str = ""
    observation: str = ""


class ChunkNotes(BaseModel):
    notes: list[str] = Field(default_factory=list)
    evidence: list[Evidence] = Field(default_factory=list)
    situations: list[str] = Field(default_factory=list)
