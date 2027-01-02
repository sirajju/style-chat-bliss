package app.bliss.mobile

import androidx.compose.ui.geometry.Size
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FeaturesTest {
    @Test fun `the bar stands in for a voice message that is out of sight`() {
        val tune = Tune("7", "c1", "Maya", "Voice message", 47_000)
        assertFalse("nothing plays", barInChat(null, "c1", false))
        assertFalse("its bubble shows", barInChat(tune, "c1", true))
        assertFalse("not laid out yet", barInChat(tune, "c1", null))
        assertTrue("scrolled away", barInChat(tune, "c1", false))
        assertTrue("another chat", barInChat(tune, "c2", null))
        assertFalse("not sent yet", barInChat(Tune("unsent", "", "You", "Voice message"), "c1", false))
        assertEquals("Voice message · 0:18 / 0:47", tuneLine(tune, 18_000, 47_000, false))
        assertEquals("Cannot play on this phone", tuneLine(tune, 0, 47_000, true))
        assertEquals(listOf("1×", "1.5×", "2×"), listOf(1f, 1.5f, 2f).map(::speedLabel))
    }

    private val bytes = ByteArray(40)

    @Test fun backgroundsTravelWithTheMessage() {
        val sent = MediaInfo.seal("a.mp4", "video/mp4", bytes, backdrop = Backdrop.Hearts).first
        assertEquals(Backdrop.Hearts, MediaInfo.parse(sent.metadata()).backdrop)
        // The usual one needs no word.
        val usual = MediaInfo.seal("a.jpg", "image/jpeg", bytes).first
        assertFalse(usual.metadata().has("bg"))
        assertEquals(Backdrop.Glow, MediaInfo.parse(usual.metadata()).backdrop)
        // From a newer Bliss, or nonsense: the picture still shows. The same with a frame from 1.0.45.
        for (odd in listOf<Any>("holo", 7, JSONObject())) assertEquals(Backdrop.Glow, MediaInfo.parse(sent.metadata().put("bg", odd)).backdrop)
        assertEquals(Backdrop.Glow, MediaInfo.parse(usual.metadata().put("fr", "cats")).backdrop)
        // Only for what stays and is a picture.
        for ((mime, kind, once) in listOf(Triple("image/jpeg", null, true), Triple("image/webp", "sticker", false), Triple("application/pdf", null, false)))
            assertEquals(mime, Backdrop.Glow, MediaInfo.seal("a", mime, bytes, once = once, kind = kind, backdrop = Backdrop.Sky).first.backdrop)
        assertEquals(Backdrop.entries.size, Backdrop.entries.map { it.id }.toSet().size)
    }

    @Test fun backgroundsSurviveTheSendPageAndTheOutbox() {
        val file = Document(null, "a.mp4", "video/mp4", 9, backdrop = Backdrop.Lights)
        assertEquals(Backdrop.Lights, file.edited(Cut(1, 5), false).backdrop)
        assertEquals(Backdrop.Glow, file.edited(null, true).backdrop)
        assertEquals(Backdrop.Plain, file.edited(null, false, Backdrop.Plain).backdrop)
        assertEquals(Backdrop.Sky, Document(null, "a.jpg", "image/jpeg", 9, backdrop = Backdrop.Sky).asPhoto().backdrop)
        val queued = QueuedFile("a.jpg", "image/jpeg", 9, false, null, false, null, null, true, "k", "hearts")
        assertEquals(Backdrop.Hearts, queued.document(null).backdrop)
        assertEquals(Backdrop.Glow, queued.copy(backdrop = null).document(null).backdrop)
    }

    @Test fun onlyTheSceneOfTheChatIsOffered() {
        fun scenes(theme: AppStyle, chosen: Backdrop = Backdrop.Glow) = Backdrop.offered(theme, chosen).filter { it.scene != null }
        assertEquals(emptyList<Backdrop>(), scenes(AppStyle.Classic))
        assertEquals(listOf(Backdrop.Cats), scenes(AppStyle.Cats))
        assertEquals(listOf(Backdrop.Cats, Backdrop.Ocean), scenes(AppStyle.Cats, Backdrop.Ocean))
        assertEquals(AppStyle.drawn, Backdrop.entries.mapNotNull { it.scene })
        for (style in AppStyle.drawn) for (wall in listOf(StyleWall.Pattern, StyleWall.Scene)) assertEquals(style, themeScene(usualDesign(style, wall)))
        assertNull(themeScene(-1)); assertNull(themeScene(0))
    }

    @Test fun theGlowIsSoftAndKeepsItsColours() {
        val red = 0xFFB04030.toInt(); val blue = 0xFF3050B0.toInt()
        val even = soften(IntArray(64) { red }, 8)
        assertTrue(even[0] > 0xB0 && even[0] <= 255f && even[0] > even[1])
        val halves = soften(IntArray(64) { if (it % 8 < 4) red else blue }, 8)
        for (x in 1..7) assertTrue("no edge", halves[x * 3] <= halves[(x - 1) * 3] && halves[(x - 1) * 3] - halves[x * 3] < 60)
    }

    private fun told(id: String, text: String, at: Long) = Entry(id, text, false, at, true, notice = "style")
    private fun said(id: String, at: Long) = Entry(id, "Hello", false, at, false)

    @Test fun themeMessages() {
        assertEquals(ThemeNotice("Deep sea"), themeNotice("Maya set the Deep sea theme for everyone here."))
        assertEquals(ThemeNotice(null), themeNotice("Maya set a chat style for everyone here."))
        assertEquals(ThemeNotice(null, true), themeNotice("Maya stopped sharing a chat style."))
        assertNull(themeNotice("Maya set messages to disappear."))
        for (design in 0..maxDesign) assertTrue(themeName(design), Regex("\\p{L}[\\p{L} ]{0,22}\\p{L}").matches(themeName(design)))
        assertEquals("$OWN_THEME:-1", ownThemeRow("-1|50")?.notice)
        for (bad in listOf(null, "", "x|5", "99999|5", "3")) assertNull(ownThemeRow(bad))
    }

    @Test fun themeChangesReplaceOneAnother() {
        val cats = "Maya set the Cats theme for everyone here."
        val sea = "Maya set the Ocean theme for everyone here."
        val rows = listOf(said("1", 10), told("2", cats, 20), told("3", sea, 30), said("4", 40), told("5", cats, 50))
        val line = timelineRows(rows, false, emptyList(), false, null)
        assertEquals(listOf("5", "4", "3", "1"), line.rows.map { it.id })
        // Searching shows every message there is.
        assertEquals(5, timelineRows(rows, false, emptyList(), true, null).rows.size)
        // One's own choice takes its place by time, and also counts as a change.
        assertEquals(listOf("5", "4", "3", "1"), timelineRows(rows, false, emptyList(), false, ownThemeRow("6|45")).rows.map { it.id })
        assertEquals(listOf(OWN_THEME, "4", "3", "1"), timelineRows(rows, false, emptyList(), false, ownThemeRow("6|60")).rows.map { it.id })
        // Older than what is loaded: nowhere.
        assertEquals(4, timelineRows(rows, false, emptyList(), false, ownThemeRow("6|5")).rows.size)
    }

    @Test fun callsSayHowFarTheyAre() {
        assertEquals("Calling Maya…", callTitle("Maya", true, ringing = true, lost = false))
        assertEquals("Video call with Maya", callTitle("Maya", true, ringing = false, lost = false))
        assertEquals("Bliss call in progress", callTitle(null, false, ringing = false, lost = false))
        assertEquals("Call with Maya reconnecting…", callTitle("Maya", false, ringing = false, lost = true))
        assertEquals(mapOf("ab" to 62, "cd" to 0), CallLengths.parse("ab:62 cd:0 broken x:y"))
        assertTrue(CallLengths.parse("").isEmpty())
    }

    @Test fun jumpsFromTheNewWidgets() {
        val token = chatToken("u1", "c1")
        assertEquals(Jump(token, false, call = true), jumpTo(CALL + token))
        assertEquals(Jump(token, false, voice = true), jumpTo(VOICE + token))
        assertNull(jumpTo(NOTE)); assertNull(jumpTo(RETURN)); assertNull(jumpTo(VOICE))
    }

    @Test fun onlyPhotosThatStayReachTheHomeScreen() {
        val photo = MediaInfo.seal("a.jpg", "image/jpeg", bytes).first
        val row = Entry("1", "", false, 5, false, media = photo)
        assertTrue(row.forWidget())
        for (not in listOf(row.copy(own = true), row.copy(expires = 99), row.copy(deleted = true), row.copy(viewOnce = true),
            row.copy(media = MediaInfo.seal("a.mp4", "video/mp4", bytes).first), row.copy(media = MediaInfo.seal("s.webp", "image/webp", bytes, kind = "sticker").first), row.copy(media = null)))
            assertFalse(not.forWidget())
    }

    @Test fun everyWidgetIsThereOnce() {
        assertEquals(10, widgetKinds.map { it.receiver }.toSet().size)
        assertEquals(10, widgetKinds.map { it.name }.toSet().size)
    }
}
