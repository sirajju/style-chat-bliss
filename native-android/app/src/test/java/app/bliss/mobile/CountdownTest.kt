package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.util.TimeZone

class CountdownTest {
    private val delhi = "Asia/Kolkata"
    private fun trip(zone: String = delhi, expires: Long = 0) = Countdown("7", "Trip", countdownStart(2027, 1, 16, TimeZone.getTimeZone(zone)), 1, expires)

    @Test fun countsWholeDaysAndStopsTheDayAfter() {
        val zone = ZoneId.of(delhi)
        fun left(day: LocalDate) = trip().left(day, 0, zone)
        assertEquals(14L, left(LocalDate.of(2027, 1, 2)))
        assertEquals(0L, left(LocalDate.of(2027, 1, 16)))
        assertNull(left(LocalDate.of(2027, 1, 17)))
        assertNull("gone with its message", trip(expires = 50).left(LocalDate.of(2027, 1, 2), 60, zone))
    }

    @Test fun theSameDayFarAway() = listOf("America/Los_Angeles", "Europe/London", "Asia/Tokyo", delhi).forEach {
        assertEquals(it, LocalDate.of(2027, 1, 16), trip("Europe/London").day(ZoneId.of(it)))
    }

    @Test fun words() = assertEquals(listOf("Today!", "Tomorrow", "2 days"), listOf(0L, 1L, 2L).map(::countdownWords))

    @Test fun onlyAnEventCounts() {
        val event = Entry("7", "", true, 1, false, card = MessageCard.Event("Trip", 1_800_000_000, allDay = true))
        assertEquals("Trip", event.countdown(3)?.name)
        assertEquals(3, event.countdown(3)?.who)
        assertNull(event.copy(deleted = true).countdown(3))
        assertNull(event.copy(card = null).countdown(3))
        // A number from a newer Bliss still shows somebody.
        assertEquals(AppStyle.Garden, event.countdown(80)!!.style)
    }

    @Test fun readsTheChatList() {
        fun chat(more: String) = chatsFrom("""[{"id":"c1","name":"Maya"$more}]""").single()
        assertNull("an older server", chat("").countdown)
        assertEquals("0", chat(""","countdown":"0","countdownWho":0""").countdown)
        assertEquals("12" to 4, chat(""","countdown":"12","countdownWho":4""").run { countdown to countdownWho })
    }

    @Test fun jumpsFromTheWidgets() {
        val token = chatToken("u1", "c1")
        assertEquals(Jump(token, reminder = false, video = true), jumpTo(VIDEO + token))
        assertEquals(Jump(selfieToken("u1"), reminder = false, selfie = true), jumpTo(SELFIE + selfieToken("u1")))
        assertEquals(Jump(token, false), jumpTo(openAction(token)))
        assertEquals(Jump(token, true), jumpTo(reminderAction(token)))
        assertNull(jumpTo(SELFIE)); assertNull(jumpTo(VIDEO + "x y")); assertNull(jumpTo(null))
        assertNotEquals(selfieToken("u1"), selfieToken("u2"))
    }

    @Test fun picksTheFavourite() {
        fun chat(id: String, at: Long, group: Boolean = false, self: Boolean = false, archived: Boolean = false) = Chat(id, id, "", at, 0, false, archived, false, self, group)
        val chats = listOf(chat("me", 9, self = true), chat("trip", 8, group = true), chat("leo", 5), chat("maya", 7), chat("old", 1, archived = true))
        assertEquals("maya", favourite(chats, "u1", null)?.id)
        assertEquals("old", favourite(chats, "u1", chatToken("u1", "old"))?.id)
        assertNull("another account", favourite(chats, "u2", chatToken("u1", "leo")))
    }

    @Test fun showsTheNextReminder() {
        val rows = listOf(Alarm("c", "1", 50, true), Alarm("c", "2", 300), Alarm("c", "3", 200), Alarm("c", "4", 120, true, next = 0))
        assertEquals("3", nextReminder(rows, 100)?.message)
        assertEquals("still waiting", "1", nextReminder(rows.take(1), 100)?.message)
        assertNull(nextReminder(rows.takeLast(1), 100))
        assertEquals("Waiting for you", reminderTime(50, 100))
        assertTrue(reminderTime(1_800_000_000, 100, ZoneId.of("UTC")).startsWith("Fri 15 Jan, "))
    }
}
