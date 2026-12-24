package app.bliss.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CallSummaryTest {
    @Test fun whatsAppWording() {
        assertEquals("Missed video call", callSummary("video call · missed", false))
        assertEquals("Video call · No answer", callSummary("video call · missed", true))
        assertEquals("Video call · Missed", callSummary("video call · missed", null))
        assertEquals("Incoming voice call", callSummary("audio call · answered", false))
        assertEquals("Outgoing voice call", callSummary("audio call · answered", true))
        assertEquals("Voice call · Declined", callSummary("audio call · declined", true))
        assertEquals("Video call · Calling…", callSummary("video call · ringing", true))
    }

    @Test fun ordinaryTextIsLeftAlone() {
        assertNull(callSummary("let's do a video call · later today", false))
        assertNull(callSummary("Security code changed", null))
    }
}

class CallTimeTest {
    private val zone = java.time.ZoneOffset.UTC
    private val today = java.time.LocalDate.of(2026, 12, 24)
    private fun at(y: Int, m: Int, d: Int) = java.time.LocalDateTime.of(y, m, d, 22, 57).toEpochSecond(zone)

    @Test fun relativeDays() {
        org.junit.Assert.assertTrue(callTime(at(2026, 12, 24), today, zone).startsWith("Today, "))
        org.junit.Assert.assertTrue(callTime(at(2026, 12, 23), today, zone).startsWith("Yesterday, "))
        org.junit.Assert.assertTrue(callTime(at(2026, 12, 20), today, zone).startsWith("December 20, "))
        org.junit.Assert.assertTrue(callTime(at(2025, 3, 2), today, zone).startsWith("March 2, 2025, "))
    }
}
