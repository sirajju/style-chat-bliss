package app.bliss.mobile

import java.time.LocalDate
import java.time.ZoneId

private val whitespace = Regex("[\\s\\p{Cc}]+")
private fun cleanSearchText(value: String) = value.replace(whitespace, " ").trim()

internal enum class SearchSender(val label: String) { All("Anyone"), Me("From me"), Others("From others") }
internal enum class SearchPeriod(val label: String, val days: Long) {
    Any("Any time", 0), Today("Today", 1), Week("Last 7 days", 7), Month("Last 30 days", 30);

    fun since(zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): Long =
        if (days == 0L) 0 else today.minusDays(days - 1).atStartOfDay(zone).toEpochSecond()
}

internal class MessageQuery(text: String, val sender: SearchSender, val since: Long,
                            val archives: Boolean, author: String = "") {
    private val phrase = cleanSearchText(text)
    private val tokens = phrase.split(" ").filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    private val name = cleanSearchText(author)
    val valid get() = tokens.isNotEmpty()
    fun includes(chat: Chat) = !chat.archived || archives
    fun matchesChat(chat: Chat) = valid && includes(chat) && tokens.all { chat.name.contains(it, true) }

    fun match(chat: Chat, row: Entry, now: Long): MessageHit? {
        if (!valid || !includes(chat) || !row.readable || row.deleted || row.system || row.viewOnce ||
            row.once != null || row.media?.once == true || row.timestamp < since ||
            row.expires != 0L && row.expires <= now) return null
        if (sender == SearchSender.Me && !row.own || sender == SearchSender.Others && row.own) return null
        val author = if (row.own) "You" else row.author.ifBlank { chat.name }
        if (!author.contains(name, true)) return null
        val body = cleanSearchText(listOfNotNull(row.text, row.media?.name, row.card?.title,
            row.card?.details).joinToString(" "))
        if (!tokens.all { body.contains(it, true) }) return null
        val exact = body.indexOf(phrase, ignoreCase = true)
        val anchor = if (exact >= 0) exact else body.indexOf(tokens.first(), ignoreCase = true)
        val start = maxOf(0, anchor - 40)
        val end = minOf(body.length, start + 180)
        val snippet = (if (start > 0) "…" else "") + body.substring(start, end) + if (end < body.length) "…" else ""
        return MessageHit(chat.id, row.id, author, snippet, row.timestamp, row.expires, exact >= 0)
    }
}

internal class MessageHit(val chat: String, val id: String, val author: String, val snippet: String,
                          val timestamp: Long, val expires: Long, val exact: Boolean)

internal data class SearchCursor(val chat: String, val before: String? = null, val page: Int = 1)
internal const val SEARCH_BATCH = 8
internal const val SEARCH_LIMIT = 200

// Visit the newest page in each chat before continuing into older history.
// The conversation loader can jump back through at most ten 100-message pages.
internal class SearchScan(val query: MessageQuery, val pending: List<SearchCursor>,
                          val hits: List<MessageHit> = emptyList(), val pages: Int = 0,
                          val skipped: Int = 0, val limited: Boolean = false) {
    fun advance(chat: Chat?, rows: List<Entry> = emptyList(), now: Long = 0): SearchScan {
        val cursor = pending.first()
        val rest = pending.drop(1).toMutableList()
        if (chat == null) return SearchScan(query, rest, hits.filterNot { it.chat == cursor.chat }, pages, skipped + 1, limited)
        require(chat.id == cursor.chat && rows.size <= 100 && now > 0)
        val matches = rows.mapNotNull { query.match(chat, it, now) }
        val full = rows.size == 100
        if (full && cursor.page < 10) {
            val next = rows.first().id.toLong()
            require(next > 0 && (cursor.before == null || next < cursor.before.toLong()))
            rest.add(SearchCursor(cursor.chat, next.toString(), cursor.page + 1))
        }
        val merged = (hits + matches).distinctBy { it.chat to it.id }
            .sortedWith(compareByDescending<MessageHit> { it.exact }.thenByDescending { it.timestamp })
        return SearchScan(query, rest, merged.take(SEARCH_LIMIT), pages + 1, skipped,
            limited || full && cursor.page == 10 || merged.size > SEARCH_LIMIT)
    }

    companion object {
        fun start(query: MessageQuery, chats: List<Chat>): SearchScan {
            require(query.valid)
            return SearchScan(query, chats.filter(query::includes).sortedByDescending { it.timestamp }
                .map { SearchCursor(it.id) })
        }
    }
}
