package app.bliss.mobile.snap

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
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

    private val now = System.currentTimeMillis() / 1000
    private val chats = listOf(
        Chat("c1", "Ansiya", "See you tomorrow \uD83D\uDC4B", now - 120, 3, false, false, false),
        Chat("c2", "Family", "Mom: Dinner at 8", now - 3600, 0, true, false, false, group = true),
        Chat("c3", "Sirajudheen Mk", "Private notes and files", now - 7200, 0, false, false, false, self = true),
        Chat("c4", "Work updates", "The build passed", now - 86400, 12, false, false, false, group = true, mutedUntil = now + 99999),
        Chat("c5", "Rahul", "Voice message", now - 172800, 0, false, false, true))

    @Test fun chatList() {
        val s = Screen(page = Page.Chats, server = "https://example.test/", account = me, chats = chats)
        val model = paparazzi.model(s)
        paparazzi.screen { ChatList(s, model) }
    }

    @Test fun conversation() {
        val chat = Chat("c1", "Ansiya", "See you", now - 60, 2, false, false, false)
        val entries = listOf(
            Entry("m1", "Are we still on for tomorrow?", false, now - 3600, false),
            Entry("m2", "Yes! 10 am at the cafe", true, now - 3500, false, status = "read", starred = true),
            Entry("m3", "I'll bring the documents", true, now - 3400, false, status = "delivered", pinned = true, edited = true),
            Entry("m4", "This one disappears", true, now - 3300, false, status = "sent", expires = now + 86400),
            Entry("m5", "Great, see you then", false, now - 120, false),
            Entry("m6", "Don't forget the umbrella", false, now - 60, false))
        val s = Screen(page = Page.History, server = "https://example.test/", account = me, chats = listOf(chat), selected = chat,
            entries = entries, security = Security("f", "1234", 1, true, null, true, true))
        val model = paparazzi.model(s)
        model.editDraft("Sure", "m5")
        paparazzi.screen { History(s, model) }
    }

    @Test fun notice() {
        val s = Screen(page = Page.Chats, server = "https://example.test/", account = me, chats = chats, notice = "Message forwarded to 2 chats.")
        val model = paparazzi.model(s)
        paparazzi.screen {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
                androidx.compose.foundation.layout.Column { ChatList(s, model) }
                NoticeSnackbar(s, model, androidx.compose.ui.Modifier.align(androidx.compose.ui.Alignment.BottomCenter))
            }
        }
    }

    @Test fun preLinkNote() {
        val chat = Chat("c1", "Ansiya", "Hi", now - 60, 0, false, false, false)
        val entries = (1..6).map { Entry("old$it", "Encrypted message", false, now - 7200 + it, false, readable = false) } +
            listOf(Entry("n1", "Hi! Linked my new phone", false, now - 120, false), Entry("n2", "Welcome back", true, now - 60, false, status = "read"))
        val s = Screen(page = Page.History, server = "https://example.test/", account = me, chats = listOf(chat), selected = chat,
            entries = entries, security = Security("f", "1234", 1, true, null, true, true))
        val model = paparazzi.model(s)
        paparazzi.screen { History(s, model) }
    }
}
