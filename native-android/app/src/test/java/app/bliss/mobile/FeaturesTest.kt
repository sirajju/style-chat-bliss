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

    @Test fun framesTravelWithTheMessage() {
        val framed = MediaInfo.seal("a.jpg", "image/jpeg", bytes, frame = MediaFrame.Cat).first
        assertEquals(MediaFrame.Cat, MediaInfo.parse(framed.metadata()).frame)
        assertFalse(MediaInfo.seal("a.jpg", "image/jpeg", bytes).first.metadata().has("fr"))
        // A frame from a newer Bliss, or nonsense: the picture still shows.
        for (odd in listOf<Any>("holo", 7, JSONObject())) assertNull(MediaInfo.parse(framed.metadata().put("fr", odd)).frame)
        // Only around what stays and is a picture.
        assertNull(MediaInfo.seal("a.jpg", "image/jpeg", bytes, once = true, frame = MediaFrame.Cat).first.frame)
        assertNull(MediaInfo.seal("a.webp", "image/webp", bytes, kind = "sticker", frame = MediaFrame.Cat).first.frame)
        assertNull(MediaInfo.seal("a.pdf", "application/pdf", bytes, frame = MediaFrame.Cat).first.frame)
        assertEquals(MediaFrame.entries.size, MediaFrame.entries.map { it.id }.toSet().size)
    }

    @Test fun framesSurviveTheSendPageAndTheOutbox() {
        val file = Document(null, "a.mp4", "video/mp4", 9, frame = MediaFrame.Film)
        assertEquals(MediaFrame.Film, file.edited(Cut(1, 5), false).frame)
        assertNull(file.edited(null, true).frame)
        assertNull(file.edited(null, false, null).frame)
        assertEquals(MediaFrame.Film, Document(null, "a.jpg", "image/jpeg", 9, frame = MediaFrame.Film).asPhoto().frame)
        val queued = QueuedFile("a.jpg", "image/jpeg", 9, false, null, false, null, null, true, "k", "film")
        assertEquals(MediaFrame.Film, queued.document(null).frame)
        assertNull(queued.copy(frame = null).document(null).frame)
    }

    @Test fun framesFitAndLeaveRoomForThePicture() {
        for (frame in MediaFrame.entries) for (ratio in listOf(.5f, .72f, 1f, 1.9f)) for (room in listOf(Size(300f, 400f), Size(50f, 60f), Size(800f, 200f))) {
            val fit = frame.fit(room, ratio)
            assertTrue("$frame", fit.width <= room.width + .1f && fit.height <= room.height + .1f)
            val hole = frame.hole(fit)
            assertEquals("$frame $ratio", ratio, hole.width / hole.height, .01f)
        }
        assertTrue(MediaFrame.Instant.writes("Hi"))
        assertFalse(MediaFrame.Instant.writes("x".repeat(41)))
        assertFalse(MediaFrame.Instant.writes("two\nlines"))
        assertFalse(MediaFrame.Cat.writes("Hi"))
        assertFalse(null.writes("Hi"))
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
