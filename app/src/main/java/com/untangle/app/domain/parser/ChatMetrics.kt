package com.untangle.app.domain.parser

import com.untangle.app.domain.model.ChatMessage
import com.untangle.app.domain.model.DeterministicStats
import com.untangle.app.domain.model.TimelinePoint
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

object ChatMetrics {

    private val DATE_FORMATTERS = listOf(
        DateTimeFormatter.ofPattern("d/M/yyyy H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yyyy H:mm", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yyyy H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yyyy H:mm", Locale.US),
        DateTimeFormatter.ofPattern("d.M.yyyy H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("d.M.yyyy H:mm", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-M-d H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("yyyy-M-d H:mm", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yy H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yy H:mm", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yy H:mm:ss", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yy H:mm", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yy h:mm:ss a", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yy h:mm a", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yyyy h:mm:ss a", Locale.US),
        DateTimeFormatter.ofPattern("d/M/yyyy h:mm a", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yy h:mm:ss a", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yy h:mm a", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yyyy h:mm:ss a", Locale.US),
        DateTimeFormatter.ofPattern("M/d/yyyy h:mm a", Locale.US)
    )

    private val FALLBACK_TS_REGEX = Regex(
        """(\d{1,4})[/.\-](\d{1,2})[/.\-](\d{2,4}),?\s+(\d{1,2}):(\d{2})(?::(\d{2}))?\s*([APap][Mm])?"""
    )

    private val APOLOGY_WORDS = listOf(
        "sorry", "i apologize", "apologies", "my bad", "maaf", "maafi",
        "shama", "galti ho gayi", "fault meri thi", "mera kasoor"
    )

    private val QUESTION_WORDS = setOf("what", "why", "how", "kya", "kyun", "kaise")

    private val I_PRONOUNS = setOf(
        "i", "me", "my", "mine", "myself", "main", "mera", "meri", "mere", "mujhe", "mujhse"
    )

    private val YOU_PRONOUNS = setOf(
        "you", "your", "yours", "yourself", "tum", "aap", "tera", "teri", "tere",
        "tumhara", "tumhari", "apka", "apki"
    )

    private val FRICTION_TOKENS = listOf(
        "no", "never", "always", "stop", "leave", "hurt", "angry", "lie", "liar",
        "fake", "hate", "sorry", "fault", "galti", "jhoot", "masla", "chup"
    )

    fun parseTimestamp(tsStr: String): LocalDateTime? {
        val clean = tsStr
            .replace("\u202f", " ")
            .replace("\u00a0", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (clean.isEmpty()) return null

        // Normalize lowercase am/pm to uppercase AM/PM for DateTimeFormatter
        val normalizedAmPm = clean
            .replace(Regex("\\bam\\b", RegexOption.IGNORE_CASE), "AM")
            .replace(Regex("\\bpm\\b", RegexOption.IGNORE_CASE), "PM")

        for (fmt in DATE_FORMATTERS) {
            try {
                return LocalDateTime.parse(normalizedAmPm, fmt)
            } catch (_: Exception) {
            }
        }

        val m = FALLBACK_TS_REGEX.matchEntire(normalizedAmPm) ?: return null
        return try {
            val p1 = m.groupValues[1].toInt()
            val p2 = m.groupValues[2].toInt()
            val p3 = m.groupValues[3].toInt()
            val (year, month, day) = if (p1 > 31) {
                Triple(p1, p2, p3)
            } else {
                var yr = p3
                if (yr < 100) yr += 2000
                if (p2 > 12) Triple(yr, p1, p2) else Triple(yr, p2, p1)
            }
            var hour = m.groupValues[4].toInt()
            val minute = m.groupValues[5].toInt()
            val second = m.groupValues[6].takeIf { it.isNotEmpty() }?.toInt() ?: 0
            val ampm = m.groupValues[7].lowercase(Locale.US)
            if (ampm == "pm" && hour < 12) hour += 12
            else if (ampm == "am" && hour == 12) hour = 0
            LocalDateTime.of(year, month, day, hour, minute, second)
        } catch (_: Exception) {
            null
        }
    }

    fun compute(messages: List<ChatMessage>, personA: String, personB: String): DeterministicStats {
        val filtered = messages.filter { it.speaker == personA || it.speaker == personB }
        val total = filtered.size
        if (total == 0) return DeterministicStats()

        val counts = mutableMapOf(personA to 0, personB to 0)
        val questions = mutableMapOf(personA to 0, personB to 0)
        val apologies = mutableMapOf(personA to 0, personB to 0)
        val iWords = mutableMapOf(personA to 0, personB to 0)
        val youWords = mutableMapOf(personA to 0, personB to 0)
        val lateNight = mutableMapOf(personA to 0, personB to 0)
        val doubleTexts = mutableMapOf(personA to 0, personB to 0)
        val initiations = mutableMapOf(personA to 0, personB to 0)
        val unanswered = mutableMapOf(personA to 0, personB to 0)
        val turnStarts = mutableMapOf(personA to 0, personB to 0)
        val replyDelays = mutableMapOf(personA to mutableListOf<Double>(), personB to mutableListOf())

        val parsedDates = filtered.map { parseTimestamp(it.timestamp) }

        for (i in filtered.indices) {
            val m = filtered[i]
            val speaker = m.speaker
            counts[speaker] = (counts[speaker] ?: 0) + 1
            val textLower = m.text.lowercase(Locale.US)

            if (APOLOGY_WORDS.any { w -> Regex("""\b${Regex.escape(w)}\b""").containsMatchIn(textLower) }) {
                apologies[speaker] = (apologies[speaker] ?: 0) + 1
            }

            val tokens = Regex("""\b\p{L}+\b""").findAll(textLower).map { it.value }.toList()
            if (textLower.contains('?') || tokens.any { it in QUESTION_WORDS }) {
                questions[speaker] = (questions[speaker] ?: 0) + 1
            }
            for (t in tokens) {
                when (t) {
                    in I_PRONOUNS -> iWords[speaker] = (iWords[speaker] ?: 0) + 1
                    in YOU_PRONOUNS -> youWords[speaker] = (youWords[speaker] ?: 0) + 1
                }
            }

            val dt = parsedDates[i]
            if (dt != null && (dt.hour >= 23 || dt.hour < 5)) {
                lateNight[speaker] = (lateNight[speaker] ?: 0) + 1
            }
        }

        for (i in filtered.indices) {
            val curr = filtered[i]
            val currSpeaker = curr.speaker
            val currDt = parsedDates[i]

            if (i == 0) {
                initiations[currSpeaker] = (initiations[currSpeaker] ?: 0) + 1
                turnStarts[currSpeaker] = (turnStarts[currSpeaker] ?: 0) + 1
            } else {
                val prev = filtered[i - 1]
                val prevSpeaker = prev.speaker
                val prevDt = parsedDates[i - 1]

                if (currSpeaker != prevSpeaker) {
                    turnStarts[currSpeaker] = (turnStarts[currSpeaker] ?: 0) + 1
                }

                if (currDt != null && prevDt != null) {
                    val diffSeconds = Duration.between(prevDt, currDt).seconds.toDouble()
                    val diffHours = diffSeconds / 3600.0
                    val diffMins = diffSeconds / 60.0

                    if (diffHours >= 4.0) {
                        initiations[currSpeaker] = (initiations[currSpeaker] ?: 0) + 1
                    }

                    if (currSpeaker != prevSpeaker) {
                        if (diffMins in 0.0..1440.0) {
                            replyDelays[currSpeaker]?.add(diffMins)
                        }
                    } else {
                        if (diffSeconds in 1.0..600.0) {
                            doubleTexts[currSpeaker] = (doubleTexts[currSpeaker] ?: 0) + 1
                        }
                    }

                    if (diffHours >= 12.0) {
                        unanswered[prevSpeaker] = (unanswered[prevSpeaker] ?: 0) + 1
                    }
                }
            }
        }

        // Conflict timeline buckets of 50 messages
        val timeline = mutableListOf<TimelinePoint>()
        val bucketSize = 50
        var start = 0
        while (start < total) {
            val end = min(total, start + bucketSize)
            val chunk = filtered.subList(start, end)
            var frictionHits = 0
            for (m in chunk) {
                val tl = m.text.lowercase(Locale.US)
                if (tl.contains('!') || tl.contains('?') || FRICTION_TOKENS.any { tl.contains(it) }) {
                    frictionHits++
                }
            }
            val intensity = min(100, ((frictionHits.toDouble() / chunk.size) * 100.0).toInt())
            timeline.add(
                TimelinePoint(
                    bucket = "Msgs ${start + 1}-$end",
                    frictionScore = intensity,
                    messageCount = chunk.size
                )
            )
            start += bucketSize
        }

        val initTotal = (initiations[personA] ?: 0) + (initiations[personB] ?: 0)
        val safeInitTotal = if (initTotal > 0) initTotal.toDouble() else 1.0

        fun avgDelay(p: String): Double {
            val list = replyDelays[p].orEmpty()
            return if (list.isEmpty()) 0.0 else ((list.average() * 10.0).roundToInt() / 10.0)
        }

        fun medianDelay(p: String): Double {
            val list = replyDelays[p].orEmpty().sorted()
            if (list.isEmpty()) return 0.0
            val mid = list.size / 2
            val med = if (list.size % 2 == 0) (list[mid - 1] + list[mid]) / 2.0 else list[mid]
            return (med * 10.0).roundToInt() / 10.0
        }

        fun round1(value: Double): Double = (value * 10.0).roundToInt() / 10.0
        fun round2(value: Double): Double = (value * 100.0).roundToInt() / 100.0

        val countA = counts[personA] ?: 0
        val countB = counts[personB] ?: 0
        val unansA = unanswered[personA] ?: 0
        val unansB = unanswered[personB] ?: 0
        val turnsA = (turnStarts[personA] ?: 0).coerceAtLeast(1)
        val turnsB = (turnStarts[personB] ?: 0).coerceAtLeast(1)

        return DeterministicStats(
            totalMessages = total,
            shareA = round1((countA.toDouble() / total) * 100.0),
            shareB = round1((countB.toDouble() / total) * 100.0),
            initiationA = round1(((initiations[personA] ?: 0) / safeInitTotal) * 100.0),
            initiationB = round1(((initiations[personB] ?: 0) / safeInitTotal) * 100.0),
            avgReplyDelayA = avgDelay(personA),
            avgReplyDelayB = avgDelay(personB),
            medianReplyDelayA = medianDelay(personA),
            medianReplyDelayB = medianDelay(personB),
            questionCountA = questions[personA] ?: 0,
            questionCountB = questions[personB] ?: 0,
            apologyCountA = apologies[personA] ?: 0,
            apologyCountB = apologies[personB] ?: 0,
            iVsYouA = round2((iWords[personA] ?: 0).toDouble() / (youWords[personA] ?: 0).coerceAtLeast(1)),
            iVsYouB = round2((iWords[personB] ?: 0).toDouble() / (youWords[personB] ?: 0).coerceAtLeast(1)),
            lateNightA = round1(((lateNight[personA] ?: 0).toDouble() / countA.coerceAtLeast(1)) * 100.0),
            lateNightB = round1(((lateNight[personB] ?: 0).toDouble() / countB.coerceAtLeast(1)) * 100.0),
            doubleTextA = doubleTexts[personA] ?: 0,
            doubleTextB = doubleTexts[personB] ?: 0,
            unansweredA = unansA,
            unansweredB = unansB,
            unansweredRateA = round1((unansA.toDouble() / turnsA) * 100.0),
            unansweredRateB = round1((unansB.toDouble() / turnsB) * 100.0),
            conflictTimeline = timeline
        )
    }

    fun formatDelayMinutes(minutes: Double): String {
        if (minutes <= 0.0) return "n/a"
        val mins = minutes.roundToInt()
        return when {
            mins < 1 -> "<1m"
            mins < 60 -> "${mins}m"
            else -> {
                val h = mins / 60
                val m = mins % 60
                if (m == 0) "${h}h" else "${h}h ${m}m"
            }
        }
    }
}
