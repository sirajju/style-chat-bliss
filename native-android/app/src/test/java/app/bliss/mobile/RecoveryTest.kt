package app.bliss.mobile

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RecoveryTest {
    private fun row(id: String, chat: String) = PendingText(id, chat, "fp", JSONObject(), null)

    @Test fun blockedHeadDoesNotHoldOtherChatsOrAllowOvertaking() {
        val retries = DeliveryRetries()
        val head = row("1", "a")
        val rows = listOf(head, row("2", "a"), row("3", "b"))
        retries.failed(head, 500)
        val waits = retries.waits(rows, 501, false)
        assertEquals(mapOf("1" to 5), waits)
        assertEquals("3", rows.nextDelivery { it.id !in waits }?.id)
        assertTrue(retries.waits(rows, 5500, false).isEmpty())
        retries.failed(head, 5600)
        assertEquals(10, retries.waits(rows, 5600, false)["1"])
    }

    @Test fun cancellationBypassesSendDelayAndFailedCancelNeverBecomesSend() {
        val retries = DeliveryRetries()
        val head = row("1", "a").marked("Sending")
        retries.failed(head, 0)
        val cancel = head.marked("Cancelling")
        val rows = listOf(cancel, row("2", "a"))
        assertTrue(retries.waits(rows, 1, false).isEmpty())
        retries.failed(cancel, 10)
        val waits = retries.waits(rows, 11, false)
        assertNull(rows.nextDelivery { it.id !in waits })
        assertSame(cancel, rows.nextDelivery())
    }

    @Test fun delayCapsAndReconnectRespectsReview() {
        val retries = DeliveryRetries()
        val item = row("1", "a")
        repeat(10) { retries.failed(item, 0) }
        assertEquals(60, retries.waits(listOf(item), 0, false)["1"])
        val rows = listOf(item.marked("Needs review"), row("2", "a"))
        assertTrue(retries.waits(rows, 1, true).isEmpty())
        assertNull(rows.nextDelivery())
    }

    @Test fun offlineSearchRetainsOnlyMatchingTextOrNamedChats() {
        val entries = listOf(Entry("1", "hello", true, 1, false), Entry("2", "Home", false, 2, false))
        val rows = listOf(CachedChat("ab", "Bob", 0, entries))
        assertEquals(listOf(entries.last()), rows.searchOffline(" HOME ").single().entries)
        assertEquals(rows, rows.searchOffline("bob"))
        assertEquals(rows, rows.searchOffline(" "))
        assertTrue(rows.searchOffline("unknown").isEmpty())
        assertTrue(offlineEntries(listOf(entries.first().copy(viewOnce = true),
            entries.last().copy(legacy = BackupFile("x", "text/plain", 1, "cap")))).isEmpty())
    }
}
