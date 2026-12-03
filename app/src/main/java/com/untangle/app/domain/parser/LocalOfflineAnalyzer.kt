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
                rawBehaviorId = cls.primaryBehaviorId.ifBlank { cls.flagIds.firstOrNull() },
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

        val coverageInfo = com.untangle.app.domain.model.CoverageInfo(
            totalMessages = scoped.size,
            messagesAnalyzedDeeply = scoped.size,
            batchesProcessed = 1,
            coveragePercent = if (scoped.isNotEmpty()) 100.0 else 0.0,
            mode = "offline_preview",
            note = "100% of ${scoped.size} messages scanned deterministically on-device."
        )
        val hiddenList = buildHiddenBehaviorsOffline(scoped, candidates)
        val wvaList = buildWordsVsActionsOffline(scoped, candidates)
        val momentList = buildKeyMomentsOffline(scoped, candidates)
        val cycleList = buildRecurringCyclesOffline(momentList, wvaList, stats)
        val counterSummary = buildCounterEvidenceOffline(scoped, candidates, wvaList)
        val snapshot = com.untangle.app.domain.model.RelationshipSnapshot(
            overallDynamic = headline,
            primaryPattern = cycleList.firstOrNull()?.patternName
                ?: hiddenList.firstOrNull()?.title
                ?: "No clear concerning pattern detected",
            healthyDynamic = counterSummary.healthyCounterSignals.firstOrNull()
                ?: profileA.greenFlags.firstOrNull()
                ?: profileB.greenFlags.firstOrNull()
                ?: "Routine communication balance across ${scoped.size} messages",
            mainConcern = hiddenList.firstOrNull { it.severity in listOf("moderate", "high") }?.title
                ?: "No clear concerning pattern detected",
            shortSummary = headline,
            confidenceNote = "On-device deterministic scan across ${scoped.size} messages."
        )
        val realityCheck = com.untangle.app.domain.model.RealityCheck(
            whatsHappening = headline,
            strongestEvidence = momentList.take(2).mapNotNull { it.supportingQuotes.firstOrNull() }
                .ifEmpty { listOf("Initiation split: $personA ${stats.initiationA.roundToInt()}% vs $personB ${stats.initiationB.roundToInt()}%.") },
            whatsUncertain = counterSummary.uncertainOrInconclusive.take(2),
            whatToWatchNext = buildTogetherPlan(forensics, candidates).take(2)
        )

        return Report(
            schemaVersion = 3,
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
            coverageInfo = coverageInfo,
            relationshipSnapshot = snapshot,
            hiddenBehaviors = hiddenList,
            recurringCycles = cycleList,
            wordsVsActions = wvaList,
            keyMoments = momentList,
            counterEvidence = counterSummary,
            realityCheck = realityCheck,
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
        val hasMartyrNonApology = report.hiddenBehaviors.any { it.behaviorId == "manip_conditional_apology" || it.behaviorId == "manip_guilt_tripping" }
        val leadQuote = dedupEvidence.firstOrNull()?.let { "\"${it.quote.take(80)}\" (${it.speaker})" }
        val initDiff = "${personA} ${report.stats.initiationA.roundToInt()}% vs ${personB} ${report.stats.initiationB.roundToInt()}%"
        val matchedWva = report.wordsVsActions.firstOrNull()
        val matchedCounter = report.counterEvidence.healthyCounterSignals.firstOrNull()
            ?: report.counterEvidence.claimsChallenged.firstOrNull()

        val direct = when {
            "counter" in qLower || "challeng" in qLower || "misunderstand" in qLower || "other side" in qLower ->
                "Counter-evidence check: ${matchedCounter ?: report.counterEvidence.uncertainOrInconclusive.firstOrNull() ?: "Routine calm exchanges exist outside tension moments."} Uncertainty: ${report.realityCheck.whatsUncertain.firstOrNull() ?: "Text logs cannot capture offline voice calls."}"
            "joke" in qLower || "humor" in qLower || "humour" in qLower || "humiliat" in qLower ->
                report.hiddenBehaviors.firstOrNull { "humor" in it.behaviorId || "contempt" in it.behaviorId }
                    ?.let { "${it.title} (${it.speaker}): ${it.explanation} Quote: \"${it.quote.take(70)}\". Counter-reading: ${it.counterEvidence.firstOrNull() ?: "Verify whether both sides laughed without hurt."}" }
                    ?: "Humor vs humiliation check: look at the recipient's immediate reply — harmless banter gets mutual laughter, whereas humiliation triggers hurt followed by 'too sensitive'."
            hasProtective ->
                "Context check: the quoted urgency reflects protective wellbeing concern rather than controlling hostility. ${retrievedSummary ?: report.dynamics.pursueWithdrawDynamic}"
            ("apolog" in qLower || "sorry" in qLower || "genuine" in qLower) && matchedWva != null ->
                "${matchedWva.speaker}'s apology/claim (#${matchedWva.claimIndex}) reads as ${matchedWva.status.uppercase(Locale.ROOT)}: ${matchedWva.subsequentBehavior}. ${matchedWva.interpretation}"
            hasMartyrNonApology && ("guilt" in qLower || "apolog" in qLower || "why" in qLower) ->
                "That conditional apology appears paired with blame redirection or drama rather than direct repair (${leadQuote ?: "see key moments"}). Counter-point: ${matchedCounter ?: "Check whether behaviour changes afterwards."}"
            "before" in qLower || "pattern" in qLower || "cycle" in qLower || "repeat" in qLower ->
                report.recurringCycles.firstOrNull()?.let { "${it.patternName} (${it.occurrences}x): ${it.steps.joinToString(" -> ")}. ${it.summary}" }
                    ?: (retrievedSummary ?: report.headlineVerdict)
            "effort" in qLower || "initiat" in qLower || "balance" in qLower ->
                "$personA initiates ${report.stats.initiationA.roundToInt()}% (${report.stats.doubleTextA} double-texts, median ${report.stats.medianReplyDelayA.roundToInt()}m) vs $personB at ${report.stats.initiationB.roundToInt()}% (${report.stats.doubleTextB} double-texts, median ${report.stats.medianReplyDelayB.roundToInt()}m)."
            "reply" in qLower || "draft" in qLower || "respond" in qLower ->
                "Keep your reply short, calm, and anchored to one clear point instead of feeding back-and-forth drama (${initDiff}). ${retrievedSummary ?: report.headlineVerdict}"
            "flag" in qLower || "red" in qLower || "manipul" in qLower || "toxic" in qLower ->
                (retrievedSummary ?: report.headlineVerdict) + (if (leadQuote != null) " Key evidence: $leadQuote." else "")
            else ->
                "${report.headlineVerdict} (Initiation: $initDiff" + (if (leadQuote != null) "; cited: $leadQuote)" else ")")
        }

        val alternatives = buildList {
            report.counterEvidence.alternativeInterpretations.take(1).forEach { add(it) }
            retrievalBundle?.episodes?.mapNotNull { it.entity.alternativeExplanation.takeIf { alt -> alt.isNotBlank() } }
                ?.distinct()?.take(1)?.forEach { add(it) }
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

    private fun buildSurroundingLines(scoped: List<ChatMessage>, centerIndex: Int): List<String> {
        val pos = scoped.indexOfFirst { it.index == centerIndex }.takeIf { it >= 0 } ?: return emptyList()
        val lo = (pos - 2).coerceAtLeast(0)
        val hi = (pos + 2).coerceAtMost(scoped.lastIndex)
        return scoped.subList(lo, hi + 1).map { "[#${it.index}] ${it.speaker}: ${it.text.take(150)}" }
    }

    private fun buildHiddenBehaviorsOffline(
        scoped: List<ChatMessage>,
        candidates: List<CandidateEvidence>
    ): List<com.untangle.app.domain.model.HiddenBehaviorFinding> {
        return candidates
            .groupBy { it.speaker to it.primaryBehaviorId }
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<Pair<String, String>, List<CandidateEvidence>>> {
                    when (it.value.first().severity) {
                        FlagSeverity.RED -> 3
                        FlagSeverity.WATCH -> 2
                        FlagSeverity.GREEN -> 1
                    }
                }.thenByDescending { it.value.size }
            )
            .take(5)
            .map { (key, list) ->
                val top = list.maxBy { it.evidence.confidence }
                val count = list.size
                val recLabel = when {
                    count >= 4 -> "pervasive"
                    count >= 2 -> "recurring"
                    else -> "isolated"
                }
                val sev = when (top.severity) {
                    FlagSeverity.GREEN -> "healthy"
                    FlagSeverity.RED -> "high"
                    FlagSeverity.WATCH -> "moderate"
                }
                val conf = when {
                    top.evidence.confidence >= 0.8 && count >= 2 -> "high"
                    top.evidence.confidence >= 0.6 -> "medium"
                    else -> "uncertain"
                }
                com.untangle.app.domain.model.HiddenBehaviorFinding(
                    title = BehaviorTaxonomy.humanizeLabel(key.second),
                    behaviorId = key.second,
                    speaker = key.first,
                    quote = top.evidence.quote,
                    messageIndex = top.evidence.messageIndex,
                    timestamp = top.evidence.timestamp,
                    explanation = top.evidence.reasonBehindBehavior.ifBlank { top.evidence.whyItMatters }.take(180),
                    recurrenceCount = count,
                    recurrenceLabel = recLabel,
                    severity = sev,
                    confidence = conf,
                    surroundingExchange = buildSurroundingLines(scoped, top.evidence.messageIndex),
                    counterEvidence = listOfNotNull(top.evidence.innocentAlternative.takeIf { it.isNotBlank() }),
                    relatedIndices = list.take(5).map { it.evidence.messageIndex }
                )
            }
    }

    private fun buildWordsVsActionsOffline(
        scoped: List<ChatMessage>,
        candidates: List<CandidateEvidence>
    ): List<com.untangle.app.domain.model.WordsVsActionsItem> {
        val claimRe = Regex("""\b(sorry|maaf|mazrat|apologize|promise|won'?t do|care about|respect your|trying)\b""", RegexOption.IGNORE_CASE)
        val out = mutableListOf<com.untangle.app.domain.model.WordsVsActionsItem>()
        val lastClaimBySpeaker = mutableMapOf<String, Int>()
        for (i in scoped.indices) {
            val m = scoped[i]
            if (!claimRe.containsMatchIn(m.text)) continue
            if (i - (lastClaimBySpeaker[m.speaker] ?: -50) < 12) continue
            lastClaimBySpeaker[m.speaker] = i
            val window = scoped.subList((i + 1).coerceAtMost(scoped.size), (i + 50).coerceAtMost(scoped.size))
            val laterBySame = window.filter { it.speaker.equals(m.speaker, ignoreCase = true) }
            if (laterBySame.isEmpty()) continue
            val negLater = candidates.filter {
                it.speaker.equals(m.speaker, ignoreCase = true) &&
                    it.severity == FlagSeverity.RED &&
                    it.evidence.messageIndex > m.index &&
                    it.evidence.messageIndex <= m.index + 50
            }
            if (negLater.isNotEmpty()) {
                val hit = negLater.first().evidence
                out += com.untangle.app.domain.model.WordsVsActionsItem(
                    speaker = m.speaker,
                    status = if (negLater.size >= 2) "contradicted" else "mixed",
                    claimOrPromise = "Apology, reassurance, or care statement",
                    claimQuote = m.text.take(140),
                    claimIndex = m.index,
                    claimTs = m.timestamp,
                    subsequentBehavior = "Followed by ${negLater.size} conflicting escalation/blame turn(s)",
                    followUpQuote = hit.quote.take(140),
                    followUpIndex = hit.messageIndex,
                    repetitionCount = negLater.size,
                    interpretation = "Statements soothing conflict were followed shortly after by repeat friction."
                )
            } else {
                out += com.untangle.app.domain.model.WordsVsActionsItem(
                    speaker = m.speaker,
                    status = "consistent",
                    claimOrPromise = "Apology or repair claim",
                    claimQuote = m.text.take(140),
                    claimIndex = m.index,
                    claimTs = m.timestamp,
                    subsequentBehavior = "Followed by non-hostile exchanges across next turns",
                    followUpQuote = laterBySame.first().text.take(120),
                    followUpIndex = laterBySame.first().index,
                    repetitionCount = 0,
                    interpretation = "Subsequent turns align calmly without immediate repeat escalation."
                )
            }
            if (out.size >= 4) break
        }
        return out
    }

    private fun buildKeyMomentsOffline(
        scoped: List<ChatMessage>,
        candidates: List<CandidateEvidence>
    ): List<com.untangle.app.domain.model.KeyMoment> {
        if (candidates.isEmpty()) return emptyList()
        val sorted = candidates.sortedBy { it.evidence.messageIndex }
        val clusters = mutableListOf<MutableList<CandidateEvidence>>()
        sorted.forEach { c ->
            val last = clusters.lastOrNull()?.lastOrNull()
            if (last == null || kotlin.math.abs(c.evidence.messageIndex - last.evidence.messageIndex) > 10) {
                clusters += mutableListOf(c)
            } else {
                clusters.last() += c
            }
        }
        return clusters.take(6).mapIndexed { idx, group ->
            val lead = group.maxBy { it.evidence.confidence }
            com.untangle.app.domain.model.KeyMoment(
                incidentId = "INC-${idx + 1}",
                title = BehaviorTaxonomy.humanizeLabel(lead.primaryBehaviorId),
                incidentType = lead.primaryBehaviorId,
                participants = group.map { it.speaker }.distinct(),
                timestamp = lead.evidence.timestamp.ifBlank { "Msg #${lead.evidence.messageIndex}" },
                messageIndices = group.map { it.evidence.messageIndex }.distinct(),
                supportingQuotes = group.take(3).map { "${it.speaker}: \"${it.evidence.quote}\"" },
                surroundingExchange = buildSurroundingLines(scoped, lead.evidence.messageIndex),
                shortInterpretation = lead.evidence.reasonBehindBehavior.ifBlank { lead.evidence.contextNote }.take(160),
                linkedPatterns = group.map { BehaviorTaxonomy.humanizeLabel(it.primaryBehaviorId) }.distinct().take(3),
                counterEvidence = lead.evidence.innocentAlternative,
                severity = when (lead.severity) {
                    FlagSeverity.GREEN -> "healthy"
                    FlagSeverity.RED -> "high"
                    FlagSeverity.WATCH -> "moderate"
                },
                confidence = if (lead.evidence.confidence >= 0.8) "high" else "medium"
            )
        }
    }

    private fun buildRecurringCyclesOffline(
        moments: List<com.untangle.app.domain.model.KeyMoment>,
        wva: List<com.untangle.app.domain.model.WordsVsActionsItem>,
        stats: com.untangle.app.domain.model.DeterministicStats
    ): List<com.untangle.app.domain.model.RecurringCycle> {
        val out = mutableListOf<com.untangle.app.domain.model.RecurringCycle>()
        val redMoments = moments.filter { it.severity == "high" || it.severity == "moderate" }
        val contradictions = wva.filter { it.status in listOf("contradicted", "mixed") }
        if (redMoments.size >= 2 || contradictions.isNotEmpty()) {
            out += com.untangle.app.domain.model.RecurringCycle(
                cycleId = "CYC-1",
                patternName = "Friction → Apology / Reset → Repeat",
                steps = listOf("Trigger Raised", "Defensive / Escalated Reply", "Apology or Calm Reset", "Pattern Repeats"),
                occurrences = maxOf(2, redMoments.size),
                participantsInvolved = redMoments.flatMap { it.participants }.distinct().take(2),
                summary = "Tension flares across ${redMoments.size} key incident(s), smooths over temporarily, and resurfaces.",
                supportingIncidentIds = redMoments.take(3).map { it.incidentId },
                counterEvidence = "Calm intervals appear between bursts; verify whether recent promises hold."
            )
        }
        if (kotlin.math.abs(stats.initiationA - stats.initiationB) >= 20.0 && moments.size >= 2) {
            out += com.untangle.app.domain.model.RecurringCycle(
                cycleId = "CYC-${out.size + 1}",
                patternName = "Pursuit vs Distance Rhythm",
                steps = listOf("Repeated Initiation (${stats.initiationA.roundToInt()}%)", "Delayed / Brief Reply", "Follow-Up Check-In", "Temporary Warmth"),
                occurrences = 2,
                participantsInvolved = moments.flatMap { it.participants }.distinct().take(2),
                summary = "One-sided initiation balance sustains a pursue-and-pull-back dynamic.",
                supportingIncidentIds = moments.take(2).map { it.incidentId },
                counterEvidence = "Schedule load or offline calls may explain some delayed turns."
            )
        }
        return out
    }

    private fun buildCounterEvidenceOffline(
        scoped: List<ChatMessage>,
        candidates: List<CandidateEvidence>,
        wva: List<com.untangle.app.domain.model.WordsVsActionsItem>
    ): com.untangle.app.domain.model.CounterEvidenceSummary {
        val healthy = candidates.filter { it.severity == FlagSeverity.GREEN }
            .take(3)
            .map { "${it.speaker} (#${it.evidence.messageIndex}): \"${it.evidence.quote.take(90)}\"" }
        val challenged = wva.filter { it.status == "consistent" }
            .take(2)
            .map { "${it.speaker} (#${it.claimIndex}) showed calmer follow-through afterwards." }
        val uncertain = buildList {
            if (candidates.size < 3) add("Fewer than 3 high-signal incidents extracted — intent remains tentative.")
            add("Text logs do not capture voice tone, in-person body language, or offline phone calls.")
        }
        val alts = candidates.mapNotNull { it.evidence.innocentAlternative.takeIf { alt -> alt.isNotBlank() } }.distinct().take(2)
        return com.untangle.app.domain.model.CounterEvidenceSummary(
            claimsChallenged = challenged,
            healthyCounterSignals = healthy,
            uncertainOrInconclusive = uncertain,
            alternativeInterpretations = alts
        )
    }
}
