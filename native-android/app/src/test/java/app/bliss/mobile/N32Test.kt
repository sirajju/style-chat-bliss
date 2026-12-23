package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class N32Test {
    private val row = Entry("42", "Hi", true, 123, false, status = "delivered", author = "Sam",
        authorId = "7", pinned = true, starred = true, edited = true, encrypted = true,
        reactions = listOf(Reaction("👍", 3, true)), reply = "17", fx = MessageFx("retro", "snow"))

    @Test fun recordBindsSessionAndId() {
        val key = ByteArray(32) { it.toByte() }
        val records = LocalRecords(key, "a")
        val sealed = records.seal("chat:42", row.text.toByteArray())
        assertEquals("Hi", String(records.open("chat:42", sealed)))
        assertTrue(runCatching { records.open("chat:43", sealed) }.isFailure)
        assertTrue(runCatching { LocalRecords(key, "b").open("chat:42", sealed) }.isFailure)
    }

    @Test fun metadataRoundTripsWithoutStrippingActionsOrReceipts() {
        assertEquals(row, decodeEntry(encodeEntry(row)))
        listOf(row.copy(viewOnce = true), row.copy(recovered = true), row.copy(expires = 1234),
            row.copy(readable = false), row.copy(deleted = true)).forEach {
            assertTrue(runCatching { encodeEntry(it) }.isFailure)
        }
    }

    @Test fun paginationBeyondLegacyLimitAndEmptyFinalPage() {
        var cursor = SyncCursor()
        for (end in 700 downTo 100 step 100) {
            val batch = (end - 99..end).map { row.copy(id = it.toString()) }
            cursor = syncCursor(batch, cursor.before)
            assertEquals((end - 99).toString(), cursor.before)
            assertFalse(cursor.complete)
            assertTrue(runCatching { syncCursor(batch, cursor.before) }.isFailure)
        }
        assertTrue(syncCursor(emptyList(), cursor.before).complete)
    }

    @Test fun sameMediaRowsKeepIdentityButChangedReceiptsRender() {
        val media = MediaInfo.seal("clip.mp4", "video/mp4", byteArrayOf(1)).first
        val old = listOf(row.copy(media = media), row.copy(id = "43"))
        val fresh = old.map { decodeEntry(encodeEntry(it)) }
        assertSame(old, reconcileRows(old, fresh))
        val updated = reconcileRows(old, listOf(fresh.first(), fresh.last().copy(status = "read")))
        assertSame(old.first(), updated.first())
        assertEquals("read", updated.last().status)
        assertEquals(1, reconcileRows(old, fresh.take(1)).size)
    }

    @Test fun callControlsFitAndEffectsHaveParticles() {
        for (width in 216..768) {
            assertTrue(callButtonSize(width) in 48..64)
            assertTrue(callButtonSize(width) * 4 + 24 <= width)
        }
        assertEquals(14, sendEffects.size)
        assertTrue(sendEffects.keys.all { effectCount(it) > 0 })
    }
}
