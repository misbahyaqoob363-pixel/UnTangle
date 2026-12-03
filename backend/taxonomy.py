"""Extensible Behavioral Taxonomy, Multi-Label Tone/Behavior Engine, & Protective-Concern Guardrails.

Preserves all existing TAXONOMY IDs while adding:
- 16 Tone classifications & 16 Behavior classifications (multi-label, non-diagnostic)
- Rich extensible BEHAVIOR_SPECS (definition, semantic indicators, context requirements,
  minimum evidence, alternative explanations, severity rules)
- Protective concern / tough-love safety guardrail (never misclassifies genuine care as abuse)
- Martyr / conditional non-apology detector (DRAMA_NON_APOLOGY_RE)
"""

from __future__ import annotations

import re

TONE_LABELS = [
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
    "apologetic",
]

BEHAVIOR_LABELS = [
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
    "emotional_withdrawal",
]

BEHAVIOR_SPECS = {
    "emotional_support": {
        "definition": "Offering empathy, care, validation, or protective concern for the other person's wellbeing.",
        "semantic_indicators": ["checking in on sleep/health/exams", "validating stress", "protective tough-love care"],
        "context_requirements": "Check follow-through and absence of humiliating intent.",
        "min_evidence": 1,
        "alternative_explanations": ["Polite routine check-in", "Shared practical concern"],
        "severity_rules": "Healthy / protective (severity=none).",
    },
    "active_listening": {
        "definition": "Asking thoughtful questions and reflecting back the other person's experience.",
        "semantic_indicators": ["follow-up questions", "remembering details shared earlier"],
        "context_requirements": "Observed across multi-turn dialogue.",
        "min_evidence": 1,
        "alternative_explanations": ["Casual curiosity"],
        "severity_rules": "Healthy (severity=none).",
    },
    "reassurance": {
        "definition": "Calming worries and clarifying intentions openly.",
        "semantic_indicators": ["explicit clarity on availability", "soothing anxiety"],
        "context_requirements": "Followed by consistent action.",
        "min_evidence": 1,
        "alternative_explanations": ["Momentary politeness"],
        "severity_rules": "Healthy (severity=none).",
    },
    "reciprocity": {
        "definition": "Mutual initiation, balanced effort, and follow-through on plans.",
        "semantic_indicators": ["mutual check-ins", "shared plan proposals"],
        "context_requirements": "Evaluated alongside initiation and reply-latency metrics.",
        "min_evidence": 2,
        "alternative_explanations": ["Temporary work/study crunch"],
        "severity_rules": "Healthy (severity=none).",
    },
    "accountability": {
        "definition": "Owning mistakes directly without excuses or counter-attacks.",
        "semantic_indicators": ["I was wrong", "my mistake", "sorry for cancelling late"],
        "context_requirements": "Must not be conditional martyr phrasing ('if I ever hurt you...').",
        "min_evidence": 1,
        "alternative_explanations": ["Habitual appeasement"],
        "severity_rules": "Healthy (severity=none).",
    },
    "boundary_setting": {
        "definition": "Stating personal limits, space needs, or values clearly and respectfully.",
        "semantic_indicators": ["I need tonight to rest", "let's revisit this tomorrow calmly"],
        "context_requirements": "Distinguish calm limits from punitive silent treatment.",
        "min_evidence": 1,
        "alternative_explanations": ["Fatigue or urgent schedule conflict"],
        "severity_rules": "Healthy (severity=none).",
    },
    "avoidance": {
        "definition": "Sidestepping direct emotional or logistical questions repeatedly.",
        "semantic_indicators": ["changing subject", "vague non-answers"],
        "context_requirements": "Requires repeated pattern across multiple turns.",
        "min_evidence": 2,
        "alternative_explanations": ["Busy in transit", "Overwhelmed during work"],
        "severity_rules": "Low/moderate only if recurring.",
    },
    "stonewalling": {
        "definition": "Shutting down communication completely during conflict without stating when talk will resume.",
        "semantic_indicators": ["abrupt silence after grievance", "refusal to engage"],
        "context_requirements": "Never flag a communicated cooling-off break as stonewalling.",
        "min_evidence": 2,
        "alternative_explanations": ["Phone battery/network issue", "Communicated time-out"],
        "severity_rules": "Moderate if repeated; never from a single gap.",
    },
    "blame_shifting": {
        "definition": "Redirecting responsibility for a mistake onto the complainant (including DARVO).",
        "semantic_indicators": ["you made me do this", "you do worse things"],
        "context_requirements": "Must follow a specific raised concern in surrounding context.",
        "min_evidence": 2,
        "alternative_explanations": ["Raising legitimate mutual context"],
        "severity_rules": "Moderate to high when recurring.",
    },
    "guilt_induction": {
        "definition": "Leveraging sacrifice, martyrdom, or distress to compel compliance.",
        "semantic_indicators": ["after everything I did", "conditional martyr apologies"],
        "context_requirements": "Evaluate response to a normal boundary.",
        "min_evidence": 2,
        "alternative_explanations": ["Unfiltered expression of hurt feelings"],
        "severity_rules": "Moderate when recurring.",
    },
    "invalidation": {
        "definition": "Dismissing or mocking the other person's stated feelings as irrational or exaggerated.",
        "semantic_indicators": ["you're too sensitive", "making a big deal out of nothing"],
        "context_requirements": "Check whether perspective was offered gently after validation.",
        "min_evidence": 2,
        "alternative_explanations": ["Clumsy reassurance attempt"],
        "severity_rules": "Low for isolated phrasing; moderate when repeated.",
    },
    "controlling_behavior": {
        "definition": "Restricting autonomy via surveillance, password/location demands, or isolation.",
        "semantic_indicators": ["send live location now", "screenshot your chat"],
        "context_requirements": "Never flag genuine safety check-ins ('drive safe, text when home').",
        "min_evidence": 2,
        "alternative_explanations": ["Travel safety check-in"],
        "severity_rules": "High when coercive/repeated.",
    },
    "threatening_behavior": {
        "definition": "Direct or implied threats of harm, exposure, self-harm leverage, or intimidation.",
        "semantic_indicators": ["you'll regret it", "expose you", "self-harm ultimatums"],
        "context_requirements": "Distinguish literal threats from hyperbolic banter.",
        "min_evidence": 1,
        "alternative_explanations": ["Mutual hyperbolic joking (verify reciprocal laughter)"],
        "severity_rules": "Critical safety notice if credible.",
    },
    "repair_attempts": {
        "definition": "De-escalating tension with humility, warmth, or constructive compromise.",
        "semantic_indicators": ["let's reset", "I hear your point", "let me make it right"],
        "context_requirements": "Verify sincerity vs conditional guilt-tripping.",
        "min_evidence": 1,
        "alternative_explanations": ["Short-term conflict smoothing"],
        "severity_rules": "Healthy (severity=none).",
    },
    "deflection": {
        "definition": "Evading direct questions with humor, counter-accusations, or topic shifts.",
        "semantic_indicators": ["dodging direct plans", "answering a question with an unrelated complaint"],
        "context_requirements": "Requires 2+ instances.",
        "min_evidence": 2,
        "alternative_explanations": ["Missed earlier message in fast chat"],
        "severity_rules": "Low to moderate.",
    },
    "emotional_withdrawal": {
        "definition": "Pulling away warmth or going cold immediately after vulnerability or disagreement.",
        "semantic_indicators": ["sudden one-word replies after intimacy", "cold aloofness"],
        "context_requirements": "Check latency & surrounding fatigue/workload context.",
        "min_evidence": 2,
        "alternative_explanations": ["Exhaustion, illness, or work crunch"],
        "severity_rules": "Low to moderate.",
    },
}

TAXONOMY = {
    "manip_guilt_tripping": {
        "id": "manip_guilt_tripping",
        "category": "manipulation_patterns",
        "label": "Guilt-Tripping",
        "definition": "Leveraging personal sacrifice, emotional suffering, or the other person's reasonable choices to make them feel blameworthy.",
        "signals": [
            "Phrases like 'after everything I did for you', 'look how much you're hurting me'",
            "Emphasizing distress specifically in response to the other person asserting a normal boundary",
            "Sulking or moral posturing to force compliance",
        ],
        "not_confused_with": "Genuine emotional sadness or vulnerability ('I felt sad when plans were cancelled') without making the other person responsible for one's overall worth.",
    },
    "manip_emotional_blackmail": {
        "id": "manip_emotional_blackmail",
        "category": "manipulation_patterns",
        "label": "Emotional Blackmail",
        "definition": "Using fear, obligation, guilt, or implicit/explicit threats of harm, abandonment, or withdrawal to compel obedience.",
        "signals": [
            "'If you really loved me, you would...', 'If you go there, we are done'",
            "Threatening self-harm or catastrophic consequences if not immediately answered",
        ],
        "not_confused_with": "Calm, firm expression of a genuine dealbreaker or personal boundary communicated without coercive theatrics.",
    },
    "manip_gaslighting_reality_denial": {
        "id": "manip_gaslighting_reality_denial",
        "category": "manipulation_patterns",
        "label": "Reality Denial / Gaslighting-style Reversal",
        "definition": "Insistently denying past events, promises, or spoken words, or claiming the other person is crazy/imagining things.",
        "signals": [
            "'That never happened', 'You're crazy/paranoid', 'I never said that' when chat history shows they did",
            "Rewriting objective sequence of events to make the other person doubt their perception",
        ],
        "not_confused_with": "Honest forgetfulness or expressing a different subjective memory while acknowledging uncertainty ('I don't recall saying that, did I?').",
    },
    "manip_blame_shifting_darvo": {
        "id": "manip_blame_shifting_darvo",
        "category": "manipulation_patterns",
        "label": "Blame-Shifting / DARVO",
        "definition": "Denying responsibility, Attacking the confrontation, and Reversing Victim and Offender so the wrongdoer becomes the aggrieved party.",
        "signals": [
            "When addressed about an issue, immediately pivoting to: 'You do worse things!', 'You are attacking me by bringing this up!'",
            "Turning a simple grievance into an inquisition of the complainant",
        ],
        "not_confused_with": "Providing relevant context or mutually exploring both sides of an ongoing argument.",
    },
    "manip_playing_victim": {
        "id": "manip_playing_victim",
        "category": "manipulation_patterns",
        "label": "Playing the Victim",
        "definition": "Adopting a posture of helpless persecution to deflect accountability and elicit rescue or unearned apologies.",
        "signals": [
            "'I guess I am just a horrible person', 'Everyone always hates me', 'I can't do anything right'",
            "Dramatically escalating self-pity to force the other person to comfort them instead of addressing the issue",
        ],
        "not_confused_with": "Genuine low self-esteem or sincere remorse accompanied by an actual effort to address the mistake.",
    },
    "manip_silent_treatment_punishment": {
        "id": "manip_silent_treatment_punishment",
        "category": "manipulation_patterns",
        "label": "Punitive Silent Treatment",
        "definition": "Abruptly withdrawing communication and ignoring messages without warning as a tactic to punish, control, or induce anxiety.",
        "signals": [
            "Going cold or ignoring direct urgent questions specifically after conflict",
            "Refusing to state why or when they will resume speaking, leaving the other in prolonged suspense",
        ],
        "not_confused_with": "A communicated time-out ('I am too upset to talk constructively right now, let's speak tomorrow morning').",
    },
    "manip_love_bombing": {
        "id": "manip_love_bombing",
        "category": "manipulation_patterns",
        "label": "Love-Bombing / Overwhelming Intensity",
        "definition": "Excessive, premature displays of intense affection, flattery, or grand future promises disproportionate to the relationship length.",
        "signals": [
            "Declaring soulmates or intense dependency in early days/weeks",
            "Suffocating praise designed to fast-track intimacy and lower defenses",
        ],
        "not_confused_with": "Natural enthusiasm, warm affection, or romantic passion that develops organically over time.",
    },
    "manip_intermittent_reinforcement": {
        "id": "manip_intermittent_reinforcement",
        "category": "manipulation_patterns",
        "label": "Intermittent Reinforcement (Hot/Cold)",
        "definition": "Unpredictable alternation between intense warmth/affection and abrupt coldness/withholding, creating emotional dependency.",
        "signals": [
            "Warm and affectionate one day, completely aloof and dismissive the next without cause",
            "Breadcrumbing: offering just enough attention to keep the person hooked before disappearing again",
        ],
        "not_confused_with": "Fluctuations in availability caused by normal life stress, busy work periods, or clear communication about fatigue.",
    },
    "manip_ultimatums_threats": {
        "id": "manip_ultimatums_threats",
        "category": "manipulation_patterns",
        "label": "Ultimatums and Coercive Threats",
        "definition": "Issuing heavy all-or-nothing conditions or threats to control the partner's choices rather than negotiate.",
        "signals": [
            "'Do this now or we are breaking up', 'If you don't answer, don't ever speak to me again'",
            "Using termination as a recurring bargaining chip during trivial disputes",
        ],
        "not_confused_with": "Communicating firm personal values or long-term core incompatibilities after mature discussion.",
    },
    "manip_triangulation_isolation": {
        "id": "manip_triangulation_isolation",
        "category": "manipulation_patterns",
        "label": "Triangulation & Isolation",
        "definition": "Invoking third parties to make the partner feel insecure or attempting to alienate them from friends and family.",
        "signals": [
            "'My other friend thinks you are crazy too', 'Look who else was hitting on me today'",
            "Discouraging or resenting time spent with loved ones",
        ],
        "not_confused_with": "Seeking healthy external counsel from a mentor or sharing normal stories about third parties.",
    },
    "manip_minimizing_feelings": {
        "id": "manip_minimizing_feelings",
        "category": "manipulation_patterns",
        "label": "Minimizing Feelings / Invalidation",
        "definition": "Belittling, trivializing, or dismissing the partner's stated emotional reality as excessive or foolish.",
        "signals": [
            "'You're making a big deal out of nothing', 'You're too sensitive', 'Get over it already'",
            "Mocking an expressed emotional need",
        ],
        "not_confused_with": "Offering an alternative perspective gently after first validating that the person is hurt.",
    },
    "disrespect_contempt_insults": {
        "id": "disrespect_contempt_insults",
        "category": "disrespect_rudeness",
        "label": "Contempt, Insults & Mockery",
        "definition": "Communicating from a position of superiority using sarcasm, cynical mockery, name-calling, or sneering hostility.",
        "signals": [
            "Calling names ('idiot', 'pathetic', 'childish')",
            "Sarcastic derision, belittling intelligence, eye-rolling emojis in hostile contexts",
            "Treating the other person with disgust or disdain",
        ],
        "not_confused_with": "Lighthearted, mutually reciprocal banter or humor where both parties laugh and feel safe, OR protective scolding / tough-love accountability spoken firmly for the other person's own good (health, safety, studies, career) without humiliating intent.",
    },
    "disrespect_dismissiveness": {
        "id": "disrespect_dismissiveness",
        "category": "disrespect_rudeness",
        "label": "Dismissiveness & Disregard",
        "definition": "Ignoring important messages, brush-offs ('whatever', 'k', 'don't care'), or treating the person as an inconvenience.",
        "signals": [
            "Consistently ignoring paragraphs of thoughtful communication with one-word indifferent replies",
            "Explicit statements like 'I don't care', 'Talk to the wall'",
        ],
        "not_confused_with": "Short responses when genuinely in transit or occupied with urgent work, followed later by full engagement, OR firm direct warnings meant to protect the other person.",
    },
    "disrespect_boundary_violation": {
        "id": "disrespect_boundary_violation",
        "category": "disrespect_rudeness",
        "label": "Ignoring Expressed Boundaries",
        "definition": "Persistently continuing a behavior, topic, or contact after the other person explicitly asked them to stop.",
        "signals": [
            "Sending 10 messages after being asked 'Please give me space right now'",
            "Re-opening a sensitive topic that was agreed to be off-limits",
        ],
        "not_confused_with": "An urgent one-time practical emergency or clarifying an immediate logistical ambiguity.",
    },
    "control_monitoring_demands": {
        "id": "control_monitoring_demands",
        "category": "control_jealousy",
        "label": "Interrogation & Location/Contact Monitoring",
        "definition": "Demanding constant proof of whereabouts, interrogating about contacts, or demanding passwords/screenshots.",
        "signals": [
            "'Send live location now', 'Who are you with?', 'Screenshot your chat with them'",
            "Excessive surveillance inquiries disguised as care",
        ],
        "not_confused_with": "Normal casual sharing of plans ('Having dinner with Sara tonight! Have fun!') or safety check-ins during late travel.",
    },
    "control_unfounded_accusations": {
        "id": "control_unfounded_accusations",
        "category": "control_jealousy",
        "label": "Unfounded Accusations & Possessiveness",
        "definition": "Accusing the partner of deceit, disloyalty, or flirting without evidence, reacting with hostility to normal interactions.",
        "signals": [
            "'Why did you like their photo?', 'You are talking to someone else aren't you?'",
            "Treating normal outside friendships as an act of betrayal",
        ],
        "not_confused_with": "Addressing verified contradictions, broken promises, or actual breaches of agreed boundaries.",
    },
    "loyalty_consistency_reliability": {
        "id": "loyalty_consistency_reliability",
        "category": "loyalty_reliability",
        "label": "Consistency & Reliability",
        "definition": "Following through on promises, showing up when expected, and maintaining steady reliability over time.",
        "signals": [
            "Delivering on agreed commitments or proactively notifying if delayed",
            "Steady presence that builds predictability and emotional safety",
        ],
        "not_confused_with": "Unforeseen emergencies or unavoidable schedule changes.",
    },
    "loyalty_evasiveness_contradictions": {
        "id": "loyalty_evasiveness_contradictions",
        "category": "loyalty_reliability",
        "label": "Evasiveness, Secrecy & Contradictions",
        "definition": "Giving slippery, vague answers, hiding details, or telling conflicting stories that undermine trust.",
        "signals": [
            "Changing explanations for where they were or why they disappeared",
            "Defensive dodging when asked straightforward questions",
        ],
        "not_confused_with": "Desire for normal personal privacy regarding personal family matters or separate work details.",
    },
    "honesty_transparency": {
        "id": "honesty_transparency",
        "category": "honesty_transparency",
        "label": "Direct Honesty & Transparency",
        "definition": "Speaking the truth plainly, disclosing relevant context voluntarily, and avoiding deceit or half-truths.",
        "signals": [
            "Admitting mistakes openly before being caught",
            "Sharing feelings and facts transparently even when uncomfortable",
        ],
        "not_confused_with": "Brutal, uninvited cruelty masked as 'just being honest'.",
    },
    "support_empathy_active_listening": {
        "id": "support_empathy_active_listening",
        "category": "emotional_support",
        "label": "Empathy & Attunement",
        "definition": "Acknowledging the partner's distress with warmth, asking caring questions, and offering comfort.",
        "signals": [
            "'I'm so sorry you had such a rough day', 'How are you holding up?', 'I'm here for you'",
            "Validating their experience before jumping to solutions",
        ],
        "not_confused_with": "Toxic positivity or hollow superficial phrases without real presence.",
    },
    "support_protective_scolding": {
        "id": "support_protective_scolding",
        "category": "emotional_support",
        "label": "Protective Concern & Firm Accountability",
        "definition": "Scolding, warning, or speaking firmly to the other person for their own good (health, safety, studies, career, avoiding harm) out of genuine care.",
        "signals": [
            "Firmly calling out self-sabotage, skipped responsibilities, unsafe choices, or neglected health followed by care or practical help",
            "Stern tone ('Why didn't you eat/study/rest?') motivated by the recipient's wellbeing rather than superiority",
        ],
        "not_confused_with": "Hostile rudeness, public humiliation, name-calling to demean, or controlling surveillance disguised as care.",
    },
    "accountability_genuine_repair": {
        "id": "accountability_genuine_repair",
        "category": "accountability",
        "label": "Genuine Apology & Repair Attempts",
        "definition": "Acknowledging personal missteps without excuses, apologizing sincerely, and taking concrete steps to repair.",
        "signals": [
            "'I was wrong and I am sorry', 'I see how that hurt you, let me make it right'",
            "De-escalating conflict with humility and ownership",
        ],
        "not_confused_with": "Conditional non-apologies ('I'm sorry if you felt that way', 'agar kabhi hurt hua ho to mazrat') or empty apologies repeated without behavior change.",
    },
    "conflict_constructive_communication": {
        "id": "conflict_constructive_communication",
        "category": "conflict_style",
        "label": "Constructive Conflict & De-escalation",
        "definition": "Focusing on the specific problem rather than personal character, using 'I' statements, and seeking collaborative resolution.",
        "signals": [
            "Describing feelings and needs clearly without character attacks",
            "Listening to the other's perspective and looking for compromise",
        ],
        "not_confused_with": "Conflict avoidance or suppressing legitimate needs just to keep artificial peace.",
    },
    "manip_conditional_apology": {
        "id": "manip_conditional_apology",
        "category": "manipulation_patterns",
        "label": "Conditional / Blame-Redirecting Apology",
        "definition": "An apology that shifts blame, centers the speaker's own hurt, or deflects accountability when context shows lack of repair or repeated behavior.",
        "signals": [
            "'I'm sorry, I guess I'm always the bad person', 'Sorry if you felt hurt'",
            "Dramatic farewells paired with victimhood without addressing the specific harm",
        ],
        "not_confused_with": "Genuine sincere apologies that own the specific mistake, respect boundaries, and are followed by improved behavior.",
    },
    "manip_humiliation_as_humor": {
        "id": "manip_humiliation_as_humor",
        "category": "disrespect_rudeness",
        "label": "Humiliation Disguised as Humour",
        "definition": "Making cutting, demeaning, or embarrassing remarks toward someone and dismissing their hurt as 'just a joke' or 'too sensitive'.",
        "signals": [
            "Insulting appearance, intelligence, or vulnerabilities followed by 'it was just a joke, why are you so sensitive?'",
            "Target expresses discomfort while the speaker refuses to stop or acknowledge harm",
        ],
        "not_confused_with": "Mutually reciprocal teasing or harmless banter where both participants laugh and feel respected.",
    },
    "manip_care_as_pressure": {
        "id": "manip_care_as_pressure",
        "category": "manipulation_patterns",
        "label": "Guilt Disguised as Care or Sacrifice",
        "definition": "Framing blame-shifting, control, or emotional pressure as loving concern or selfless sacrifice ('after all I did', 'you keep making me act this way').",
        "signals": [
            "'I don't want to hurt you, but you keep making me act this way'",
            "Using past sacrifices or hurt to push the other person out of a boundary",
        ],
        "not_confused_with": "Genuine protective care for someone's health, safety, or wellbeing that still respects their autonomy and boundaries.",
    },
    "manip_double_standards": {
        "id": "manip_double_standards",
        "category": "control_jealousy",
        "label": "Double Standards in Expectations",
        "definition": "Enforcing strict availability, tone, or behavioral rules on the other person while exempting oneself from the same standard.",
        "signals": [
            "Criticizing delayed replies from the other side after routinely ignoring their messages",
            "Demanding transparency or calm tone while using hostility or secrecy oneself",
        ],
        "not_confused_with": "Explicitly agreed role differences or temporary asymmetric capacity during a communicated emergency.",
    },
    "healthy_space_communication": {
        "id": "healthy_space_communication",
        "category": "conflict_style",
        "label": "Healthy Need for Space",
        "definition": "Asking calmly for breathing room or time to focus, followed by constructive return and sustained respect.",
        "signals": [
            "'I'm overwhelmed right now, let's talk calmly tomorrow evening'",
            "Taking a stated break without insults, threats, or punitive coldness, then following up",
        ],
        "not_confused_with": "Punitive silent treatment or vanishing mid-conflict without communication.",
    },
    "words_actions_contradiction": {
        "id": "words_actions_contradiction",
        "category": "loyalty_reliability",
        "label": "Words vs Actions Contradiction",
        "definition": "Repeated gap between stated apologies, promises, or care claims and subsequent actions in the conversation.",
        "signals": [
            "Promising change or apologizing, then repeating the exact behavior shortly after",
            "Claiming deep care while repeatedly violating explicitly stated boundaries",
        ],
        "not_confused_with": "An isolated slip followed by genuine effort and noticeable long-term change.",
    },
}

TRAIT_CATEGORIES = [
    "manipulation_patterns",
    "disrespect_rudeness",
    "control_jealousy",
    "loyalty_reliability",
    "honesty_transparency",
    "emotional_support",
    "accountability",
    "conflict_style",
]

PROTECTIVE_TOPIC_KEYWORDS = (
    "exam", "exams", "study", "studying", "class", "assignment", "paper", "test",
    "health", "doctor", "medicine", "meds", "sleep", "sleepy", "eat", "meal", "khana", "soja",
    "drive", "safe", "safety", "helmet", "seatbelt", "care", "wellbeing", "fever",
    "rest", "water", "hydrated", "career", "interview", "deadline", "parhai", "parho",
    "tabiyat", "dawai", "neend", "bimar", "khayal", "fiker", "fikar", "worried about your",
)

PROTECTIVE_INTENT_KEYWORDS = (
    "protective", "tough love", "tough-love", "for your own good", "care about you",
    "worried about you", "worried about your", "looking out for", "because i care",
    "telling you this because", "concern", "wellbeing", "healthy habit",
)

HUMILIATION_KEYWORDS = (
    "worthless", "pathetic", "loser", "hate you", "disgusting", "trash", "piece of", "idiot", "moron",
)

DRAMA_NON_APOLOGY_RE = re.compile(
    r"(?:agr|agar|if)\b.{0,45}\b(?:hurt|mazrat|maaf|sorry|galti)"
    r"|(?:dil sy mazrat|dil se mazrat|maaf kr dena|maaf kar dena|khush raho|kbe disturb|kabhi tang|ab nahi bol|ab nii disturb)"
    r"|sorry if you felt"
    r"|i guess i'?m always the (?:bad person|villain|problem)",
    re.IGNORECASE,
)

GENUINE_OWNERSHIP_RE = re.compile(
    r"\b(?:i was wrong|my mistake|my fault|meri galti|i shouldn'?t have|i see how that hurt|you'?re right|let me fix|won'?t do that again|took it too far)\b",
    re.IGNORECASE,
)

BLAME_REVERSAL_OR_VICTIM_RE = re.compile(
    r"\b(?:always the bad person|always my fault|you made me|you keep making me|after everything i|you'?re too sensitive|so sensitive|just a joke|majak tha|mazak tha|"
    r"tumhari galti|sab tumhari galti|overreact|khud hi|meri koi galti|ab nii disturb|ab nahi bol)\b",
    re.IGNORECASE,
)

BANTER_LAUGH_RE = re.compile(r"\b(?:haha+|lmao+|lol+|jk|just kidding)\b|[😂🤣😜😝]", re.IGNORECASE)
DISTRESS_RESPONSE_RE = re.compile(r"\b(?:hurt|not funny|bura laga|stop|please don'?t|demeaning|embarrass|upset|mean|unfair)\b", re.IGNORECASE)


def is_drama_non_apology(text: str) -> bool:
    return bool(DRAMA_NON_APOLOGY_RE.search(text or ""))


def evaluate_apology_in_context(
    quote: str,
    *,
    context_before: list[str] | None = None,
    context_after: list[str] | None = None,
    subsequent_improved: bool = False,
    repeated_offense: bool = False,
) -> tuple[str, str]:
    """Evaluates whether an apology is genuine repair or conditional guilt-tripping from surrounding context.

    Never automatically flags conditional/farewell phrasing as manipulation without checking
    accountability, subsequent behavior, and blame/martyr signals.
    Returns (classification_id, rationale).
    """
    q = quote or ""
    after_blob = " ".join(context_after or [])
    before_blob = " ".join(context_before or [])
    has_ownership = bool(GENUINE_OWNERSHIP_RE.search(q)) or bool(GENUINE_OWNERSHIP_RE.search(after_blob))
    has_blame_shift = bool(BLAME_REVERSAL_OR_VICTIM_RE.search(q))
    has_conditional_phrasing = is_drama_non_apology(q)

    # Genuine repair: clear ownership or genuine follow-through improvement without blame reversal
    if (has_ownership or subsequent_improved) and not has_blame_shift and not repeated_offense:
        return (
            "accountability_genuine_repair",
            "Shows specific accountability or improved follow-through in context rather than deflecting blame.",
        )

    # Conditional/martyr non-apology only when paired with blame reversal, repeated violation, or victim deflection
    after_has_blame = bool(BLAME_REVERSAL_OR_VICTIM_RE.search(after_blob))
    if (
        has_blame_shift
        or (has_conditional_phrasing and (repeated_offense or after_has_blame))
        or (
            has_conditional_phrasing
            and not has_ownership
            and not subsequent_improved
            and ("hurt" in before_blob.lower() or "bura laga" in before_blob.lower() or "goodbye" in after_blob.lower() or "always" in q.lower())
        )
    ):
        return (
            "manip_conditional_apology",
            "Conditional or self-pitying apology redirects focus toward the speaker's distress or repeats without accountability.",
        )

    return (
        "accountability_genuine_repair",
        "Context lacks repeated violation or clear blame reversal; treated fairly as a repair attempt unless contradicted later.",
    )


def is_protective_concern(
    quote: str,
    tone: str = "",
    reason_behind_behavior: str = "",
    behavior_id: str = "",
) -> bool:
    if behavior_id in ("support_protective_scolding", "protective_concern_or_tough_love"):
        return True
    combined = f"{quote} {tone} {reason_behind_behavior}".lower()
    if any(bad in combined for bad in HUMILIATION_KEYWORDS):
        return False
    has_intent = any(k in combined for k in PROTECTIVE_INTENT_KEYWORDS)
    has_topic = any(k in combined for k in PROTECTIVE_TOPIC_KEYWORDS)
    tone_lower = (tone or "").lower()
    has_care_tone = any(t in tone_lower for t in ("caring", "protective", "firm concern", "reassuring"))
    if has_intent and (has_topic or "care" in combined or "safety" in combined or "health" in combined):
        return True
    if has_care_tone and has_topic:
        return True
    if has_topic and any(p in combined for p in ("why didn't you", "don't drive", "please don't", "take care of", "kyun nahi", "skip")):
        return True
    return False


def normalize_behavior_id(
    behavior_id: str,
    quote: str,
    tone: str = "",
    reason_behind_behavior: str = "",
    *,
    context_before: list[str] | None = None,
    context_after: list[str] | None = None,
    subsequent_improved: bool = False,
    repeated_offense: bool = False,
) -> str:
    if is_protective_concern(quote, tone, reason_behind_behavior, behavior_id):
        # Verify it is not coercion/sacrifice leverage disguised as care
        if not any(p in (quote or "").lower() for p in ("you keep making me", "after everything i", "if you loved me")):
            return "support_protective_scolding"
    if behavior_id in ("accountability_genuine_repair", "manip_conditional_apology"):
        cls, _ = evaluate_apology_in_context(
            quote,
            context_before=context_before,
            context_after=context_after,
            subsequent_improved=subsequent_improved,
            repeated_offense=repeated_offense,
        )
        return cls
    if behavior_id == "manip_humiliation_as_humor":
        after_blob = " ".join(context_after or [])
        if BANTER_LAUGH_RE.search(after_blob) and not DISTRESS_RESPONSE_RE.search(after_blob):
            return "support_empathy_active_listening"
    return behavior_id


def classify_episode_type(
    behavior_id: str,
    quote: str = "",
    tone: str = "",
    reason: str = "",
) -> str:
    norm_id = normalize_behavior_id(behavior_id, quote, tone, reason)
    mapping = {
        "support_protective_scolding": "protective_concern",
        "protective_concern_or_tough_love": "protective_concern",
        "support_empathy_active_listening": "reassurance_support",
        "accountability_genuine_repair": "repair_attempt",
        "loyalty_consistency_reliability": "reciprocal_effort",
        "honesty_transparency": "reciprocal_effort",
        "conflict_constructive_communication": "boundary_setting",
        "healthy_space_communication": "boundary_setting",
        "manip_blame_shifting_darvo": "blame_shifting",
        "manip_silent_treatment_punishment": "emotional_withdrawal",
        "manip_intermittent_reinforcement": "emotional_withdrawal",
        "manip_minimizing_feelings": "invalidation",
        "manip_guilt_tripping": "guilt_induction",
        "manip_conditional_apology": "guilt_induction",
        "manip_care_as_pressure": "guilt_induction",
        "manip_playing_victim": "guilt_induction",
        "manip_emotional_blackmail": "controlling_coercion",
        "manip_ultimatums_threats": "controlling_coercion",
        "control_monitoring_demands": "controlling_coercion",
        "control_unfounded_accusations": "controlling_coercion",
        "manip_double_standards": "controlling_coercion",
        "disrespect_contempt_insults": "conflict_escalation",
        "manip_humiliation_as_humor": "conflict_escalation",
        "disrespect_dismissiveness": "emotional_withdrawal",
        "disrespect_boundary_violation": "boundary_violation",
        "words_actions_contradiction": "words_actions_mismatch",
    }
    return mapping.get(norm_id, "general_interaction")


def extract_tones_and_behaviors(
    *,
    behavior_id: str,
    tone: str = "",
    quote: str = "",
    reason: str = "",
    existing_tones: list[str] | None = None,
    existing_behaviors: list[str] | None = None,
) -> tuple[list[str], list[str]]:
    norm_id = normalize_behavior_id(behavior_id, quote, tone, reason)
    tones = [t.strip().lower() for t in (existing_tones or []) if t.strip().lower() in TONE_LABELS]
    behaviors = [b.strip().lower() for b in (existing_behaviors or []) if b.strip().lower() in BEHAVIOR_LABELS]

    tone_text = f"{tone} {reason}".lower()
    if not tones:
        if norm_id == "support_protective_scolding":
            tones.extend(["protective", "supportive"])
        elif "sarcas" in tone_text:
            tones.append("sarcastic")
        elif "playful" in tone_text or "banter" in tone_text:
            tones.append("playful")
        elif "apolog" in tone_text or "sorry" in tone_text:
            tones.append("apologetic")
        elif "defens" in tone_text:
            tones.append("defensive")
        elif "contempt" in tone_text:
            tones.append("contemptuous")
        elif "dismiss" in tone_text:
            tones.append("dismissive")
        elif "frustrat" in tone_text:
            tones.append("frustrated")
        elif "anx" in tone_text or "worr" in tone_text:
            tones.append("anxious")
        elif "warm" in tone_text or "caring" in tone_text or "empath" in tone_text:
            tones.extend(["supportive", "reassuring"])
        else:
            tones.append("neutral")

    behavior_map = {
        "support_protective_scolding": ["emotional_support", "reassurance"],
        "support_empathy_active_listening": ["emotional_support", "active_listening"],
        "accountability_genuine_repair": ["accountability", "repair_attempts"],
        "loyalty_consistency_reliability": ["reciprocity"],
        "honesty_transparency": ["accountability"],
        "conflict_constructive_communication": ["boundary_setting", "repair_attempts"],
        "healthy_space_communication": ["boundary_setting"],
        "manip_blame_shifting_darvo": ["blame_shifting", "deflection"],
        "manip_guilt_tripping": ["guilt_induction"],
        "manip_conditional_apology": ["guilt_induction", "deflection"],
        "manip_care_as_pressure": ["guilt_induction", "controlling_behavior"],
        "manip_playing_victim": ["guilt_induction", "deflection"],
        "manip_silent_treatment_punishment": ["stonewalling", "emotional_withdrawal"],
        "manip_intermittent_reinforcement": ["emotional_withdrawal", "avoidance"],
        "manip_minimizing_feelings": ["invalidation"],
        "manip_humiliation_as_humor": ["invalidation"],
        "manip_double_standards": ["controlling_behavior"],
        "manip_emotional_blackmail": ["controlling_behavior", "guilt_induction"],
        "manip_ultimatums_threats": ["threatening_behavior", "controlling_behavior"],
        "control_monitoring_demands": ["controlling_behavior"],
        "disrespect_dismissiveness": ["avoidance", "invalidation"],
        "disrespect_boundary_violation": ["controlling_behavior"],
        "words_actions_contradiction": ["avoidance", "blame_shifting"],
    }
    if not behaviors:
        behaviors = list(behavior_map.get(norm_id, []))

    return list(dict.fromkeys(tones)), list(dict.fromkeys(behaviors))


def get_taxonomy_prompt_text() -> str:
    """Formats taxonomy into compact guidance for prompt injection."""
    lines = []
    for b_id, item in TAXONOMY.items():
        lines.append(f"- ID: {b_id} ({item['label']}) [Category: {item['category']}]")
        lines.append(f"  Def: {item['definition']}")
        lines.append(f"  Signals: {'; '.join(item['signals'][:2])}")
        lines.append(f"  Not to be confused with: {item['not_confused_with']}")
    return "\n".join(lines)
