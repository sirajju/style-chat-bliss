package app.bliss.mobile

import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.*
import org.junit.Test

class TimelineTest {
    private val first = Entry("100", "One", false, 1, false)
    private val next = first.copy(id = "220", text = "Two", pinned = true)

    @Test fun arrivalCountIgnoresGapsAndLocalChanges() {
        val rows = listOf(first, next, first.copy(id = "240", own = true),
            first.copy(id = "248", deleted = true), first.copy(id = "300", system = true),
            first.copy(id = "302"))
        assertEquals(2, arrivalsAfter(rows, 100))
        assertEquals(0, arrivalsAfter(rows, 302))
        assertEquals(1, arrivalsAfter(rows.drop(2), 220))
        assertEquals(0, arrivalsAfter(emptyList(), 220))
    }

    @Test fun emptySearchReusesHistoryAndPinnedSearchCombinesFilters() {
        val entries = listOf(first, next, next.copy(id = "301", deleted = true))
        assertSame(entries, historyMatches(entries, "  ", ""))
        assertEquals(listOf(next), historyMatches(entries, " TWO ", "Pinned"))
        assertTrue(historyMatches(entries, "one", "Pinned").isEmpty())
        assertEquals(listOf(first), historyMatches(entries, "one", ""))
    }

    @Test fun highlightPreservesOriginalTextAndMatchesLiteralUnicode() {
        val style = SpanStyle(fontWeight = FontWeight.Bold)
        val text = "🙂 [Go] [go]"
        val result = highlighted(text, " [GO] ", style)
        assertEquals(text, result.text)
        assertEquals(listOf(3, 8), result.spanStyles.map { it.start })
        assertEquals(listOf(7, 12), result.spanStyles.map { it.end })
        assertTrue(highlighted(text, " ", style).spanStyles.isEmpty())
    }

    @Test fun attachmentSearchRequiresAccessibleContent() {
        val photo = MediaInfo.seal("Sunset.jpg", "image/jpeg", byteArrayOf(1)).first
        val item = next.copy(media = photo)
        val rows = listOf(item, item.copy(id = "301", readable = false), item.copy(id = "310", deleted = true))
        assertEquals(listOf(item), historyMatches(rows, "sunset", "Photos"))
        assertTrue(historyMatches(rows, "sunset", "Videos").isEmpty())
    }

    @Test fun cardSearchAndMediaSortRemainIndependent() {
        val contact = first.copy(card = MessageCard.Contact("Lara", "12345", ""))
        val photo = next.copy(media = MediaInfo.seal("view.jpg", "image/jpeg", byteArrayOf(1)).first)
        val rows = listOf(contact, photo)
        assertEquals(listOf(contact), historyMatches(rows, "lara", ""))
        assertEquals(listOf(photo), historyMatches(rows, "", "All media"))
        assertTrue(historyMatches(rows, "lara", "Photos").isEmpty())
    }

    @Test fun photoAndVideoPreviewsRespectOptOutAndViewOnce() {
        fun photo(size: Int, once: Boolean = false) = MediaInfo.seal("a.jpg", "image/jpeg", ByteArray(size), once).first
        val item = first.copy(media = photo(512 * 1024))
        assertFalse(item.autoPreview(false))
        assertTrue(item.autoPreview(true))
        assertTrue(item.copy(media = photo(512 * 1024 + 1)).autoPreview(true))
        assertFalse(item.copy(media = photo(1, true)).autoPreview(true))
        assertFalse(item.copy(once = photo(1, true)).autoPreview(true))
        assertFalse(item.copy(viewOnce = true).autoPreview(true))
        assertFalse(item.copy(deleted = true).autoPreview(true))
        assertFalse(item.copy(readable = false).autoPreview(true))
        assertTrue(item.copy(media = MediaInfo.seal("a.mp4", "video/mp4", byteArrayOf(1)).first).autoPreview(true))
    }
}
