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

internal const val OFFLINE_CHATS = 32
internal const val OFFLINE_ROWS = 500
internal const val OFFLINE_MEDIA_BYTES = 256L * 1024 * 1024

internal val Entry.cacheable get() = readable && !recovered && !deleted && !system && expires == 0L &&
    !viewOnce && legacy == null && once == null && card == null && media?.once != true &&
    text.toByteArray().size <= 16000 && (media != null || text.isNotBlank())

internal fun offlineEntries(entries: List<Entry>) = entries.filter { it.cacheable }.takeLast(OFFLINE_ROWS)

// Only serialize metadata into the session-bound Keystore file. Attachment bytes remain ciphertext.
internal fun encodeCache(chats: List<CachedChat>): String {
    val result = JSONArray()
    var remaining = 4 * 1024 * 1024
    for (chat in chats.take(OFFLINE_CHATS)) {
        val rows = mutableListOf<JSONObject>()
        for (entry in offlineEntries(chat.entries).asReversed()) {
            val row = JSONObject().put("id", entry.id).put("text", entry.text).put("isOwn", entry.own)
                .put("timestamp", entry.timestamp).put("status", entry.status).put("author", entry.author)
                .put("media", entry.media?.metadata())
            remaining -= row.toString().toByteArray().size
            if (remaining < 0) break
            rows.add(row)
        }
        if (rows.isNotEmpty()) result.put(JSONObject().put("id", chat.id).put("name", chat.name)
            .put("saved", chat.saved).put("rows", JSONArray(rows.asReversed())))
        if (remaining < 0) break
    }
    return result.toString()
}

internal fun decodeCache(raw: String) = JSONArray(raw).rows { chat ->
    val rows = chat.getJSONArray("rows").rows { row ->
        Entry(row.getString("id"), row.getString("text"), row.getBoolean("isOwn"), row.getLong("timestamp"),
            false, status = row.optString("status"), author = row.optString("author"),
            media = row.optJSONObject("media")?.let { MediaInfo.parse(it) })
    }
    CachedChat(chat.getString("id"), chat.getString("name"), chat.getLong("saved"), offlineEntries(rows))
}

internal fun List<CachedChat>.withoutCopies(ids: Set<String>) = filterNot { it.id in ids }

internal fun mediaCacheKey(tag: String, chat: String, id: String, media: MediaInfo) =
    "$tag|$chat|$id|${media.metadata()}".digest()

internal class OfflineCache(private val context: Context) {
    private val prefs = context.getSharedPreferences("offline", 0)
    private val files = context.noBackupFilesDir.resolve("chat-media")
    private fun store(tag: String) = SealedFile(context, "offline", "bliss.offline.v1", tag)
    fun enabled(tag: String) = prefs.getString("tag", null) == tag
    private var allowed: Set<String>? = null

    @Synchronized fun clear() {
        prefs.edit().clear().apply()
        allowed = null
        files.deleteRecursively()
        store("").clear()
    }
    @Synchronized fun enable(tag: String) {
        clear()
        prefs.edit().putString("tag", tag).apply()
    }
    @Synchronized fun read(tag: String): List<CachedChat> {
        if (!enabled(tag)) return emptyList()
        return store(tag).read()?.let(::decodeCache).orEmpty()
    }
    fun bytes() = context.noBackupFilesDir.resolve("offline.bin").length() +
        files.listFiles().orEmpty().sumOf { it.length() }

    private fun index(tag: String, chats: List<CachedChat>) {
        val keys = chats.flatMap { chat -> chat.entries.mapNotNull { row ->
            row.media?.let { mediaCacheKey(tag, chat.id, row.id, it) }
        } }.toSet()
        allowed = keys
        files.listFiles()?.filterNot { it.name in keys }?.forEach { it.delete() }
    }

    private fun write(tag: String, chats: List<CachedChat>) {
        val raw = encodeCache(chats)
        store(tag).write(raw)
        index(tag, decodeCache(raw))
    }

    @Synchronized fun forget(tag: String, ids: Set<String>) {
        if (!enabled(tag) || ids.isEmpty()) return
        write(tag, read(tag).withoutCopies(ids))
    }

    @Synchronized fun update(tag: String, chat: Chat, rows: List<Entry>) {
        if (!enabled(tag)) return
        val previous = read(tag)
        val next = previous.filter { it.id != chat.id }.toMutableList()
        val entries = offlineEntries(rows)
        if (entries.isNotEmpty()) {
            val saved = CachedChat(chat.id, chat.name, System.currentTimeMillis(), entries)
            if (previous.firstOrNull()?.copy(saved = saved.saved) == saved) return
            next.add(0, saved)
        }
        write(tag, next)
    }

    private fun location(tag: String, chat: String, row: Entry): java.io.File? {
        val media = row.media ?: return null
        if (!enabled(tag) || !row.cacheable) return null
        if (allowed == null) index(tag, read(tag))
        val key = mediaCacheKey(tag, chat, row.id, media)
        return files.resolve(key).takeIf { key in allowed.orEmpty() }
    }

    @Synchronized fun encrypted(tag: String, chat: String, row: Entry): ByteArray? {
        val file = location(tag, chat, row) ?: return null
        if (file.length() != row.media?.cipherSize?.toLong()) return null
        return file.readBytes().also { file.setLastModified(System.currentTimeMillis()) }
    }

    @Synchronized fun save(tag: String, chat: String, row: Entry, bytes: ByteArray) {
        val file = location(tag, chat, row) ?: return
        if (bytes.size != row.media?.cipherSize) return
        files.mkdirs()
        val temp = java.io.File.createTempFile("download", ".tmp", files)
        try {
            temp.writeBytes(bytes)
            check(temp.renameTo(file))
        } finally { temp.delete() }
        var used = 0L
        for (entry in files.listFiles().orEmpty().sortedByDescending { it.lastModified() }) {
            used += entry.length()
            if (used > OFFLINE_MEDIA_BYTES) entry.delete()
        }
    }
}

internal fun List<CachedChat>.searchOffline(query: String): List<CachedChat> {
    val term = query.trim()
    if (term.isEmpty()) return this
    return mapNotNull { chat ->
        val matches = chat.entries.filter { it.text.contains(term, ignoreCase = true) || it.media?.name?.contains(term, true) == true }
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
    var export by remember { mutableStateOf<Pair<String, String>?>(null) }
    val save = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val target = export
        export = null
        if (uri != null && target != null) model.fetchMedia(target.first, target.second, uri)
    }
    fun download(row: Entry) {
        val file = row.media ?: return
        export = (chat?.id ?: return) to row.id
        save.launch(file.name)
    }
    if (chat != null) s.preview?.let { preview ->
        val row = chat.entries.find { it.id == preview.id }
        if (row?.media != null && (preview.bitmap != null || row.media.video)) {
            MediaViewer(row, preview, galleryItems(chat.entries, System.currentTimeMillis() / 1000), s.busy,
                { TransferBar(s, model) }, sender = if (row.own) "You" else row.author.ifBlank { chat.name },
                actions = {}, download = { download(row) }, open = { model.fetchMedia(chat.id, it.id) },
                close = model::closePreview)
        }
    }
    fun back() {
        if (s.busy) return
        if (chat != null) { model.closePreview(); selected = null }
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
        if (s.cached.isEmpty()) Text("Enable offline history in Settings → Privacy, then open a chat to save recent messages and downloads.", Modifier.padding(16.dp))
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
                                    if (!entry.own && entry.author.isNotBlank()) Text(entry.author, style = webType.labelMedium)
                                    entry.media?.let { file ->
                                        Text(file.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        val audio = s.preview?.takeIf { it.id == entry.id && !file.video }?.playback
                                        if (audio != null) InlinePlayer(audio, false, model::closePreview)
                                        Row {
                                            if ((file.image || file.playable) && audio == null) TextButton(
                                                { model.fetchMedia(chat.id, entry.id) }, enabled = !s.busy
                                            ) { Text(if (file.image) "View photo" else "Play") }
                                            TextButton({ download(entry) }, enabled = !s.busy) { Text("Save copy") }
                                        }
                                    }
                                    TimedMessage(androidx.compose.ui.text.AnnotatedString(entry.text), chatTime(entry.timestamp),
                                        if (entry.own) Color(palette.muted) else subtle, if (entry.own) entry.status else "", Color(palette.read))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
