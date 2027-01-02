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

data class CachedChat(val id: String, val name: String, val saved: Long, val entries: List<Entry>, val count: Int = entries.size)

internal const val OFFLINE_CHATS = 32
internal const val OFFLINE_ROWS = 500
internal fun encodeEntry(row: Entry): JSONObject {
    require(row.cacheable)
    return rowJson(row)
}

private fun rowJson(row: Entry) = JSONObject().put("id", row.id).put("text", row.text).put("isOwn", row.own)
        .put("timestamp", row.timestamp).put("status", row.status).put("author", row.author)
        .put("authorId", row.authorId).put("media", row.media?.metadata()).put("fx", row.fx?.json())
        .put("reply", row.reply).put("starred", row.starred).put("edited", row.edited)
        .put("pinned", row.pinned).put("encrypted", row.encrypted).put("forwarded", row.forwarded)
        .put("system", row.system).put("notice", row.notice)
        .put("reactions", JSONArray(row.reactions.map {
            JSONObject().put("emoji", it.emoji).put("count", it.count).put("mine", it.mine)
        }))

/**
 * What is saved of a message that can't be kept whole, so a chat opens from the phone with every row in place instead
 * of filling its gaps from the network: deleted and unreadable messages as the line they show, cards as they are.
 * A view-once message keeps only its label: never the file, its key or anything that opens it. A message unlocked with
 * the recovery key goes back to its locked line. Disappearing messages are not saved at all (null).
 */
internal val Entry.keepsake: Entry? get() = when {
    cacheable || expires != 0L || (id.toLongOrNull() ?: 0L) <= 0L || text.toByteArray().size > 16000 -> null
    recovered -> copy(text = "Encrypted message · Not addressed to this phone", readable = false, recovered = false,
        media = null, once = null, card = null, legacy = null, fx = null)
    deleted || !readable -> copy(media = null, once = null, card = null, legacy = null, fx = null)
    card != null && media == null && once == null && legacy == null && !viewOnce -> this
    else -> null
}

internal fun storeEntry(row: Entry): JSONObject? = if (row.cacheable) encodeEntry(row) else row.keepsake?.let {
    rowJson(it).put("readable", it.readable).put("deleted", it.deleted).put("viewOnce", it.viewOnce).put("card", it.card?.json())
}

internal fun restoreEntry(json: JSONObject): Entry? = decodeEntry(json).copy(readable = json.optBoolean("readable", true),
    deleted = json.optBoolean("deleted"), viewOnce = json.optBoolean("viewOnce"),
    card = MessageCard.parseOrNull(json.optJSONObject("card"))).takeIf { it.cacheable || it.keepsake == it }

private val statusOrder = listOf("sending", "sent", "delivered", "read")
/** A tick only ever moves on, whichever of the two copies heard of it first. */
internal fun laterStatus(a: String, b: String) = if (statusOrder.indexOf(a) > statusOrder.indexOf(b)) a else b

/**
 * The rows to show from the phone: what is saved, plus what only memory may hold (disappearing messages that haven't
 * expired, a view-once message that can still be opened). A row missing from the saved copy was deleted, so it goes.
 */
internal fun mergeLocal(shown: List<Entry>, saved: List<Entry>, now: Long): List<Entry> {
    if (saved.isEmpty()) return shown.filter { it.expires == 0L || it.expires > now }.let { if (it.size == shown.size) shown else it }
    val before = shown.associateBy { it.id }
    val ids = saved.mapTo(HashSet()) { it.id }
    val rows = saved.map { row ->
        val old = before[row.id]?.takeIf { !row.cacheable && !row.deleted } ?: return@map row
        val status = laterStatus(old.status, row.status)
        when {
            old.keepsake?.copy(status = row.status) == row -> if (status == old.status) old else old.copy(status = status)
            // Something else about it changed, such as a reaction: it can still be opened.
            old.once != null && row.viewOnce && row.text == old.text -> row.copy(once = old.once, status = status)
            else -> row
        }
    }
    val from = if (saved.size < 100) 0L else saved.first().id.toLong()
    val extra = shown.filter { it.id !in ids && (if (it.expires != 0L) it.expires > now else !it.cacheable && it.keepsake == null) && (it.id.toLongOrNull() ?: 0L) > from }
    return reconcileRows(shown, if (extra.isEmpty()) rows else (rows + extra).sortedBy { it.id.toLong() })
}

internal fun decodeEntry(row: JSONObject) = Entry(
    row.getString("id"), row.getString("text"), row.getBoolean("isOwn"), row.getLong("timestamp"),
    row.optBoolean("system"), notice = row.optString("notice").ifBlank { null }, status = row.optString("status"), author = row.optString("author"), authorId = row.optString("authorId"),
    media = row.optJSONObject("media")?.let { MediaInfo.parse(it) }, fx = parseFx(row.optJSONObject("fx")),
    reply = row.optString("reply").ifBlank { null }, starred = row.optBoolean("starred"),
    edited = row.optBoolean("edited"), pinned = row.optBoolean("pinned"), encrypted = row.optBoolean("encrypted"),
    forwarded = row.optBoolean("forwarded"),
    reactions = row.optJSONArray("reactions")?.rows { Reaction(it.getString("emoji"), it.getInt("count"), it.getBoolean("mine")) }.orEmpty()
)

// System notes (calls, chat changes) are kept too, so they don't pop in when the chat refreshes from the server.
internal val Entry.cacheable get() = readable && !recovered && !deleted && expires == 0L &&
    !viewOnce && legacy == null && once == null && card == null && media?.once != true &&
    text.toByteArray().size <= 16000 && (media != null || text.isNotBlank())

internal fun offlineEntries(entries: List<Entry>) = entries.filter { it.cacheable }.takeLast(OFFLINE_ROWS)

// N31 snapshot codec for upgrades. N32 stores individually encrypted records.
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

// N58: one library per account slot ([space] is "" for the first account, so upgrades keep their copies).
internal class OfflineCache(private val context: Context, space: String = "") {
    private var space = space
    private var prefs = context.getSharedPreferences("offline$space", 0)
    private var files = context.noBackupFilesDir.resolve("chat-media$space")
    private fun store(tag: String) = SealedFile(context, "offline$space", "bliss.offline.v1$space", tag)
    /** Point at another account's library; nothing of the previous one stays open. */
    @Synchronized fun use(next: String) {
        if (next == space) return
        close()
        space = next
        prefs = context.getSharedPreferences("offline$next", 0)
        files = context.noBackupFilesDir.resolve("chat-media$next")
    }
    fun enabled(tag: String) = prefs.getString("tag", null) == tag
    private val revisions = mutableMapOf<String, Long>()
    @Synchronized fun revision(chat: String) = revisions[chat] ?: 0L
    private var library: LocalHistory? = null
    private fun db(tag: String): LocalHistory {
        require(enabled(tag))
        return library ?: LocalHistory(context, tag, space).also { library = it }
    }
    @Synchronized fun close() {
        library?.close()
        library = null
        revisions.clear()
    }
    private val outbox get() = context.noBackupFilesDir.resolve("outbox$space")
    /** A queued attachment's bytes, encrypted; returns the key to keep in the sealed outbox list. */
    @Synchronized fun putBlob(tag: String, id: String, plain: ByteArray): String? {
        if (!enabled(tag)) return null
        val (key, sealed) = OutboxCipher.seal(plain)
        outbox.mkdirs()
        val temp = java.io.File.createTempFile("blob", ".tmp", outbox)
        temp.writeBytes(sealed)
        if (!temp.renameTo(outbox.resolve(id))) { temp.delete(); return null }
        return key
    }
    @Synchronized fun blob(tag: String, id: String, key: String): ByteArray? {
        if (!enabled(tag)) return null
        val file = outbox.resolve(id).takeIf { it.isFile } ?: return null
        return runCatching { OutboxCipher.open(key, file.readBytes()) }.getOrNull()
    }
    @Synchronized fun dropBlob(id: String) { outbox.resolve(id).delete() }

    @Synchronized fun clear() {
        close()
        prefs.edit().remove("tag").apply()
        files.deleteRecursively()
        outbox.deleteRecursively()
        android.database.sqlite.SQLiteDatabase.deleteDatabase(context.noBackupFilesDir.resolve("library$space.db"))
        SealedFile(context, "library-key$space", "bliss.library.v1$space", "").clear()
        store("").clear()
        ChatsWidget.refresh(context)
    }
    @Synchronized fun disable() {
        prefs.edit().putBoolean("disabled", true).apply()
        clear()
    }
    @Synchronized fun enable(tag: String) {
        if (!enabled(tag)) clear()
        prefs.edit().putString("tag", tag).remove("disabled").apply()
    }
    @Synchronized fun prepare(tag: String) {
        // Always on, like WhatsApp: chats, media and settings stay on this phone (encrypted) so Bliss works offline.
        if (!enabled(tag)) enable(tag)
    }
    @Synchronized fun home(tag: String, value: LocalHome) {
        if (!enabled(tag)) return
        val previous = get(tag, "home", LocalHome::class.java)
        if (previous == null) {
            val old = store(tag).snapshot()
            if (old != null) {
                val chats = value.chats.associateBy { it.id }
                for (saved in decodeCache(old)) {
                    val chat = chats[saved.id] ?: continue
                    update(tag, chat, saved.entries)
                }
                store(tag).clear()
            }
        }
        val removed = previous?.chats.orEmpty().map { it.id }.toSet() - value.chats.map { it.id }.toSet()
        forget(tag, removed)
        if (value != previous) { db(tag).put("home", value); ChatsWidget.refresh(context) }
    }
    @Synchronized fun put(tag: String, name: String, value: Any) {
        if (enabled(tag)) db(tag).put(name, value)
    }
    @Synchronized fun remove(tag: String, name: String) {
        if (enabled(tag)) db(tag).drop(name)
    }
    @Synchronized fun <T> get(tag: String, name: String, type: Class<T>): T? =
        if (enabled(tag)) db(tag).get(name, type) else null

    @Synchronized fun read(tag: String, summary: Boolean = false): List<CachedChat> {
        if (!enabled(tag)) return emptyList()
        return if (get(tag, "home", LocalHome::class.java) != null) db(tag).copies(summary)
            else store(tag).snapshot()?.let(::decodeCache).orEmpty()
    }
    @Synchronized fun messages(tag: String, chat: String, before: String? = null): List<Entry> =
        if (enabled(tag)) db(tag).messages(chat, before) else emptyList()

    fun bytes() = context.noBackupFilesDir.resolve("library$space.db").length() +
        files.listFiles().orEmpty().sumOf { it.length() }

    @Synchronized fun removeRows(tag: String, chat: String, ids: List<String>) {
        if (!enabled(tag)) return
        revisions[chat] = revision(chat) + 1
        ids.forEach { id ->
            db(tag).media(chat, id)?.let { files.resolve(it).delete() }
            db(tag).remove(chat, id)
        }
    }

    @Synchronized fun forget(tag: String, ids: Set<String>) {
        if (!enabled(tag)) return
        for (id in ids) {
            revisions[id] = revision(id) + 1
            db(tag).forget(id).forEach { files.resolve(it).delete() }
        }
    }

    @Synchronized fun update(tag: String, chat: Chat, rows: List<Entry>, before: String? = null,
                             complete: Boolean = rows.size < 100, cursor: SyncCursor? = null) {
        if (!enabled(tag)) return
        revisions[chat.id] = revision(chat.id) + 1
        val gone = db(tag).replace(chat, rows, before, complete, cursor)
        gone.forEach { files.resolve(it).delete() }
        // A photo that was taken back leaves the home screen too.
        if (gone.isNotEmpty()) Widgets.refresh(context)
    }

    private fun location(tag: String, chat: String, row: Entry): java.io.File? {
        val media = row.media ?: return null
        if (!enabled(tag) || !row.cacheable) return null
        val key = mediaCacheKey(tag, chat, row.id, media)
        return files.resolve(key).takeIf { key == db(tag).media(chat, row.id) }
    }

    /** Whether this message's file is already saved on the phone (no need to download it again). */
    @Synchronized fun saved(tag: String, chat: String, row: Entry): Boolean =
        location(tag, chat, row)?.let { it.length() == row.media?.cipherSize?.toLong() } == true

    @Synchronized fun encrypted(tag: String, chat: String, row: Entry): ByteArray? {
        val file = location(tag, chat, row) ?: return null
        if (file.length() != row.media?.cipherSize?.toLong()) return null
        return file.readBytes()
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
        if (row.forWidget()) Widgets.refresh(context)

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
        if (row?.media != null && (row.media.image || row.media.video)) {
            MediaViewer(row, preview, galleryItems(chat.entries, System.currentTimeMillis() / 1000), s.busy,
                { TransferBar(s, model) }, sender = if (row.own) "You" else row.author.ifBlank { chat.name },
                actions = null, download = { download(row) }, open = { model.openMedia(chat.id, it.id) },
                retry = { model.openMedia(chat.id, preview.id) }, close = model::closePreview)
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
        if (s.account != null || chat != null) BackButton(!s.busy, ::back)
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
    Row(Modifier.fillMaxWidth().padding(12.dp).background(selectedBg, RoundedCornerShape(18.dp)).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(R.drawable.ic_wifioff, color = selectedInk)
        Text("Read-only copies may be outdated, including edited or deleted messages.", color = selectedInk, style = webType.bodySmall.webLine())
    }
    HorizontalDivider(color = edge)
    if (s.account == null) TextButton({ model.leave(false) }, enabled = !s.busy) { Text("Sign out and erase copies") }
    if (chat == null) {
        if (s.cached.isEmpty()) Text("Nothing saved on this phone yet. Chats are saved as soon as Bliss connects.", Modifier.padding(16.dp))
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
                                        val audio = file.playable && !file.video
                                        if (audio) VoiceNote(file, entry.id, true, accentInk, if (entry.own) Color(palette.muted) else subtle, { model.openMedia(chat.id, entry.id) })
                                        Row {
                                            if ((file.image || file.playable) && !audio) TextButton(
                                                { model.openMedia(chat.id, entry.id) }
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
