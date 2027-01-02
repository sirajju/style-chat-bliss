package app.bliss.mobile

import java.text.Normalizer

/** One emoji with its Unicode name and aliases (assets/emoji-names.tsv, made from the web catalogue). */
internal data class EmojiName(val emoji: String, val name: String, val aliases: String) {
    /** As it is searched: worked out once, the list is gone through with every letter typed. */
    internal val plain by lazy { searchText(name) }
    internal val words by lazy { searchText("$name $aliases").split(' ') }
}

internal fun parseEmojiNames(tsv: String): List<EmojiName> = tsv.lineSequence().mapNotNull { line ->
    val parts = line.split('\t')
    if (parts.size < 2 || parts[0].isBlank()) null else EmojiName(parts[0], parts[1], parts.getOrElse(2) { "" })
}.toList()

/** The ":word" being typed right before the caret (WhatsApp's emoji search): at least 2 letters. */
internal data class ColonQuery(val start: Int, val term: String)

/** Right behind a word or another emoji it works too, but then it has to begin with a letter, so a time like 12:30 stays a time. */
private val colonPattern = Regex("""(?:(?:^|\s):[\p{L}\p{N}_+-]|[^\s:]:\p{L})[\p{L}\p{N}_+-]{1,29}$""")

internal fun colonQuery(text: String, caret: Int): ColonQuery? {
    if (caret < 0 || caret > text.length) return null
    val match = colonPattern.find(text.substring(0, caret)) ?: return null
    val term = match.value.substringAfterLast(':')
    return ColonQuery(caret - term.length - 1, term)
}

private fun searchText(text: String) = Normalizer.normalize(text, Normalizer.Form.NFKD).lowercase()
    .replace(Regex("\\p{M}"), "").replace(Regex("[_:-]+"), " ").trim()

// Everyday chat words the Unicode names miss (WhatsApp's keywords cover these). Same list as the web.
private val chatWords = linkedMapOf(
    "lol" to "😂", "haha" to "😂", "lmao" to "🤣", "ok" to "👌", "okay" to "👌", "yes" to "👍", "no" to "👎", "love" to "❤️",
    "sad" to "😢", "angry" to "😠", "kiss" to "😘", "cool" to "😎", "wow" to "😮", "party" to "🥳", "clap" to "👏",
    "pray" to "🙏", "thanks" to "🙏", "think" to "🤔", "sleep" to "😴", "hi" to "👋", "bye" to "👋",
)

/** What the search box finds: from the first letter on. */
internal fun emojiFound(names: List<EmojiName>, term: String) = emojiSuggestions(names, term, 48, 1)

/** Emoji matching [term]: chat words, then exact name words, name prefixes, word prefixes, anywhere; shorter names first. */
internal fun emojiSuggestions(names: List<EmojiName>, term: String, limit: Int = 8, least: Int = 2): List<String> {
    val t = searchText(term)
    if (t.length < least) return emptyList()
    val ranked = ArrayList<Pair<Int, String>>()
    for ((word, emoji) in chatWords) if (t.length > 1 && word.startsWith(t)) ranked += (if (word == t) -2 else -1) to emoji
    for (item in names) {
        val name = item.plain
        val words = item.words
        val rank = when {
            name == t || t in name.split(' ') -> 0
            name.startsWith(t) -> 1
            t in words -> 2
            words.any { it.startsWith(t) } -> 3
            t.length > 1 && words.joinToString(" ").contains(t) -> 4
            else -> continue
        }
        ranked += (rank * 100 + minOf(name.length, 99)) to item.emoji
    }
    return ranked.sortedBy { it.first }.map { it.second }.distinct().take(limit)
}

@Volatile private var emojiNamesCache: List<EmojiName>? = null

/** Loaded once from the app's assets, off the main thread by the caller. */
internal fun loadEmojiNames(context: android.content.Context): List<EmojiName> = emojiNamesCache ?: runCatching {
    parseEmojiNames(context.assets.open("emoji-names.tsv").bufferedReader().use { it.readText() })
}.getOrDefault(emptyList()).also { if (it.isNotEmpty()) emojiNamesCache = it }
