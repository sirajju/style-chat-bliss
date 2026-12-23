package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class MessageToolsTest {
    private val message = Entry("1", "Example", false, 1, false)

    @Test fun plainTextActionsRespectMessageVisibility() {
        assertTrue(message.canExportText)
        listOf(message.copy(readable = false), message.copy(text = " "), message.copy(viewOnce = true),
            message.copy(expires = 99), message.copy(deleted = true), message.copy(system = true))
            .forEach { assertFalse(it.canExportText) }
    }

    @Test fun viewOnceMarkerAlonePreventsForwarding() {
        assertTrue(message.canForward)
        assertFalse(message.copy(viewOnce = true).canForward)
    }

    @Test fun choosingOwnReactionRemovesOnlyThatChoice() {
        val reactions = listOf(Reaction("👍", 1, false), Reaction("❤️", 2, true))
        assertEquals("", reactionValue(reactions, "❤️"))
        assertEquals("👍", reactionValue(reactions, "👍"))
        assertEquals("🔥", reactionValue(reactions, "🔥"))
        assertEquals("", reactionValue(listOf(Reaction("sticker:abc", 1, true)), "sticker:abc"))
    }

    @Test fun reactionsFollowWebOrderWithoutDuplicates() {
        assertEquals("❤️", quickReactions.first())
        assertEquals(6, quickReactions.size)
        assertEquals(48, moreReactions.size)
        assertEquals(54, (quickReactions + moreReactions).distinct().size)
    }

    @Test fun captionsCountUtf8BytesAndRejectNulls() {
        assertTrue(validCaption(""))
        assertTrue(validCaption("🔥".repeat(512)))
        assertFalse(validCaption("🔥".repeat(512) + "a"))
        assertFalse(validCaption("bad\u0000caption"))
    }
}
