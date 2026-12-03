package com.untangle.app.domain.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class RelationshipLens(
    val id: String,
    val label: String,
    val shortLabel: String = label,
    val emoji: String = "💜",
    val description: String = "",
    @SerialName("focus_areas") val focusAreas: List<String> = emptyList(),
    @SerialName("insight_section_name") val insightSectionName: String = "",
    @SerialName("system_guidance") val systemGuidance: String = ""
)

object DefaultLenses {
    val ALL: List<RelationshipLens> = listOf(
        RelationshipLens(
            id = "situationship",
            label = "Situationship",
            shortLabel = "Situationship",
            emoji = "🫠",
            description = "Examines mixed signals, breadcrumbing, hot/cold cycles, commitment avoidance, and effort reciprocity.",
            focusAreas = listOf(
                "Mixed signals & contradictory statements",
                "Breadcrumbing & intermittent attention",
                "Commitment avoidance & dodging future talk",
                "Initiation & effort reciprocity"
            ),
            insightSectionName = "Situationship Clarity & Reciprocity Check"
        ),
        RelationshipLens(
            id = "dating",
            label = "Dating / Partner",
            shortLabel = "Dating",
            emoji = "💘",
            description = "Focuses on developing trust, boundary respect, pressure, ultimatums, emotional support, and shared effort.",
            focusAreas = listOf(
                "Boundary respect & response to 'no'",
                "Consistency between words and actions",
                "Emotional support during stress",
                "Healthy conflict vs guilt-tripping"
            ),
            insightSectionName = "Dating Compatibility & Boundary Alignment Check"
        ),
        RelationshipLens(
            id = "spouses",
            label = "Spouses (Husband/Wife)",
            shortLabel = "Spouses",
            emoji = "💍",
            description = "Analyzes marital respect vs contempt, criticism, defensiveness, stonewalling, trust, family balance, and repair attempts.",
            focusAreas = listOf(
                "Respect vs contempt & mockery",
                "Defensiveness & blame reversal",
                "Repair attempts & genuine apologies",
                "Household, parenting & family balance"
            ),
            insightSectionName = "Marriage Respect, Trust & Partnership Check"
        ),
        RelationshipLens(
            id = "ex",
            label = "Ex-Partners",
            shortLabel = "Ex",
            emoji = "🧩",
            description = "Assesses post-breakup boundary enforcement, closure dynamics, lingering control, guilt, and logistical clarity.",
            focusAreas = listOf(
                "Post-breakup boundary respect",
                "Closure games & breadcrumbing",
                "Guilt-tripping or hovering check-ins",
                "Practical vs emotional entanglement"
            ),
            insightSectionName = "Post-Breakup Boundaries & Closure Check"
        ),
        RelationshipLens(
            id = "friends",
            label = "Friends",
            shortLabel = "Friends",
            emoji = "🤝",
            description = "Examines friendship reciprocity, loyalty, support during hardships, gossip/triangulation, and fairness.",
            focusAreas = listOf(
                "Two-way effort & reciprocity",
                "Loyalty vs talking behind back",
                "Support during crises vs favor-only reachouts",
                "Respecting time & life choices"
            ),
            insightSectionName = "Friendship Reciprocity & Mutual Loyalty Check"
        ),
        RelationshipLens(
            id = "family",
            label = "Family (Parent / Sibling)",
            shortLabel = "Family",
            emoji = "🏡",
            description = "Examines generational dynamics, guilt-tripping, emotional obligation, protective care vs boundary crossing, and respect.",
            focusAreas = listOf(
                "Protective tough-love concern vs toxic guilt",
                "Emotional obligation & autonomy",
                "Boundary respect for adult choices",
                "Triangulation or favoritism"
            ),
            insightSectionName = "Family Boundaries & Autonomy Check"
        ),
        RelationshipLens(
            id = "colleagues",
            label = "Colleagues / Work",
            shortLabel = "Colleagues",
            emoji = "💼",
            description = "Assesses professional respect, credit-taking, workplace pressure, task accountability, and boundary clarity.",
            focusAreas = listOf(
                "Professional respect vs passive-aggression",
                "Accountability & credit-taking",
                "Off-hours pressure & workload boundaries",
                "Commitment follow-through"
            ),
            insightSectionName = "Professional Boundaries & Workplace Accountability Check"
        ),
        RelationshipLens(
            id = "other",
            label = "Other Relationship",
            shortLabel = "Other",
            emoji = "✨",
            description = "General behavioral evaluation of respect, clarity, reciprocity, and healthy communication.",
            focusAreas = listOf(
                "Communication respect & courtesy",
                "Clarity of intentions & honesty",
                "Reciprocity & reliability",
                "Healthy conflict handling"
            ),
            insightSectionName = "Communication & Interpersonal Dynamics Check"
        )
    )

    private val ALIASES = mapOf(
        "partner" to "dating",
        "dating/partner" to "dating",
        "husband/wife" to "spouses",
        "husband-wife" to "spouses",
        "spouse" to "spouses",
        "parent-child" to "family",
        "siblings" to "family",
        "friend" to "friends",
        "colleague" to "colleagues",
        "work" to "colleagues"
    )

    fun resolve(idOrLabel: String): RelationshipLens {
        val norm = idOrLabel.lowercase().trim()
        val key = ALIASES[norm] ?: norm
        return ALL.firstOrNull { it.id == key } ?: ALL.last()
    }
}
