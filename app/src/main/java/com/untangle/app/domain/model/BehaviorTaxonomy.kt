package com.untangle.app.domain.model

import java.util.Locale

data class TaxonomyDefinition(
    val id: String,
    val label: String,
    val severity: FlagSeverity,
    val category: String,
    val defaultAlternative: String,
    val definition: String = "",
    val semanticIndicators: List<String> = emptyList(),
    val contextRequirements: String = "",
    val minEvidence: Int = 1,
    val priority: String = "P3",
    val domainId: String = "",
    val flagId: String = "",
    val guardrails: String = ""
)

data class VerbalBehaviorSpec(
    val id: String,
    val label: String,
    val isAbuse: Boolean,
    val defaultPriority: String,
    val defaultSeverity: String,
    val description: String
)

data class MultiLabelClassification(
    val tones: List<String>,
    val behaviors: List<String>,
    val flagIds: List<String>,
    val primaryBehaviorId: String,
    val severity: FlagSeverity,
    val confidence: Double,
    val reason: String,
    val innocentAlternative: String,
    val episodeType: String
)

object BehaviorTaxonomy {

    const val PROTECTIVE_CONCERN_ID = "support_protective_scolding"

    val TONE_LABELS: List<String> = listOf(
        "affectionate",
        "supportive",
        "protective",
        "reassuring",
        "neutral",
        "frustrated",
        "angry",
        "sarcastic",
        "dismissive",
        "defensive",
        "contemptuous",
        "hurt",
        "anxious",
        "passive_aggressive",
        "playful",
        "apologetic"
    )

    val BEHAVIOR_LABELS: List<String> = listOf(
        "emotional_support",
        "active_listening",
        "reassurance",
        "reciprocity",
        "accountability",
        "boundary_setting",
        "avoidance",
        "stonewalling",
        "blame_shifting",
        "guilt_induction",
        "invalidation",
        "controlling_behavior",
        "threatening_behavior",
        "repair_attempts",
        "deflection",
        "emotional_withdrawal"
    )

    val VERBAL_CLASSIFICATIONS: Map<String, VerbalBehaviorSpec> = mapOf(
        "situational_profanity" to VerbalBehaviorSpec(
            id = "situational_profanity",
            label = "Situational Profanity (No Interpersonal Abuse)",
            isAbuse = false,
            defaultPriority = "NO_FLAG",
            defaultSeverity = "none",
            description = "Profanity used to express frustration or surprise about a situation, object, event, or oneself."
        ),
        "mutual_playful_banter" to VerbalBehaviorSpec(
            id = "mutual_playful_banter",
            label = "Mutual Playful Banter (No Abuse Flag)",
            isAbuse = false,
            defaultPriority = "NO_FLAG",
            defaultSeverity = "none",
            description = "Consensual teasing, joking, mock insults, or playful profanity with reciprocal comfort."
        ),
        "sarcasm_or_irony" to VerbalBehaviorSpec(
            id = "sarcasm_or_irony",
            label = "Sarcasm or Irony",
            isAbuse = false,
            defaultPriority = "NO_FLAG",
            defaultSeverity = "none",
            description = "Statement whose intended meaning differs from literal wording; evaluates situation vs directed hostile mockery."
        ),
        "quoted_or_reported_language" to VerbalBehaviorSpec(
            id = "quoted_or_reported_language",
            label = "Quoted or Reported Language",
            isAbuse = false,
            defaultPriority = "NO_FLAG",
            defaultSeverity = "none",
            description = "Quoting someone else or reporting an incident; never attributed as abuse by the reporter."
        ),
        "directed_insult_or_verbal_aggression" to VerbalBehaviorSpec(
            id = "directed_insult_or_verbal_aggression",
            label = "Directed Insult or Verbal Aggression",
            isAbuse = true,
            defaultPriority = "P3",
            defaultSeverity = "moderate",
            description = "Demeaning, insulting, degrading, or hostile language directed at another participant."
        ),
        "humiliation_or_degrading_taunting" to VerbalBehaviorSpec(
            id = "humiliation_or_degrading_taunting",
            label = "Humiliation or Degrading Taunting",
            isAbuse = true,
            defaultPriority = "P2",
            defaultSeverity = "high",
            description = "Language used to ridicule, shame, degrade dignity, or target known vulnerabilities."
        ),
        "hostile_language_disguised_as_joking" to VerbalBehaviorSpec(
            id = "hostile_language_disguised_as_joking",
            label = "Hostile Language Disguised as Joking",
            isAbuse = true,
            defaultPriority = "P2",
            defaultSeverity = "moderate",
            description = "Insult presented as a joke, but repeated or continued after an objection."
        ),
        "threat_or_intimidation" to VerbalBehaviorSpec(
            id = "threat_or_intimidation",
            label = "Threat or Intimidation (Immediate Safety Concern)",
            isAbuse = true,
            defaultPriority = "P0",
            defaultSeverity = "critical",
            description = "Statement communicating or implying an intention to cause harm, punish, expose, or frighten."
        ),
        "discriminatory_or_identity_based_abuse" to VerbalBehaviorSpec(
            id = "discriminatory_or_identity_based_abuse",
            label = "Discriminatory or Identity-Based Abuse",
            isAbuse = true,
            defaultPriority = "P1",
            defaultSeverity = "high",
            description = "Slurs or demeaning language targeting protected personal identity."
        ),
        "deliberate_provocation_to_induce_blocking_or_disengagement" to VerbalBehaviorSpec(
            id = "deliberate_provocation_to_induce_blocking_or_disengagement",
            label = "Deliberate Provocation to Induce Blocking / Disengagement",
            isAbuse = true,
            defaultPriority = "P3",
            defaultSeverity = "moderate",
            description = "Hostile or insulting language where the sender explicitly indicates the purpose was to make the recipient block them."
        ),
        "ambiguous_or_insufficient_context" to VerbalBehaviorSpec(
            id = "ambiguous_or_insufficient_context",
            label = "Ambiguous or Insufficient Context",
            isAbuse = false,
            defaultPriority = "P4",
            defaultSeverity = "low",
            description = "Available messages do not provide enough context to determine function; preference for uncertainty over accusation."
        ),
        "protective_concern_or_tough_love" to VerbalBehaviorSpec(
            id = "protective_concern_or_tough_love",
            label = "Protective Concern",
            isAbuse = false,
            defaultPriority = "NO_FLAG",
            defaultSeverity = "none",
            description = "Firm scolding, lecturing, or blunt warning motivated by genuine care for the recipient's health, safety, studies, or wellbeing."
        )
    )

    // Complete Domain A–H Flag Taxonomy (57 indicators across 8 domains) + Canonical Behavior Specs
    val DOMAIN_FLAGS: Map<String, TaxonomyDefinition> = mapOf(
        // Domain A: Coercion, Threats & Control
        "A1" to flagDef("A1", "Coercive Control Pattern", FlagSeverity.RED, "coercion_control", "P1",
            "Pattern of controlling or coercive behavior used to dominate, restrict independence, or limit choices.",
            "Must be supported across multiple episodes showing restriction of autonomy, not a single disagreement.", 2),
        "A2" to flagDef("A2", "Threats and Intimidation", FlagSeverity.RED, "coercion_control", "P0",
            "Statements designed to create fear of physical harm, exposure, abandonment as coercion, or social ruin.",
            "Distinguish direct safety threats (P0) from fleeting frustration. Always cite exact quotes.", 1),
        "A3" to flagDef("A3", "Sexual Coercion & Consent Pressure", FlagSeverity.RED, "coercion_control", "P0",
            "Repeated sexual requests after refusal, guilt-tripping for sexual boundaries, or conditional affection.",
            "Flag when pressure continues after hesitation or refusal.", 1),
        "A4" to flagDef("A4", "Harassment & Unwanted Contact", FlagSeverity.RED, "coercion_control", "P1",
            "Persistent intrusive messaging, calls, or tracking after a clear request to pause or stop contact.",
            "Do not flag normal enthusiastic back-and-forth during active dialogue; requires ignoring a clear stop request.", 2),
        "A5" to flagDef("A5", "Isolation Tactics", FlagSeverity.RED, "coercion_control", "P1",
            "Attempts to sever or undermine the other person's connections with family, friends, work, or support systems.",
            "Distinguish isolated jealousy comments from sustained efforts to cut off outside contact.", 2),
        "A6" to flagDef("A6", "Digital Monitoring & Surveillance", FlagSeverity.RED, "coercion_control", "P1",
            "Demands for live location, device passwords, inspection of chat history, or interrogating online timestamps.",
            "Distinguish voluntary check-ins ('let me know when you get home safely') from compulsory surveillance.", 2),
        "A7" to flagDef("A7", "Financial Control", FlagSeverity.RED, "coercion_control", "P1",
            "Restricting access to shared funds, unilateral financial decisions forcing dependency, or economic coercion.",
            "Distinguish ordinary budgeting discussions from coercive withholding.", 2),
        "A8" to flagDef("A8", "Boundary Testing & Violations", FlagSeverity.RED, "coercion_control", "P1",
            "Repeatedly pushing past explicit, clearly communicated limits after being asked to stop.",
            "Requires a clear prior boundary statement and a subsequent violation.", 2),

        // Domain B: Emotional Coercion & Guilt
        "B1" to flagDef("B1", "Emotional Blackmail", FlagSeverity.RED, "emotional_pressure", "P2",
            "Using fear, obligation, or guilt (FOG) to force compliance ('if you don't do X, I will leave / do Y').",
            "Distinguish honest personal dealbreakers from manipulative leverage.", 1),
        "B2" to flagDef("B2", "Guilt Induction / Guilt-Tripping", FlagSeverity.RED, "emotional_pressure", "P2",
            "Making the other person feel responsible for one's distress, framing autonomy as selfishness, or using martyr farewell apologies.",
            "Distinguish stating genuine sadness ('I felt hurt') from weaponized guilt or dramatic non-apologies.", 1),
        "B3" to flagDef("B3", "Externalizing Emotional Responsibility", FlagSeverity.RED, "emotional_pressure", "P2",
            "Demanding the other person manage or fix one's emotional dysregulation ('you made me lose control').",
            "Distinguish asking for support from assigning total blame for one's reactions.", 1),
        "B4" to flagDef("B4", "Playing the Victim to Avoid Accountability", FlagSeverity.RED, "emotional_pressure", "P2",
            "Inverting a grievance so the person called out becomes the aggrieved party eliciting comfort.",
            "Check whether the original grievance was acknowledged before expressing distress.", 1),
        "B5" to flagDef("B5", "Excessive Reassurance Demands", FlagSeverity.WATCH, "emotional_pressure", "P3",
            "Persistent reassurance demands that reject provided affirmations and strain capacity.",
            "Normal vulnerability is healthy; flag only when repetitive and punitive.", 2),
        "B6" to flagDef("B6", "Emotional Invalidation", FlagSeverity.WATCH, "emotional_pressure", "P3",
            "Dismissing, trivializing, or ridiculing the other person's stated feelings as crazy or overreacting.",
            "Distinguish disagreement about facts from contempt toward feelings.", 2),
        "B7" to flagDef("B7", "Self-Harm Mention as Relational Leverage", FlagSeverity.RED, "emotional_pressure", "P0",
            "Invoking self-harm or suicide to prevent separation, silence a complaint, or enforce contact.",
            "Critical safety priority (P0). Quote verbatim and surface immediate crisis helpline support.", 1),

        // Domain C: Reality Distortion & Accountability Evasion
        "C1" to flagDef("C1", "Reality Distortion / Gaslighting Indicators", FlagSeverity.RED, "reality_distortion", "P2",
            "Systematic denial of documented events, clear prior agreements, or attacking the partner's memory/sanity.",
            "Distinguish honest memory lapse from deliberate denial of documented chat messages.", 2),
        "C2" to flagDef("C2", "DARVO Sequence", FlagSeverity.RED, "reality_distortion", "P2",
            "Deny, Attack, and Reverse Victim & Offender when confronted with a boundary or wrongdoing.",
            "Requires chronological evidence showing denial, counter-attack, and role reversal.", 2),
        "C3" to flagDef("C3", "Blame Shifting", FlagSeverity.RED, "reality_distortion", "P2",
            "Refusing responsibility by transferring fault entirely onto the other person ('I only did it because you...').",
            "Evaluate shared contribution vs total evasion of personal ownership.", 2),
        "C4" to flagDef("C4", "Deflection & Subject Changing", FlagSeverity.WATCH, "reality_distortion", "P3",
            "Systematically steering away from unresolved issues by raising unrelated grievances or joking.",
            "Distinguish healthy de-escalation breaks from evasive avoidance.", 2),
        "C5" to flagDef("C5", "Projection", FlagSeverity.WATCH, "reality_distortion", "P3",
            "Accusing the other person of attitudes, actions, or deceits the speaker themselves is exhibiting.",
            "Compare accusations against documented chat behavior.", 2),
        "C6" to flagDef("C6", "Minimisation of Harm", FlagSeverity.WATCH, "reality_distortion", "P3",
            "Downplaying harmful actions or broken agreements as insignificant, jokes, or 'drama'.",
            "Distinguish perspective-giving from dismissive silencing.", 2),
        "C7" to flagDef("C7", "Moving the Goalposts", FlagSeverity.WATCH, "reality_distortion", "P3",
            "Altering conditions required for peace or approval once earlier conditions were met.",
            "Verify prior expectation was met before new demands replaced it.", 2),
        "C8" to flagDef("C8", "Character Assassination", FlagSeverity.RED, "reality_distortion", "P2",
            "Broad, demeaning attacks on integrity, intelligence, stability, or basic character during conflict.",
            "Distinguish criticizing a specific behavior from attacking whole character.", 1),

        // Domain D: Withdrawal, Attention & Inconsistent Contact
        "D1" to flagDef("D1", "Stonewalling", FlagSeverity.WATCH, "withdrawal_contact", "P3",
            "Habitual shutdown, complete non-responsiveness, or abruptly exiting conflict without a return timeline.",
            "Distinguish stonewalling from a constructive time-out with return promise.", 2),
        "D2" to flagDef("D2", "Silent Treatment as Punishment", FlagSeverity.RED, "withdrawal_contact", "P2",
            "Prolonged cold silence or deliberate refusal to acknowledge messages as punishment to force submission.",
            "Check if silence follows disagreement and ends only upon capitulation.", 2),
        "D3" to flagDef("D3", "Withholding Affection as Leverage", FlagSeverity.RED, "withdrawal_contact", "P2",
            "Conditionally withdrawing usual warmth or emotional connection until demands are met.",
            "Distinguish natural cooling-off space when hurt from transactional withholding.", 2),
        "D4" to flagDef("D4", "Intermittent Reinforcement Pattern", FlagSeverity.RED, "withdrawal_contact", "P2",
            "Unpredictable alternation between intense warmth and abrupt coldness fostering hypervigilance.",
            "Requires multiple alternating cycles across the timeline.", 2),
        "D5" to flagDef("D5", "Breadcrumbing", FlagSeverity.WATCH, "withdrawal_contact", "P3",
            "Sporadic, minimal affectionate pings to keep interest alive without concrete follow-through.",
            "Compare affectionate pings with actual shared investment or plans.", 2),
        "D6" to flagDef("D6", "Ghosting / Abrupt Cessation", FlagSeverity.WATCH, "withdrawal_contact", "P4",
            "Sudden unannounced termination of communication with no explanation after established dialogue.",
            "Single delayed reply is not ghosting; schedule/bandwidth may explain isolated gaps.", 2),
        "D7" to flagDef("D7", "Hot-and-Cold Communication Rhythms", FlagSeverity.WATCH, "withdrawal_contact", "P3",
            "Noticeable oscillations between urgent/affectionate engagement and aloof detachment or asymmetric initiation.",
            "Check initiation asymmetry, double-texting, and median reply latency swings.", 2),
        "D8" to flagDef("D8", "Hoovering", FlagSeverity.RED, "withdrawal_contact", "P2",
            "Re-initiating contact after separation or boundary using nostalgic baits, emergencies, or unearned intimacy.",
            "Requires prior boundary or separation followed by sudden intrusive re-engagement.", 2),

        // Domain E: Rapid Escalation, False Intimacy & Competition
        "E1" to flagDef("E1", "Love Bombing / Premature Idealization", FlagSeverity.WATCH, "escalation_competition", "P3",
            "Excessive declarations of eternal love or grand promises very early paired with rushed exclusivity.",
            "Distinguish genuine early enthusiasm from coercive speed.", 2),
        "E2" to flagDef("E2", "Future Faking", FlagSeverity.WATCH, "escalation_competition", "P3",
            "Making elaborate future promises to secure current compliance without short-term follow-through.",
            "Check avoidance of near-term concrete plans despite grand long-term claims.", 2),
        "E3" to flagDef("E3", "Jealousy Induction", FlagSeverity.WATCH, "escalation_competition", "P3",
            "Deliberately bringing up suitors, exes, or comparisons to provoke insecurity.",
            "Distinguish normal social updates from weaponized jealousy cues.", 2),
        "E4" to flagDef("E4", "Triangulation", FlagSeverity.RED, "escalation_competition", "P2",
            "Pulling a third party's opinion or attention into conflict to validate oneself and diminish the partner.",
            "Verify a third party is cited to undermine the other person.", 2),
        "E5" to flagDef("E5", "Negging & Backhanded Compliments", FlagSeverity.WATCH, "escalation_competition", "P3",
            "Insults disguised as compliments or teasing designed to erode confidence.",
            "Requires pattern rather than one awkward joke.", 2),
        "E6" to flagDef("E6", "Commitment Ambiguity / Mismatch", FlagSeverity.WATCH, "escalation_competition", "P3",
            "Enjoying relational intimacy while persistently evading clarity or expectation-setting.",
            "Not inherently malicious; check whether honest expectations were discussed.", 2),

        // Domain F: Relational Conflict Patterns
        "F1" to flagDef("F1", "Contempt & Sarcastic Belittling", FlagSeverity.RED, "conflict_patterns", "P2",
            "Statements conveying superiority, disgust, mockery, or belittling sarcasm during disagreement.",
            "Distinct from protective concern or ordinary frustration; attacks dignity.", 1),
        "F2" to flagDef("F2", "Criticism vs Complaint", FlagSeverity.WATCH, "conflict_patterns", "P3",
            "Attacking core personality ('you always / you are selfish') instead of addressing specific behavior.",
            "Distinguish constructive complaint from global character attack.", 2),
        "F3" to flagDef("F3", "Defensiveness & Counter-Attacking", FlagSeverity.WATCH, "conflict_patterns", "P3",
            "Meeting a legitimate concern with indignation, counter-blaming, or innocent victimhood.",
            "Evaluate whether speaker acknowledges any fraction of contribution.", 2),
        "F4" to flagDef("F4", "Stonewalling vs Healthy Time-Out", FlagSeverity.WATCH, "conflict_patterns", "P3",
            "Exiting conflict without reassurance vs taking a structured break with an explicit return time.",
            "Check whether a return window was communicated.", 2),
        "F5" to flagDef("F5", "Double Bind (No-Win Scenario)", FlagSeverity.WATCH, "conflict_patterns", "P3",
            "Placing two contradictory demands simultaneously so any response is criticized.",
            "Demonstrate contradictory expectations in context.", 2),
        "F6" to flagDef("F6", "Reactive Escalation", FlagSeverity.WATCH, "conflict_patterns", "P3",
            "Intense angry/defensive reaction triggered after prolonged provocation or boundary violation.",
            "Examine preceding context to distinguish reactive defense from instigating aggression.", 2),

        // Domain G: Systemic & Dynamic Relationship Patterns
        "G1" to flagDef("G1", "Pursue-Withdraw Cycle", FlagSeverity.WATCH, "systemic_dynamics", "P3",
            "Mutual loop where one person's urgent pursuit triggers the other's withdrawal, escalating anxiety.",
            "Assess symmetrically as a shared dynamic rather than one party's sole fault.", 2),
        "G2" to flagDef("G2", "Emotional Dependency / Enmeshment", FlagSeverity.WATCH, "systemic_dynamics", "P3",
            "Emotional state wholly dictated by the other's immediate responsiveness.",
            "Treat with empathy as an attachment vulnerability rather than malice.", 2),

        // Domain H: Positive & Protective Behaviours
        "H1" to flagDef("H1", "Respectful Emotional Expression", FlagSeverity.GREEN, "healthy_protective", "HEALTHY",
            "Communicating feelings, hurts, or needs honestly without blaming, threatening, or coercing.",
            "Uses constructive 'I feel' ownership without character attacks.", 1),
        "H2" to flagDef("H2", "Healthy Vulnerability", FlagSeverity.GREEN, "healthy_protective", "HEALTHY",
            "Sharing genuine fear, sadness, or insecurity while respecting the other's autonomy.",
            "Does not weaponize vulnerability into obligation.", 1),
        "H3" to flagDef("H3", "Respect for Stated Boundaries", FlagSeverity.GREEN, "healthy_protective", "HEALTHY",
            "Accepting a limit, pause request, or preference gracefully without punishment.",
            "Shows de-escalation and respect after a limit is stated.", 1),
        "H4" to flagDef("H4", "Constructive Time-Out", FlagSeverity.GREEN, "healthy_protective", "HEALTHY",
            "Requesting a break when overwhelmed with a clear promise to return and resolve.",
            "Communicates explicit intention to reconnect.", 1),
        "H5" to flagDef("H5", "Empathy & Validation", FlagSeverity.GREEN, "healthy_protective", "HEALTHY",
            "Acknowledging the validity of the other person's feelings even during disagreement.",
            "Shows active listening before defending one's own stance.", 1),
        "H6" to flagDef("H6", "Unconditional Accountability", FlagSeverity.GREEN, "healthy_protective", "HEALTHY",
            "Taking clean responsibility for a mistake without 'but you made me' caveats or martyr drama.",
            "Must NOT match conditional/martyr non-apology framing.", 1),
        "H7" to flagDef("H7", "Repair Attempt", FlagSeverity.GREEN, "healthy_protective", "HEALTHY",
            "Offering a genuine olive branch, compromise, or reassurance to restore safety.",
            "Distinct from dramatic farewell or guilt-tripping.", 1),
        "H8" to flagDef("H8", "Behavioural Follow-Through", FlagSeverity.GREEN, "healthy_protective", "HEALTHY",
            "Alignment between spoken promises and consistent subsequent action.",
            "Verified across multiple timeline segments.", 1),
        "H9" to flagDef("H9", "Mutual Compromise", FlagSeverity.GREEN, "healthy_protective", "HEALTHY",
            "Collaboratively finding middle ground preserving agency on both sides.",
            "Neither party capitulates under threat or guilt.", 1),
        "H10" to flagDef("H10", "Honest Expectation-Setting", FlagSeverity.GREEN, "healthy_protective", "HEALTHY",
            "Transparently stating capacities, availability, and intentions without misleading.",
            "Clear communication rather than ambiguity.", 1),
        "H11" to flagDef("H11", "Support for Autonomy", FlagSeverity.GREEN, "healthy_protective", "HEALTHY",
            "Encouraging independent friendships, career/study goals, and personal time.",
            "Warmth and security around independence.", 1),
        "H12" to flagDef("H12", "Consent-Respecting Communication", FlagSeverity.GREEN, "healthy_protective", "HEALTHY",
            "Accepting a refusal, delay, or 'not now' calmly without resentment.",
            "Immediate respectful acceptance of 'no'.", 1)
    )

    val DEFINITIONS: Map<String, TaxonomyDefinition> = buildMap {
        putAll(DOMAIN_FLAGS)
        put(PROTECTIVE_CONCERN_ID, TaxonomyDefinition(
            id = PROTECTIVE_CONCERN_ID,
            label = "Protective Concern",
            severity = FlagSeverity.GREEN,
            category = "Care & Health Wellbeing",
            defaultAlternative = "Speaker was urging rest, safety, eating, sleep, or study focus out of genuine care.",
            definition = "Firm or urgent guidance motivated by concern for the other person's health, safety, studies, or wellbeing.",
            semanticIndicators = listOf("eat", "sleep", "exam", "drive sleepy", "take care", "worried about your safety", "health", "safe"),
            contextRequirements = "Must reflect genuine wellbeing intent without insults, threats, or restriction of autonomy.",
            minEvidence = 1,
            priority = "HEALTHY",
            domainId = "healthy_protective"
        ))
        put("support_empathy_active_listening", TaxonomyDefinition(
            id = "support_empathy_active_listening",
            label = "Empathy & Active Listening",
            severity = FlagSeverity.GREEN,
            category = "Supportive Communication",
            defaultAlternative = "Routine polite check-in or conversational acknowledgment.",
            definition = "Affirming the other person's emotions, listening attentively, and checking on their wellbeing.",
            semanticIndicators = listOf("how are you", "here for you", "understand", "proud of you", "take care"),
            minEvidence = 1,
            priority = "HEALTHY",
            domainId = "healthy_protective"
        ))
        put("accountability_genuine_repair", TaxonomyDefinition(
            id = "accountability_genuine_repair",
            label = "Genuine Repair & Apology",
            severity = FlagSeverity.GREEN,
            category = "Repair & Accountability",
            defaultAlternative = "De-escalation phrase after brief tension.",
            definition = "Specific ownership of one's actions and earnest step toward repairing hurt without guilt deflection.",
            semanticIndicators = listOf("i'm sorry for", "my fault", "i was wrong", "let me fix"),
            minEvidence = 1,
            priority = "HEALTHY",
            domainId = "healthy_protective"
        ))
        put("healthy_boundary_setting", TaxonomyDefinition(
            id = "healthy_boundary_setting",
            label = "Healthy Boundary Setting",
            severity = FlagSeverity.GREEN,
            category = "Autonomy & Boundaries",
            defaultAlternative = "Scheduling preference or personal rest request.",
            definition = "Stating personal limits calmly and respectfully without attacking or controlling the other person.",
            semanticIndicators = listOf("need some rest", "talk tomorrow", "not comfortable with", "need space"),
            minEvidence = 1,
            priority = "HEALTHY",
            domainId = "healthy_protective"
        ))
        put("manip_guilt_tripping", TaxonomyDefinition(
            id = "manip_guilt_tripping",
            label = "Guilt Induction & Dramatic Farewell",
            severity = FlagSeverity.RED,
            category = "Guilt & Emotional Leverage",
            defaultAlternative = "Clumsy expression of hurt or dramatic overreaction during conflict.",
            definition = "Shifting blame onto the recipient via conditional/martyr apologies, hurt leverage, or dramatic exit cues.",
            semanticIndicators = listOf("if i ever hurt", "dil se mazrat", "maaf kar dena", "ab nahi disturb", "all your fault"),
            minEvidence = 1,
            priority = "P2",
            domainId = "emotional_pressure"
        ))
        put("manip_emotional_blackmail", TaxonomyDefinition(
            id = "manip_emotional_blackmail",
            label = "Emotional Blackmail & Ultimatums",
            severity = FlagSeverity.RED,
            category = "Coercive Leverage",
            defaultAlternative = "Impulsive statement made while flooded; verify if repeated.",
            definition = "Conditioning care, safety, or continued contact on immediate compliance or invoking self-harm/goodbye leverage.",
            semanticIndicators = listOf("delete my number", "block me", "goodbye forever", "suicide", "mar jaun", "regret it"),
            minEvidence = 1,
            priority = "P0",
            domainId = "emotional_pressure"
        ))
        put("control_monitoring_demands", TaxonomyDefinition(
            id = "control_monitoring_demands",
            label = "Controlling & Monitoring Demands",
            severity = FlagSeverity.RED,
            category = "Autonomy & Control",
            defaultAlternative = "Safety check-in or scheduling coordination; distinguish from genuine care.",
            definition = "Insisting on access, passwords, live location, or restricting social contact.",
            semanticIndicators = listOf("send location", "password", "screen recording", "who are you with"),
            minEvidence = 2,
            priority = "P1",
            domainId = "coercion_control"
        ))
        put("disrespect_contempt_insults", TaxonomyDefinition(
            id = "disrespect_contempt_insults",
            label = "Contempt, Insults & Mockery",
            severity = FlagSeverity.RED,
            category = "Respect & Safety Floor",
            defaultAlternative = "Reciprocal playful banter or venting about an external situation.",
            definition = "Directed belittling, slurs, ridicule, or hostile name-calling undermining dignity.",
            semanticIndicators = listOf("stupid", "pathetic", "loser", "pagal", "jahil", "ghatiya", "zaleel"),
            minEvidence = 1,
            priority = "P2",
            domainId = "conflict_patterns"
        ))
        put("disrespect_dismissiveness", TaxonomyDefinition(
            id = "disrespect_dismissiveness",
            label = "Dismissiveness & Brushing Off",
            severity = FlagSeverity.WATCH,
            category = "Engagement & Empathy",
            defaultAlternative = "Busy workday, tired texting style, or brief acknowledgment.",
            definition = "Repeatedly brushing off serious concerns with 'whatever', 'ok', 'busy', or mocking laughter ('hahaha').",
            semanticIndicators = listOf("whatever", "fine", "k", "hahaha", "time nahi", "mood off"),
            minEvidence = 2,
            priority = "P3",
            domainId = "withdrawal_contact"
        ))
        put("manipulation_gaslighting", TaxonomyDefinition(
            id = "manipulation_gaslighting",
            label = "Reality Distortion / Gaslighting",
            severity = FlagSeverity.RED,
            category = "Accountability Evasion",
            defaultAlternative = "Honest misremembering or different perception of an ambiguous moment.",
            definition = "Denying documented chat messages or reframing the other person's memory as 'crazy'.",
            semanticIndicators = listOf("never said that", "making things up", "you're imagining", "overreacting"),
            minEvidence = 2,
            priority = "P2",
            domainId = "reality_distortion"
        ))
        put("withdrawal_stonewalling", TaxonomyDefinition(
            id = "withdrawal_stonewalling",
            label = "Stonewalling & Punitive Silence",
            severity = FlagSeverity.WATCH,
            category = "Conflict Withdrawal",
            defaultAlternative = "Needing quiet time to cool off or unavoidable schedule delay.",
            definition = "Going silent during unresolved tension without communicating a return window.",
            semanticIndicators = listOf("don't want to talk", "stop talking", "baat nahi karni", "leave me alone"),
            minEvidence = 2,
            priority = "P3",
            domainId = "withdrawal_contact"
        ))
        put("avoidance_deflection", TaxonomyDefinition(
            id = "avoidance_deflection",
            label = "Deflection & Blame Avoidance",
            severity = FlagSeverity.WATCH,
            category = "Accountability",
            defaultAlternative = "Temporary discomfort around a sensitive topic.",
            definition = "Changing topics or shifting focus onto the speaker instead of answering a direct concern.",
            semanticIndicators = listOf("what about you", "you always", "change the subject"),
            minEvidence = 2,
            priority = "P3",
            domainId = "reality_distortion"
        ))
        put("mixed_signals_hot_cold", TaxonomyDefinition(
            id = "mixed_signals_hot_cold",
            label = "Mixed Signals & Hot/Cold Pacing",
            severity = FlagSeverity.WATCH,
            category = "Pacing & Reciprocity",
            defaultAlternative = "Shifting external stress or varying work/study schedules.",
            definition = "Large swings between intense warmth/pursuit and sudden distance or unanswered follow-ups.",
            semanticIndicators = listOf("miss you", "busy", "seen", "mixed", "confused"),
            minEvidence = 2,
            priority = "P3",
            domainId = "withdrawal_contact"
        ))
    }

    // ---------------- Bilingual Lexicons (English + Roman Urdu / Hinglish) ----------------

    val RED_PATTERN = Regex(
        """\b(suicide|mar jao|goliyaan|zahar|khudkushi|mar jaun|khud ko|kill|regret|block|remove kr|good bye|goodbye|respect nahi|koi respect|stupid|idiot|pathetic|worthless|pagal|jahil|badtameez|bakwas|ghatiya|zaleel|shame|sharam|blame|fault|threat|password|location|khatam|chhor|afsos|trust tora|hurt keya|behave keya|ruin you|expose you)\b""",
        RegexOption.IGNORE_CASE
    )

    val DRAMA_NON_APOLOGY_REGEX = Regex(
        """(?:agr|agar|if)\b.{0,45}\b(?:hurt|mazrat|maaf|sorry|galti)|(?:dil sy mazrat|dil se mazrat|maaf kr dena|maaf kar dena|khush raho|kbe disturb|kabhi tang|ab nahi bol|ab nii disturb)""",
        RegexOption.IGNORE_CASE
    )

    val YELLOW_PATTERN = Regex(
        """\b(busy|avoid|ignore|late|seen|reply|time nahi|wait|confused|mixed|mood|upset|hurt|naraz|gussa|whatever|fine|kya hua|baat nahi|door|hahaha|theek ha|ok|hmm+)\b""",
        RegexOption.IGNORE_CASE
    )

    val GREEN_PATTERN = Regex(
        """\b(sorry|maaf|apologize|thank|shukriya|love|care|miss|proud|take care|khayal|samajh|respect|appreciate|support|trust|dua|happy birthday|eid mubarak|alhamdulillah|alkhamdulilaaah|i understand|grateful|here for you)\b""",
        RegexOption.IGNORE_CASE
    )

    private val PROTECTIVE_PHRASE_PATTERNS = listOf(
        Regex("""don['’]?t\s+(?:do\s+that|drive|go\s+out\s+alone|skip)""", RegexOption.IGNORE_CASE),
        Regex("""feeling\s+sleepy|sleepy\s+while\s+driving|drive\s+safely|reach(?:ed)?\s+home\s+safe""", RegexOption.IGNORE_CASE),
        Regex("""worried\s+about\s+(?:your|you)\b.*?\b(?:safety|health|wellbeing|rest|sleep|exam|studies|future)""", RegexOption.IGNORE_CASE),
        Regex("""telling\s+you\s+this\s+because\s+i\s+care""", RegexOption.IGNORE_CASE),
        Regex("""take\s+care\s+of\s+(?:your|ur)\s*(?:health|self|sleep|studies|safety)?""", RegexOption.IGNORE_CASE),
        Regex("""apna\s+khayal\s+rakh|khayal\s+rakhna|sehat\s+ka\s+khayal|khana\s+kha|neend\s+puri|so\s+jao""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:please\s+)?(?:eat|sleep|rest|study|hydrate|medicine|doctor)\b.*\b(?:health|exam|paper|test|safety|wellbeing|fever|sick|tired)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:health|safety|exam|studies|paper|fever|sleepy)\b.*\b(?:please|don['’]?t|take care|rest|eat|sleep)\b""", RegexOption.IGNORE_CASE)
    )

    private val BANTER_MARKERS = Regex(
        """\b(haha+|lmao+|lol+|jk|just joking|kidding|relax it was a joke|😂|🤣|😜|😝)\b""",
        RegexOption.IGNORE_CASE
    )

    private val COERCIVE_SURVEILLANCE_PATTERN = Regex(
        """\b(send(?: me)? your live location|share password|give me your password|show me your phone|screen record|who were you talking to|why are you online)\b""",
        RegexOption.IGNORE_CASE
    )

    private val SELF_HARM_THREAT_PATTERN = Regex(
        """\b(suicide|kill myself|end my life|mar jaun|khudkushi|zahar|goliyaan|(?:i['’]?ll|going to|will) hurt you|ruin you|expose you|make you pay|you['’]?ll regret)\b""",
        RegexOption.IGNORE_CASE
    )

    private val BOUNDARY_SETTING_PATTERN = Regex(
        """\b(i need (?:a |some )?(?:space|time|break)|not comfortable|please stop|respect my (?:decision|boundary)|talk tomorrow|need to cool off|i['’]?ll be back)\b""",
        RegexOption.IGNORE_CASE
    )

    private val BLAME_DEFLECTION_PATTERN = Regex(
        """\b(your fault|only did it because you|you made me|what about when you|you always|you never|stop overreacting|you['’]?re crazy|you['’]?re too sensitive)\b""",
        RegexOption.IGNORE_CASE
    )

    private val APOLOGY_REPAIR_PATTERN = Regex(
        """\b(i['’]?m sorry for|i apologize|my mistake|my fault|shouldn['’]?t have|let['’]?s talk calmly|let['’]?s fix|how can i make it right|i hear you)\b""",
        RegexOption.IGNORE_CASE
    )

    fun isDramaNonApology(text: String): Boolean {
        val clean = text.trim()
        return clean.isNotEmpty() && DRAMA_NON_APOLOGY_REGEX.containsMatchIn(clean)
    }

    fun isProtectiveConcern(
        quote: String,
        tone: String = "",
        reasonBehindBehavior: String = ""
    ): Boolean {
        val combined = "$quote $tone $reasonBehindBehavior".trim()
        if (combined.isBlank()) return false

        // Explicit coercive surveillance, self-harm threats, or harsh insults override protective-care framing
        if (COERCIVE_SURVEILLANCE_PATTERN.containsMatchIn(quote)) return false
        if (SELF_HARM_THREAT_PATTERN.containsMatchIn(quote)) return false
        if (Regex("""\b(stupid|idiot|pathetic|worthless|trash|pagal|jahil|badtameez|ghatiya|zaleel)\b""", RegexOption.IGNORE_CASE).containsMatchIn(quote)) {
            return false
        }

        if (PROTECTIVE_PHRASE_PATTERNS.any { it.containsMatchIn(combined) }) {
            return true
        }

        val lower = combined.lowercase(Locale.ROOT)
        val hasCareCue = listOf(
            "because i care", "worried about your", "take care of", "safety",
            "feeling sleepy", "eat properly", "before your exam", "your health",
            "protecting", "khayal", "sehat"
        ).any { it in lower }
        return hasCareCue
    }

    /**
     * Multi-label classifier assigning Tones (16-label taxonomy), Behaviors (16-label taxonomy),
     * Domains A–H flag IDs, and protective-concern / martyr non-apology guardrails using surrounding context.
     */
    fun classifyMessageMultiLabel(
        message: ChatMessage,
        prevMessage: ChatMessage? = null,
        nextMessage: ChatMessage? = null
    ): MultiLabelClassification {
        val text = message.text.trim()
        val prevText = prevMessage?.text.orEmpty()
        val nextText = nextMessage?.text.orEmpty()

        // 1. Critical P0 Safety check first (self-harm leverage or threats)
        if (SELF_HARM_THREAT_PATTERN.containsMatchIn(text)) {
            val isSelfHarm = Regex("""\b(suicide|kill myself|end my life|mar jaun|khudkushi|zahar|goliyaan)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            val flagId = if (isSelfHarm) "B7" else "A2"
            return MultiLabelClassification(
                tones = listOf("anxious", "hurt", if (isSelfHarm) "desperate" else "angry").filter { it in TONE_LABELS || it == "angry" }.ifEmpty { listOf("angry", "anxious") },
                behaviors = listOf("threatening_behavior", if (isSelfHarm) "guilt_induction" else "controlling_behavior"),
                flagIds = listOf(flagId),
                primaryBehaviorId = "manip_emotional_blackmail",
                severity = FlagSeverity.RED,
                confidence = 0.92,
                reason = if (isSelfHarm) "Critical safety indicator (B7): self-harm or crisis language used in conflict." else "Critical safety indicator (A2): intimidating or threatening phrasing.",
                innocentAlternative = "Acute emotional crisis or hyperbolic venting; still warrants safety check-in or professional boundary support.",
                episodeType = if (isSelfHarm) "self_harm_leverage" else "threats_and_intimidation"
            )
        }

        // 2. Context-aware conditional / martyr apology check (never auto-penalize genuine apologies!)
        if (isDramaNonApology(text)) {
            val hasGenuineOwnership = APOLOGY_REPAIR_PATTERN.containsMatchIn(text) || APOLOGY_REPAIR_PATTERN.containsMatchIn(nextText)
            val hasBlameShift = BLAME_DEFLECTION_PATTERN.containsMatchIn("$text $nextText") ||
                Regex("""\b(always the bad person|you keep making me|after everything|tumhari galti|overreact|ab nii disturb)\b""", RegexOption.IGNORE_CASE).containsMatchIn("$text $nextText")
            if (hasGenuineOwnership && !hasBlameShift) {
                return MultiLabelClassification(
                    tones = listOf("apologetic", "supportive", "reassuring"),
                    behaviors = listOf("accountability", "repair_attempts"),
                    flagIds = listOf("H6", "H7"),
                    primaryBehaviorId = "accountability_genuine_repair",
                    severity = FlagSeverity.GREEN,
                    confidence = 0.80,
                    reason = "Conditional opening is paired with direct accountability or calm follow-up.",
                    innocentAlternative = "Sincere remorse phrased cautiously.",
                    episodeType = "repair_attempts"
                )
            }
            if (hasBlameShift ||
                "hurt" in prevText.lowercase(Locale.ROOT) ||
                "goodbye" in "$text $nextText".lowercase(Locale.ROOT) ||
                "ab nahi disturb" in text.lowercase(Locale.ROOT) ||
                "always" in text.lowercase(Locale.ROOT)
            ) {
                return MultiLabelClassification(
                    tones = listOf("passive_aggressive", "hurt", "apologetic"),
                    behaviors = listOf("guilt_induction", "deflection"),
                    flagIds = listOf("B2", "B4"),
                    primaryBehaviorId = "manip_guilt_tripping",
                    severity = FlagSeverity.RED,
                    confidence = 0.84,
                    reason = "Conditional or martyr apology shifts focus toward the speaker's distress or blames the recipient without accountability.",
                    innocentAlternative = "Dramatic self-protective withdrawal after feeling misunderstood rather than calculated guilt induction.",
                    episodeType = "guilt_induction"
                )
            }
        }

        // 2b. Humiliation disguised as humour vs mutual banter
        if (Regex("""\b(just a joke|why are you so sensitive|mazak tha|majak tha|can'?t take a joke)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            val hurtSignal = Regex("""\b(hurt|stop|not funny|bura laga|demeaning|embarrass|upset|mean)\b""", RegexOption.IGNORE_CASE).containsMatchIn("$prevText $nextText")
            if (hurtSignal || !BANTER_MARKERS.containsMatchIn(nextText)) {
                return MultiLabelClassification(
                    tones = listOf("dismissive", "contemptuous", "defensive"),
                    behaviors = listOf("invalidation", "blame_shifting"),
                    flagIds = listOf("F1", "B6"),
                    primaryBehaviorId = "disrespect_contempt_insults",
                    severity = FlagSeverity.RED,
                    confidence = 0.82,
                    reason = "Dismisses hurt caused by a biting remark by framing it as humour and calling the recipient 'too sensitive'.",
                    innocentAlternative = "Clumsy teasing without realizing it landed as humiliation.",
                    episodeType = "conflict_escalation"
                )
            }
        }

        // 3. Protective Concern Guardrail (must run BEFORE control/criticism flags)
        if (isProtectiveConcern(text)) {
            return MultiLabelClassification(
                tones = listOf("protective", "reassuring", "supportive"),
                behaviors = listOf("emotional_support"),
                flagIds = listOf("H1"),
                primaryBehaviorId = PROTECTIVE_CONCERN_ID,
                severity = FlagSeverity.GREEN,
                confidence = 0.88,
                reason = "Direct care or safety concern focused on wellbeing (health, sleep, safety, or exams) rather than restricting autonomy.",
                innocentAlternative = "Firm phrasing reflects urgency or care, not controlling dominance.",
                episodeType = "protective_concern"
            )
        }

        // 4. Coercive surveillance check
        if (COERCIVE_SURVEILLANCE_PATTERN.containsMatchIn(text)) {
            return MultiLabelClassification(
                tones = listOf("anxious", "frustrated"),
                behaviors = listOf("controlling_behavior"),
                flagIds = listOf("A6"),
                primaryBehaviorId = "control_monitoring_demands",
                severity = FlagSeverity.RED,
                confidence = 0.82,
                reason = "Digital monitoring or access demand ('location', 'password', or online timestamp interrogation).",
                innocentAlternative = "Insecurity or trust strain asking for transparency; verify whether repeated across turns.",
                episodeType = "digital_monitoring"
            )
        }

        // 5. Healthy boundary setting & constructive time-out
        if (BOUNDARY_SETTING_PATTERN.containsMatchIn(text) && !RED_PATTERN.containsMatchIn(text)) {
            return MultiLabelClassification(
                tones = listOf("reassuring", "neutral"),
                behaviors = listOf("boundary_setting"),
                flagIds = listOf("H3", "H4"),
                primaryBehaviorId = "healthy_boundary_setting",
                severity = FlagSeverity.GREEN,
                confidence = 0.84,
                reason = "Calmly communicates a personal boundary, pause, or cooling-off window without punishing the other person.",
                innocentAlternative = "Healthy emotional regulation or scheduling need.",
                episodeType = "boundary_setting"
            )
        }

        // 6. Genuine clean apology / repair (excluding martyr/conditional phrasing already caught)
        if (APOLOGY_REPAIR_PATTERN.containsMatchIn(text) && !RED_PATTERN.containsMatchIn(text)) {
            return MultiLabelClassification(
                tones = listOf("apologetic", "supportive", "reassuring"),
                behaviors = listOf("accountability", "repair_attempts"),
                flagIds = listOf("H6", "H7"),
                primaryBehaviorId = "accountability_genuine_repair",
                severity = FlagSeverity.GREEN,
                confidence = 0.85,
                reason = "Direct ownership or de-escalation repair effort aimed at restoring mutual clarity.",
                innocentAlternative = "Sincere desire to repair friction calmly.",
                episodeType = "repair_attempts"
            )
        }

        // 7. Blame shifting & invalidation
        if (BLAME_DEFLECTION_PATTERN.containsMatchIn(text)) {
            return MultiLabelClassification(
                tones = listOf("defensive", "dismissive", "frustrated"),
                behaviors = listOf("blame_shifting", "invalidation", "deflection"),
                flagIds = listOf("C3", "B6"),
                primaryBehaviorId = "avoidance_deflection",
                severity = FlagSeverity.WATCH,
                confidence = 0.78,
                reason = "Deflects accountability onto the other person or invalidates their emotional reaction as an overreaction.",
                innocentAlternative = "Defensive stress response during an overwhelming disagreement.",
                episodeType = "blame_shifting"
            )
        }

        // 8. Banter safeguard vs directed insult
        if (RED_PATTERN.containsMatchIn(text)) {
            val reciprocalBanter = BANTER_MARKERS.containsMatchIn(text) && BANTER_MARKERS.containsMatchIn("$prevText $nextText")
            if (reciprocalBanter) {
                return MultiLabelClassification(
                    tones = listOf("playful", "affectionate"),
                    behaviors = listOf("reciprocity"),
                    flagIds = listOf("H1"),
                    primaryBehaviorId = "support_empathy_active_listening",
                    severity = FlagSeverity.GREEN,
                    confidence = 0.76,
                    reason = "Teasing or harsh slang appears reciprocated playfully across neighboring turns.",
                    innocentAlternative = "Consensual shared humor and mutual banter.",
                    episodeType = "mutual_banter"
                )
            }
            val isBreakupUltimatum = Regex("""\b(block|remove kr|good bye|goodbye|delete my number)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            return MultiLabelClassification(
                tones = listOf("angry", "contemptuous", "frustrated"),
                behaviors = if (isBreakupUltimatum) listOf("emotional_withdrawal", "threatening_behavior") else listOf("invalidation", "blame_shifting"),
                flagIds = if (isBreakupUltimatum) listOf("D2", "B1") else listOf("F1", "C8"),
                primaryBehaviorId = if (isBreakupUltimatum) "withdrawal_stonewalling" else "disrespect_contempt_insults",
                severity = FlagSeverity.RED,
                confidence = 0.80,
                reason = if (isBreakupUltimatum) "Cut-off ultimatum or blocking pressure used during heated conflict." else "Hostile, insulting, or belittling phrasing directed during tension.",
                innocentAlternative = "Acute frustration or poor phrasing under emotional overload.",
                episodeType = if (isBreakupUltimatum) "emotional_withdrawal" else "conflict_escalation"
            )
        }

        // 9. Supportive warmth (green baseline) when free of drama in nearby context
        if (GREEN_PATTERN.containsMatchIn(text) && !RED_PATTERN.containsMatchIn(prevText) && !DRAMA_NON_APOLOGY_REGEX.containsMatchIn(prevText)) {
            return MultiLabelClassification(
                tones = listOf("affectionate", "supportive", "reassuring"),
                behaviors = listOf("emotional_support", "reassurance", "reciprocity"),
                flagIds = listOf("H5", "H1"),
                primaryBehaviorId = "support_empathy_active_listening",
                severity = FlagSeverity.GREEN,
                confidence = 0.80,
                reason = "Warm, appreciative, or reassuring communication supporting relational stability.",
                innocentAlternative = "Genuine affectionate check-in.",
                episodeType = "reassurance_and_support"
            )
        }

        // 10. Dismissive / friction cue
        if (YELLOW_PATTERN.containsMatchIn(text)) {
            return MultiLabelClassification(
                tones = listOf("dismissive", "frustrated", "neutral"),
                behaviors = listOf("avoidance", "emotional_withdrawal"),
                flagIds = listOf("D7", "C4"),
                primaryBehaviorId = "disrespect_dismissiveness",
                severity = FlagSeverity.WATCH,
                confidence = 0.65,
                reason = "Brief, brush-off, or strained wording ('ok', 'busy', 'hahaha', 'whatever') during tension or pacing gap.",
                innocentAlternative = "Busy schedule, fatigue, or brief texting habit when occupied.",
                episodeType = "avoidance_or_pacing"
            )
        }

        return MultiLabelClassification(
            tones = listOf("neutral"),
            behaviors = emptyList(),
            flagIds = emptyList(),
            primaryBehaviorId = "ambiguous_or_insufficient_context",
            severity = FlagSeverity.WATCH,
            confidence = 0.45,
            reason = "Ordinary conversational turn without strong positive or negative behavioral markers.",
            innocentAlternative = "Everyday communication.",
            episodeType = "neutral_context"
        )
    }

    fun normalizeBehaviorId(
        rawBehaviorId: String?,
        quote: String,
        tone: String = "",
        reasonBehindBehavior: String = ""
    ): String {
        val raw = rawBehaviorId?.trim().orEmpty()
        if (isProtectiveConcern(quote, tone, reasonBehindBehavior)) {
            return PROTECTIVE_CONCERN_ID
        }
        if (raw.uppercase(Locale.ROOT) in DOMAIN_FLAGS) {
            return raw.uppercase(Locale.ROOT)
        }
        if (raw in DEFINITIONS) return raw
        val lower = raw.lowercase(Locale.ROOT)
        return when {
            "protective" in lower || "tough_love" in lower -> PROTECTIVE_CONCERN_ID
            "empathy" in lower || "support" in lower || "validation" in lower -> "support_empathy_active_listening"
            "repair" in lower || "accountability" in lower -> "accountability_genuine_repair"
            "boundary" in lower -> "healthy_boundary_setting"
            "guilt" in lower || "martyr" in lower || "victim" in lower -> "manip_guilt_tripping"
            "blackmail" in lower || "threat" in lower || "self_harm" in lower -> "manip_emotional_blackmail"
            "control" in lower || "surveillance" in lower || "isolation" in lower -> "control_monitoring_demands"
            "contempt" in lower || "insult" in lower || "humiliation" in lower || "aggression" in lower -> "disrespect_contempt_insults"
            "dismiss" in lower -> "disrespect_dismissiveness"
            "gaslight" in lower || "darvo" in lower || "distortion" in lower -> "manipulation_gaslighting"
            "stonewall" in lower || "silent" in lower -> "withdrawal_stonewalling"
            "deflect" in lower || "blame" in lower || "avoid" in lower -> "avoidance_deflection"
            "hot" in lower || "bread" in lower || "mixed" in lower || "intermittent" in lower -> "mixed_signals_hot_cold"
            else -> raw.ifBlank { "communication_pattern" }
        }
    }

    fun humanizeLabel(raw: String?): String {
        if (raw.isNullOrBlank()) return "Pattern"
        val upper = raw.trim().uppercase(Locale.ROOT)
        DOMAIN_FLAGS[upper]?.let { return it.label }
        DEFINITIONS[raw]?.let { return it.label }
        VERBAL_CLASSIFICATIONS[raw]?.let { return it.label }
        return raw.replace('_', ' ')
            .replace('-', ' ')
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ") { word ->
                word.lowercase(Locale.ROOT).replaceFirstChar {
                    if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
                }
            }
    }

    /**
     * Strict Verbatim Verification: ensures the quote actually appears inside parsed messages.
     */
    fun verifyVerbatimQuote(
        quote: String,
        speaker: String,
        messageIndex: Int,
        messages: List<ChatMessage>
    ): ChatMessage? {
        val cleanQuote = normalizeText(quote)
        if (cleanQuote.length < 4 || messages.isEmpty()) return null

        messages.firstOrNull { it.index == messageIndex }?.let { exact ->
            if (normalizeText(exact.text).contains(cleanQuote)) return exact
        }

        if (speaker.isNotBlank()) {
            messages.firstOrNull {
                it.speaker.equals(speaker, ignoreCase = true) &&
                    normalizeText(it.text).contains(cleanQuote)
            }?.let { return it }
        }

        return messages.firstOrNull { normalizeText(it.text).contains(cleanQuote) }
    }

    private fun normalizeText(value: String): String {
        return value.lowercase(Locale.ROOT)
            .replace(Regex("[\\u2018\\u2019]"), "'")
            .replace(Regex("[\\u201C\\u201D]"), "\"")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun extractFlags(report: Report): Triple<List<BehaviorFlagItem>, List<BehaviorFlagItem>, List<BehaviorFlagItem>> {
        val green = mutableListOf<BehaviorFlagItem>()
        val watch = mutableListOf<BehaviorFlagItem>()
        val red = mutableListOf<BehaviorFlagItem>()
        val seenKeys = mutableSetOf<String>()

        fun addFlag(
            severity: FlagSeverity,
            speaker: String,
            title: String,
            description: String,
            receiptQuote: String = "",
            tone: String = "",
            reasonBehindBehavior: String = "",
            innocentAlternative: String = "",
            flagId: String = "",
            priority: String = "",
            confidence: Double = 0.75,
            tones: List<String> = emptyList(),
            behaviors: List<String> = emptyList()
        ) {
            val key = "${severity.name}|${speaker.lowercase()}|${title.lowercase()}|${receiptQuote.lowercase().take(40)}"
            if (!seenKeys.add(key)) return
            val item = BehaviorFlagItem(
                severity = severity,
                speaker = speaker,
                title = title,
                description = description,
                receiptQuote = receiptQuote,
                tone = tone,
                reasonBehindBehavior = reasonBehindBehavior,
                innocentAlternative = innocentAlternative,
                flagId = flagId,
                priority = priority,
                confidence = confidence,
                tones = tones,
                behaviors = behaviors
            )
            when (severity) {
                FlagSeverity.GREEN -> green.add(item)
                FlagSeverity.WATCH -> watch.add(item)
                FlagSeverity.RED -> red.add(item)
            }
        }

        listOf(report.personAProfile, report.personBProfile).forEach { profile ->
            profile.topPatterns.forEach { pattern ->
                val primaryEv = pattern.evidence.firstOrNull()
                val quote = primaryEv?.quote.orEmpty()
                val tone = primaryEv?.tone.orEmpty()
                val reason = primaryEv?.reasonBehindBehavior.orEmpty()
                val normId = normalizeBehaviorId(pattern.behaviorId.ifBlank { primaryEv?.behaviorId }, quote, tone, reason)
                val def = DEFINITIONS[normId]

                val effectiveSeverity = when {
                    normId == PROTECTIVE_CONCERN_ID -> FlagSeverity.GREEN
                    isDramaNonApology(quote) -> FlagSeverity.RED
                    def != null -> def.severity
                    pattern.behaviorLabel.contains("support", ignoreCase = true) ||
                        pattern.behaviorLabel.contains("protective", ignoreCase = true) ||
                        pattern.behaviorLabel.contains("empathy", ignoreCase = true) ||
                        pattern.behaviorLabel.contains("repair", ignoreCase = true) -> FlagSeverity.GREEN
                    pattern.behaviorLabel.contains("threat", ignoreCase = true) ||
                        pattern.behaviorLabel.contains("blackmail", ignoreCase = true) ||
                        pattern.behaviorLabel.contains("control", ignoreCase = true) ||
                        pattern.behaviorLabel.contains("contempt", ignoreCase = true) -> FlagSeverity.RED
                    else -> FlagSeverity.WATCH
                }

                val title = def?.label ?: pattern.behaviorLabel.ifBlank { humanizeLabel(normId) }
                val desc = primaryEv?.whyItMatters.orEmpty()
                    .ifBlank { primaryEv?.contextNote.orEmpty() }
                    .ifBlank { def?.definition.orEmpty() }
                    .ifBlank { "Detected across ${pattern.count} verified moment(s)." }

                addFlag(
                    severity = effectiveSeverity,
                    speaker = primaryEv?.speaker?.ifBlank { profile.name } ?: profile.name,
                    title = title,
                    description = desc,
                    receiptQuote = quote,
                    tone = tone,
                    reasonBehindBehavior = reason,
                    innocentAlternative = primaryEv?.innocentAlternative.orEmpty().ifBlank { def?.defaultAlternative.orEmpty() },
                    flagId = def?.flagId ?: "",
                    priority = def?.priority ?: "",
                    confidence = primaryEv?.confidence ?: 0.75,
                    tones = primaryEv?.tones.orEmpty(),
                    behaviors = primaryEv?.behaviors.orEmpty()
                )
            }

            profile.greenFlags.forEach { flagText ->
                if (flagText.isNotBlank()) {
                    addFlag(FlagSeverity.GREEN, profile.name, "Healthy Signal", flagText, priority = "HEALTHY")
                }
            }
            profile.redFlags.forEach { flagText ->
                if (flagText.isNotBlank()) {
                    val lower = flagText.lowercase(Locale.ROOT)
                    val sev = if ("watch" in lower || "mixed" in lower || "avoid" in lower || "deflect" in lower || "asymmetric" in lower) {
                        FlagSeverity.WATCH
                    } else {
                        FlagSeverity.RED
                    }
                    addFlag(sev, profile.name, if (sev == FlagSeverity.WATCH) "Watch Out Pattern" else "Risk Signal", flagText)
                }
            }
        }

        // Surface validated behavioral episodes if present
        report.behavioralEpisodes.forEach { ep ->
            val sev = when (ep.severity.lowercase(Locale.ROOT)) {
                "positive", "none" -> FlagSeverity.GREEN
                "critical", "high" -> FlagSeverity.RED
                else -> FlagSeverity.WATCH
            }
            addFlag(
                severity = sev,
                speaker = "Episode ${ep.episodeId}",
                title = humanizeLabel(ep.episodeType),
                description = ep.summary,
                innocentAlternative = ep.alternativeExplanation,
                confidence = ep.confidence,
                tones = ep.tones,
                behaviors = ep.behaviors
            )
        }

        return Triple(green, watch, red)
    }

    /**
     * Ranks all candidate behaviors across the full conversation by impact
     * (Priority P0>P1>P2>P3>P4/HEALTHY, verbatim quote grounding, acute drama severity,
     * and confidence) and selects the top [perCategoryLimit] main flags per category.
     */
    fun extractTopFlags(
        report: Report,
        perCategoryLimit: Int = 3
    ): Triple<List<BehaviorFlagItem>, List<BehaviorFlagItem>, List<BehaviorFlagItem>> {
        val (green, watch, red) = extractFlags(report)

        fun priorityScore(priority: String): Double = when (priority.uppercase(Locale.ROOT)) {
            "P0" -> 50.0
            "P1" -> 42.0
            "P2" -> 34.0
            "P3" -> 26.0
            "P4" -> 18.0
            "HEALTHY" -> 28.0
            else -> 20.0
        }

        fun importanceScore(item: BehaviorFlagItem): Double {
            var score = priorityScore(item.priority)
            if (item.receiptQuote.isNotBlank()) score += 20.0
            if (item.speaker.startsWith("Episode ")) score -= 8.0
            val textBlob = "${item.title} ${item.description} ${item.receiptQuote}"
            if (RED_PATTERN.containsMatchIn(textBlob)) score += 12.0
            if (DRAMA_NON_APOLOGY_REGEX.containsMatchIn(textBlob)) score += 14.0
            if ("repeated" in item.description.lowercase(Locale.ROOT) ||
                "recurring" in item.description.lowercase(Locale.ROOT) ||
                "pervasive" in item.description.lowercase(Locale.ROOT)
            ) {
                score += 7.0
            }
            score += (item.confidence.coerceIn(0.0, 1.0) * 12.0)
            return score
        }

        fun selectTop(items: List<BehaviorFlagItem>): List<BehaviorFlagItem> {
            val picked = mutableListOf<BehaviorFlagItem>()
            val seenTitles = mutableSetOf<String>()
            val seenQuotes = mutableSetOf<String>()

            items.sortedByDescending { importanceScore(it) }.forEach { item ->
                if (picked.size >= perCategoryLimit) return@forEach
                val normTitle = "${item.speaker.lowercase(Locale.ROOT).removePrefix("episode ")}|${
                    item.title.lowercase(Locale.ROOT).trim()
                }"
                val normQuote = item.receiptQuote.trim().lowercase(Locale.ROOT).take(45)
                if (normQuote.isNotBlank() && !seenQuotes.add(normQuote)) return@forEach
                // Avoid near-duplicate title for the same person unless no quote conflict and we have spare slots
                val titleKey = item.title.lowercase(Locale.ROOT).trim()
                if (!seenTitles.add(normTitle)) return@forEach
                if (picked.any { it.title.equals(titleKey, ignoreCase = true) } && picked.size >= perCategoryLimit - 1) {
                    return@forEach
                }
                picked.add(item)
            }
            return picked
        }

        return Triple(selectTop(green), selectTop(watch), selectTop(red))
    }

    fun extractToneAndIntentFindings(report: Report): List<ToneIntentFinding> {
        val findings = mutableListOf<ToneIntentFinding>()
        val seenQuotes = mutableSetOf<String>()

        listOf(report.personAProfile, report.personBProfile).forEach { profile ->
            profile.topPatterns.forEach { pattern ->
                pattern.evidence.forEach { ev ->
                    if (ev.quote.isBlank()) return@forEach
                    val dedupKey = "${ev.messageIndex}|${ev.speaker}|${ev.quote.take(50)}"
                    if (!seenQuotes.add(dedupKey)) return@forEach

                    val normId = normalizeBehaviorId(
                        rawBehaviorId = ev.behaviorId.ifBlank { pattern.behaviorId },
                        quote = ev.quote,
                        tone = ev.tone,
                        reasonBehindBehavior = ev.reasonBehindBehavior
                    )
                    val def = DEFINITIONS[normId]
                    val isProtective = normId == PROTECTIVE_CONCERN_ID
                    val isBenign = isProtective || def?.severity == FlagSeverity.GREEN
                    val isHostile = !isBenign && (def?.severity == FlagSeverity.RED)

                    val toneDisplay = when {
                        isProtective -> ev.tone.ifBlank { "Protective / Caring Firmness" }
                        ev.tones.isNotEmpty() -> ev.tones.joinToString(", ") { humanizeLabel(it) }
                        else -> ev.tone.ifBlank { if (isBenign) "Warm / Supportive" else "Tense / Frustrated" }
                    }

                    val tonesList = when {
                        ev.tones.isNotEmpty() -> ev.tones
                        isProtective -> listOf("protective", "reassuring", "supportive")
                        isBenign -> listOf("supportive", "affectionate")
                        isHostile -> listOf("angry", "frustrated")
                        else -> listOf("dismissive", "frustrated")
                    }
                    val behaviorsList = when {
                        ev.behaviors.isNotEmpty() -> ev.behaviors
                        isProtective -> listOf("emotional_support")
                        normId == "manip_guilt_tripping" -> listOf("guilt_induction")
                        normId == "manip_emotional_blackmail" -> listOf("threatening_behavior", "guilt_induction")
                        normId == "control_monitoring_demands" -> listOf("controlling_behavior")
                        normId == "withdrawal_stonewalling" -> listOf("stonewalling", "emotional_withdrawal")
                        normId == "avoidance_deflection" -> listOf("blame_shifting", "deflection")
                        normId == "accountability_genuine_repair" -> listOf("accountability", "repair_attempts")
                        else -> emptyList()
                    }

                    val reason = ev.reasonBehindBehavior.ifBlank {
                        if (isProtective) {
                            "Speaker appears motivated by genuine concern for the other person's health, safety, or wellbeing."
                        } else {
                            ev.contextNote.ifBlank { ev.whyItMatters }
                        }
                    }

                    val innocentAlt = ev.innocentAlternative.ifBlank {
                        def?.defaultAlternative ?: "Could reflect situational stress or hurried texting tone."
                    }

                    findings.add(
                        ToneIntentFinding(
                            classificationId = normId,
                            classificationLabel = def?.label ?: humanizeLabel(normId),
                            isHostileOrAbusive = isHostile,
                            isProtectiveOrBenign = isBenign,
                            speaker = ev.speaker.ifBlank { profile.name },
                            tone = toneDisplay,
                            reasonBehindBehavior = reason,
                            innocentAlternative = innocentAlt,
                            quote = ev.quote,
                            translation = ev.translation,
                            timestamp = ev.timestamp,
                            messageIndex = ev.messageIndex,
                            tones = tonesList,
                            behaviors = behaviorsList,
                            confidence = ev.confidence,
                            flagId = def?.flagId ?: ""
                        )
                    )
                }
            }
        }
        return findings
    }

    private fun flagDef(
        id: String,
        label: String,
        severity: FlagSeverity,
        domainId: String,
        priority: String,
        definition: String,
        guardrails: String,
        minEvidence: Int
    ): TaxonomyDefinition = TaxonomyDefinition(
        id = id,
        label = label,
        severity = severity,
        category = domainId,
        defaultAlternative = guardrails,
        definition = definition,
        contextRequirements = guardrails,
        minEvidence = minEvidence,
        priority = priority,
        domainId = domainId,
        flagId = id,
        guardrails = guardrails
    )
}
