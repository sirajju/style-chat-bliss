package app.bliss.mobile

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.google.crypto.tink.subtle.AesGcmJce
import com.google.gson.Gson
import java.security.SecureRandom
import java.util.Base64
import org.json.JSONObject

internal data class LocalHome(val account: Account, val chats: List<Chat>)
internal data class LocalMembers(val members: List<Member>)
internal data class SyncCursor(val before: String? = null, val complete: Boolean = false,
                               val identity: String = "", val timestamp: Long = 0)
internal data class SyncProgress(val completed: Int, val total: Int, val messages: Int)

internal fun syncCursor(rows: List<Entry>, before: String?): SyncCursor {
    if (rows.size < 100) return SyncCursor(complete = true)
    val next = rows.first().id
    require(next.toLong() > 0 && (before == null || next.toLong() < before.toLong()))
    return SyncCursor(next)
}

// Bind each encrypted record to this session, table and primary key.
internal class LocalRecords(key: ByteArray, private val scope: String) {
    private val cipher = AesGcmJce(key)
    fun seal(id: String, bytes: ByteArray) = cipher.encrypt(bytes, "$scope|$id".toByteArray())
    fun open(id: String, bytes: ByteArray) = cipher.decrypt(bytes, "$scope|$id".toByteArray())
}

// Android Keystore protects a per-session database key. No message bodies, account
// names, avatars or attachment keys are written in plaintext to SQLite or its journal.
internal class LocalHistory(context: Context, private val tag: String, space: String = "") {
    private val vault = context.noBackupFilesDir.resolve("library$space.db")
    private val wrapper = SealedFile(context, "library-key$space", "bliss.library.v1$space", tag)
    private val records: LocalRecords
    private val db: SQLiteDatabase
    private val gson = Gson()
    init {
        val key = wrapper.snapshot()?.let { Base64.getDecoder().decode(it) } ?: run {
            check(!vault.exists()) { "Offline key unavailable" }
            ByteArray(32).also {
                SecureRandom().nextBytes(it)
                wrapper.write(Base64.getEncoder().encodeToString(it))
            }
        }
        records = try { LocalRecords(key, tag) } finally { key.fill(0) }
        db = SQLiteDatabase.openOrCreateDatabase(vault, null)
        db.execSQL("CREATE TABLE IF NOT EXISTS records (k TEXT PRIMARY KEY, body BLOB NOT NULL)")
        db.execSQL("CREATE TABLE IF NOT EXISTS details (k TEXT PRIMARY KEY, chat TEXT, message INTEGER)")
        db.execSQL("CREATE TABLE IF NOT EXISTS history (chat TEXT, id INTEGER, body BLOB NOT NULL, media TEXT, PRIMARY KEY(chat,id))")
    }

    fun close() = db.close()
    private fun index(name: String) = "$tag|$name".digest()

    fun put(name: String, value: Any) {
        val k = index(name)
        if (name.startsWith("member:") || name.startsWith("receipt:")) {
            val chat = name.substringAfter(':').substringBefore(':')
            val message = if (name.startsWith("receipt:")) name.substringAfterLast(':').toLong() else null
            db.execSQL("INSERT OR REPLACE INTO details VALUES(?,?,?)", arrayOf(k, index(chat), message))
        }
        val bytes = if (value is ByteArray) value else gson.toJson(value).toByteArray()
        db.execSQL("INSERT OR REPLACE INTO records VALUES (?,?)", arrayOf(k, records.seal("record:$k", bytes)))
    }

    fun drop(name: String) {
        db.execSQL("DELETE FROM records WHERE k=?", arrayOf(index(name)))
    }

    fun <T> get(name: String, type: Class<T>): T? {
        val k = index(name)
        return db.rawQuery("SELECT body FROM records WHERE k=?", arrayOf(k)).use {
            if (!it.moveToFirst()) return@use null
            val bytes = records.open("record:$k", it.getBlob(0))
            if (type == ByteArray::class.java) type.cast(bytes) else gson.fromJson(String(bytes, Charsets.UTF_8), type)
        }
    }

    fun messages(chat: String, before: String? = null, limit: Int = 100): List<Entry> {
        val k = index(chat)
        return db.rawQuery("SELECT id,body FROM history WHERE chat=? AND id<? ORDER BY id DESC LIMIT ?",
            arrayOf(k, before ?: Long.MAX_VALUE.toString(), limit.toString())).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val bytes = records.open("row:$k:$id", cursor.getBlob(1))
                    val row = restoreEntry(JSONObject(String(bytes, Charsets.UTF_8)))
                    if (row != null && row.id == id.toString()) add(row)
                }
            }.asReversed()
        }
    }

    fun media(chat: String, id: String): String? =
        db.rawQuery("SELECT media FROM history WHERE chat=? AND id=?", arrayOf(index(chat), id)).use {
            if (it.moveToFirst()) it.getString(0) else null
        }

    // Only replace the interval that the server actually returned. Older pages survive a refresh.
    fun replace(chat: Chat, rows: List<Entry>, before: String?, complete: Boolean, cursor: SyncCursor?): Set<String> {
        val k = index(chat.id)
        val min = if (complete) 0L else rows.first().id.toLong()
        val max = before?.toLong() ?: Long.MAX_VALUE
        require(min < max)
        val where = "chat=? AND id>=? AND id<?"
        val args = arrayOf(k, min.toString(), max.toString())
        val stale = mutableSetOf<String>()
        db.beginTransaction()
        try {
            db.rawQuery("SELECT media FROM history WHERE $where AND media IS NOT NULL", args).use {
                while (it.moveToNext()) stale.add(it.getString(0))
            }
            db.delete("history", where, args)
            db.compileStatement("INSERT INTO history VALUES(?,?,?,?)").use { statement ->
                for (row in rows) {
                    val saved = storeEntry(row) ?: continue
                    val id = row.id.toLong()
                    require(id in min until max)
                    statement.clearBindings()
                    statement.bindString(1, k)
                    statement.bindLong(2, id)
                    statement.bindBlob(3, records.seal("row:$k:$id", saved.toString().toByteArray()))
                    row.media?.takeIf { row.cacheable }?.let {
                        val token = mediaCacheKey(tag, chat.id, row.id, it)
                        stale.remove(token)
                        statement.bindString(4, token)
                    }
                    statement.executeInsert()
                }
            }
            dropDetails("chat=? AND message>=? AND message<? AND message NOT IN (SELECT id FROM history WHERE chat=?)",
                args + k)
            put("saved:${chat.id}", Saved(chat.id, chat.name, System.currentTimeMillis()))
            if (cursor != null) put("cursor:${chat.id}", cursor)
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        return stale
    }

    private data class Saved(val id: String, val name: String, val saved: Long)
    fun copies(summary: Boolean): List<CachedChat> {
        val chats = get("home", LocalHome::class.java)?.chats.orEmpty()
        return chats.mapNotNull { chat ->
            val saved = get("saved:${chat.id}", Saved::class.java) ?: return@mapNotNull null
            val count = db.rawQuery("SELECT count(*) FROM history WHERE chat=?", arrayOf(index(chat.id))).use {
                it.moveToFirst()
                it.getInt(0)
            }
            if (count == 0) null else CachedChat(chat.id, saved.name, saved.saved,
                if (summary) emptyList() else messages(chat.id, limit = count).filter { it.cacheable }, count)
        }.sortedByDescending { it.saved }
    }

    private fun dropDetails(where: String, args: Array<String>) {
        db.delete("records", "k IN (SELECT k FROM details WHERE $where)", args)
        db.delete("details", where, args)
    }

    fun remove(chat: String, id: String) {
        dropDetails("chat=? AND message=?", arrayOf(index(chat), id))
        db.delete("history", "chat=? AND id=?", arrayOf(index(chat), id))
    }

    fun forget(chat: String): Set<String> {
        val k = index(chat)
        val stale = mutableSetOf<String>()
        db.rawQuery("SELECT media FROM history WHERE chat=? AND media IS NOT NULL", arrayOf(k)).use {
            while (it.moveToNext()) stale.add(it.getString(0))
        }
        dropDetails("chat=?", arrayOf(k))
        db.delete("history", "chat=?", arrayOf(k))
        for (kind in listOf("saved","cursor","members","contact","directory","security","countdown"))
            db.delete("records", "k=?", arrayOf(index("$kind:$chat")))
        return stale
    }
}

internal fun reconcileRows(previous: List<Entry>, fresh: List<Entry>): List<Entry> {
    val byId = previous.associateBy { it.id }
    val rows = fresh.map { row ->
        val old = byId[row.id]
        if (old != null && !row.viewOnce && row.once == null &&
            old == row.copy(media = old.media) && old.media?.metadata()?.toString() == row.media?.metadata()?.toString()
        ) old else row
    }
    return if (rows.size == previous.size && rows.indices.all { rows[it] === previous[it] }) previous else rows
}
