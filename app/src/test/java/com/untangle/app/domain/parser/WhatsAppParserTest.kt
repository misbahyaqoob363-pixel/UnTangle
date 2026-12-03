package com.untangle.app.domain.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsAppParserTest {

    @Test
    fun `parses Android 24h and multiline Roman Urdu messages while ignoring system notice`() {
        val raw = """
            12/05/2025, 14:30 - Messages and calls are end-to-end encrypted.
            12/05/2025, 14:32 - Aisha: Assalam o alaikum! Exam ki taiyari kaisi hai?
            Aur khana khaya ya nahi?
            12/05/2025, 14:35 - Zara: Abhi just start kiya hai 😅
            12/05/2025, 14:36 - Aisha: Good, breaks lena mat bhoolna
        """.trimIndent()

        val result = WhatsAppParser.parse("chat.txt", raw)

        assertEquals(3, result.messages.size)
        assertEquals(listOf("Aisha", "Zara"), result.participants)
        assertTrue(result.messages[0].text.contains("Aur khana khaya ya nahi?"))
        assertEquals("Aisha", result.messages[0].speaker)
    }

    @Test
    fun `parses iOS bracketed 12h format with directional marks and narrow spaces`() {
        val raw = "\u200e[14/05/25, 9:15:22\u202fpm] Alex: Hey, are we still on for tomorrow?\n" +
            "[14/05/25, 9:18:05\u202fpm] Maya: Yes! Let's meet at 6."

        val result = WhatsAppParser.parse("ios_export.txt", raw)

        assertEquals(2, result.messages.size)
        assertEquals("Alex", result.messages[0].speaker)
        assertEquals("Maya", result.messages[1].speaker)
        assertEquals("14/05/25 9:15:22 pm", result.messages[0].timestamp)
    }

    @Test
    fun `parses CSV chat export with quoted commas`() {
        val csv = """
            timestamp,sender,message
            "2025-05-12 10:00","Alex","Hey, did you get home safe?"
            "2025-05-12 10:05","Maya","Yes, just got back, thanks for asking!"
        """.trimIndent()

        val result = WhatsAppParser.parse("export.csv", csv)

        assertEquals(2, result.messages.size)
        assertEquals("CSV Transcript", result.formatDetected)
        assertEquals("Hey, did you get home safe?", result.messages[0].text)
    }
}
