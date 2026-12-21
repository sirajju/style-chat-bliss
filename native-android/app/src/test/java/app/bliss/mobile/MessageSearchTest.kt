package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class MessageSearchTest {
    private val chat = Chat("ab", "Ada", "", 100, 1, false, false, false)
    private val row = Entry("17", "Blue door", false, 100, false)
    private fun query(text: String = "blue door", sender: SearchSender = SearchSender.All, name: String = "") =
        MessageQuery(text, sender, 0, false, name)

    @Test fun allWordsAndExactPhrasesRankBeforeRecentLooseMatches() {
        val rows = listOf(row.copy(text = "Blue\n door"), row.copy(id = "18", timestamp = 200, text = "door is BLUE"),
            row.copy(id = "19", text = "door"))
        val result = SearchScan.start(query(), listOf(chat)).advance(chat, rows, 300)
        assertEquals(listOf("17", "18"), result.hits.map { it.id })
        assertEquals("Blue door", result.hits.first().snippet)
        assertFalse(query(" \t ").valid)
        val long = row.copy(text = "x".repeat(1000) + "blue door" + "y".repeat(1000))
        val snippet = checkNotNull(query().match(chat, long, 300)).snippet
        assertTrue(snippet.length <= 182 && "blue door" in snippet)
    }

    @Test fun senderUsesGroupAuthorOrDirectContact() {
        val group = chat.copy(id = "group-1", name = "Team", group = true)
        val other = query(sender = SearchSender.Others, name = "adA")
        assertNotNull(other.match(chat, row, 200))
        assertNull(other.match(chat, row.copy(own = true), 200))
        assertNotNull(other.match(group, row.copy(author = "Ada"), 200))
        assertNull(other.match(group, row.copy(author = "Lin"), 200))
        assertNull(query(sender = SearchSender.Me).match(chat, row, 200))
        assertEquals("You", query(sender = SearchSender.Me).match(chat, row.copy(own = true), 200)?.author)
    }

    @Test fun datesStartAtLocalMidnightEvenAcrossDaylightSaving() {
        val zone = ZoneId.of("America/New_York")
        val today = LocalDate.of(2026, 3, 10)
        val since = SearchPeriod.Week.since(zone, today)
        assertEquals(LocalDate.of(2026, 3, 4).atStartOfDay(zone).toEpochSecond(), since)
        assertEquals(6 * 86400L - 3600L, SearchPeriod.Today.since(zone, today) - since)
        val filter = MessageQuery("door", SearchSender.All, since, false)
        assertNotNull(filter.match(chat, row.copy(timestamp = since), since + 1))
        assertNull(filter.match(chat, row.copy(timestamp = since - 1), since + 1))
    }

    @Test fun unavailableAndViewOnceRowsAreNeverIncluded() {
        val file = MediaInfo.seal("x.jpg", "image/jpeg", byteArrayOf(1), once = true).first
        for (hidden in listOf(row.copy(system = true), row.copy(deleted = true), row.copy(readable = false),
            row.copy(viewOnce = true), row.copy(once = file), row.copy(media = file), row.copy(expires = 200)))
            assertNull(query().match(chat, hidden, 200))
        assertNotNull(query().match(chat, row.copy(expires = 201), 200))
    }

    @Test fun cardsAndFileNamesParticipateWithoutDownloadingFiles() {
        val file = MediaInfo.seal("budget.pdf", "application/pdf", byteArrayOf(2)).first
        assertNotNull(query("door budget").match(chat, row.copy(media = file), 200))
        val card = MessageCard.Contact("Rita", "12345", "")
        assertNotNull(query("rita 123").match(chat, row.copy(card = card), 200))
    }

    @Test fun archivesAreExplicitAndNewerChatsAreVisitedFirst() {
        val archived = chat.copy(id = "archive", timestamp = 300, archived = true)
        val chats = listOf(chat, archived, chat.copy(id = "new", timestamp = 200))
        assertEquals(listOf("new", "ab"), SearchScan.start(query(), chats).pending.map { it.chat })
        val all = MessageQuery("ada", SearchSender.All, 0, true)
        assertTrue(all.matchesChat(archived))
        assertFalse(query("ada").matchesChat(archived))
        assertEquals("archive", SearchScan.start(all, chats).pending.first().chat)
    }

    @Test fun pageRotationAndLossOfAccessRemoveEarlierMatches() {
        val second = chat.copy(id = "bc")
        val results = SearchScan.start(query(), listOf(chat, second)).advance(chat,
            List(100) { row.copy(id = (it + 100).toString()) }, 300)
        assertEquals(listOf(SearchCursor("bc"), SearchCursor("ab", "100", 2)), results.pending)
        val after = results.advance(second, listOf(row), 300).advance(null)
        assertEquals(1, after.skipped)
        assertEquals("bc", after.hits.single().chat)
    }

    @Test fun historyAndResultLimitsAndCursorValidation() {
        var scan = SearchScan.start(query(), listOf(chat))
        repeat(10) { page ->
            scan = scan.advance(chat, List(100) { row.copy(id = (1000 - page * 100 + it).toString()) }, 300)
        }
        assertTrue(scan.limited)
        assertTrue(scan.pending.isEmpty())
        assertEquals(SEARCH_LIMIT, scan.hits.size)
        val stuck = SearchScan(query(), listOf(SearchCursor(chat.id, "1", 2)))
        assertThrows(IllegalArgumentException::class.java) { stuck.advance(chat, List(100) { row }, 300) }
    }
}
