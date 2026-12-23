package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class MessageAlertsTest {
    private val chat = Chat("private-chat", "name", "body", 990, 1, false, false, false, incoming = 42)
    private val entry = Entry("42", "text", false, 990, false)
    private val token = "cb99689f-4356-4642-ae13-bbda03765ecc"
    private val open = AlertRoute(token, false)

    @Test fun serverCursorIsRequiredAndKeepsLongPrecision() {
        val rows = chatsFrom("""[{"id":"one","name":"A","lastIncomingId":"9007199254740993"},
            {"id":"two","name":"B","unreadCount":1,"timestamp":999}]""")
        assertEquals(9007199254740993L, rows.first().incoming)
        assertFalse(rows.last().alertEligible(1000))
    }

    @Test fun muteAndRecencyBoundaries() {
        listOf(chat.copy(mutedUntil = -1), chat.copy(mutedUntil = 1001), chat.copy(archived = true),
            chat.copy(blocked = true), chat.copy(self = true), chat.copy(timestamp = 700),
            chat.copy(unread = 0, marked = true)).forEach { assertFalse(it.alertEligible(1000)) }
        assertTrue(chat.copy(group = true, mutedUntil = 1000, timestamp = 701).alertEligible(1000))
    }

    @Test fun onePerChatNewestFirstWithVisibleAndOffExcluded() {
        val chats = (1L..12L).map { chat.copy(id = it.toString(), incoming = it) }
        val result = alertCandidates(chats + chats, 1000, "12") {
            when (it.id) {
                "11" -> AlertMode.Off
                "10" -> AlertMode.Quiet
                else -> AlertMode.Normal
            }
        }
        assertEquals((10L downTo 3L).toList(), result.map { it.incoming })
    }

    @Test fun opaqueActionsAndSessionIsolation() {
        assertEquals(open, alertRoute("app.bliss.mobile.OPEN.$token"))
        assertEquals(open.copy(reply = true), alertRoute("app.bliss.mobile.REPLY.$token"))
        assertNull(alertRoute("app.bliss.mobile.OPEN.private-chat"))
        assertNull(alertRoute("android.intent.action.MAIN"))
        val tag = messageTag("session-a", chat.id)
        assertFalse(tag.contains(chat.id))
        assertNotEquals(tag, messageTag("session-b", chat.id))
        assertNotEquals(tag, messageTag("session-a", "another"))
    }

    @Test fun staleConsumedAndWrongChatTicketsFailClosed() {
        val saved = MessageTicket(token, chat.alertVersion(), 1010).encode()
        assertFalse(saved.contains(chat.id))
        val ticket = checkNotNull(MessageTicket.read(saved))
        assertTrue(ticket.targets(open, chat, 1000))
        assertFalse(ticket.targets(open, chat, 1010))
        assertFalse(ticket.targets(open, chat.copy(id = "different"), 1000))
        assertFalse(ticket.targets(open, chat.copy(incoming = 43), 1000))
        assertFalse(ticket.targets(open, chat.copy(unread = 0), 1000))
        assertFalse(ticket.targets(open.copy(reply = true), chat.copy(group = true), 1000))
        assertFalse(MessageTicket("", ticket.version, 1010).targets(open, chat, 1000))
        assertNull(MessageTicket.read("corrupt"))
    }

    @Test fun replyPreservesDraftAndRequiresExactReadableIncomingMessage() {
        assertEquals("42", notificationReply(chat, listOf(entry), Draft(), 1000))
        for (draft in listOf(Draft("typing"), Draft(reply = "41")))
            assertNull(notificationReply(chat, listOf(entry), draft, 1000))
        assertNull(notificationReply(chat.copy(group = true), listOf(entry), null, 1000))
        listOf(entry.copy(own = true), entry.copy(id = "43"), entry.copy(deleted = true),
            entry.copy(system = true), entry.copy(readable = false), entry.copy(viewOnce = true),
            entry.copy(expires = 1000)).forEach {
            assertNull(notificationReply(chat, listOf(it), null, 1000))
        }
    }
}
