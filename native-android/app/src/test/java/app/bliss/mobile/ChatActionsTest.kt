package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class ChatActionsTest {
    private val direct = Chat("1", "Test", "", 0, 0, false, false, false)
    private val photo = Document(null, "example.png", "image/png", 2, byteArrayOf(1, 2))

    @Test fun menuFitsPhoneAndStopsGrowingOnTablet() {
        assertEquals(168, chatMenuWidth(320))
        assertEquals(208, chatMenuWidth(360))
        assertEquals(238, chatMenuWidth(390))
        assertEquals(320, chatMenuWidth(768))
    }

    @Test fun directViewOnceKeepsFileAndSetsFlag() {
        val result = photo.forViewOnce(direct, "")
        assertTrue(result.once)
        assertSame(photo.bytes, result.bytes)
        assertFalse(photo.once)
        assertTrue(Document(null, "clip.mp4", "video/mp4", 12).forViewOnce(direct, "").once)
    }

    @Test fun unsupportedViewOnceCannotBecomeOrdinaryAttachment() {
        assertThrows(MessagingError::class.java) { photo.forViewOnce(direct.copy(group = true), "") }
        assertThrows(MessagingError::class.java) { photo.forViewOnce(direct.copy(self = true), "") }
        assertThrows(MessagingError::class.java) { photo.forViewOnce(direct, "caption") }
        assertThrows(MessagingError::class.java) { Document(null, "x", "text/plain", 8).forViewOnce(direct, "") }
        assertThrows(MessagingError::class.java) { Document(null, "x", "image/png", 8, kind = "sticker").forViewOnce(direct, "") }
    }
}
