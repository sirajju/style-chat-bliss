package app.bliss.mobile

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PlatformGateTest {
    @Test fun serverRefusalsBecomeOnePage() {
        assertEquals(Gate("pending", "", 0), PlatformGate.from(403, "ACCOUNT_PENDING", null))
        assertEquals(Gate("banned", "Spam", 0), PlatformGate.from(403, "ACCOUNT_BANNED", JSONObject().put("reason", "Spam")))
        assertEquals(Gate("maintenance", "Back soon", 500),
            PlatformGate.from(503, "MAINTENANCE", JSONObject().put("message", "Back soon").put("until", 500)))
        assertNull(PlatformGate.from(403, "OWNER_REQUIRED", null))
        assertNull(PlatformGate.from(500, "MAINTENANCE", null))
    }

    @Test fun pagesSayWhatIsHappening() {
        assertEquals("Reason: Spam", gateBody(Gate("banned", "Spam", 0)))
        assertTrue(gateBody(Gate("banned", "", 0)).contains("banned this account"))
        assertEquals("Back soon\nExpected back in about 2 min.", gateBody(Gate("maintenance", "Back soon", 220), now = 100))
        assertFalse(gateBody(Gate("maintenance", "", 50), now = 100).contains("Expected"))
        assertEquals("Waiting for approval", gateTitle("pending"))
    }
}
