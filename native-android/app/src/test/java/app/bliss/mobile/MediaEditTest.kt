package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class MediaEditTest {
    private val clip = Document(null, "trip.mov", "video/quicktime", 12)
    private val photo = Document(null, "a.jpg", "image/jpeg", 12)

    @Test fun theEndsStayInOrderAndInsideTheVideo() {
        assertEquals(3_000L to 10_000L, dragTrim(0, 10_000, 10_000, true, 3_000))
        assertEquals(0L to 10_000L, dragTrim(0, 10_000, 10_000, true, -500))
        assertEquals(9_000L to 10_000L, dragTrim(0, 10_000, 10_000, true, 9_900)) // a second always stays
        assertEquals(2_000L to 3_000L, dragTrim(2_000, 10_000, 10_000, false, 100))
        assertEquals(2_000L to 10_000L, dragTrim(2_000, 9_000, 10_000, false, 99_000))
    }

    @Test fun aVideoShorterThanASecondCantBeTrimmed() {
        assertEquals(0L to 700L, dragTrim(0, 700, 700, true, 400))
        assertEquals(0L to 700L, dragTrim(0, 700, 700, false, 100))
    }

    @Test fun theSizeFollowsTheKeptPart() {
        assertEquals(500L, keptSize(1_000, 0, 5_000, 10_000))
        assertEquals(1_000L, keptSize(1_000, 0, 10_000, 10_000))
        assertEquals(1_000L, keptSize(1_000, 0, 0, 0))
    }

    @Test fun onlyRealChangesAreKept() {
        assertNull(clip.edited(Cut(), false).cut)
        assertEquals(Cut(mute = true), clip.edited(Cut(mute = true), false).cut)
        assertEquals(Cut(1, 2), clip.edited(Cut(1, 2), true).cut)
        assertTrue(clip.edited(Cut(1, 2), true).once)
        assertNull(photo.edited(Cut(1, 2), false).cut)
    }

    @Test fun anEditedVideoIsAnMp4() {
        assertEquals("trip.mp4", editedName("trip.mov"))
        assertEquals("video.mp4", editedName(".webm"))
    }

    @Test fun clocks() {
        assertEquals("0:07.4", trimClock(7_450))
        assertEquals("1:05.0", trimClock(65_000))
        assertEquals("7.5 s", trimLength(7_500))
        assertEquals("1 min 5 s", trimLength(65_000))
    }
}
