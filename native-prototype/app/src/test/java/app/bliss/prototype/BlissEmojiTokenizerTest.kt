package app.bliss.prototype

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BlissEmojiTokenizerTest {
    private fun tokenizer(): BlissEmojiTokenizer {
        val base = mapOf(
            "😀" to AtlasEntry(0, 0, 0, hasTwemoji = true, hasNoto = true),
            "👍" to AtlasEntry(1, 4, 2, hasTwemoji = true, hasNoto = true),
            "👍🏻" to AtlasEntry(1, 4, 3, hasTwemoji = true, hasNoto = true),
            "👍🏽" to AtlasEntry(1, 4, 4, hasTwemoji = true, hasNoto = true),
            "👩" to AtlasEntry(1, 4, 5, hasTwemoji = true, hasNoto = true),
            "🚀" to AtlasEntry(2, 0, 3, hasTwemoji = true, hasNoto = true),
            "👩‍💻" to AtlasEntry(1, 5, 0, hasTwemoji = true, hasNoto = true),
            "❤️" to AtlasEntry(1, 5, 4, hasTwemoji = true, hasNoto = true),
            "🇮🇳" to AtlasEntry(4, 1, 4, hasTwemoji = true, hasNoto = true),
            "🇺🇸" to AtlasEntry(4, 1, 5, hasTwemoji = true, hasNoto = true),
            "🔥" to AtlasEntry(2, 1, 7, hasTwemoji = true, hasNoto = true),
            "🟢" to AtlasEntry(3, 0, 0, hasTwemoji = false, hasNoto = true),
        )
        val modern = mapOf(
            "0️⃣" to ModernEntry(13, 1, 10),
            "1️⃣" to ModernEntry(13, 1, 11),
            "2️⃣" to ModernEntry(13, 1, 12),
            "3️⃣" to ModernEntry(13, 1, 13),
            "4️⃣" to ModernEntry(13, 1, 14),
            "5️⃣" to ModernEntry(13, 1, 15),
            "6️⃣" to ModernEntry(13, 2, 0),
            "7️⃣" to ModernEntry(13, 2, 1),
            "8️⃣" to ModernEntry(13, 2, 2),
            "9️⃣" to ModernEntry(13, 2, 3),
            "#️⃣" to ModernEntry(14, 0, 2),
            "*️⃣" to ModernEntry(14, 0, 3),
            "🫠" to ModernEntry(0, 0, 0),
        )
        val aliases = mapOf(
            "0⃣" to "0️⃣",
            "1⃣" to "1️⃣",
            "2⃣" to "2️⃣",
            "3⃣" to "3️⃣",
            "4⃣" to "4️⃣",
            "5⃣" to "5️⃣",
            "6⃣" to "6️⃣",
            "7⃣" to "7️⃣",
            "8⃣" to "8️⃣",
            "9⃣" to "9️⃣",
            "#⃣" to "#️⃣",
            "*⃣" to "*️⃣",
            "❤" to "❤️",
        )
        return BlissEmojiTokenizer(
            atlasCols = 8,
            atlasRows = 6,
            baseEntries = base,
            modernCols = 16,
            modernRows = 16,
            modernEntries = modern,
            aliases = aliases,
        )
    }

    @Test
    fun matchesAllAsciiPrefixedKeycapsAndAliases() {
        val t = tokenizer()
        val keycaps = listOf("0️⃣", "1️⃣", "2️⃣", "3️⃣", "4️⃣", "5️⃣", "6️⃣", "7️⃣", "8️⃣", "9️⃣", "#️⃣", "*️⃣")
        val aliases = listOf("0⃣", "1⃣", "2⃣", "3⃣", "4⃣", "5⃣", "6⃣", "7⃣", "8⃣", "9⃣", "#⃣", "*⃣")
        val segs = t.tokenize((keycaps + aliases).joinToString(" "), EmojiPackMode.TWEMOJI)
        val emojis = segs.filterIsInstance<TextSegment.Emoji>()
        assertEquals(keycaps + aliases, emojis.map { it.text })
        assertTrue(emojis.all { it.spec.assetPath.startsWith("emoji/modern-") })

        // Plain ASCII digits/symbols without keycap combining marks stay plain text.
        val plain = t.tokenize("Room 0123456789 #2 *3", EmojiPackMode.TWEMOJI)
        assertEquals(1, plain.size)
        assertTrue(plain[0] is TextSegment.Plain)
    }

    @Test
    fun keepsFlagsSkinTonesZwjAndVariationSelectorsIntact() {
        val t = tokenizer()
        val segs = t.tokenize("🇮🇳🇺🇸👍🏻👍🏽👩‍💻❤️❤🫠", EmojiPackMode.NOTO)
        val emojis = segs.filterIsInstance<TextSegment.Emoji>()
        assertEquals(listOf("🇮🇳", "🇺🇸", "👍🏻", "👍🏽", "👩‍💻", "❤️", "❤", "🫠"), emojis.map { it.text })
        assertTrue(emojis.dropLast(1).all { it.spec.assetPath.startsWith("emoji/noto-") })
        assertEquals("emoji/modern-0.webp", emojis.last().spec.assetPath)

        // Text-presentation selector (U+FE0E) must NOT be downgraded to a shorter emoji alias.
        val heartTextSel = t.tokenize("❤\uFE0E", EmojiPackMode.TWEMOJI)
        assertTrue(heartTextSel.none { it is TextSegment.Emoji })
        val keycapTextSel = t.tokenize("1️⃣\uFE0E", EmojiPackMode.TWEMOJI)
        assertTrue(keycapTextSel.none { it is TextSegment.Emoji })

        // Unmapped skin-tone modifier must NOT split the base emoji away from its tone.
        val unmappedTone = t.tokenize("👍\uD83C\uDFFF", EmojiPackMode.TWEMOJI)
        assertTrue(unmappedTone.none { it is TextSegment.Emoji })

        // Unmapped ZWJ sequence must NOT split into standalone base/trailing sprites.
        val unmappedZwj = t.tokenize("👩\u200D🚀", EmojiPackMode.TWEMOJI)
        assertTrue(unmappedZwj.none { it is TextSegment.Emoji })
    }

    @Test
    fun emojiOnlyDetectionIsConsistentAcrossAllPacks() {
        val t = tokenizer()
        val samples = listOf(
            "😀" to true,
            "1️⃣" to true,
            "#️⃣" to true,
            "*️⃣" to true,
            "1⃣" to true,
            "👩‍💻" to true,
            "🇮🇳🔥" to true,
            "😀🔥" to true,
            "🫠" to true,
            "🟢" to true, // Noto-only entry must still count identically across packs
            "👍\uD83C\uDFFF" to true,
            "👩\u200D🚀" to true,
            "hello" to false,
            "1️⃣ hi" to false,
            "❤\uFE0E" to false,
            "1️⃣\uFE0E" to false,
            "😀\n🔥" to false,
            "   " to false,
            "😀🔥❤️🇮🇳" to false,
        )
        for ((sample, expected) in samples) {
            assertEquals("Mismatch for $sample", expected, t.isShortEmojiOnly(sample))
            // Rendering pack must never alter short-emoji-only sizing decision.
            val twemoji = t.tokenize(sample, EmojiPackMode.TWEMOJI)
            val noto = t.tokenize(sample, EmojiPackMode.NOTO)
            val system = t.tokenize(sample, EmojiPackMode.SYSTEM)
            assertTrue(twemoji.isNotEmpty() || sample.isEmpty())
            assertTrue(noto.isNotEmpty() || sample.isEmpty())
            assertTrue(system.isNotEmpty() || sample.isEmpty())
            assertEquals(expected, t.isShortEmojiOnly(sample))
        }
        assertFalse(t.isShortEmojiOnly(""))
    }
}
