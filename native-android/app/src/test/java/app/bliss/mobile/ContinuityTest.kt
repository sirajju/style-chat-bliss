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

    private fun row(id: String) = Entry(id, id, true, 1, false)
    private fun upload(vararg names: String) = Upload(Outgoing("job", "c"), Draft().withAttachments(names.map {
        PendingAttachment(Document(null, it, "image/jpeg", 1, byteArrayOf(1))) }))

    @Test fun aSentMessageIsAddedOnceAndInItsPlace() {
        val rows = listOf(row("1"), row("3"))
        assertEquals(listOf("1", "2", "3"), rows.place(row("2")).map { it.id })
        assertEquals(listOf("1", "3", "10"), rows.place(row("10")).map { it.id })
        // A live update brought it first.
        assertSame(rows, rows.place(row("3")))
        assertEquals(listOf("5"), emptyList<Entry>().place(row("5")).map { it.id })
    }

    @Test fun anAnswerAskedForBeforeASendDoesNotTakeTheMessageAway() {
        val sent = SentRows()
        sent.add("c", row("1"))
        val asked = sent.mark()
        sent.add("c", row("2"))
        sent.add("other", row("3"))
        assertEquals(listOf("1", "2"), listOf(row("1")).withSent(sent.since(asked, "c")).map { it.id })
        // Asked after it went out: if it isn't in the answer it was deleted, and stays away.
        assertTrue(sent.since(sent.mark(), "c").isEmpty())
        sent.clear()
        assertTrue(sent.since(0, "c").isEmpty())
    }

    @Test fun ticksOnlyMoveOnAndOnlyOnOnesOwnMessages() {
        fun mine(id: String, status: String) = row(id).copy(own = true, status = status)
        val rows = listOf(mine("1", "read"), mine("2", "delivered"), row("3").copy(own = false, status = ""), mine("4", "sent"),
            mine("5", "sent"), mine("6", "sent").copy(deleted = true), mine("local", "sending"), mine("7", "failed"))
        val next = rows.ticked(Live.Receipt("c", 4, 2))
        assertEquals(listOf("read", "read", "", "delivered", "sent", "sent", "sending", "failed"), next.map { it.status })
        assertEquals(rows.map { it.id }, next.map { it.id })
        // Nothing new: the same list, so the screen doesn't redraw.
        assertSame(next, next.ticked(Live.Receipt("c", 4, 2)))
        assertSame(next, next.ticked(Live.Receipt("c", 1, 0)))
    }

    @Test fun anOlderAnswerDoesNotTakeATickBack() {
        fun mine(id: String) = row(id).copy(own = true, status = "sent")
        val sent = SentRows()
        val asked = sent.mark()
        sent.add("c", mine("2"))
        sent.tick(Live.Receipt("c", 2, 2))
        assertEquals(listOf("read", "read"), sent.over(listOf(mine("1")), asked, "c").map { it.status })
        assertEquals(listOf("sent"), sent.over(listOf(mine("1")), asked, "other").map { it.status })
        // Asked afterwards, the server's word counts.
        assertEquals(listOf("sent"), sent.over(listOf(mine("1")), sent.mark(), "c").map { it.status })
        // The tick came before the answer to sending did.
        assertEquals("read", sent.ticked("c", listOf(mine("2"))).single().status)
        assertEquals("sent", sent.ticked("c", listOf(mine("3"))).single().status)
        sent.clear()
        assertEquals("sent", sent.ticked("c", listOf(mine("2"))).single().status)
    }

    @Test fun aBubbleStaysUntilItsMessageIsThere() {
        val photo = upload("a")
        val waiting = Screen(Page.History, entries = listOf(row("1")), bubbleKeys = mapOf("2" to photo.bubbleKey))
        // The server took it, but the chat doesn't show it yet.
        assertEquals(listOf(photo), listOf(photo).stillSending(waiting.arrived))
        val there = waiting.copy(entries = waiting.entries.place(row("2")))
        assertTrue(listOf(photo).stillSending(there.arrived).isEmpty())
    }

    @Test fun aBatchGoesOnWithItsNextFile() {
        val batch = upload("a", "b")
        val left = listOf(batch).stillSending(setOf(batch.bubbleKey)).single()
        assertEquals("b", left.draft.file?.name)
        assertEquals(1, left.draft.sentCount)
        assertNotEquals(batch.bubbleKey, left.bubbleKey)
        assertEquals(listOf(left), listOf(left).stillSending(setOf(batch.bubbleKey)))
    }

    @Test fun aSentViewOnceFileLeavesOnlyItsLabel() {
        val once = MediaInfo.seal("x.jpg", "image/jpeg", byteArrayOf(1), once = true).first
        val sent = sentRow("7", "", 10, 0, null, once, null)
        assertEquals("View once · Photo", sent.text)
        assertTrue(sent.viewOnce && sent.own && !sent.readable)
        assertNull(sent.media)
        assertNull(sent.once)
        assertFalse(sent.cacheable)
        assertEquals(sent, sent.keepsake)
        assertEquals("Opened · Video", onceLabel(video = true, opened = true))
    }

    @Test fun sentFilesAndCardsKeepWhatTheyAre() {
        val sticker = MediaInfo.seal("sticker.png", "image/png", byteArrayOf(1), kind = "sticker").first
        assertEquals(sticker, sentRow("7", "", 10, 0, "3", sticker, null).media)
        assertEquals("3", sentRow("7", "", 10, 0, "3", sticker, null).reply)
        assertEquals(70L, sentRow("7", "", 10, 60, null, sticker, null).expires)
        val card = MessageCard.Contact("Ada", "", "ada@example.com")
        assertEquals(card, sentRow("8", "", 10, 0, null, null, card).card)
    }
}
