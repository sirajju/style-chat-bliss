package app.bliss.prototype

enum class EmojiPackMode(val id: String, val label: String) {
    TWEMOJI("twemoji", "Twemoji"),
    NOTO("noto", "Noto"),
    SYSTEM("system", "System"),
}

sealed interface TextSegment {
    data class Plain(val text: String) : TextSegment
    data class Emoji(val text: String, val spec: EmojiSpec) : TextSegment
}

data class EmojiSpec(
    val assetPath: String,
    val columns: Int,
    val rows: Int,
    val row: Int,
    val col: Int,
)

data class AtlasEntry(
    val sheet: Int,
    val row: Int,
    val col: Int,
    val hasTwemoji: Boolean,
    val hasNoto: Boolean,
)

data class ModernEntry(
    val sheet: Int,
    val row: Int,
    val col: Int,
)

/**
 * Pure Kotlin emoji atlas + longest-match tokenizer (zero Android runtime deps
 * so it runs directly under JVM JUnit tests and on Android API 23+).
 *
 * Keeps ASCII-prefixed keycaps (0️⃣–9️⃣, #️⃣, *️⃣ and variation-selector-less aliases),
 * flags, skin tones, ZWJ sequences, and variation selectors intact.
 */
class BlissEmojiTokenizer(
    private val atlasCols: Int,
    private val atlasRows: Int,
    private val baseEntries: Map<String, AtlasEntry>,
    private val modernCols: Int,
    private val modernRows: Int,
    private val modernEntries: Map<String, ModernEntry>,
    private val aliases: Map<String, String>,
) {
    val maxKeyLength: Int
    val startChars: Set<Char>

    init {
        var maxLen = 1
        val starts = HashSet<Char>()
        for (key in baseEntries.keys) {
            if (key.isNotEmpty()) {
                starts.add(key[0])
                if (key.length > maxLen) maxLen = key.length
            }
        }
        for (key in modernEntries.keys) {
            if (key.isNotEmpty()) {
                starts.add(key[0])
                if (key.length > maxLen) maxLen = key.length
            }
        }
        for (key in aliases.keys) {
            if (key.isNotEmpty()) {
                starts.add(key[0])
                if (key.length > maxLen) maxLen = key.length
            }
        }
        maxKeyLength = maxLen
        startChars = starts
    }

    fun resolveSpec(token: String, pack: EmojiPackMode): EmojiSpec? {
        if (pack == EmojiPackMode.SYSTEM || token.contains('\uFE0E')) return null
        return resolveAtlasSpec(token, pack)
    }

    private fun resolveAtlasSpec(token: String, pack: EmojiPackMode): EmojiSpec? {
        if (token.contains('\uFE0E')) return null
        val canonical = if (baseEntries.containsKey(token) || modernEntries.containsKey(token)) {
            token
        } else {
            aliases[token] ?: return null
        }
        val base = baseEntries[canonical]
        if (base != null) {
            val supported = (pack == EmojiPackMode.TWEMOJI && base.hasTwemoji) ||
                (pack == EmojiPackMode.NOTO && base.hasNoto)
            if (supported) {
                return EmojiSpec(
                    assetPath = "emoji/${pack.id}-${base.sheet}.webp",
                    columns = atlasCols,
                    rows = atlasRows,
                    row = base.row,
                    col = base.col,
                )
            }
        }
        val fallback = modernEntries[canonical] ?: return null
        return EmojiSpec(
            assetPath = "emoji/modern-${fallback.sheet}.webp",
            columns = modernCols,
            rows = modernRows,
            row = fallback.row,
            col = fallback.col,
        )
    }

    private fun resolveAnyAtlasEntry(token: String): Boolean {
        if (token.contains('\uFE0E')) return false
        val canonical = if (baseEntries.containsKey(token) || modernEntries.containsKey(token)) {
            token
        } else {
            aliases[token] ?: return false
        }
        return baseEntries.containsKey(canonical) || modernEntries.containsKey(canonical)
    }

    /** Pack-aware tokenizer for rendering sprites; System mode keeps original text untouched. */
    fun tokenize(text: String, pack: EmojiPackMode): List<TextSegment> {
        if (pack == EmojiPackMode.SYSTEM || text.isEmpty()) {
            return listOf(TextSegment.Plain(text))
        }
        return tokenizeInternal(text, pack, packIndependent = false)
    }

    private fun isContinuationBoundary(text: String, end: Int): Boolean {
        if (end >= text.length) return false
        val cp = text.codePointAt(end)
        return cp == 0xFE0E || cp == 0x20E3 || cp == 0x200D || cp in 0x1F3FB..0x1F3FF
    }

    private fun tokenizeInternal(
        text: String,
        pack: EmojiPackMode,
        packIndependent: Boolean,
    ): List<TextSegment> {
        if (text.none { startChars.contains(it) }) {
            return listOf(TextSegment.Plain(text))
        }
        val out = ArrayList<TextSegment>()
        val plain = StringBuilder()
        var i = 0
        var afterZwj = false
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            val ch = text[i]
            if (afterZwj || !startChars.contains(ch)) {
                plain.append(text, i, i + charCount)
                afterZwj = cp == 0x200D
                i += charCount
                continue
            }
            var matchedLen = 0
            var matchedSpec: EmojiSpec? = null
            var matchedAny = false
            val limit = minOf(text.length, i + maxKeyLength)
            for (end in limit downTo i + 1) {
                if (isContinuationBoundary(text, end)) continue
                val candidate = text.substring(i, end)
                if (packIndependent) {
                    if (resolveAnyAtlasEntry(candidate)) {
                        matchedLen = end - i
                        matchedAny = true
                        matchedSpec = resolveAtlasSpec(candidate, pack)
                            ?: EmojiSpec("", 1, 1, 0, 0)
                        break
                    }
                } else {
                    val spec = resolveAtlasSpec(candidate, pack)
                    if (spec != null) {
                        matchedLen = end - i
                        matchedSpec = spec
                        matchedAny = true
                        break
                    }
                }
            }
            if (matchedAny && matchedSpec != null && matchedLen > 0) {
                if (plain.isNotEmpty()) {
                    out.add(TextSegment.Plain(plain.toString()))
                    plain.setLength(0)
                }
                out.add(TextSegment.Emoji(text.substring(i, i + matchedLen), matchedSpec))
                afterZwj = false
                i += matchedLen
            } else {
                plain.append(text, i, i + charCount)
                afterZwj = cp == 0x200D
                i += charCount
            }
        }
        if (plain.isNotEmpty()) out.add(TextSegment.Plain(plain.toString()))
        return out
    }

    /**
     * Pack-independent short emoji-only detection (matches `isShortEmojiMessage` in
     * `src/lib/emoji/packs.ts`): 1–3 emoji graphemes with no other non-whitespace
     * text and no newlines. Returns identical results for Twemoji, Noto, and System.
     */
    fun isShortEmojiOnly(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.isEmpty() || trimmed.indexOf('\n') >= 0 || trimmed.indexOf('\r') >= 0) {
            return false
        }
        // Always match against the full atlas union (Twemoji + Noto + modern fallback),
        // regardless of the active display pack.
        val segments = tokenizeInternal(trimmed, EmojiPackMode.TWEMOJI, packIndependent = true)
        var count = 0
        for (seg in segments) {
            when (seg) {
                is TextSegment.Emoji -> count++
                is TextSegment.Plain -> {
                    val residual = seg.text.trim()
                    if (residual.isEmpty()) continue
                    // Reject text-presentation selectors or ordinary text/digits.
                    if (residual.contains('\uFE0E')) return false
                    if (!isUnmappedEmojiOnly(residual)) return false
                    count += countUnmappedEmojiGraphemes(residual)
                    if (count > 3) return false
                }
            }
        }
        return count in 1..3
    }

    private fun isUnmappedEmojiOnly(s: String): Boolean {
        var i = 0
        var hasEmojiCp = false
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val step = Character.charCount(cp)
            when {
                Character.isWhitespace(cp) -> {}
                cp == 0xFE0F || cp == 0x200D || cp == 0x20E3 || cp in 0x1F3FB..0x1F3FF -> {}
                isLikelyEmojiCodePoint(cp) -> hasEmojiCp = true
                else -> return false
            }
            i += step
        }
        return hasEmojiCp
    }

    private fun countUnmappedEmojiGraphemes(s: String): Int {
        var count = 0
        var i = 0
        var afterZwj = false
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val step = Character.charCount(cp)
            when {
                Character.isWhitespace(cp) -> afterZwj = false
                cp == 0x200D -> afterZwj = true
                cp == 0xFE0F || cp == 0x20E3 || cp in 0x1F3FB..0x1F3FF -> {}
                isLikelyEmojiCodePoint(cp) -> {
                    if (!afterZwj) count++
                    afterZwj = false
                }
            }
            i += step
        }
        return count
    }

    private fun isLikelyEmojiCodePoint(cp: Int): Boolean {
        return cp in 0x1F300..0x1FAFF ||
            cp in 0x2600..0x27BF ||
            cp in 0x1F1E6..0x1F1FF ||
            cp in 0x2300..0x23FF
    }
}
