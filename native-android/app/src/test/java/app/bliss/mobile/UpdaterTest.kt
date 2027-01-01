package app.bliss.mobile

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class UpdaterTest {
    private val sha = "a".repeat(64)
    private fun platform(app: JSONObject?) = JSONObject().put("android", app ?: JSONObject.NULL)

    @Test fun readsTheServersRelease() {
        val release = releaseFrom(platform(JSONObject().put("path", "/download/bliss.apk").put("version", "1.0.2")
            .put("code", 46).put("size", 1234).put("sha256", sha)), "https://chat.example/")
        assertEquals(AppRelease("1.0.2", 46, 1234, sha, "https://chat.example/download/bliss.apk"), release)
    }

    @Test fun silentUpdatesWaitUntilBlissIsLeftAlone() {
        assertEquals(UpdateStep.Wait, updateStep(silent = true, foreground = true, now = false))
        assertEquals(UpdateStep.Wait, updateStep(silent = true, foreground = false, now = false))
        assertEquals(UpdateStep.Install, updateStep(silent = true, foreground = true, now = true))
    }

    @Test fun otherwiseAndroidAsksWhileBlissIsOpen() {
        assertEquals(UpdateStep.Install, updateStep(silent = false, foreground = true, now = false))
        assertEquals(UpdateStep.NextOpen, updateStep(silent = false, foreground = false, now = false))
    }

    /** Without this one Android quietly ignores the request and shows its dialog. */
    @Test fun declaresSilentUpdates() =
        assertTrue(java.io.File("src/main/AndroidManifest.xml").readText().contains("android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION"))

    @Test fun ignoresAnythingIncompleteOrForeign() {
        val good = JSONObject().put("path", "/download/bliss.apk").put("code", 46).put("size", 10).put("sha256", sha)
        assertNull(releaseFrom(platform(null), "https://x"))
        assertNull(releaseFrom(platform(JSONObject(good.toString()).put("path", "https://evil.example/a.apk")), "https://x"))
        assertNull(releaseFrom(platform(JSONObject(good.toString()).put("code", 0)), "https://x"))
        assertNull(releaseFrom(platform(JSONObject(good.toString()).put("sha256", "nothex")), "https://x"))
        assertNull(releaseFrom(platform(JSONObject(good.toString()).put("size", 0)), "https://x"))
        assertNotNull(releaseFrom(platform(good), "https://x"))
    }

    @Test fun aDownloadIsOnlyAnnouncedWhileBlissIsUsed() {
        val download = UpdateState.Downloading("1.0.31", 40)
        assertEquals(download, noticeFor(download, inFront = true))
        assertNull(noticeFor(download, inFront = false))
        for (other in listOf(UpdateState.Idle, UpdateState.Checking, UpdateState.Waiting("1.0.31"), UpdateState.Ready("1.0.31"), UpdateState.Failed("1.0.31")))
            assertNull(noticeFor(other, inFront = true))
    }

    @Test fun aSilentInstallOnlyWaitsWhatIsLeftOfTheMinute() {
        assertEquals(600, quietWait(now = 5_000, left = 5_000, wait = 600))
        assertEquals(200, quietWait(now = 5_000, left = 4_600, wait = 600))
        assertEquals(0, quietWait(now = 5_000, left = 1_000, wait = 600))
        assertEquals(600, quietWait(now = 5_000, left = 0, wait = 600))      // never recorded
        assertEquals(600, quietWait(now = 5_000, left = 9_000, wait = 600))  // the clock was set back
    }

    @Test fun closingBlissInstallsAtOnceAndUsingItNever() {
        assertEquals(0, installWait(foreground = false, closed = true, now = 5_000, left = 4_990, wait = 600))
        assertEquals(0, installWait(foreground = false, closed = true, now = 5_000, left = 0, wait = 600))   // ended without a word
        assertEquals(590, installWait(foreground = false, closed = false, now = 5_000, left = 4_990, wait = 600))
        assertEquals(600, installWait(foreground = true, closed = false, now = 5_000, left = 1_000, wait = 600))
        assertEquals(600, installWait(foreground = true, closed = true, now = 5_000, left = 1_000, wait = 600))
    }

    @Test fun anUpdatePushIsForThisPhonesAccountAndNotAMessage() {
        val push = mapOf("kind" to "update", "binding" to "b1", "expires" to "200")
        assertTrue(updatePush(push, "b1", 100))
        assertFalse(updatePush(push, "other", 100))
        assertFalse(updatePush(push, null, 100))
        assertFalse(updatePush(push, "b1", 200))
        assertFalse(updatePush(push + ("kind" to "message"), "b1", 100))
        assertFalse(validAlert(push, "b1", 100)) // never shown as a notification
    }

    @Test fun declaresTheBackgroundCheck() =
        assertTrue(java.io.File("src/main/AndroidManifest.xml").readText().contains(".UpdateCheckJob"))
}
