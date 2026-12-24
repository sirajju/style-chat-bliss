package app.bliss.mobile.snap

import app.bliss.mobile.*
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.Rule
import org.junit.Test

class PageSnapshots {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, showSystemUi = false)

    @Test fun profile() {
        val s = Screen(page = Page.Profile, server = "https://example.test/", account = me, profile = sample, originalProfile = sample)
        val model = paparazzi.model(s)
        paparazzi.screen { ProfileScreen(s, model) }
    }

    private val prefs = Preferences(true, true, false, true,
        listOf(LinkedDevice("a".repeat(24), "Pixel 8", 1766500000, false), LinkedDevice("b".repeat(24), "", 1766400000, true)),
        "a".repeat(24), false, false)
    private val blocked = Chat("c9", "Spam Caller", "", 0, 0, false, false, false, blocked = true)

    @Test fun privacy() {
        val s = Screen(page = Page.Settings, server = "https://example.test/", account = me, preferences = prefs, chats = listOf(blocked))
        val model = paparazzi.model(s)
        paparazzi.screen { PrivacyPage(s, model, false, "", {}) }
    }

    @Test fun privacyLastSeen() {
        val s = Screen(page = Page.Settings, server = "https://example.test/", account = me, preferences = prefs)
        val model = paparazzi.model(s)
        paparazzi.screen { PrivacyPage(s, model, false, "", {}, start = "presence") }
    }

    @Test fun privacyDevices() {
        val s = Screen(page = Page.Settings, server = "https://example.test/", account = me, preferences = prefs)
        val model = paparazzi.model(s)
        paparazzi.screen { PrivacyPage(s, model, false, "", {}, start = "devices") }
    }

    @Test fun notifications() {
        val s = Screen(page = Page.Settings, server = "https://example.test/", account = me, preferences = prefs, notificationsOnly = true)
        val model = paparazzi.model(s)
        paparazzi.screen { NotificationsPage(s, model) }
    }
}
