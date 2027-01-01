package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class BubbleWordsTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val noon = 1767182400L // Wednesday 31 December 2025, 12:00 UTC
    private fun file(name: String, mime: String, kind: String? = null) = MediaInfo.seal(name, mime, ByteArray(10), false, kind).first
    private fun row(text: String = "", media: MediaInfo? = null, card: MessageCard? = null, readable: Boolean = true) =
        Entry("1", text, false, noon, false, media = media, card = card, readable = readable)

    @Test fun anEventsTileHasItsDay() {
        assertEquals("Dec" to "31", eventDay(noon, Locale.US, utc))
    }

    @Test fun theTimeBesideItLeavesTheDateOut() {
        fun time(end: Long?, allDay: Boolean = false, now: Long = noon) = eventTime(noon, end, allDay, now, Locale.US, utc).replace('\u202f', ' ')
        assertEquals("Wed, 12:00 – 2:00 PM", time(noon + 7200))
        assertEquals("Wed, 12:00 PM", time(null))
        assertEquals("Wednesday, all day", time(null, true))
        // Morning to afternoon: both halves are named.
        assertEquals("Wed, 11:00 AM – 1:00 PM", eventTime(noon - 3600, noon + 3600, false, noon, Locale.US, utc).replace('\u202f', ' '))
        // Over midnight, or in another year: the whole date.
        assertEquals(eventWhen(noon, noon + 86400, false, Locale.US, utc), eventTime(noon, noon + 86400, false, noon, Locale.US, utc))
        assertTrue(time(noon + 7200, now = noon + 40 * 86400).contains("2025"))
    }

    @Test fun aQuoteSaysWhatItIs() {
        assertEquals(R.drawable.ic_image to "Photo", quoteWords(row(media = file("IMG_1.jpg", "image/jpeg"))))
        assertEquals(R.drawable.ic_image to "Look", quoteWords(row("Look", file("IMG_1.jpg", "image/jpeg"))))
        assertEquals(R.drawable.ic_video to "Video", quoteWords(row(media = file("a.mp4", "video/mp4"))))
        assertEquals(R.drawable.ic_mic to "Voice message", quoteWords(row(media = file("voice-1.ogg", "audio/ogg"))))
        assertEquals(R.drawable.ic_filetext to "Plan.pdf", quoteWords(row(media = file("Plan.pdf", "application/pdf"))))
        assertEquals(R.drawable.ic_mappin to "Beach", quoteWords(row(card = MessageCard.Place(1.0, 2.0, label = "Beach"))))
        assertEquals(null to "Hi", quoteWords(row("Hi")))
    }

    @Test fun viewOnceCanBeNamedAndReactedTo() {
        for (text in listOf("View once · Photo", "Opened · Photo", "Opened")) {
            assertEquals("📷 View once photo", oncePreview(row(text, readable = false)))
            assertEquals("📷 View once photo", alertText(row(text, readable = false)))
            assertTrue(row(text, readable = false).canReact)
        }
        assertEquals("🎥 View once video", oncePreview(row("Opened · Video", readable = false)))
        assertEquals("Video" to "Opened", onceWords(row("Opened · Video", readable = false)))
        assertNull(oncePreview(row("Opened")))
        assertFalse(row("Encrypted message · Not addressed to this phone", readable = false).canReact)
        assertFalse(row("Opened · Photo", readable = false).copy(deleted = true).canReact)
    }

    @Test fun viewOnceWordsAreOnlyForViewOnce() {
        assertEquals("Photo" to "View once", onceWords(row("View once · Photo", readable = false)))
        assertEquals("View once" to "Opened", onceWords(row("Opened", readable = false)))
        // Someone simply wrote it.
        assertNull(onceWords(row("Opened")))
        assertNull(onceWords(row("View once · Photo")))
    }
}
