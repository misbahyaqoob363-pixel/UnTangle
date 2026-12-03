package com.untangle.app.domain.parser

import com.untangle.app.domain.model.ChatMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMetricsTest {

    @Test
    fun `computes initiation share, median latency, double text, and unanswered gaps`() {
        val msgs = listOf(
            // Thread 1 initiated by Aisha
            ChatMessage(1, "12/05/2025 09:00", "Aisha", "Good morning!"),
            ChatMessage(2, "12/05/2025 09:10", "Zara", "Morning!"),
            // Double text by Zara within 2 mins
            ChatMessage(3, "12/05/2025 09:12", "Zara", "Did you sleep well?"),
            ChatMessage(4, "12/05/2025 09:14", "Aisha", "Yes sorry for late reply"),
            // Gap > 12h -> unanswered turn by Aisha, then Thread 2 initiated by Zara
            ChatMessage(5, "13/05/2025 10:00", "Zara", "How did the interview go?"),
            ChatMessage(6, "13/05/2025 10:30", "Aisha", "Went great! Maaf karna busy thi")
        )

        val stats = ChatMetrics.compute(msgs, "Aisha", "Zara")

        assertEquals(6, stats.totalMessages)
        assertEquals(50.0, stats.shareA, 0.1)
        assertEquals(50.0, stats.shareB, 0.1)
        assertEquals(50.0, stats.initiationA, 0.1)
        assertEquals(50.0, stats.initiationB, 0.1)
        assertEquals(1, stats.doubleTextB)
        assertEquals(1, stats.unansweredA)
        assertEquals(2, stats.apologyCountA) // "sorry" + "Maaf"
        assertTrue(stats.medianReplyDelayA > 0.0)
        assertEquals(10.0, stats.medianReplyDelayB, 0.1)
        assertEquals(1, stats.conflictTimeline.size)
    }

    @Test
    fun `formats delay minutes cleanly`() {
        assertEquals("n/a", ChatMetrics.formatDelayMinutes(0.0))
        assertEquals("14m", ChatMetrics.formatDelayMinutes(14.2))
        assertEquals("1h 15m", ChatMetrics.formatDelayMinutes(75.0))
    }
}
