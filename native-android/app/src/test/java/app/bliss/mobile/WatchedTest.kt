package app.bliss.mobile

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WatchedTest {
    private val now = 1_800_000_000L
    private fun row(author: String, created: Long, own: Boolean = false) = StatusRow(author, author, "chat-$author", created, own, JSONObject().put("sig", author), null)

    @Test fun aNewUpdateFromTheSamePersonIsNewAgain() {
        val old = row("a", now - 500)
        val watched = setOf(old.watchKey)
        assertEquals(watched, keepWatched(watched, listOf(old), now))
        val new = row("a", now - 5)
        assertFalse(new.watchKey in watched)
        assertEquals(emptySet<String>(), keepWatched(watched, listOf(new), now))
    }

    @Test fun forgetsUpdatesThatEnded() {
        val ended = row("a", now - 86400)
        assertEquals(emptySet<String>(), keepWatched(setOf(ended.watchKey), listOf(ended), now))
        assertEquals(emptySet<String>(), keepWatched(setOf("me:$now"), listOf(row("me", now, own = true)), now))
    }

    @Test fun readsWhoWatched() {
        val views = statusViews(JSONObject("""{"enabled":true,"views":[{"user":"b","name":"Ben","chat":"ab","viewed":7}]}"""))
        assertEquals(StatusViews(true, listOf(StatusView("b", "Ben", "ab", 7))), views)
        assertEquals("Seen by 1", viewsLabel(views))
        assertEquals("No views yet", viewsLabel(StatusViews(true, emptyList())))
        assertEquals("Views are off", viewsLabel(StatusViews(false, emptyList())))
    }

    @Test fun everyTourStepCanBeFinished() {
        for (step in tourWhole - TOUR_MORE) {
            assertNull(tourWords(step, done = false).next)
            assertNotNull(tourWords(step, done = true).next)
        }
        assertNotEquals(tourWords(0, false), tourWords(0, false, tapped = true))
        assertNotEquals(tourWords(TOUR_UP, false), tourWords(TOUR_UP, false, busy = true))
        assertNotNull(tourWords(TOUR_MORE, done = false).next)
    }

    @Test fun theTourShowsOnlyWhatIsNewTheSecondTime() {
        assertEquals(tourWhole, tourRoute(0))
        assertEquals(listOf(TOUR_UP, TOUR_SIDE, TOUR_MORE), tourRoute(1))
        assertTrue(tourRoute(2).isEmpty())
    }

    @Test fun picturesSettleInCorners() {
        val room = IntSize(1000, 2000)
        val tile = IntSize(200, 300)
        assertEquals(Offset(800f, 0f), cornerFor(true, false, room, tile, 90, 400))
        assertEquals("clear of the arrow and name", Offset(0f, 90f), cornerFor(false, false, room, tile, 90, 400))
        assertEquals("above the buttons", Offset(800f, 1300f), cornerFor(true, true, room, tile, 90, 400))
        assertEquals("never off a tiny screen", Offset(0f, 0f), cornerFor(true, true, IntSize(100, 200), tile, 90, 400))
    }
}
