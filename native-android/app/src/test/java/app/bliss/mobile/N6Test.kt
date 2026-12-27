package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class N6Test {
    @Test fun snapshotsRetainOnlyEligibleRecentMessages() {
        val sample = Entry("1", "keep", false, 100, false)
        val hidden = sample.copy(text = "sensitive")
        val media = MediaInfo.seal("x", "image/jpeg", byteArrayOf(1)).first
        val rows = listOf(sample, hidden.copy(deleted = true), hidden.copy(recovered = true),
            hidden.copy(expires = 200), hidden.copy(media = media, viewOnce = true), hidden.copy(once = media),
            hidden.copy(readable = false), hidden.copy(text = "a".repeat(16001)))
        val encoded = encodeCache(listOf(CachedChat("chat", "Test", 5, rows)))
        assertFalse(encoded.contains("sensitive"))
        assertEquals(listOf(sample), decodeCache(encoded).single().entries)
        // System notes (calls, chat changes) are kept, so they don't pop in when the chat refreshes.
        val note = Entry("2", "Missed voice call", false, 100, true, notice = "call:1")
        assertEquals(listOf(note), decodeCache(encodeCache(listOf(CachedChat("chat", "Test", 5, listOf(note))))).single().entries)
        val many = List(34) { CachedChat("$it", "Chat", 1, List(510) { n -> sample.copy(id = "$n") }) }
        val decoded = decodeCache(encodeCache(many))
        assertEquals(32, decoded.size)
        assertEquals(500, decoded.first().entries.size)
        assertEquals("10", decoded.first().entries.first().id)
    }

    @Test fun viewOnceCannotDowngradeToDownload() {
        val bytes = "fixture".toByteArray()
        val (file, cipher) = MediaInfo.seal("photo", "image/jpeg", bytes, once = true)
        assertThrows(IllegalArgumentException::class.java) { MediaInfo.parse(file.metadata()) }
        assertArrayEquals(bytes, MediaInfo.parse(file.metadata(), true).open(cipher))
        assertThrows(IllegalArgumentException::class.java) { MediaInfo.parse(file.metadata().put("once", false), true) }
        assertThrows(IllegalArgumentException::class.java) { MediaInfo.seal("doc", "text/plain", bytes, once = true) }
        assertThrows(IllegalArgumentException::class.java) { MediaInfo.seal("x", "image/png", bytes, true, "sticker") }
    }

    @Test fun stickerAndGifMetadataRoundTrip() {
        for ((kind, mime) in listOf("sticker" to "image/png", "gif" to "video/mp4")) {
            val info = MediaInfo.seal("asset", mime, byteArrayOf(1), kind = kind).first
            assertEquals(kind, MediaInfo.parse(info.metadata()).kind)
        }
    }
}
