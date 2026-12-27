package app.bliss.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EmojiSearchTest {
    private val names = parseEmojiNames(File("src/main/assets/emoji-names.tsv").readText())

    @Test fun colonWordBeforeTheCaret() {
        assertEquals(ColonQuery(3, "smi"), colonQuery("hi :smi", 7))
        assertEquals(ColonQuery(0, "he"), colonQuery(":he", 3))
        assertNull(colonQuery("hi :s", 5))
        assertNull(colonQuery("12:30", 5))
        assertNull(colonQuery("see http://x", 12))
        assertNull(colonQuery("hi :smile there", 15))
    }

    @Test fun suggestionsRankLikeTheWeb() {
        assertTrue(names.size > 1500)
        assertEquals("❤️", emojiSuggestions(names, "heart").first())
        assertEquals("😂", emojiSuggestions(names, "lol").first())
        assertTrue("😄" in emojiSuggestions(names, "smil"))
        assertTrue(emojiSuggestions(names, "thumb").none { it.contains("\uD83C\uDFFB") })
        assertTrue(emojiSuggestions(names, "x").isEmpty())
    }
}
