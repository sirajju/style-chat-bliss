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
