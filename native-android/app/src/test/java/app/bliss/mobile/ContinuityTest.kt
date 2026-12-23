package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class ContinuityTest {
    private val chat = Chat("c", "Contact", "", 1, 0, false, false, false)
    private val item = LocalText("local", "c", Draft("  test  ", reply = "1"), 12)

    @Test fun selfUsesAccountNameOnlyForOwnChat() {
        val account = Account("1", "Jane")
        val self = chatsFrom("""[{"id":"self-1","name":"Jane","self":true}]""").single()
        assertEquals("Jane", self.name)
        assertTrue(self.self)
        assertEquals("Jane", chat.copy(self = true).namedFor(account).name)
        assertEquals(chat, chat.namedFor(account))
    }

    @Test fun onlyAcknowledgedMessagesGetTicks() {
        assertEquals(R.drawable.ic_clock, receiptIcon(item.bubble().status))
        assertEquals(R.drawable.ic_x, receiptIcon(item.copy(failure = "offline").bubble().status))
        val sent = emptyList<Entry>().acknowledge(item, "43")
        assertEquals("test", sent.single().text)
        assertEquals("1", sent.single().reply)
        assertEquals(R.drawable.ic_check, receiptIcon(sent.single().status))
        assertEquals(R.drawable.ic_checkcheck, receiptIcon("delivered"))
        assertEquals(R.drawable.ic_checkcheck, receiptIcon("read"))
        assertNull(receiptIcon(""))
        val updated = listOf(sent.single().copy(status = "read"))
        assertSame(updated, updated.acknowledge(item, "43"))
    }

    @Test fun lateHistoryCannotReopenAfterBackOrReplaceAnotherChat() {
        val opening = Screen(Page.History, openingId = 1)
        assertTrue(opening.acceptsResult(opening, Screen(Page.History)))
        assertFalse(opening.acceptsResult(Screen(Page.Chats), Screen(Page.History)))
        assertFalse(opening.acceptsResult(opening.copy(openingId = 2), Screen(Page.History)))
        assertTrue(opening.acceptsResult(Screen(Page.Chats), Screen(Page.Login)))
    }

    @Test fun timedAcknowledgementsStayOutOfStorage() {
        val sent = emptyList<Entry>().acknowledge(item, "43", 3600).single()
        assertEquals(3612L, sent.expires)
        assertFalse(sent.cacheable)
    }

    @Test fun offlineMetadataReopensDownloadedCiphertextAndPreservesReceipts() {
        val bytes = "fixture".toByteArray()
        val (media, cipher) = MediaInfo.seal("clip.mp4", "video/mp4", bytes)
        val row = item.bubble("42").copy(media = media, text = "", status = "delivered")
        val stored = decodeCache(encodeCache(listOf(CachedChat("chat", "name", 0, listOf(row)))))
        val restored = stored.searchOffline("clip.mp4").single().entries.single()
        assertEquals("delivered", restored.status)
        assertArrayEquals(bytes, restored.media!!.open(cipher))
        val key = mediaCacheKey("account", "chat", "42", media)
        assertEquals(key, mediaCacheKey("account", "chat", "42", restored.media))
        assertNotEquals(key, mediaCacheKey("other", "chat", "42", media))
        assertNotEquals(key, mediaCacheKey("account", "another", "42", media))
    }

    @Test fun neverCacheProtectedDownloads() {
        val normal = MediaInfo.seal("x", "image/png", byteArrayOf(1)).first
        val once = MediaInfo.seal("x", "image/png", byteArrayOf(1), once = true).first
        val row = item.bubble("42").copy(media = normal)
        assertTrue(row.cacheable)
        for (blocked in listOf(row.copy(media = once), row.copy(once = once), row.copy(viewOnce = true),
            row.copy(deleted = true), row.copy(readable = false), row.copy(expires = 10), row.copy(recovered = true))) {
            assertFalse(blocked.cacheable)
        }
    }
}
