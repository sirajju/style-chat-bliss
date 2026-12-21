package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class WebUiTest {
    private val chat = Chat("a", "Ada", "Coffee", 100, 0, false, false, false)
    private val archive = chat.copy(id = "b", name = "Grace", archived = true, unread = 1)
    private val self = chat.copy(id = "c", name = "Bliss", self = true, marked = true)
    private val rows = listOf(chat, archive, self)

    @Test fun sidebarSeparatesArchivedAndUnread() {
        assertEquals(listOf(chat, self), homeChats(rows, " ", ""))
        assertEquals(listOf(archive), homeChats(rows, "", "Archived"))
        assertEquals(listOf(self), homeChats(rows, "", "Unread"))
    }

    @Test fun searchMatchesArchivedNamesPreviewsAndNotes() {
        assertEquals(listOf(archive), homeChats(rows, " GRACE ", ""))
        assertEquals(listOf(self), homeChats(rows, "yourself", ""))
        assertEquals(rows, homeChats(rows, "coffee", ""))
    }

    @Test fun headerCounts() {
        assertEquals("Welcome", chatCountText(0, false))
        assertEquals("1 chat", chatCountText(1, false))
        assertEquals("1 match", chatCountText(1, true))
        assertEquals("0 matches", chatCountText(0, true))
    }

    @Test fun avatarFallback() {
        assertEquals("AL", initials("  ada   lovelace "))
        assertEquals("🌙M", initials("🌙 moon"))
        assertEquals("?", initials(" "))
    }

    @Test fun groupOnlySameAuthorAndDay() {
        val first = Entry("1", "Hello", false, 1700000000, false, author = "Ada")
        val next = first.copy(id = "2", timestamp = first.timestamp + 1)
        assertTrue(groupedWith(first, next))
        assertFalse(groupedWith(null, next))
        assertFalse(groupedWith(first, next.copy(own = true)))
        assertFalse(groupedWith(first, next.copy(author = "Grace")))
        assertFalse(groupedWith(first, next.copy(deleted = true)))
        assertFalse(groupedWith(first.copy(system = true), next))
        assertFalse(groupedWith(first, next.copy(timestamp = first.timestamp + 86400)))
    }
}
