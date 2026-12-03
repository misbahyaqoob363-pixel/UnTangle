package com.untangle.app.domain.parser

import com.untangle.app.domain.model.ActionPlanV2
import com.untangle.app.domain.model.AdvisorEvidence
import com.untangle.app.domain.model.AdvisorResponse
import com.untangle.app.domain.model.BehaviorTaxonomy
import com.untangle.app.domain.model.ChatMessage
import com.untangle.app.domain.model.DefaultLenses
import com.untangle.app.domain.model.FlagSeverity
import com.untangle.app.domain.model.PersonProfileV2
import com.untangle.app.domain.model.RelationshipDynamics
import com.untangle.app.domain.model.Report
import com.untangle.app.domain.model.RiskScreen
import com.untangle.app.domain.model.TopPattern
import com.untangle.app.domain.model.TraitEvaluation
import com.untangle.app.domain.model.VerifiedEvidence
import com.untangle.app.domain.vector.HybridRetrievalBundle
import com.untangle.app.domain.vector.OnDeviceSemanticEmbedder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full-Chat Deterministic Psychological + Forensics + Hybrid-RAG Analyzer.
 * Runs 100% locally on parsed messages using Domains A–H (57 flags), 16 Tones,
 * 16 Behaviors, Protective-Concern guardrails, Martyr Non-Apology rejection,
 * Forensics Chapters/Conflict Loops, and Verified Episodes.
 */
object LocalOfflineAnalyzer {

    private data class CandidateEvidence(
        val speaker: String,
        val primaryBehaviorId: String,
        val flagId: String,
        val severity: FlagSeverity,
        val evidence: VerifiedEvidence
    )

    fun analyze(
        messages: List<ChatMessage>,
        personA: String,
        personB: String,
        lensId: String,
        contextNote: String = ""
    ): Report {
        val scoped = messages.filter {
            it.speaker.equals(personA, ignoreCase = true) ||
                it.speaker.equals(personB, ignoreCase = true)
        }.ifEmpty { messages }

        val stats = ChatMetrics.compute(scoped, personA, personB)
        val lens = DefaultLenses.resolve(lensId)
        val forensics = KotlinForensicsEngine.buildForensics(scoped, personA, personB, stats)
        val episodes = KotlinForensicsEngine.extractValidatedEpisodes(scoped, personA, personB)
        val lensAlignment = KotlinForensicsEngine.evaluateLensAlignment(lensId, scoped)

        val candidates = mutableListOf<CandidateEvidence>()
        for (i in scoped.indices) {
            val msg = scoped[i]
            val verified = BehaviorTaxonomy.verifyVerbatimQuote(msg.text, msg.speaker, msg.index, scoped) ?: continue
            val cls = BehaviorTaxonomy.classifyMessageMultiLabel(
                message = verified,
                prevMessage = scoped.getOrNull(i - 1),
                nextMessage = scoped.getOrNull(i + 1)
            )
            if (cls.behaviors.isEmpty() && cls.primaryBehaviorId == "ambiguous_or_insufficient_context") {
                continue
            }

            val quote = verified.text.take(150).trim()
            val normId = BehaviorTaxonomy.normalizeBehaviorId(
                rawBehaviorId = cls.flagIds.firstOrNull() ?: cls.primaryBehaviorId,
                quote = quote,
                tone = cls.tones.joinToString(", "),
                reasonBehindBehavior = cls.reason
            )
            val def = BehaviorTaxonomy.DEFINITIONS[normId]

            candidates += CandidateEvidence(
                speaker = verified.speaker,
                primaryBehaviorId = normId,
                flagId = cls.flagIds.firstOrNull().orEmpty(),
                severity = def?.severity ?: cls.severity,
                evidence = VerifiedEvidence(
                    messageIndex = verified.index,
                    timestamp = verified.timestamp,
                    speaker = verified.speaker,
                    behaviorId = normId,
                    quote = quote,
                    contextNote = "Verified context (${cls.episodeType.replace('_', ' ')})",
                    tone = cls.tones.joinToString(" / ") { BehaviorTaxonomy.humanizeLabel(it) },
                    tones = cls.tones,
                    behaviors = cls.behaviors,
                    confidence = cls.confidence,
                    reasonBehindBehavior = cls.reason,
                    whyItMatters = def?.definition?.ifBlank { cls.reason } ?: cls.reason,
                    innocentAlternative = cls.innocentAlternative
                )
            )
        }

        fun buildProfile(name: String, isA: Boolean): PersonProfileV2 {
            val personCandidates = candidates.filter { it.speaker.equals(name, ignoreCase = true) }
            val grouped = personCandidates.groupBy { it.primaryBehaviorId }
            val patterns = grouped.entries
                .sortedWith(
                    compareByDescending<Map.Entry<String, List<CandidateEvidence>>> { entry ->
                        when (entry.value.first().severity) {
                            FlagSeverity.RED -> 3
                            FlagSeverity.WATCH -> 2
                            FlagSeverity.GREEN -> 1
                        }
                    }.thenByDescending { it.value.size }
                )
                .take(6)
                .map { (bId, list) ->
                    TopPattern(
                        behaviorLabel = BehaviorTaxonomy.humanizeLabel(bId),
                        behaviorId = bId,
                        count = list.size,
                        evidence = list.take(3).map { it.evidence }
                    )
                }

            val greenFlags = mutableListOf<String>()
            val redFlags = mutableListOf<String>()

            if (patterns.any { it.behaviorId == BehaviorTaxonomy.PROTECTIVE_CONCERN_ID }) {
                greenFlags += "Protective wellbeing concern — firm reminders focused on health, sleep, or safety."
            }
            patterns.filter { BehaviorTaxonomy.DEFINITIONS[it.behaviorId]?.severity == FlagSeverity.GREEN }
                .take(3)
                .forEach { greenFlags += "${it.behaviorLabel} (${it.count} verified turn${if (it.count > 1) "s" else ""})." }

            patterns.filter { BehaviorTaxonomy.DEFINITIONS[it.behaviorId]?.severity == FlagSeverity.RED }
                .take(3)
                .forEach { redFlags += "${it.behaviorLabel} observed across ${it.count} turn(s)." }

            val myShare = if (isA) stats.shareA else stats.shareB
            val myInit = if (isA) stats.initiationA else stats.initiationB
            val myUnanswered = if (isA) stats.unansweredRateA else stats.unansweredRateB

            if (myUnanswered > 28.0) {
                redFlags += "Watch Out: ${myUnanswered.roundToInt()}% of messages were left unanswered."
            }
            if (greenFlags.isEmpty() && personCandidates.isNotEmpty()) {
                greenFlags += "Maintained ongoing conversation thread across ${scoped.size} total messages."
            }

            val topBehaviorsText = patterns.take(2).joinToString(" & ") { it.behaviorLabel.lowercase(Locale.ROOT) }
                .ifBlank { "everyday conversational pacing" }

            return PersonProfileV2(
                name = name,
                traitEvaluations = buildTraits(name, isA, stats, personCandidates),
                topPatterns = patterns,
                greenFlags = greenFlags.distinct().take(4),
                redFlags = redFlags.distinct().take(4),
                communicationStyle = "$name contributes ${myShare.roundToInt()}% of messages and initiates ${myInit.roundToInt()}% of sessions; primary signals center on $topBehaviorsText.",
                whatToImprove = buildPersonAdvice(name, myInit, if (isA) stats.doubleTextA else stats.doubleTextB, personCandidates)
            )
        }

        val profileA = buildProfile(personA, true)
        val profileB = buildProfile(personB, false)

        val criticalCount = candidates.count { it.flagId in listOf("A2", "A3", "B7") }
        val redCount = candidates.count { it.severity == FlagSeverity.RED }
        val watchCount = candidates.count { it.severity == FlagSeverity.WATCH }
        val greenCount = candidates.count { it.severity == FlagSeverity.GREEN }

        val scorePenalty = (criticalCount * 16) + (redCount * 5) + (watchCount * 2) + (abs(stats.initiationA - 50.0) * 0.25).roundToInt()
        val scoreBonus = (greenCount * 2).coerceAtMost(14)
        val overallScore = (78 - scorePenalty + scoreBonus).coerceIn(22, 95)

        val riskLevel = when {
            criticalCount > 0 -> "high"
            redCount >= 4 -> "moderate"
            else -> "low"
        }

        val safetyNotice = if (criticalCount > 0) {
            "Critical safety marker (threats or self-harm leverage) detected in verbatim messages. Prioritize personal safety and clear boundaries."
        } else {
            ""
        }

        val headline = buildString {
            append("$personA (${stats.shareA.roundToInt()}%) & $personB (${stats.shareB.roundToInt()}%) — ")
            append(
                when {
                    criticalCount > 0 -> "Urgent boundary or safety friction detected alongside ${episodes.size} behavioral episode(s)."
                    overallScore >= 75 -> "Mostly constructive reciprocity under the ${lens.shortLabel} lens with ${greenCount} positive/protective turns."
                    overallScore >= 55 -> "Mixed effort & communication friction: ${forensics.powerDynamic.pursuer.let { if (it == "mutual") "mutual tension cycles" else "$it carries heavier pursuit urgency" }}."
                    else -> "High recurring tension across ${forensics.conflictLoops.size} conflict loop(s) requiring clear boundaries."
                }
            )
        }

        return Report(
            relationshipType = lensId,
            lensUsed = lens.label,
            headlineVerdict = headline,
            personAProfile = profileA,
            personBProfile = profileB,
            dynamics = RelationshipDynamics(
                initiationDynamic = "$personA initiates ${stats.initiationA.roundToInt()}% vs $personB ${stats.initiationB.roundToInt()}% of sessions (double-texts: ${stats.doubleTextA} vs ${stats.doubleTextB}).",
                pursueWithdrawDynamic = forensics.powerDynamic.loopSummary,
                effortAndPowerBalance = "Median reply times: $personA ${stats.medianReplyDelayA.roundToInt()}m vs $personB ${stats.medianReplyDelayB.roundToInt()}m.",
                escalationCycle = forensics.powerDynamic.trajectory,
                conflictTimelineSummary = if (forensics.conflictLoops.isNotEmpty()) {
                    "Detected ${forensics.conflictLoops.size} conflict loop(s); peak latency gap ${forensics.conflictLoops.maxOf { it.gapHours }}h."
                } else {
                    "Timeline analysis completed across ${forensics.chapters.size} chapter(s) with no sustained red escalation loops."
                }
            ),
            stats = stats,
            riskScreen = RiskScreen(
                level = riskLevel,
                reasons = candidates.filter { it.severity == FlagSeverity.RED }
                    .map { "${BehaviorTaxonomy.humanizeLabel(it.primaryBehaviorId)} (${it.speaker})" }
                    .distinct()
                    .take(4),
                safetyNotice = safetyNotice
            ),
            actionPlan = ActionPlanV2(
                personA = profileA.whatToImprove,
                personB = profileB.whatToImprove,
                together = buildTogetherPlan(forensics, candidates),
                ifTreatedThisWayGuidance = buildIfTreatedGuidance(criticalCount > 0, candidates)
            ),
            summary = headline,
            assessment = "Full deterministic + multi-label behavioral analysis across ${scoped.size} messages (${forensics.chapters.size} chapters, ${episodes.size} validated episodes).",
            challenges = (profileA.redFlags + profileB.redFlags).distinct().take(4),
            overallIndicativeScore = overallScore,
            lensAlignment = if (!lensAlignment.isFit) lensAlignment else null,
            behavioralEpisodes = episodes,
            forensics = forensics,
            isOfflinePreview = true
        )
    }

    fun answerAdvisorOffline(
        question: String,
        analysis: Report,
        personA: String = analysis.personAProfile.name.ifBlank { "Person A" },
        personB: String = analysis.personBProfile.name.ifBlank { "Person B" },
        messages: List<ChatMessage> = emptyList(),
        chatText: String = "",
        retrievalBundle: HybridRetrievalBundle? = null
    ): AdvisorResponse {
        val report = analysis
        val qLower = question.lowercase(Locale.ROOT)

        // 1. Prefer verified quotes from the 3-level Hybrid RAG bundle first
        val evidence = mutableListOf<AdvisorEvidence>()
        val retrievedContextNotes = mutableListOf<String>()

        if (retrievalBundle != null) {
            retrievalBundle.messages.take(3).forEach { hit ->
                evidence += AdvisorEvidence(
                    speaker = hit.entity.senderId,
                    quote = hit.entity.messageText.take(140),
                    timestamp = hit.entity.timestampLabel
                )
            }
            retrievalBundle.episodes.take(2).forEach { ep ->
                retrievedContextNotes += "${BehaviorTaxonomy.humanizeLabel(ep.entity.episodeType)}: ${ep.entity.summary}"
            }
            if (evidence.isEmpty()) {
                retrievalBundle.verifiedFindings.take(2).forEach { f ->
                    evidence += AdvisorEvidence(
                        speaker = f.speaker,
                        quote = f.quote.take(140),
                        timestamp = f.timestampLabel
                    )
                }
            }
        }

        // 2. Supplement from parsed messages / lexical chat search or report verified evidence
        if (evidence.isEmpty() && messages.isNotEmpty()) {
            val queryTokens = OnDeviceSemanticEmbedder.tokenize(question).filter { it.length >= 3 }.toSet()
            messages.map { m ->
                val hits = queryTokens.count { tok -> tok in OnDeviceSemanticEmbedder.normalizeForRetrieval(m.text) }
                m to hits
            }.filter { it.second > 0 }
                .sortedByDescending { it.second }
                .take(3)
                .forEach { (m, _) ->
                    evidence += AdvisorEvidence(speaker = m.speaker, quote = m.text.take(140), timestamp = m.timestamp)
                }
        }

        if (evidence.isEmpty() && chatText.isNotBlank()) {
            val queryTokens = OnDeviceSemanticEmbedder.tokenize(question)
                .filter { it.length >= 3 }
                .distinct()
            val rawLines = chatText.lines().filter { it.contains(":") }
            val matchedLines = if (queryTokens.isNotEmpty()) {
                rawLines.map { line ->
                    val normLine = OnDeviceSemanticEmbedder.normalizeForRetrieval(line)
                    val score = queryTokens.count { tok -> tok in normLine }
                    line to score
                }.filter { it.second > 0 }
                    .sortedByDescending { it.second }
                    .take(3)
                    .map { it.first }
            } else emptyList()

            matchedLines.forEach { line ->
                val msgPart = line.substringAfter(" - ", line)
                val speaker = msgPart.substringBefore(":", "Participant").trim()
                val text = msgPart.substringAfter(":", msgPart).trim().take(140)
                val ts = line.substringBefore(" - ", "").trim()
                if (text.isNotBlank()) {
                    evidence += AdvisorEvidence(speaker = speaker, quote = text, timestamp = ts)
                }
            }
        }

        if (evidence.isEmpty()) {
            (report.personAProfile.topPatterns + report.personBProfile.topPatterns)
                .flatMap { it.evidence }
                .take(2)
                .forEach {
                    evidence += AdvisorEvidence(speaker = it.speaker, quote = it.quote.take(140), timestamp = it.timestamp)
                }
        }

        val dedupEvidence = evidence.distinctBy { "${it.speaker}|${it.quote.take(50)}" }.take(4)

        val retrievedSummary = retrievedContextNotes.firstOrNull()
        val hasProtective = dedupEvidence.any { BehaviorTaxonomy.isProtectiveConcern(it.quote) }
        val hasMartyrNonApology = dedupEvidence.any { BehaviorTaxonomy.isDramaNonApology(it.quote) }
        val leadQuote = dedupEvidence.firstOrNull()?.let { "\"${it.quote.take(80)}\" (${it.speaker})" }
        val initDiff = "${personA} ${report.stats.initiationA.roundToInt()}% vs ${personB} ${report.stats.initiationB.roundToInt()}%"

        val direct = when {
            hasProtective -> "That message shows protective urgency for wellbeing rather than controlling hostility. ${retrievedSummary ?: report.dynamics.pursueWithdrawDynamic}"
            hasMartyrNonApology -> "That line (${leadQuote ?: "conditional apology"}) is a martyr farewell / guilt-loaded non-apology, not clean accountability. Watch whether follow-through changes over the next few days instead of reacting to the drama."
            "apolog" in qLower || "sorry" in qLower -> "$personA apologized ${report.stats.apologyCountA}x and $personB apologized ${report.stats.apologyCountB}x (${initDiff}). ${retrievedSummary ?: if (leadQuote != null) "Anchor quote: $leadQuote — look at whether actions match words afterwards." else "Notice whether apologies name the exact mistake or use 'if I hurt you' phrasing."}"
            "effort" in qLower || "initiat" in qLower || "balance" in qLower -> "$personA initiates ${report.stats.initiationA.roundToInt()}% (${report.stats.doubleTextA} double-texts, median ${report.stats.medianReplyDelayA.roundToInt()}m) vs $personB at ${report.stats.initiationB.roundToInt()}% (${report.stats.doubleTextB} double-texts, median ${report.stats.medianReplyDelayB.roundToInt()}m)."
            "reply" in qLower || "draft" in qLower || "respond" in qLower -> "Keep your reply short, calm, and anchored to one clear point instead of feeding back-and-forth drama (${initDiff}). ${retrievedSummary ?: report.headlineVerdict}"
            "flag" in qLower || "red" in qLower || "manipul" in qLower || "toxic" in qLower -> (retrievedSummary ?: report.headlineVerdict) + (if (leadQuote != null) " Key evidence: $leadQuote." else "")
            else -> "${report.headlineVerdict} (Initiation: $initDiff" + (if (leadQuote != null) "; cited: $leadQuote)" else ")")
        }

        val alternatives = buildList {
            retrievalBundle?.episodes?.mapNotNull { it.entity.alternativeExplanation.takeIf { alt -> alt.isNotBlank() } }
                ?.distinct()?.take(2)?.forEach { add(it) }
            if (isEmpty()) {
                add("Competing hypothesis: busy schedules, offline voice calls not visible in text exports, or acute external stress may explain isolated blunt replies.")
            }
        }

        val understanding = buildString {
            append(report.dynamics.pursueWithdrawDynamic.ifBlank { "Initiation stands at $initDiff across ${report.stats.totalMessages} messages." })
            if (dedupEvidence.isNotEmpty()) {
                append(" Grounded in ${dedupEvidence.size} verbatim quote(s) from this chat.")
            }
        }

        val dynamicDraft = when {
            report.stats.initiationA > 65.0 -> "I'll step back for today so there's no pressure — message me when you actually have time to talk calmly."
            hasMartyrNonApology -> "We don't need dramatic goodbyes. If something bothered you, tell me the exact issue clearly."
            else -> "Skip the 'whatever / fine' cycle — let's pick one time tonight to sort out the actual issue directly."
        }

        return AdvisorResponse(
            directResponse = direct,
            recommendation = report.actionPlan.together.firstOrNull()
                ?: "Stop reacting to short brush-offs or block threats; name the exact habit once and check follow-through over 14 days.",
            understanding = understanding,
            suggestedDraft = dynamicDraft,
            followUpQuestion = "Which recent reply triggered the last silent gap or argument between $personA and $personB?",
            alternativeExplanations = alternatives,
            evidenceQuotes = dedupEvidence,
            retrievalUsed = retrievalBundle != null && (dedupEvidence.isNotEmpty() || retrievedContextNotes.isNotEmpty()),
            retrievedCounts = retrievalBundle?.retrievedCounts() ?: emptyMap()
        )
    }

    private fun buildTraits(
        name: String,
        isA: Boolean,
        stats: com.untangle.app.domain.model.DeterministicStats,
        candidates: List<CandidateEvidence>
    ): List<TraitEvaluation> {
        val warmCount = candidates.count { it.severity == FlagSeverity.GREEN }
        val conflictCount = candidates.count { it.severity == FlagSeverity.RED }
        val initPct = (if (isA) stats.initiationA else stats.initiationB).roundToInt()

        return listOf(
            TraitEvaluation(
                traitKey = "emotional_support",
                level = if (warmCount >= 3) "recurring" else if (warmCount >= 1) "occasional" else "not_observed",
                eventCount = warmCount,
                confidence = if (warmCount >= 2) "high" else "medium",
                explanation = "$name showed $warmCount supportive or protective check-in turn(s)."
            ),
            TraitEvaluation(
                traitKey = "conflict_style",
                level = if (conflictCount >= 3) "recurring" else if (conflictCount >= 1) "occasional" else "not_observed",
                eventCount = conflictCount,
                confidence = if (conflictCount >= 2) "high" else "medium",
                explanation = "$conflictCount high-friction escalation or blame/guilt indicator(s) observed."
            ),
            TraitEvaluation(
                traitKey = "loyalty_reliability",
                level = if (initPct >= 40) "recurring" else "occasional",
                eventCount = if (isA) stats.apologyCountA else stats.apologyCountB,
                confidence = "medium",
                explanation = "Session initiation share: $initPct%; recorded apologies: ${if (isA) stats.apologyCountA else stats.apologyCountB}."
            )
        )
    }

    private fun buildPersonAdvice(
        name: String,
        initiationPct: Double,
        doubleTexts: Int,
        candidates: List<CandidateEvidence>
    ): List<String> {
        val steps = mutableListOf<String>()
        val topDrama = candidates.firstOrNull { it.severity == FlagSeverity.RED }
        if (candidates.any { it.flagId in listOf("B1", "B2", "B4") } || topDrama != null) {
            val sampleQuote = topDrama?.evidence?.quote?.take(48)?.let { " (like \"$it\")" }.orEmpty()
            steps += "$name: Drop dramatic farewells / blame phrasing$sampleQuote — name what bothered you in 1 direct sentence instead."
        }
        if (candidates.any { it.flagId in listOf("C3", "B6", "C4", "A2") }) {
            steps += "$name: Answer the concrete point being raised instead of brushing it off with 'hahaha / busy / whatever' or counter-blaming."
        }
        if (initiationPct >= 62.0 || doubleTexts >= 8) {
            steps += "$name: You initiate ${initiationPct.roundToInt()}% (${doubleTexts} double-texts) — send one clear text, stop chasing immediate replies, and wait for equal effort."
        }
        if (initiationPct <= 35.0) {
            steps += "$name: Your initiation is ${initiationPct.roundToInt()}% — start a check-in without waiting for the other side to carry every thread."
        }
        if (steps.isEmpty()) {
            val sampleText = candidates.firstOrNull()?.evidence?.quote?.take(42)?.let { " around \"$it\"" }.orEmpty()
            steps += "$name: Keep naming plans and limits upfront$sampleText so tension does not build into silent cold spells."
        }
        return steps.take(3)
    }

    private fun buildTogetherPlan(
        forensics: com.untangle.app.domain.model.ForensicTimeline,
        candidates: List<CandidateEvidence>
    ): List<String> {
        val out = mutableListOf<String>()
        if (forensics.conflictLoops.isNotEmpty()) {
            out += "Rule during heated threads: ban 'goodbye / remove my number / block' threats — take a 30-minute break with an exact return time."
        }
        if (candidates.any { it.severity == FlagSeverity.WATCH }) {
            out += "Stop brushing off serious questions with 'ok / whatever / hahaha'; say 'can't unpack this right now, let's talk at 8pm' instead."
        }
        val watchQuote = candidates.firstOrNull { it.severity != FlagSeverity.GREEN }?.evidence?.quote?.take(42)
        out += if (watchQuote != null) {
            "Test action over words for 14 days: track whether friction around moments like \"$watchQuote\" actually stops repeating."
        } else {
            "Test follow-through over 14 days: track who initiates plans and whether promises turn into completed actions."
        }
        return out.distinct().take(3)
    }

    private fun buildIfTreatedGuidance(hasCritical: Boolean, candidates: List<CandidateEvidence>): List<String> {
        val list = mutableListOf<String>()
        if (hasCritical) {
            list += "Do not negotiate under self-harm leverage or intimidation — direct crises to local emergency/helpline support and protect your physical & digital safety."
        }
        if (candidates.any { it.flagId == "A6" }) {
            list += "Protect device passwords and privacy; accountability never requires compulsory surveillance."
        }
        list += "Judge patterns across repeated episodes rather than one heated message, and trust clear boundary follow-through."
        return list
    }
}
