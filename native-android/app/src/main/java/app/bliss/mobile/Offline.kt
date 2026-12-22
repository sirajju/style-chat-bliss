package app.bliss.mobile

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

data class CachedChat(val id: String, val name: String, val saved: Long, val entries: List<Entry>)

internal fun offlineEntries(entries: List<Entry>) = entries.filter {
    it.readable && !it.recovered && !it.deleted && !it.system && it.expires == 0L &&
        !it.viewOnce && it.legacy == null && it.once == null && it.card == null && it.media == null && it.text.isNotBlank() && it.text.toByteArray().size <= 4096
}.takeLast(50)

// Keep only the minimum fields needed for a read-only transcript.
internal fun encodeCache(chats: List<CachedChat>) = JSONArray(chats.take(8).map { chat ->
    JSONObject().put("id", chat.id).put("name", chat.name).put("saved", chat.saved)
        .put("rows", JSONArray(offlineEntries(chat.entries).map {
            JSONObject().put("id", it.id).put("text", it.text).put("isOwn", it.own).put("timestamp", it.timestamp)
        }))
}).toString()

internal fun decodeCache(raw: String) = JSONArray(raw).rows {
    CachedChat(it.getString("id"), it.getString("name"), it.getLong("saved"), historyFrom(it.getJSONArray("rows").toString()))
}

internal fun List<CachedChat>.withoutCopies(ids: Set<String>) = filterNot { it.id in ids }

internal class OfflineCache(private val context: Context) {
    private val prefs = context.getSharedPreferences("offline", 0)
    private fun store(tag: String) = SealedFile(context, "offline", "bliss.offline.v1", tag)
    fun enabled(tag: String) = prefs.getString("tag", null) == tag
    fun clear() {
        prefs.edit().clear().apply()
        store("").clear()
    }
    fun enable(tag: String) {
        clear()
        prefs.edit().putString("tag", tag).apply()
    }
    fun read(tag: String): List<CachedChat> {
        if (!enabled(tag)) return emptyList()
        return store(tag).read()?.let(::decodeCache).orEmpty()
    }
    fun bytes() = context.noBackupFilesDir.resolve("offline.bin").length()
    fun forget(tag: String, ids: Set<String>) {
        if (!enabled(tag) || ids.isEmpty()) return
        val kept = read(tag).withoutCopies(ids)
        if (kept.isEmpty()) store(tag).clear()
        else store(tag).write(encodeCache(kept))
    }
    fun update(tag: String, chat: Chat, rows: List<Entry>) {
        if (chat.group || !enabled(tag)) return
        val previous = read(tag)
        val next = previous.filter { it.id != chat.id }.toMutableList()
        val entries = offlineEntries(rows)
        if (entries.isNotEmpty()) {
            val saved = CachedChat(chat.id, chat.name, System.currentTimeMillis(), entries)
            if (previous.firstOrNull()?.copy(saved = saved.saved) == saved) return
            next.add(0, saved)
        }
        store(tag).write(encodeCache(next))
    }
}

internal fun List<CachedChat>.searchOffline(query: String): List<CachedChat> {
    val term = query.trim()
    if (term.isEmpty()) return this
    return mapNotNull { chat ->
        val matches = chat.entries.filter { it.text.contains(term, ignoreCase = true) }
        when {
            matches.isNotEmpty() -> chat.copy(entries = matches)
            chat.name.contains(term, ignoreCase = true) -> chat
            else -> null
        }
    }
}

@Composable
internal fun OfflineScreen(s: Screen, model: BlissModel) {
    var selected by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    val results = remember(s.cached, query) { s.cached.searchOffline(query) }
    val chat = results.find { it.id == selected }
    fun back() {
        if (chat != null) selected = null
        else if (s.account != null) model.navigate(Page.Chats) else model.refresh()
    }
    BackHandler(chat != null || s.account != null) { back() }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (s.account != null || chat != null) Tool(R.drawable.ic_arrowleft, "Back", !s.busy, 16, 36, click = ::back)
        if (chat != null) Avatar(model, chat.name, "", 44) else BlissMark(40)
        Column(Modifier.weight(1f)) {
            Text(chat?.name ?: "Offline history", style = if (chat == null) webType.titleLarge else webType.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (chat != null) "Read only" else chatCountText(results.size, query.isNotBlank()),
                color = subtle, style = webType.bodySmall.webLine())
        }
        Tool(R.drawable.ic_refreshcw, "Reconnect", !s.busy, 16, click = model::refresh)
    }
    if (chat == null && s.cached.isNotEmpty()) WebInput(query, "Search saved chats and text",
        Modifier.fillMaxWidth().padding(horizontal = 12.dp), icon = R.drawable.ic_search, height = 40) { query = it.take(150) }
    Row(Modifier.fillMaxWidth().padding(12.dp).background(selectedBg, RoundedCornerShape(12.dp)).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(R.drawable.ic_wifioff, color = selectedInk)
        Text("Read-only copies may be outdated, including edited or deleted messages.", color = selectedInk, style = webType.bodySmall.webLine())
    }
    HorizontalDivider(color = edge)
    if (s.account == null) TextButton({ model.leave(false) }, enabled = !s.busy) { Text("Sign out and erase copies") }
    if (chat == null) {
        if (s.cached.isEmpty()) Text("Enable offline history in Settings → Privacy, then open a chat to save recent text.", Modifier.padding(16.dp))
        if (s.cached.isNotEmpty() && results.isEmpty()) Text("No saved matches.", Modifier.padding(16.dp))
        LazyColumn(Modifier.fillMaxSize().background(sidebar), contentPadding = PaddingValues(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            items(results, key = { it.id }) { row ->
                Row(Modifier.fillMaxWidth().clickable { selected = row.id }.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Avatar(model, row.name, "", 44)
                    Column(Modifier.weight(1f)) {
                        Text(row.name, style = webText(15,22,FontWeight.Bold).webLine(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Saved " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(row.saved)),
                            color = subtle, style = webType.bodyMedium.webLine())
                        if (query.isNotBlank()) Text("${row.entries.size} saved messages shown", style = webType.bodyMedium)
                    }
                    Glyph(R.drawable.ic_chevronright, size = 16)
                }
            }
        }
    } else {
        if (query.isNotBlank()) Text("Showing results for “$query”", Modifier.padding(12.dp), maxLines = 2)
        val palette = bubble(0)
        Box(Modifier.fillMaxSize()) {
            Paper(4, Color(palette.wave))
            val rows = chat.entries.asReversed()
            LazyColumn(Modifier.fillMaxSize(), reverseLayout = true, contentPadding = PaddingValues(vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.Top)) {
                itemsIndexed(rows, key = { _, entry -> entry.id }) { index, entry ->
                    val before = rows.getOrNull(index + 1)
                    val grouped = groupedWith(before, entry)
                    val day = messageDay(entry.timestamp)
                    Column {
                        if (before == null || messageDay(before.timestamp) != day) MessageDate(day)
                        Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = if (grouped) 3.dp else 13.dp),
                            contentAlignment = if (entry.own) Alignment.CenterEnd else Alignment.CenterStart) {
                            Surface(Modifier.fillMaxWidth(.96f).wrapContentWidth(if (entry.own) Alignment.End else Alignment.Start),
                                contentColor = if (entry.own) Color(palette.fg) else MaterialTheme.colorScheme.onSurface,
                                color = if (entry.own) Color(palette.bg) else webCard,
                                border = BorderStroke(1.dp, if (entry.own) Color(palette.border) else edge),
                                shape = bubbleShape(entry.own, grouped)) {
                                Column(Modifier.padding(12.dp, 8.dp)) {
                                    TimedMessage(androidx.compose.ui.text.AnnotatedString(entry.text), chatTime(entry.timestamp),
                                        if (entry.own) Color(palette.muted) else subtle, "", subtle)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
