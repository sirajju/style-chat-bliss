package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class BackgroundTest {
    private val chat = Chat("private-chat", "Maya", "", 990, 0, false, false, false)
    private val zone = ZoneId.of("UTC")

    @Test fun jumpsNameNobody() {
        val token = chatToken("owner", "private-chat")
        assertFalse(openAction(token).contains("private-chat"))
        assertEquals(Jump(token, false), jumpTo(openAction(token)))
        assertEquals(Jump(Alarm("c", "5", 10).token, true), jumpTo("app.bliss.mobile.REMIND." + Alarm("c", "5", 10).token))
        assertNotEquals(token, chatToken("another", "private-chat"))
        for (bad in listOf(null, "android.intent.action.MAIN", "app.bliss.mobile.CHAT.", "app.bliss.mobile.CHAT.private chat", "app.bliss.mobile.OPEN.$token")) assertNull(jumpTo(bad))
    }

    @Test fun remindersRingOnceAndFollowTheServer() {
        val now = 1_000_000L
        val rows = listOf(Reminder("c", "1", now + 60), Reminder("c", "2", now - 30), Reminder("c", "3", now - 200_000))
        val first = emptyList<Alarm>().updated(rows, now)
        assertEquals("one from before this phone could ring stays quiet", listOf(now + 60, now - 30, null), first.map { it.rings })
        val told = first.map { if (it.message == "2") it.copy(told = true) else it }
        assertEquals("the same list again rings nothing twice", told, told.updated(rows, now))
        // Put off elsewhere: a new time rings again. Done elsewhere: gone.
        assertEquals(listOf(Alarm("c", "2", now + 500)), told.updated(listOf(Reminder("c", "2", now + 500)), now))
    }

    @Test fun anAnswerCountsBeforeTheServerKnows() {
        val now = 1_000_000L
        val item = Alarm("c", "1", now, told = true)
        val later = item.copy(next = now + 3600, told = false)
        assertEquals(now + 3600, later.rings)
        assertEquals("the server still has the old time", listOf(later), listOf(later).updated(listOf(item.item), now))
        assertNull(item.copy(next = 0).rings)
        for (row in listOf(item, later, item.copy(next = 0))) assertEquals(listOf(row), decodeAlarms(encodeAlarms(listOf(row))))
    }

    @Test fun usualTimes() {
        fun names(day: Int, hour: Int) = quickTimes(ZonedDateTime.of(2027, 1, day, hour, 20, 30, 0, zone))
        val wednesday = names(6, 10)
        assertEquals(listOf("In 1 hour", "Tonight", "Tomorrow morning", "Next Monday morning"), wednesday.map { it.first })
        assertEquals(listOf("2027-01-06T11:20Z[UTC]", "2027-01-06T20:00Z[UTC]", "2027-01-07T09:00Z[UTC]", "2027-01-11T09:00Z[UTC]"), wednesday.map { it.second.toString() })
        assertFalse(names(6, 19).any { it.first == "Tonight" })
        // On a Sunday tomorrow is Monday already.
        assertEquals("2027-01-18T09:00Z[UTC]", names(10, 10).last().second.toString())
        assertEquals("2027-01-18T09:00Z[UTC]", names(11, 10).last().second.toString())
        for (day in 4..17) for (hour in 0..23) names(day, hour).forEach { assertTrue(it.second.isAfter(ZonedDateTime.of(2027, 1, day, hour, 50, 0, 0, zone))) }
    }

    @Test fun saysWhenInWords() {
        val today = java.time.LocalDate.of(2027, 1, 6)
        fun at(day: Int) = soonTime(ZonedDateTime.of(2027, 1, day, 9, 0, 0, 0, zone).toEpochSecond(), today, zone)
        assertTrue(at(6).startsWith("today at "))
        assertTrue(at(7).startsWith("tomorrow at "))
        assertTrue(at(11), at(11).startsWith("on Monday, January 11 at "))
    }

    @Test fun aSharedStyleHoldsUntilOnesOwn() {
        val shared = chat.copy(sharedStyle = 151, sharedStyleRev = 40)
        assertEquals(150, sharedDesign(shared, 0))
        assertNull("picked my own after it", sharedDesign(shared, 40))
        assertEquals("shared again later", 150, sharedDesign(shared.copy(sharedStyleRev = 41), 40))
        assertNull(sharedDesign(chat, 0))
        assertNull("from a newer Bliss", sharedDesign(shared.copy(sharedStyle = maxDesign + 2), 0))
        val (old, new) = chatsFrom("""[{"id":"one","name":"A"},{"id":"two","name":"B","sharedStyle":151,"sharedStyleRev":40}]""")
        assertFalse(old.sharesStyle)
        assertTrue(new.sharesStyle)
        assertEquals(150, sharedDesign(new, 0))
    }

    @Test fun widgetShowsPinnedThenNewest() {
        val rows = (1..6).map { chat.copy(id = "c$it", timestamp = it.toLong()) }
        val chats = rows + listOf(chat.copy(id = "p", pinned = true, timestamp = 0), chat.copy(id = "a", archived = true, timestamp = 99), chat.copy(id = "b", blocked = true, timestamp = 99), chat.copy(id = "o", official = true, timestamp = 99))
        assertEquals(listOf("p", "c6", "c5", "c4"), widgetChats(chats).map { it.id })
    }
}
