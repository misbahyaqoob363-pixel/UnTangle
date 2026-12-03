package com.untangle.app.domain.parser

import com.untangle.app.domain.model.ChatMessage
import com.untangle.app.domain.model.ParsedChatResult
import java.util.Locale

object WhatsAppParser {

    // Matches Android & iOS WhatsApp formats (12h/24h, dot/slash/dash dates, optional brackets, optional seconds)
    private val WHATSAPP_LINE_REGEX = Regex(
        """^\[?(\d{1,4}[/.\-]\d{1,2}[/.\-]\d{2,4}),?\s+(\d{1,2}:\d{2}(?::\d{2})?(?:\s?[APap][Mm])?)\]?\s*(?:-\s*)?([^:]{1,64}?):\s(.*)$"""
    )

    private val SYSTEM_LINE_REGEX = Regex(
        """^\[?\d{1,4}[/.\-]\d{1,2}[/.\-]\d{2,4},?\s+\d{1,2}:\d{2}(?::\d{2})?(?:\s?[APap][Mm])?\]?\s*-\s*.*$"""
    )

    private val SYSTEM_TEXT_SNIPPETS = listOf(
        "messages and calls are end-to-end encrypted",
        "created group",
        "added you",
        "changed the subject",
        "changed this group's icon",
        "security code changed"
    )

    fun parse(filename: String, rawText: String, minMessages: Int = 2): ParsedChatResult {
        val cleanText = rawText
            .removePrefix("\ufeff")
            .replace("\u200e", "")
            .replace("\u200f", "")
            .replace("\u202f", " ")
            .replace("\u00a0", " ")

        val isCsv = filename.lowercase(Locale.US).endsWith(".csv") || looksLikeCsv(cleanText)
        val rawMessages = if (isCsv) parseCsv(cleanText) else parseWhatsAppText(cleanText)

        if (rawMessages.size < minMessages) {
            throw IllegalArgumentException(
                "Only ${rawMessages.size} message(s) parsed. Check that the file is a valid WhatsApp .txt export or .csv with sender and message columns."
            )
        }

        val indexed = rawMessages.mapIndexed { idx, msg ->
            msg.copy(index = idx + 1)
        }
        val counts = indexed.groupingBy { it.speaker }.eachCount()
        val participants = counts.entries
            .sortedByDescending { it.value }
            .map { it.key }

        return ParsedChatResult(
            messages = indexed,
            participants = participants,
            messageCountsByParticipant = counts,
            formatDetected = if (isCsv) "CSV Transcript" else "WhatsApp Export (.txt)"
        )
    }

    fun parseWhatsAppText(text: String): List<ChatMessage> {
        val msgs = mutableListOf<ChatMessage>()
        val lines = text.lines()

        for (rawLine in lines) {
            val line = rawLine.replace("\u200e", "").replace("\u200f", "").replace("\u202f", " ")
            val match = WHATSAPP_LINE_REGEX.matchEntire(line)
            if (match != null) {
                val datePart = match.groupValues[1].trim()
                val timePart = match.groupValues[2].trim()
                val sender = match.groupValues[3].trim()
                val body = match.groupValues[4]

                if (isIgnoredSystemNotice(sender, body)) continue

                msgs.add(
                    ChatMessage(
                        index = msgs.size + 1,
                        timestamp = "$datePart $timePart",
                        speaker = sender,
                        text = body
                    )
                )
            } else if (SYSTEM_LINE_REGEX.matches(line)) {
                // System message without "Sender: Message" colon (e.g. encryption notice) — skip
                continue
            } else if (msgs.isNotEmpty() && line.isNotBlank()) {
                val last = msgs.last()
                msgs[msgs.lastIndex] = last.copy(text = "${last.text}\n$line")
            }
        }
        return msgs
    }

    private fun isIgnoredSystemNotice(sender: String, body: String): Boolean {
        val lowerBody = body.lowercase(Locale.US).trim()
        if (SYSTEM_TEXT_SNIPPETS.any { lowerBody.contains(it) }) return true
        if (sender.isBlank()) return true
        return false
    }

    private fun looksLikeCsv(text: String): Boolean {
        val firstLine = text.lineSequence().firstOrNull { it.isNotBlank() }?.lowercase(Locale.US) ?: return false
        val hasComma = firstLine.contains(",")
        val hasCsvHeader = (firstLine.contains("sender") || firstLine.contains("author") || firstLine.contains("from") || firstLine.contains("name")) &&
            (firstLine.contains("message") || firstLine.contains("text") || firstLine.contains("content") || firstLine.contains("body"))
        return hasComma && hasCsvHeader
    }

    fun parseCsv(text: String): List<ChatMessage> {
        val rows = parseCsvRows(text)
        if (rows.size < 2) return emptyList()

        val headers = rows.first().map { it.lowercase(Locale.US).trim() }
        val senderIdx = headers.indexOfFirst { it in listOf("sender", "author", "name", "from") }
        val textIdx = headers.indexOfFirst { it in listOf("message", "text", "content", "body") }
        val tsIdx = headers.indexOfFirst { it in listOf("timestamp", "date", "time", "datetime") }

        if (senderIdx == -1 || textIdx == -1) {
            throw IllegalArgumentException("CSV must contain sender/author and message/text columns.")
        }

        val msgs = mutableListOf<ChatMessage>()
        for (row in rows.drop(1)) {
            val sender = row.getOrNull(senderIdx)?.trim().orEmpty()
            val body = row.getOrNull(textIdx)?.trim().orEmpty()
            val ts = if (tsIdx != -1) row.getOrNull(tsIdx)?.trim().orEmpty() else ""
            if (sender.isNotEmpty() && body.isNotEmpty()) {
                msgs.add(
                    ChatMessage(
                        index = msgs.size + 1,
                        timestamp = ts,
                        speaker = sender,
                        text = body
                    )
                )
            }
        }
        return msgs
    }

    private fun parseCsvRows(input: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val currentField = StringBuilder()
        var inQuotes = false
        var i = 0

        while (i < input.length) {
            val c = input[i]
            when {
                c == '"' -> {
                    if (inQuotes && i + 1 < input.length && input[i + 1] == '"') {
                        currentField.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                c == ',' && !inQuotes -> {
                    currentRow.add(currentField.toString())
                    currentField.setLength(0)
                }
                (c == '\n' || c == '\r') && !inQuotes -> {
                    if (c == '\r' && i + 1 < input.length && input[i + 1] == '\n') {
                        i++
                    }
                    currentRow.add(currentField.toString())
                    currentField.setLength(0)
                    if (currentRow.any { it.isNotEmpty() }) {
                        rows.add(currentRow.toList())
                    }
                    currentRow.clear()
                }
                else -> currentField.append(c)
            }
            i++
        }
        if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentField.toString())
            if (currentRow.any { it.isNotEmpty() }) {
                rows.add(currentRow.toList())
            }
        }
        return rows
    }
}
