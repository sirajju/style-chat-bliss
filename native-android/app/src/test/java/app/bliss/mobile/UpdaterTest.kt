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

    @Test fun ignoresAnythingIncompleteOrForeign() {
        val good = JSONObject().put("path", "/download/bliss.apk").put("code", 46).put("size", 10).put("sha256", sha)
        assertNull(releaseFrom(platform(null), "https://x"))
        assertNull(releaseFrom(platform(JSONObject(good.toString()).put("path", "https://evil.example/a.apk")), "https://x"))
        assertNull(releaseFrom(platform(JSONObject(good.toString()).put("code", 0)), "https://x"))
        assertNull(releaseFrom(platform(JSONObject(good.toString()).put("sha256", "nothex")), "https://x"))
        assertNull(releaseFrom(platform(JSONObject(good.toString()).put("size", 0)), "https://x"))
        assertNotNull(releaseFrom(platform(good), "https://x"))
    }
}
