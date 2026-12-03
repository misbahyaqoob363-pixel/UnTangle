"""Relationship Lenses Configuration
Defines relationship types and their specialized behavioral lenses.
"""

LENSES = {
    "situationship": {
        "id": "situationship",
        "label": "Situationship",
        "description": "Examines mixed signals, breadcrumbing, hot/cold cycles, commitment avoidance, and effort reciprocity.",
        "focus_areas": [
            "mixed signals and contradictory statements",
            "breadcrumbing (intermittent small gestures without real commitment)",
            "ghosting and abrupt disappearing followed by reappearance without explanation",
            "love-bombing followed by emotional withdrawal",
            "commitment avoidance and dodging future talk",
            "effort and initiation reciprocity (who reaches out first, who drives plans)",
            "emotional availability vs keeping the other person 'on hold'",
            "exclusivity ambiguity and evasion of clear definitions"
        ],
        "insight_section_name": "Situationship Clarity & Reciprocity Check",
        "system_guidance": (
            "Pay close attention to whether one person provides emotional connection intermittently "
            "to retain access without offering exclusivity or commitment. Differentiate between healthy casual "
            "boundary setting and deliberate breadcrumbing / emotional stalling."
        )
    },
    "spouses": {
        "id": "spouses",
        "label": "Spouses (Husband/Wife)",
        "description": "Analyzes marital respect vs contempt, criticism, defensiveness, stonewalling, trust, family/in-law balance, and repair attempts.",
        "focus_areas": [
            "respect vs contempt (mockery, eye-rolling tone, insults, condescension)",
            "criticism (attacking character) vs constructive complaints (specific actions)",
            "defensiveness and blame reversal",
            "stonewalling vs communicated cooling-off breaks",
            "trust, transparency, and secrecy",
            "jealousy and control over decisions or finances",
            "in-law and extended family involvement / interference",
            "household and parenting responsibility balance",
            "repair attempts and genuine apologies after friction",
            "emotional neglect or chronic dismissal"
        ],
        "insight_section_name": "Marriage Respect, Trust & Partnership Check",
        "system_guidance": (
            "Evaluate Gottman's Four Horsemen (Criticism, Contempt, Defensiveness, Stonewalling). "
            "A healthy break during heated conflict is NOT stonewalling if communication is maintained. "
            "Assess repair attempts: does either spouse attempt de-escalation, and does the partner accept or reject it?"
        )
    },
    "dating": {
        "id": "dating",
        "label": "Dating / Partner",
        "description": "Focuses on developing trust, boundary respect, pressure, ultimatums, emotional support, and shared effort.",
        "focus_areas": [
            "boundary respect and response to 'no'",
            "pressure, rushing intimacy, or ultimatums",
            "reciprocity of effort, date planning, and emotional sharing",
            "honesty, consistency between words and actions",
            "healthy conflict resolution vs emotional guilt-tripping",
            "support during stressful personal moments"
        ],
        "insight_section_name": "Dating Compatibility & Boundary Alignment Check",
        "system_guidance": (
            "Evaluate whether both partners treat each other with mutual respect. Look for signs of boundary testing "
            "or rushing commitments under emotional pressure."
        )
    },
    "ex": {
        "id": "ex",
        "label": "Ex-Partners",
        "description": "Assesses post-breakup boundary enforcement, closure dynamics, lingering control, guilt, and co-parenting or logistical clarity.",
        "focus_areas": [
            "boundary pushing and refusal to accept breakup boundaries",
            "re-opening closed emotional wounds or guilt-tripping",
            "closure games, breadcrumbing back into ambiguity",
            "hovering / intermittent check-ins to disrupt moving on",
            "logistical clarity vs emotional manipulation if co-parenting or dividing shared assets"
        ],
        "insight_section_name": "Post-Breakup Boundaries & Closure Check",
        "system_guidance": (
            "Focus on whether boundaries are respected or continually breached. Distinguish between necessary "
            "practical coordination and emotional manipulation to pull the ex back into old cycles."
        )
    },
    "friends": {
        "id": "friends",
        "label": "Friends",
        "description": "Examines friendship reciprocity, loyalty, support during hardships, gossip/triangulation, and fairness.",
        "focus_areas": [
            "reciprocity (is communication a two-way street?)",
            "loyalty and defending the friend vs talking behind their back",
            "support during crises or only reaching out when needing favors",
            "jealousy, competitive behavior, or belittling accomplishments",
            "respecting time boundaries and personal choices"
        ],
        "insight_section_name": "Friendship Reciprocity & Mutual Loyalty Check",
        "system_guidance": (
            "Analyze whether the relationship is balanced or transactional (one person vents/takes favors while "
            "disappearing when the other needs help)."
        )
    },
    "family": {
        "id": "family",
        "label": "Family (Parent-Child / Siblings)",
        "description": "Examines generational dynamics, guilt-tripping, emotional obligation, boundary crossing, and respect.",
        "focus_areas": [
            "guilt-tripping using duty, sacrifice, or filial obligation",
            "emotional blackmail ('if you loved me you would...')",
            "boundary violations into personal adult choices",
            "favoritism or triangulation between family members",
            "control over life choices vs loving counsel",
            "respect for autonomy vs infantilization"
        ],
        "insight_section_name": "Family Boundaries & Autonomy Check",
        "system_guidance": (
            "Distinguish between legitimate family concern and toxic guilt-tripping or emotional blackmail. "
            "Notice boundary pushback and whether parental or sibling communication respects adult agency."
        )
    },
    "colleagues": {
        "id": "colleagues",
        "label": "Colleagues / Work",
        "description": "Assesses professional respect, credit-taking, workplace pressure, task accountability, and boundary clarity.",
        "focus_areas": [
            "professional respect vs passive-aggressive dismissiveness",
            "credit-taking or shifting blame for work issues",
            "unreasonable late-night pressure or off-hours demands",
            "clarity of commitments and follow-through",
            "appropriate professional boundary maintenance"
        ],
        "insight_section_name": "Professional Boundaries & Workplace Accountability Check",
        "system_guidance": (
            "Focus on workplace respect, accountability for shared tasks, and boundary maintenance. Distinguish "
            "urgent work coordination from unfair delegation or blame-shifting."
        )
    },
    "other": {
        "id": "other",
        "label": "Other Relationship",
        "description": "General behavioral evaluation of respect, clarity, reciprocity, and healthy communication.",
        "focus_areas": [
            "general communication respect and courtesy",
            "clarity of intentions and honesty",
            "reciprocity and reliability",
            "boundary observance and healthy conflict handling"
        ],
        "insight_section_name": "Communication & Interpersonal Dynamics Check",
        "system_guidance": (
            "Apply general interpersonal health standards with focus on observable communication evidence."
        )
    }
}

def get_lens(rel_type: str) -> dict:
    normalized = rel_type.lower().strip()
    # Handle aliases
    aliases = {
        "partner": "dating",
        "dating/partner": "dating",
        "husband/wife": "spouses",
        "husband-wife": "spouses",
        "spouse": "spouses",
        "parent-child": "family",
        "siblings": "family",
        "friend": "friends",
        "colleague": "colleagues",
        "work": "colleagues"
    }
    key = aliases.get(normalized, normalized)
    return LENSES.get(key, LENSES["other"])
