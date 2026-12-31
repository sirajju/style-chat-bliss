package app.bliss.mobile

import java.nio.ByteBuffer
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class CallPeerTest {
    @Test fun notesSurviveTheTrip() {
        for (peer in listOf(CallPeer(), CallPeer(muted = true), CallPeer(muted = true, camera = false))) assertEquals(peer, CallPeer.parse(peer.json()))
    }

    @Test fun strangeNotesAreIgnored() {
        for (text in listOf("", "hello", "{}", "{\"muted\":true}", "{\"muted\":3,\"camera\":[]}", " ".repeat(5000) + CallPeer().json()))
            assertNull(text.take(40), CallPeer.parse(text))
    }

    @Test fun onlyAPureBlackPictureMeansCameraOff() {
        val stride = 40
        fun luma(value: (Int) -> Int) = ByteBuffer.wrap(ByteArray(stride * 32) { value(it).toByte() })
        assertTrue(pureBlack(luma { 16 }, stride, 32, 32))
        assertTrue(pureBlack(luma { if (it % stride >= 32) 200 else 0 }, stride, 32, 32)) // padding past the picture
        assertFalse(pureBlack(luma { if (it % 7 == 0) 40 else 16 }, stride, 32, 32)) // a dark room
        assertFalse(pureBlack(luma { 220 }, stride, 32, 32))
    }

    @Test fun callClockCountsUp() {
        assertEquals(listOf("0:00", "0:09", "2:14", "59:59", "1:00:05"), listOf(0L, 9, 134, 3599, 3605).map(::callClock))
    }

    @Test fun sharedMediaGroupsByMonthNewestFirst() {
        val now = 1798700400L // 31 Dec 2026
        val rows = listOf(now - 400 * 86400, now, now - 40 * 86400, now - 86400)
        val months = byMonth(rows, { it }, ZoneOffset.UTC, YearMonth.of(2026, 12))
        assertEquals("This month", months.first().first)
        assertEquals(listOf(2, 1, 1), months.map { it.second.size })
        assertEquals(rows.sortedDescending(), months.flatMap { it.second })
        assertTrue(months.last().first.endsWith("2025"))
    }
}
