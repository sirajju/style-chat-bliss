package app.bliss.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineRowsTest {
    private fun sealed(id: String, at: Long) = Entry(id, "Encrypted message", false, at, false, readable = false)
    private fun text(id: String, at: Long) = Entry(id, "hello $id", false, at, false)

    @Test fun foldsRunsOfPreLinkMessagesIntoOneNote() {
        // Chronological order, oldest first, as the server sends it.
        val rows = listOf(sealed("a", 1), sealed("b", 2), sealed("c", 3), text("d", 4), sealed("e", 5), text("f", 6))
        val timeline = timelineRows(rows, false, emptyList(), false)
        assertEquals(listOf("f", "e", "d", "c"), timeline.rows.map { it.id })
        val note = timeline.rows.last()
        assertTrue(note.system)
        assertEquals("\uD83D\uDD12 3 messages were sent before this phone was linked", note.text)
        assertEquals("a single pre-link message stays a bubble", false, timeline.rows[1].system)
        assertEquals(3, timeline.position("a"))
        assertEquals(3, timeline.position("b"))
        assertEquals(0, timeline.position("f"))
    }

    @Test fun pendingRowsComeFirstAndShiftPositions() {
        val pending = listOf(Entry("local1", "sending", true, 9, false))
        val timeline = timelineRows(listOf(text("x", 1), text("y", 2)), false, pending, false)
        assertEquals(listOf("local1", "y", "x"), timeline.rows.map { it.id })
        assertEquals(2, timeline.position("x"))
    }

    @Test fun deletedMessagesAreNeverFolded() {
        val rows = listOf(sealed("a", 1).copy(deleted = true), sealed("b", 2).copy(deleted = true))
        assertEquals(2, timelineRows(rows, false, emptyList(), false).rows.size)
    }
}
