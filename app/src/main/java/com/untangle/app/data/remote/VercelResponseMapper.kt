package com.untangle.app.data.remote

import com.untangle.app.domain.model.ActionPlanV2
import com.untangle.app.domain.model.DeterministicStats
import com.untangle.app.domain.model.LensAlignmentNotice
import com.untangle.app.domain.model.LensInsightItem
import com.untangle.app.domain.model.PersonProfileV2
import com.untangle.app.domain.model.RelationshipDynamics
import com.untangle.app.domain.model.RelationshipLens
import com.untangle.app.domain.model.Report
import com.untangle.app.domain.model.RiskScreen
import com.untangle.app.domain.model.TopPattern
import com.untangle.app.domain.model.TraitEvaluation
import com.untangle.app.domain.model.VerifiedEvidence
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.Instant
import java.util.UUID

object VercelResponseMapper {

    fun parseLenses(raw: JsonElement): List<RelationshipLens> {
        val arr: JsonArray = when (raw) {
            is JsonObject -> raw["lenses"]?.jsonArray ?: return emptyList()
            is JsonArray -> raw
            else -> return emptyList()
        }
        return arr.mapNotNull { item ->
            val obj = item as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id")
            if (id.isBlank()) return@mapNotNull null
            RelationshipLens(
                id = id,
                label = obj.str("label").ifBlank { id.replaceFirstChar { it.uppercase() } },
                description = obj.str("description")
            )
        }
    }

    fun mapAnalyzeResponseToReport(
        root: JsonObject,
        personA: String,
        personB: String,
        lensId: String,
        localStats: DeterministicStats
    ): Pair<String, Report> {
        val analysis = root.obj("analysis") ?: JsonObject(emptyMap())
        val convSum = root.obj("conversation_summary") ?: JsonObject(emptyMap())
        val lensFit = root.obj("lens_fit") ?: JsonObject(emptyMap())
        val safety = root.obj("safety") ?: JsonObject(emptyMap())
        val metrics = root.obj("metrics") ?: JsonObject(emptyMap())
        val verbal = root.obj("verbal_behavior") ?: JsonObject(emptyMap())

        val peopleObj = root.obj("people")
        val resolvedA = peopleObj?.str("A")?.ifBlank { personA } ?: personA
        val resolvedB = peopleObj?.str("B")?.ifBlank { personB } ?: personB
        val resolvedLens = root.str("lens").ifBlank { lensId }

        val healthScore = (root.intOrNull("health_score")
            ?: analysis.intOrNull("relationship_health_score")
            ?: 70).coerceIn(0, 100)

        val headline = analysis.str("executive_summary")
            .ifBlank { analysis.str("headline_verdict") }
            .ifBlank { convSum.str("overview") }
            .ifBlank { root.str("health_label") }

        val dims = analysis.obj("dimensions") ?: JsonObject(emptyMap())
        val flagsArr = analysis.arr("behavioral_flags")
        val vbFindings = verbal.arr("findings")

        // Map flags + verbal behavior findings into TopPatterns so FlagsAndToneScreen & MessageReceiptsScreen show full parity
        val patternsA = mutableListOf<TopPattern>()
        val patternsB = mutableListOf<TopPattern>()
        val greenA = mutableListOf<String>()
        val greenB = mutableListOf<String>()
        val redA = mutableListOf<String>()
        val redB = mutableListOf<String>()

        flagsArr.forEach { el ->
            val f = el as? JsonObject ?: return@forEach
            val priority = f.str("priority").uppercase()
            val name = f.str("flag_name").ifBlank { f.str("category_name") }.ifBlank { "Behavioral Pattern" }
            val summary = f.str("summary").ifBlank { f.str("specific_manifestation") }
            val obs = f.str("observed_person").uppercase()
            val evList = f.arr("evidence").mapNotNull { evEl ->
                val ev = evEl as? JsonObject ?: return@mapNotNull null
                val quote = ev.str("exact_quote").ifBlank { ev.str("quote") }
                if (quote.isBlank()) return@mapNotNull null
                VerifiedEvidence(
                    messageIndex = ev.intOrNull("msg_id") ?: 0,
                    speaker = if (obs == "B") resolvedB else resolvedA,
                    quote = quote,
                    contextNote = summary,
                    whyItMatters = summary
                )
            }
            val behaviorId = when (priority) {
                "HEALTHY" -> "support_empathy_active_listening"
                "P0" -> "manip_emotional_blackmail"
                "P1" -> "control_monitoring_demands"
                "P2" -> "manip_guilt_tripping"
                else -> "disrespect_dismissiveness"
            }
            val tp = TopPattern(
                behaviorLabel = name,
                behaviorId = behaviorId,
                count = evList.size.coerceAtLeast(1),
                evidence = evList
            )
            if (obs == "B") {
                patternsB += tp
                if (priority == "HEALTHY") greenB += "$name: $summary" else redB += "$name: $summary"
            } else {
                patternsA += tp
                if (priority == "HEALTHY") greenA += "$name: $summary" else redA += "$name: $summary"
            }
        }

        vbFindings.forEach { el ->
            val f = el as? JsonObject ?: return@forEach
            val pid = f.str("participant_id").uppercase()
            val cls = f.str("primary_classification").ifBlank { "evaluated_statement" }
            val isAbuse = f.boolOrNull("is_interpersonal_abuse") ?: false
            val reasoning = f.str("reasoning").ifBlank { f.str("user_facing_finding") }.ifBlank { f.str("summary") }
            val purpose = f.obj("purpose_assessment")
            val reasonBehind = purpose?.str("interpretation").orEmpty()
                .ifBlank { purpose?.str("statement").orEmpty() }
                .ifBlank { reasoning }
            val speakerName = if (pid == "B") resolvedB else resolvedA
            val evList = f.arr("evidence").mapNotNull { evEl ->
                val ev = evEl as? JsonObject ?: return@mapNotNull null
                val quote = ev.str("exact_quote").ifBlank { ev.str("quote") }
                if (quote.isBlank()) return@mapNotNull null
                VerifiedEvidence(
                    messageIndex = ev.intOrNull("message_id") ?: 0,
                    speaker = speakerName,
                    quote = quote,
                    contextNote = f.str("context_summary"),
                    tone = if (isAbuse) "hostile / aggressive" else if (cls.contains("protective")) "caring / protective" else "playful / benign",
                    reasonBehindBehavior = reasonBehind,
                    whyItMatters = reasoning,
                    innocentAlternative = f.arr("alternative_explanations").firstOrNull()?.jsonPrimitive?.contentOrNull.orEmpty()
                )
            }
            val behaviorId = when {
                cls.contains("protective") -> "support_protective_scolding"
                isAbuse -> "disrespect_contempt_insults"
                else -> "support_empathy_active_listening"
            }
            val tp = TopPattern(
                behaviorLabel = cls.replace('_', ' ').replaceFirstChar { it.uppercase() },
                behaviorId = behaviorId,
                count = evList.size.coerceAtLeast(1),
                evidence = evList
            )
            if (pid == "B") patternsB += tp else patternsA += tp
        }

        val traitsA = mapTraits(dims, "A")
        val traitsB = mapTraits(dims, "B")

        val profiles = analysis.obj("profile_summaries")
        val profAObj = profiles?.obj("A")
        val profBObj = profiles?.obj("B")
        val commStyleA = profAObj?.str("communication_style").orEmpty().ifBlank { analysis.str("communication_style_a") }
        val commStyleB = profBObj?.str("communication_style").orEmpty().ifBlank { analysis.str("communication_style_b") }

        val actObj = analysis.obj("action_plan") ?: JsonObject(emptyMap())
        val actA = actObj.strList("A").ifEmpty { actObj.strList("person_a") }
        val actB = actObj.strList("B").ifEmpty { actObj.strList("person_b") }
        val actTogether = actObj.strList("during_arguments") + actObj.strList("when_someone_is_upset")

        val strengthsList = analysis.strList("strengths")
        val challengesList = analysis.strList("challenges")
        val lensDiffs = analysis.arr("lens_differentiators").mapIndexedNotNull { idx, el ->
            val text = when (el) {
                is JsonPrimitive -> el.contentOrNull.orEmpty()
                is JsonObject -> el.str("differentiator").ifBlank { el.str("observation") }.ifBlank { el.str("text") }
                else -> ""
            }
            if (text.isBlank()) null else LensInsightItem(title = "Lens Insight ${idx + 1}", observation = text)
        }

        val mPeople = metrics.obj("people")
        val mA = mPeople?.obj("A")
        val mB = mPeople?.obj("B")
        val mergedStats = localStats.copy(
            shareA = mA?.doubleOrNull("message_share_pct") ?: localStats.shareA,
            shareB = mB?.doubleOrNull("message_share_pct") ?: localStats.shareB,
            initiationA = mA?.doubleOrNull("initiation_share_pct") ?: localStats.initiationA,
            initiationB = mB?.doubleOrNull("initiation_share_pct") ?: localStats.initiationB,
            medianReplyDelayA = mA?.doubleOrNull("median_reply_minutes") ?: localStats.medianReplyDelayA,
            medianReplyDelayB = mB?.doubleOrNull("median_reply_minutes") ?: localStats.medianReplyDelayB,
            doubleTextA = mA?.intOrNull("double_text_count") ?: localStats.doubleTextA,
            doubleTextB = mB?.intOrNull("double_text_count") ?: localStats.doubleTextB,
            unansweredRateA = mA?.doubleOrNull("left_unanswered_share_pct") ?: localStats.unansweredRateA,
            unansweredRateB = mB?.doubleOrNull("left_unanswered_share_pct") ?: localStats.unansweredRateB
        )

        val fitScore = lensFit.intOrNull("score") ?: 100
        val isFit = lensFit.boolOrNull("is_fit") ?: true
        val alignmentNotice = if (!isFit && fitScore < 60) {
            LensAlignmentNotice(
                score = fitScore,
                isFit = false,
                suggestedLens = lensFit.str("suggested_lens").ifBlank { "other" },
                rationale = lensFit.str("rationale")
            )
        } else null

        val safetyTriggered = safety.boolOrNull("triggered") ?: false
        val riskLevel = if (safetyTriggered) "high" else if (redA.size + redB.size >= 3) "moderate" else "low"

        val report = Report(
            relationshipType = resolvedLens,
            lensUsed = resolvedLens.replaceFirstChar { it.uppercase() },
            headlineVerdict = headline,
            personAProfile = PersonProfileV2(
                name = resolvedA,
                traitEvaluations = traitsA,
                topPatterns = patternsA,
                greenFlags = if (greenA.isNotEmpty()) greenA else strengthsList.take(2),
                redFlags = redA,
                communicationStyle = commStyleA
            ),
            personBProfile = PersonProfileV2(
                name = resolvedB,
                traitEvaluations = traitsB,
                topPatterns = patternsB,
                greenFlags = greenB,
                redFlags = redB,
                communicationStyle = commStyleB
            ),
            dynamics = RelationshipDynamics(
                initiationDynamic = analysis.str("reciprocal_balance").ifBlank { "Initiation share: $resolvedA ${mergedStats.initiationA.toInt()}% vs $resolvedB ${mergedStats.initiationB.toInt()}%." },
                pursueWithdrawDynamic = analysis.str("conflict_dynamic"),
                effortAndPowerBalance = analysis.str("development_area").ifBlank { root.str("health_label") },
                escalationCycle = analysis.str("conflict_dynamic")
            ),
            stats = mergedStats,
            lensInsights = lensDiffs,
            riskScreen = RiskScreen(
                level = riskLevel,
                safetyNotice = analysis.str("safety_note")
            ),
            actionPlan = ActionPlanV2(
                personA = actA,
                personB = actB,
                together = actTogether.distinct()
            ),
            summary = headline,
            assessment = analysis.str("development_area"),
            challenges = challengesList,
            overallIndicativeScore = healthScore,
            lensAlignment = alignmentNotice,
            isOfflinePreview = false
        )

        val id = root.str("id").ifBlank { "vercel-${UUID.randomUUID()}" }
        return id to report
    }

    fun buildVercelAnalysisContext(
        report: Report,
        personA: String,
        personB: String,
        lensId: String
    ): JsonObject = buildJsonObject {
        put("lens", lensId)
        put("people", buildJsonObject {
            put("A", personA)
            put("B", personB)
        })
        put("health_score", report.overallIndicativeScore)
        put("analysis", buildJsonObject {
            put("executive_summary", report.headlineVerdict)
            put("relationship_health_score", report.overallIndicativeScore)
            put("conflict_dynamic", report.dynamics.pursueWithdrawDynamic)
            put("reciprocal_balance", report.dynamics.initiationDynamic)
        })
        put("metrics", buildJsonObject {
            put("people", buildJsonObject {
                put("A", buildJsonObject {
                    put("message_share_pct", report.stats.shareA)
                    put("initiation_share_pct", report.stats.initiationA)
                    put("median_reply_minutes", report.stats.medianReplyDelayA)
                })
                put("B", buildJsonObject {
                    put("message_share_pct", report.stats.shareB)
                    put("initiation_share_pct", report.stats.initiationB)
                    put("median_reply_minutes", report.stats.medianReplyDelayB)
                })
            })
        })
    }

    private fun mapTraits(dims: JsonObject, personKey: String): List<TraitEvaluation> {
        val scoreMap = mapOf(
            "emotional_support" to "emotional_support",
            "loyalty_reliability" to "consistency_follow_through",
            "conflict_style" to "conflict_handling",
            "honesty_transparency" to "appreciation_respect"
        )
        return scoreMap.map { (traitKey, dimKey) ->
            val dim = dims.obj(dimKey)
            val s = dim?.intOrNull(personKey) ?: dim?.intOrNull("score") ?: 75
            val lvl = when {
                s >= 80 -> "recurring"
                s >= 60 -> "occasional"
                else -> "not_observed"
            }
            TraitEvaluation(
                traitKey = traitKey,
                level = lvl,
                eventCount = 1,
                confidence = "medium",
                explanation = dim?.str("note").orEmpty()
            )
        }
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray = (this[key] as? JsonArray) ?: JsonArray(emptyList())
    private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    private fun JsonObject.intOrNull(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
    private fun JsonObject.doubleOrNull(key: String): Double? = (this[key] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.boolOrNull(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    private fun JsonObject.strList(key: String): List<String> = arr(key).mapNotNull { el ->
        when (el) {
            is JsonPrimitive -> el.contentOrNull
            is JsonObject -> el.str("text").ifBlank { el.str("observation") }.ifBlank { el.str("description") }
            else -> null
        }?.takeIf { it.isNotBlank() }
    }
}
