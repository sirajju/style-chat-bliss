package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException

class TransferTest {
    @Test fun staleCancelCannotAffectTheNextTransfer() {
        val control = TransferControl()
        val previous = control.run { it }
        assertNull(control.active.value)
        assertEquals(42, control.run {
            previous.cancel()
            assertSame(it, control.active.value)
            42
        })
    }

    @Test fun cancelledWorkCannotCommitEvenAfterResponseArrives() {
        val control = TransferControl()
        var committed = false
        assertThrows(TransferStopped::class.java) {
            control.run { it.cancel(); it.cancel() }
            committed = true
        }
        assertFalse(committed)
        assertNull(control.active.value)
        assertEquals("ok", control.run { "ok" })
    }

    @Test fun cancellationCannotHideSessionExpiry() {
        val control = TransferControl()
        val error = assertThrows(ApiFailure::class.java) {
            control.run { it.cancel(); throw ApiFailure(401, "expired") }
        }
        assertEquals(401, error.status)
        assertNull(control.active.value)
    }

    @Test fun removalUsesSelectedIdsEvenWhenChatNamesMatch() {
        val rows = listOf("a", "b", "c").map { CachedChat(it, "Same", 0, emptyList()) }
        assertEquals(listOf(rows[1]), rows.withoutCopies(setOf("a", "c")))
        assertEquals(rows, rows.withoutCopies(emptySet()))
        assertTrue(rows.withoutCopies(setOf("a", "b", "c")).isEmpty())
    }

    @Test fun retriesRespectDenialsAndExpiredSessions() {
        assertTrue(TransferStopped().canRetryTransfer())
        assertTrue(SocketTimeoutException().canRetryTransfer())
        assertTrue(ApiFailure(503, "").canRetryTransfer())
        assertFalse(SSLHandshakeException("TLS").canRetryTransfer())
        for (code in listOf(401, 403, 404, 413, 429))
            assertFalse(ApiFailure(code, "").canRetryTransfer())
    }

    private fun entry(id: String, size: Int, name: String = "memo.txt"): Entry {
        val file = MediaInfo.seal(name, "text/plain", ByteArray(size)).first
        return Entry(id, "", true, 100, false, media = file)
    }

    @Test fun largestFirstPreservesChronologyForBatchActions() {
        val rows = listOf(entry("1", 3), entry("2", 20), entry("3", 20), entry("4", 2))
        val results = historyMatches(rows, "", "All media")
        assertEquals(listOf("3", "2", "1", "4"), displayRows(results, true).map { it.id })
        assertEquals(rows.asReversed(), displayRows(results, false))
        assertEquals(rows, results)
    }

    @Test fun searchAndMediaFiltersExcludeProtectedOrMissingFiles() {
        val file = entry("1", 8, "Report.txt")
        val rows = listOf(file, file.copy(deleted = true), file.copy(viewOnce = true),
            file.copy(readable = false), file.copy(once = file.media), entry("2", 4))
        assertEquals(listOf(file), historyMatches(rows, "report", "All media"))
        assertEquals(listOf(file, rows.last()), historyMatches(rows, "", "Files"))
        assertTrue(historyMatches(rows, "", "Videos").isEmpty())
    }

    @Test fun stoppingOneUploadLeavesTheOthersAlone() {
        val video = Outgoing("a", "chat")
        val photo = Outgoing("b", "chat")
        val first = video.next()
        val second = photo.next()
        video.percent.value = 40
        video.cancel()
        assertTrue(first.cancelled)
        assertFalse(second.cancelled)
        assertEquals(0, photo.percent.value)
        assertTrue(second.finish())
        assertFalse(photo.stopped)
    }

    @Test fun aStoppedUploadNeverStartsItsNextFile() {
        val job = Outgoing("a", "chat")
        assertTrue(job.next().finish())
        job.cancel() // between two files, or before its first turn
        assertThrows(TransferStopped::class.java) { job.next() }
    }

    @Test fun reloadingKeepsWhatWasSentMeanwhileAndWhereThePersonIs() {
        fun row(id: String) = Entry(id, id, true, 100, false)
        val chat = Chat("c", "Chat", "", 0, 0, false, false, false)
        val fresh = Screen(page = Page.History, selected = chat, entries = listOf(row("1"), row("2")), notice = "old")
        val now = Screen(page = Page.Calls, selected = chat, entries = listOf(row("1"), row("3")), busy = true, notice = "new")
        val merged = now.reloaded(fresh)
        assertEquals(listOf("1", "2", "3"), merged.entries.map { it.id })
        assertEquals(Page.Calls, merged.page)
        assertTrue(merged.busy)
        assertEquals("new", merged.notice)
    }
}
