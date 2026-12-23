package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException

class CallHealthTest {
    @Test fun callHistoryDistinguishesMissedFromUnanswered() {
        val call = RecentCall("id", "chat", "Test", false, 1, "missed", false)
        assertEquals("missed", call.displayOutcome())
        assertEquals("unanswered", call.copy(outgoing = true).displayOutcome())
        assertEquals("answered", call.copy(outgoing = true, outcome = "answered").displayOutcome())
    }

    @Test fun failedSetupHasDeadline() {
        val link = CallHealth(100)
        assertEquals("Connecting…", link.label)
        assertFalse(link.expired(45099))
        assertTrue(link.expired(45100))
        link.media(true, 45101)
        assertTrue(link.expired(45102))
    }

    @Test fun pollAndMediaRecoverIndependently() {
        val link = CallHealth(0)
        link.media(true, 100)
        link.poll(false, 200)
        link.media(false, 300)
        link.poll(true, 400)
        assertTrue(link.reconnecting)
        link.media(true, 500)
        assertEquals("Connected", link.label)
        assertFalse(link.expired(99000))
        assertFalse(link.takeRestart(true, true, 99000))
    }

    @Test fun repeatedFailuresDoNotExtendDeadline() {
        val link = CallHealth(0)
        link.media(true, 1)
        link.poll(false, 100)
        link.poll(false, 14999)
        link.media(true, 15000)
        link.poll(true, 15100)
        assertTrue(link.expired(15100))
        val other = CallHealth(0)
        other.media(false, 1000)
        other.media(false, 29999)
        assertTrue(other.expired(31000))
        assertFalse(other.takeRestart(true, true, 31000))
    }

    @Test fun onlyStableCallerCanRestartTwicePerOutage() {
        val link = CallHealth(0)
        link.media(false, 0)
        assertFalse(link.takeRestart(true, true, 4999))
        assertFalse(link.takeRestart(false, true, 5000))
        assertFalse(link.takeRestart(true, false, 5000))
        link.poll(false, 5000)
        assertFalse(link.takeRestart(true, true, 5000))
        link.poll(true, 5100)
        assertTrue(link.takeRestart(true, true, 5100))
        assertFalse(link.takeRestart(true, true, 10099))
        assertTrue(link.takeRestart(true, true, 10100))
        assertFalse(link.takeRestart(true, true, 15100))
        link.media(true, 16000)
        link.media(false, 17000)
        assertTrue(link.takeRestart(true, true, 22000))
    }

    @Test fun onlyTransientPollFailuresAreRetried() {
        assertTrue(retryCallPoll(SocketTimeoutException()))
        assertTrue(retryCallPoll(ApiFailure(503, "")))
        assertFalse(retryCallPoll(SSLHandshakeException("invalid")))
        for (code in listOf(401, 403, 404, 409, 429)) assertFalse(retryCallPoll(ApiFailure(code, "")))
    }

    @Test fun onlyUnambiguousIncomingRingsQualify() {
        val call = CallInfo("id","a","b","Alice","Bob",false,"ringing")
        assertEquals(call, listOf(call).incomingFor("b"))
        assertNull(listOf(call).incomingFor("a"))
        assertNull(listOf(call, call.copy(id = "other")).incomingFor("b"))
        for (state in listOf("accepted", "ended"))
            assertNull(listOf(call.copy(status = state)).incomingFor("b"))
    }
}
