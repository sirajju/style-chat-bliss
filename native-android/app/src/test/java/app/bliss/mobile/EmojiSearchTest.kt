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
        // No space needed: right behind a word or another emoji.
        assertEquals(ColonQuery(5, "smi"), colonQuery("hello:smi", 9))
        assertEquals(ColonQuery(2, "heart"), colonQuery("😂:heart", 8))
        assertEquals(ColonQuery(0, "+1"), colonQuery(":+1", 3))
        assertNull(colonQuery("at 9:30pm", 9))
        assertNull(colonQuery("localhost:8080", 14))
        assertNull(colonQuery("std::vector", 11))
    }

    @Test fun suggestionsRankLikeTheWeb() {
        assertTrue(names.size > 1500)
        assertEquals("❤️", emojiSuggestions(names, "heart").first())
        assertEquals("😂", emojiSuggestions(names, "lol").first())
        assertTrue("😄" in emojiSuggestions(names, "smil"))
        assertTrue(emojiSuggestions(names, "thumb").none { it.contains("\uD83C\uDFFB") })
        assertTrue(emojiSuggestions(names, "x").isEmpty())
    }

    @Test fun theSearchBoxFindsFromTheFirstLetter() {
        assertTrue(emojiFound(names, "c").isNotEmpty())
        assertTrue(emojiFound(names, "CAT").first() in listOf("🐈", "🐱"))
        assertTrue(emojiFound(names, "heart").size > 8)
        assertTrue(emojiFound(names, "zzzz").isEmpty())
        assertTrue(emojiFound(names, " ").isEmpty())
        // One letter means the beginning of a word, not anywhere in it.
        assertTrue("🏆" !in emojiFound(names, "q"))
    }
}
