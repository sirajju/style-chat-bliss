package app.bliss.mobile

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SignedInUiTest {
    @Test fun groupHeaderUsesFirstNamesAndPutsYouLast() {
        fun member(name: String, self: Boolean = false) = Member(name, name, false, self, "")
        assertEquals("Group", groupSubtitle(emptyList()))
        assertEquals("You", groupSubtitle(listOf(member("Test User", true))))
        assertEquals("Ben, Chitra, You", groupSubtitle(listOf(member("Test User", true),
            member(" Ben Example "), member(""), member("Chitra Singh"))))
    }

    @Test fun effectsUseWebIdentifiersAndIgnoreUnsupportedValues() {
        assertEquals(16, textStyles.size)
        assertEquals(14, sendEffects.size)
        for (style in textStyles.keys) for (effect in sendEffects.keys) {
            val fx = MessageFx(style, effect)
            assertEquals(fx, parseFx(fx.json()))
        }
        assertNull(parseFx(JSONObject().put("s", "unknown")))
        assertEquals(MessageFx(effect = "stars"), parseFx(JSONObject().put("s", "x").put("e", "stars")))
        val row = historyFrom("""[{"id":"1","timestamp":10,"text":"Hi","fx":{"s":"gold"}}]""").single()
        assertEquals(MessageFx(style = "gold"), row.fx)
    }

    @Test fun countOnlyUniqueActivePeers() {
        fun row(id: String, time: Long, own: Boolean = false) =
            StatusRow(id, id, "chat", time, own, JSONObject().put("sig", "a"), null)
        val rows = listOf(row("a", 11), row("a", 13), row("b", 10), row("c", 14, true), row("", 14))
        assertEquals(1, activePeerCount(rows, 86410))
    }

    @Test fun contactLinksExcludeOtherMembersAndUnavailableMessages() {
        val link = Entry("id", "https://example.org", false, 10, false, authorId = "a")
        val rows = listOf(link, link.copy(authorId = "b"), link.copy(own = true, authorId = "me"),
            link.copy(deleted = true), link.copy(readable = false), link.copy(viewOnce = true),
            link.copy(system = true), link.copy(text = "ordinary text"))
        assertEquals(2, sharedItems(rows, "a").links)
        assertEquals(3, sharedItems(rows, null).links)
    }
}
