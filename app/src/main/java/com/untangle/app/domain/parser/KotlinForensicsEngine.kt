package com.untangle.app.domain.parser

import com.untangle.app.domain.model.BehavioralEpisode
import com.untangle.app.domain.model.BehaviorTaxonomy
import com.untangle.app.domain.model.ChatMessage
import com.untangle.app.domain.model.ConflictLoop
import com.untangle.app.domain.model.DeterministicStats
import com.untangle.app.domain.model.FlagSeverity
import com.untangle.app.domain.model.ForensicChapter
import com.untangle.app.domain.model.ForensicTimeline
import com.untangle.app.domain.model.LensAlignmentNotice
import com.untangle.app.domain.model.PowerDynamic
import java.time.Duration
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full-Chat Forensic Timeline, Conflict-Loop, Power-Dynamic, Lens-Fit, and Behavioral Episode Analyzer.
 * Runs deterministically across 100% of parsed messages on-device at zero API cost.
 */
object KotlinForensicsEngine {

    private val MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM", Locale.US)
    private val DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

    fun buildForensics(
        messages: List<ChatMessage>,
        personA: String,
        personB: String,
        stats: DeterministicStats
    ): ForensicTimeline {
        if (messages.isEmpty()) {
            return ForensicTimeline(
                powerDynamic = PowerDynamic(
                    pursuer = "balanced",
                    withholder = "balanced",
                    loopSummary = "Insufficient messages to establish a recurring loop.",
                    trajectory = "Insufficient timeline data."
                )
            )
        }

        val parsedTimes = messages.map { ChatMetrics.parseTimestamp(it.timestamp) }

        // 1. Chronological chapters (1..4)
        val chapterCount = when {
            messages.size >= 400 -> 4
            messages.size >= 120 -> 3
            messages.size >= 30 -> 2
            else -> 1
        }
        val chunkSize = ceil(messages.size.toDouble() / chapterCount).toInt().coerceAtLeast(1)
        val chapters = mutableListOf<ForensicChapter>()

        for (c in 0 until chapterCount) {
            val start = c * chunkSize
            if (start >= messages.size) break
            val end = min(messages.size, (c + 1) * chunkSize)
            var countA = 0
            var countB = 0
            var redHits = 0
            var yellowHits = 0
            var greenHits = 0
            val latA = mutableListOf<Int>()
            val latB = mutableListOf<Int>()

            for (i in start until end) {
                val m = messages[i]
                val isA = m.speaker.equals(personA, ignoreCase = true)
                if (isA) countA++ else countB++

                val t = m.text
                val isProtective = BehaviorTaxonomy.isProtectiveConcern(t)
                if (!isProtective && (BehaviorTaxonomy.RED_PATTERN.containsMatchIn(t) || BehaviorTaxonomy.isDramaNonApology(t))) {
                    redHits++
                }
                if (BehaviorTaxonomy.YELLOW_PATTERN.containsMatchIn(t)) yellowHits++
                if ((BehaviorTaxonomy.GREEN_PATTERN.containsMatchIn(t) || isProtective) && !BehaviorTaxonomy.isDramaNonApology(t)) {
                    greenHits++
                }

                if (i > start && !messages[i - 1].speaker.equals(m.speaker, ignoreCase = true)) {
                    val prevTime = parsedTimes[i - 1]
                    val currTime = parsedTimes[i]
                    if (prevTime != null && currTime != null) {
                        val diffMin = Duration.between(prevTime, currTime).toMinutes().toInt()
                        if (diffMin in 0..(72 * 60)) {
                            if (isA) latA.add(diffMin) else latB.add(diffMin)
                        }
                    }
                }
            }

            val total = (end - start).coerceAtLeast(1)
            val startMonth = parsedTimes[start]?.format(MONTH_FMT) ?: messages[start].timestamp.take(10).ifBlank { "Start" }
            val endMonth = parsedTimes[end - 1]?.format(MONTH_FMT) ?: messages[end - 1].timestamp.take(10).ifBlank { "End" }

            chapters += ForensicChapter(
                chapter = c + 1,
                period = "$startMonth to $endMonth",
                totalMessages = total,
                shareAPct = ((countA * 100.0) / total).roundToInt(),
                shareBPct = ((countB * 100.0) / total).roundToInt(),
                medianReplyAMin = medianInt(latA),
                medianReplyBMin = medianInt(latB),
                escalationSignals = redHits,
                frictionSignals = yellowHits,
                warmthSignals = greenHits
            )
        }

        // 2. Detect conflict loops (bursts followed by reply & latency gap)
        val loops = mutableListOf<ConflictLoop>()
        val usedIndices = mutableSetOf<Int>()
        for (i in messages.indices) {
            if (i in usedIndices) continue
            val m = messages[i]
            val t = m.text
            if (t.length < 12) continue
            if (BehaviorTaxonomy.isProtectiveConcern(t)) continue
            if (!BehaviorTaxonomy.RED_PATTERN.containsMatchIn(t) && !BehaviorTaxonomy.isDramaNonApology(t)) continue

            var otherReply: ChatMessage? = null
            var gapHours = 0.0
            for (j in (i + 1) until min(messages.size, i + 10)) {
                if (!messages[j].speaker.equals(m.speaker, ignoreCase = true)) {
                    otherReply = messages[j]
                    val t1 = parsedTimes[i]
                    val t2 = parsedTimes[j]
                    if (t1 != null && t2 != null) {
                        val mins = Duration.between(t1, t2).toMinutes().coerceAtLeast(0L)
                        gapHours = ((mins / 60.0) * 10.0).roundToInt() / 10.0
                    }
                    break
                }
            }

            for (k in max(0, i - 4)..min(messages.lastIndex, i + 8)) {
                usedIndices.add(k)
            }

            val isEscA = m.speaker.equals(personA, ignoreCase = true)
            loops += ConflictLoop(
                date = parsedTimes[i]?.format(DATE_FMT) ?: m.timestamp.take(10),
                escalator = if (isEscA) "A" else "B",
                escalatorName = if (isEscA) personA else personB,
                msgId = m.index,
                quote = clipQuote(m.text, 140),
                responsePerson = otherReply?.let { if (it.speaker.equals(personA, ignoreCase = true)) "A" else "B" },
                responseMsgId = otherReply?.index,
                responseQuote = otherReply?.let { clipQuote(it.text, 90) },
                gapHours = gapHours
            )
        }

        val topLoops = loops
            .sortedWith(compareByDescending<ConflictLoop> { !it.responseQuote.isNullOrBlank() }.thenByDescending { it.gapHours })
            .take(5)

        // 3. Power dynamic & trajectory
        val initA = stats.initiationA
        val initB = stats.initiationB
        val dblA = stats.doubleTextA
        val dblB = stats.doubleTextB

        val (pursuer, withholder) = when {
            initB - initA >= 12.0 || dblB > max(4, (dblA * 1.4).roundToInt()) -> personB to personA
            initA - initB >= 12.0 || dblA > max(4, (dblB * 1.4).roundToInt()) -> personA to personB
            else -> "mutual" to "mutual"
        }

        val trajectory = if (chapters.size >= 2) {
            val first = chapters.first()
            val last = chapters.last()
            val warmthDelta = last.warmthSignals - first.warmthSignals
            val escDelta = last.escalationSignals - first.escalationSignals
            val wSign = if (warmthDelta >= 0) "+" else ""
            val eSign = if (escDelta >= 0) "+" else ""
            "From ${first.period} to ${last.period}: warmth signals ${first.warmthSignals} -> ${last.warmthSignals} ($wSign$warmthDelta), escalation signals ${first.escalationSignals} -> ${last.escalationSignals} ($eSign$escDelta), reply latency A:${first.medianReplyAMin}m/B:${first.medianReplyBMin}m -> A:${last.medianReplyAMin}m/B:${last.medianReplyBMin}m."
        } else {
            "Single-phase timeline across ${messages.size} messages."
        }

        val loopSummary = if (pursuer != "mutual") {
            "$pursuer carries higher initiation or double-text urgency, while $withholder sets the response pace with slower or briefer replies during friction."
        } else {
            "Initiation and double-text pacing remain relatively symmetrical, with mutual alternation during disagreements."
        }

        return ForensicTimeline(
            chapters = chapters,
            conflictLoops = topLoops,
            powerDynamic = PowerDynamic(
                pursuer = pursuer,
                withholder = withholder,
                loopSummary = loopSummary,
                trajectory = trajectory
            )
        )
    }

    /**
     * Context-validated Behavioral Episode Builder:
     * Clusters adjacent high-signal messages inside overlapping windows and enforces
     * protective-concern, martyr non-apology, and single-phrase guardrails.
     */
    fun extractValidatedEpisodes(
        messages: List<ChatMessage>,
        personA: String,
        personB: String
    ): List<BehavioralEpisode> {
        if (messages.isEmpty()) return emptyList()

        val perMessage = messages.mapIndexed { idx, m ->
            BehaviorTaxonomy.classifyMessageMultiLabel(
                message = m,
                prevMessage = messages.getOrNull(idx - 1),
                nextMessage = messages.getOrNull(idx + 1)
            )
        }

        val interestingIndices = perMessage.mapIndexedNotNull { idx, cls ->
            if (cls.episodeType != "neutral_context" && cls.behaviors.isNotEmpty()) idx else null
        }
        if (interestingIndices.isEmpty()) return emptyList()

        val groups = mutableListOf<MutableList<Int>>()
        for (idx in interestingIndices) {
            val lastGroup = groups.lastOrNull()
            if (lastGroup != null &&
                idx - lastGroup.last() <= 4 &&
                perMessage[idx].episodeType == perMessage[lastGroup.first()].episodeType
            ) {
                lastGroup.add(idx)
            } else {
                groups.add(mutableListOf(idx))
            }
        }

        val episodes = mutableListOf<BehavioralEpisode>()
        groups.forEachIndexed { epIdx, group ->
            val anchor = perMessage[group.first()]
            val def = BehaviorTaxonomy.DEFINITIONS[anchor.primaryBehaviorId]
            val minEvidence = def?.minEvidence ?: 1

            // Require contextual support when multi-episode evidence is required unless severity is critical (P0)
            val isCritical = "A2" in anchor.flagIds || "B7" in anchor.flagIds
            val windowStart = max(0, group.first() - 2)
            val windowEnd = min(messages.lastIndex, group.last() + 2)
            val contextMessages = messages.subList(windowStart, windowEnd + 1)
            if (!isCritical && group.size < minEvidence && contextMessages.size < 2) {
                return@forEachIndexed
            }

            val calibratedConfidence = if (group.size == 1 && !isCritical) {
                min(anchor.confidence, 0.58)
            } else {
                anchor.confidence
            }

            val sevText = when (anchor.severity) {
                FlagSeverity.GREEN -> "positive"
                FlagSeverity.RED -> if (isCritical) "critical" else "high"
                FlagSeverity.WATCH -> "moderate"
            }

            val involvedSpeakers = group.map { messages[it].speaker }.distinct().joinToString(" & ")
            val sampleQuote = clipQuote(messages[group.first()].text, 110)

            episodes += BehavioralEpisode(
                episodeId = "EP-${(epIdx + 1).toString().padStart(3, '0')}",
                episodeType = anchor.episodeType,
                summary = "$involvedSpeakers (${group.size} message${if (group.size > 1) "s" else ""}): ${anchor.reason} e.g. \"$sampleQuote\"",
                tones = group.flatMap { perMessage[it].tones }.distinct().take(4),
                behaviors = group.flatMap { perMessage[it].behaviors }.distinct().take(4),
                confidence = ((calibratedConfidence * 100.0).roundToInt()) / 100.0,
                severity = sevText,
                sourceMessageIndices = group.map { messages[it].index },
                timestamps = group.map { messages[it].timestamp }.filter { it.isNotBlank() }.distinct(),
                alternativeExplanation = anchor.innocentAlternative
            )
        }

        return episodes
            .sortedWith(compareByDescending<BehavioralEpisode> { severityRank(it.severity) }.thenByDescending { it.confidence })
            .take(10)
    }

    /**
     * Lens-Fit check: evaluates whether the selected relationship lens matches the actual chat signals.
     */
    fun evaluateLensAlignment(
        chosenLens: String,
        messages: List<ChatMessage>
    ): LensAlignmentNotice {
        val sampleText = messages.take(120).joinToString(" ") { it.text }.lowercase(Locale.ROOT)
        val familyCue = Regex("""\b(mom|dad|mama|papa|ami|abu|ammi|abbu|bhai|api|baji|beta|beti|sister|brother|parents|family)\b""").findAll(sampleText).count()
        val spouseCue = Regex("""\b(husband|wife|hubby|wifey|marriage|anniversary|in-laws|sasural|nikah|kids|grocery|rent)\b""").findAll(sampleText).count()
        val exCue = Regex("""\b(my ex|we broke up|breakup|move on|closure|past relationship|since we split)\b""").findAll(sampleText).count()
        val workCue = Regex("""\b(deadline|manager|boss|client|sprint|meeting|invoice|office|sir|ma'am|team)\b""").findAll(sampleText).count()
        val romanceCue = Regex("""\b(love you|miss you|babe|baby|jaan|jaaneman|date|kiss|relationship|exclusiv)\b""").findAll(sampleText).count()

        val bestOther = listOf(
            "family" to familyCue * 2,
            "spouses" to spouseCue * 2,
            "ex" to exCue * 3,
            "colleagues" to workCue * 2,
            "dating" to romanceCue
        ).maxByOrNull { it.second }

        if (bestOther != null && bestOther.second >= 4 && !bestOther.first.equals(chosenLens, ignoreCase = true)) {
            return LensAlignmentNotice(
                score = 45,
                isFit = false,
                suggestedLens = bestOther.first,
                rationale = "Recurring vocabulary strongly aligns with '${bestOther.first}' relational context rather than '$chosenLens'."
            )
        }

        return LensAlignmentNotice(
            score = 88,
            isFit = true,
            suggestedLens = chosenLens,
            rationale = "Selected '$chosenLens' lens fits the observed relational pacing and vocabulary."
        )
    }

    private fun medianInt(nums: List<Int>): Int {
        if (nums.isEmpty()) return 0
        val sorted = nums.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else ((sorted[mid - 1] + sorted[mid]) / 2.0).roundToInt()
    }

    private fun severityRank(sev: String): Int = when (sev.lowercase(Locale.ROOT)) {
        "critical" -> 4
        "high" -> 3
        "moderate" -> 2
        "positive" -> 1
        else -> 0
    }

    private fun clipQuote(text: String, maxLen: Int): String {
        val clean = text.replace(Regex("\\s+"), " ").trim()
        return if (clean.length <= maxLen) clean else clean.take(maxLen).trim()
    }
}
