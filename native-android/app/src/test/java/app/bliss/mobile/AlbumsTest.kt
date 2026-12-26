package app.bliss.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlbumsTest {
    private val jpeg = MediaInfo.seal("p.jpg", "image/jpeg", ByteArray(16)).first

    private fun photo(id: String, time: Long, own: Boolean = true, text: String = "") =
        Entry(id, text, own, time, false, media = jpeg)

    private fun newestFirst(vararg rows: Entry) = rows.toList().asReversed()

    @Test fun photosSentTogetherFormOneAlbumOldestFirst() {
        val rows = newestFirst(photo("1", 1000), photo("2", 1010), photo("3", 1030))
        val albums = albumGroups(rows)
        assertEquals(listOf("1"), albums.keys.toList())
        assertEquals(listOf("1", "2", "3"), albums.getValue("1").map { it.id })
        assertEquals(listOf("1"), foldAlbums(rows, albums).map { it.id })
    }

    @Test fun captionGapSenderAndPendingBreakAnAlbum() {
        assertTrue(albumGroups(newestFirst(photo("1", 1000), photo("2", 1005, text = "look"))).isEmpty())
        assertTrue(albumGroups(newestFirst(photo("1", 1000), photo("2", 1100))).isEmpty())
        assertTrue(albumGroups(newestFirst(photo("1", 1000), photo("2", 1005, own = false))).isEmpty())
        assertTrue(albumGroups(newestFirst(photo("1", 1000), photo("2", 1005)), excluded = setOf("2")).isEmpty())
    }

    @Test fun twoRunsMakeTwoAlbums() {
        val rows = newestFirst(photo("1", 1000), photo("2", 1001), photo("3", 2000), photo("4", 2001))
        assertEquals(setOf("1", "3"), albumGroups(rows).keys)
        assertEquals(listOf("3", "1"), foldAlbums(rows, albumGroups(rows)).map { it.id })
    }
}
