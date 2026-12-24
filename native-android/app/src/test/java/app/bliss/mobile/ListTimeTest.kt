package app.bliss.mobile

import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListTimeTest {
    private val today = LocalDate.of(2026, 12, 24) // a Thursday
    private fun at(date: LocalDate, hour: Int = 9) = date.atTime(hour, 30).toEpochSecond(ZoneOffset.UTC)

    @Test fun todayShowsTime() = assertTrue(listTime(at(today), today, ZoneOffset.UTC).contains("9:30"))
    @Test fun yesterday() = assertEquals("Yesterday", listTime(at(today.minusDays(1)), today, ZoneOffset.UTC))
    @Test fun thisWeekShowsWeekday() {
        val text = listTime(at(today.minusDays(3)), today, ZoneOffset.UTC)
        assertEquals(today.minusDays(3).dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()), text)
    }
    @Test fun olderShowsDate() = assertTrue(listTime(at(today.minusDays(9)), today, ZoneOffset.UTC).contains("15"))
}
