package app.bliss.mobile.snap

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.bliss.mobile.*
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import org.junit.After
import org.junit.Rule
import org.junit.Test

/** The chat with its floating header and message box, in the states that change their height. */
class IslandSnapshots {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, showSystemUi = false)
    private val now = System.currentTimeMillis() / 1000
    private val maya = Chat("c1", "Maya", "See you", now - 60, 0, false, false, false, encrypted = true)
    private val group = Chat("group-1", "Weekend football and dinner", "See you", now - 60, 0, false, false, false, group = true, encrypted = true)
    private val safe = Security("f", "1234", 1, true, null, true, true)

    @After fun light() { snapDark = false }

    private fun lines(count: Int = 14, pinned: Boolean = false) = listOf("Did you book the tickets?" to false, "Yes, two seats by the window" to true,
        "Perfect. What time do we leave?" to false, "Half past eight, so we have time for breakfast" to true, "Are we still on for tomorrow?" to false,
        "Yes! 10 am at the cafe" to true, "I'll bring the documents" to true, "Great, see you then" to false,
        "Don't forget the umbrella, it might rain in the evening" to false, "Already in my bag" to true, "You think of everything" to false,
        "One of us has to" to true, "Fair enough" to false, "Good night!" to false).takeLast(count)
        .mapIndexed { i, (text, own) -> Entry("${i + 1}", text, own, now - 3600 + i * 200, false, status = "read", pinned = pinned && i == 6) }

    private fun shoot(chat: Chat = maya, entries: List<Entry> = lines(), security: Security? = safe, dark: Boolean = false, focus: String? = null, look: Int = -1, after: Long = 0,
                      setup: (BlissModel) -> Unit = {}) {
        snapDark = dark
        val s = Screen(page = Page.History, server = "https://example.test/", account = me, chats = listOf(chat), selected = chat,
            entries = entries, security = security, focusMessage = focus)
        val model = paparazzi.model(s)
        setup(model)
        // The chat's saved wallpaper choice: the preview system can't store any.
        val looks = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(android.content.SharedPreferences::class.java)) { _, call, args ->
            if (call.name == "getInt" && !(args[0] as String).startsWith("dim.")) look else args?.getOrNull(1)
        } as android.content.SharedPreferences
        val context = object : android.content.ContextWrapper(paparazzi.context) {
            override fun getSharedPreferences(name: String?, mode: Int) = if (name == "appearance") looks else super.getSharedPreferences(name, mode)
        }
        paparazzi.screen(after = after) { androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalContext provides context) { History(s, model) } }
    }

    @Test fun idle() = shoot()
    @Test fun idleDark() = shoot(dark = true)
    @Test fun replying() = shoot(entries = lines(pinned = true)) { it.editDraft("Good night! See you at the cafe, I'll be there a little early to get the good table", "14") }
    @Test fun replyingDark() = shoot(entries = lines(pinned = true), dark = true) { it.editDraft("Good night!", "14") }
    @Test fun shortChat() = shoot(entries = lines(2))
    @Test fun emptyChat() = shoot(entries = emptyList())
    @Test fun longGroup() = shoot(chat = group)
    @Test fun notes() = shoot(chat = maya.copy(name = "Alex Reed", self = true))
    @Test fun blocked() = shoot(chat = maya.copy(blocked = true))
    @Test fun official() = shoot(chat = maya.copy(name = "Bliss", official = true))
    @Test fun waiting() = shoot(security = null)
    @Test fun notReady() = shoot(security = safe.copy(approved = false, warning = "Maya has no linked device yet."))
    @Test fun attachment() = shoot { stage(it, Draft(file = Document(null, "Tickets.pdf", "application/pdf", 48000, ByteArray(10)))) }
    @Test fun card() = shoot { stage(it, Draft(card = MessageCard.Contact("Leo Park", "+1 555 010 0199", "person@example.com"))) }
    @Test fun searching() = shoot { it.chatIntent.value = BlissModel.ChatIntent("c1", "search") }
    @Test fun selecting() = shoot(focus = "10", after = 900)
    /** Scrolled up: messages fade behind the message box as well. */
    @Test fun scrolled() = shoot(focus = "11", dark = true, after = 900)
    private fun styled(style: AppStyle, wall: StyleWall, dark: Boolean = false) {
        snapStyle = style
        snapWall = wall
        try { shoot(entries = lines(7), dark = dark) } finally { snapStyle = null; Look.style = AppStyle.Classic; snapWall = StyleWall.Pattern; Look.wall = snapWall; Look.paint = paints.first() }
    }
    @Test fun sendLater() = shoot { it.waiting.value = listOf(Scheduled("s1", java.time.ZonedDateTime.now().plusDays(1).withHour(9).withMinute(0).toEpochSecond(), 1, "pending", null, chat = "c1")) }
    /** A style somebody shared wins over the app's own. */
    @Test fun styleShared() = shoot(chat = maya.copy(sharedStyle = 36 * 6 + 1, sharedStyleRev = 9, sharesStyle = true), entries = lines(7))
    @Test fun countdown() = shoot(chat = maya.copy(countdown = "3", countdownWho = 1), entries = lines(9)) { model ->
        model.countdowns.value = mapOf("c1" to Countdown("3", "Weekend trip", java.time.ZonedDateTime.now().plusDays(14).withHour(12).toEpochSecond(), 1)) }
    @Test fun styleChatForest() = styled(AppStyle.Forest, StyleWall.Scene)
    @Test fun styleChat() = styled(AppStyle.Cats, StyleWall.Pattern)
    @Test fun styleChatScene() = styled(AppStyle.Cats, StyleWall.Scene)
    @Test fun styleChatRainy() = styled(AppStyle.Rainy, StyleWall.Scene)
    @Test fun styleChatNight() = styled(AppStyle.Space, StyleWall.Scene, dark = true)
    @Test fun wallpaper() = shoot(look = 4 * 6)
    @Test fun wallpaperDark() = shoot(dark = true, look = 8 * 6)

    @Test fun smallPhoneBigText() {
        paparazzi.unsafeUpdateConfig(DeviceConfig.PIXEL_5.copy(screenWidth = 880, screenHeight = 1800, fontScale = 1.3f))
        shoot(chat = maya.copy(name = "Alexandra Montgomery"), entries = lines(pinned = true))
    }

    @Test fun commonPhone() {
        paparazzi.unsafeUpdateConfig(DeviceConfig.PIXEL_5.copy(screenWidth = 990, screenHeight = 2200))
        shoot(chat = maya.copy(name = "Alexandra Montgomery"))
    }

    @Test fun recording() = paparazzi.screen {
        Column(Modifier.padding(top = 40.dp)) {
            HeldStrip(4200, 0f, 0f, Modifier.fillMaxWidth().height(64.dp).padding(start = 12.dp, end = 12.dp, bottom = 12.dp).island())
            LockedRecording(9200, mutableStateListOf(.2f, .6f, .9f, .4f, .7f, .3f), false, {}, {}, {})
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun stage(model: BlissModel, draft: Draft) {
        val field = BlissModel::class.java.getDeclaredField("drafts").apply { isAccessible = true }
        (field.get(model) as kotlinx.coroutines.flow.MutableStateFlow<Map<String, Draft>>).value = mapOf("c1" to draft)
    }
}
