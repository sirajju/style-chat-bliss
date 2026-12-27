package app.bliss.mobile

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** How often and how recently a sticker was sent; keys are saved-sticker ids or "e:" + emoji. */
internal data class StickerUse(val count: Int, val last: Long)

internal const val STICKER_USAGE_LIMIT = 50

/** Count one send, keeping the most recently used [STICKER_USAGE_LIMIT] stickers. */
internal fun recordUse(uses: Map<String, StickerUse>, key: String, now: Long): Map<String, StickerUse> {
    val before = uses[key]
    val next = uses + (key to StickerUse((before?.count ?: 0) + 1, now))
    return if (next.size <= STICKER_USAGE_LIMIT) next
    else next.entries.sortedByDescending { it.value.last }.take(STICKER_USAGE_LIMIT).associate { it.key to it.value }
}

internal fun recentStickers(uses: Map<String, StickerUse>, limit: Int = 8) =
    uses.entries.sortedByDescending { it.value.last }.take(limit).map { it.key }

/** The most sent stickers, most recent first among equals; at least two sends, so one-offs don't crowd it. */
internal fun mostUsedStickers(uses: Map<String, StickerUse>, limit: Int = 8) =
    uses.entries.filter { it.value.count >= 2 }
        .sortedWith(compareByDescending<Map.Entry<String, StickerUse>> { it.value.count }.thenByDescending { it.value.last })
        .take(limit).map { it.key }

/** Kept on this phone only, per account, and wiped on sign-out. */
internal class StickerUsage(private val prefs: SharedPreferences) {
    val uses = MutableStateFlow<Map<String, StickerUse>>(emptyMap())
    private var account = ""

    /** Read this account's history once; later calls for the same account do nothing. */
    fun load(account: String) {
        if (account.isEmpty() || account == this.account) return
        this.account = account
        uses.value = runCatching {
            val json = JSONObject(prefs.getString(account, null) ?: return@runCatching emptyMap())
            json.keys().asSequence().associateWith { k -> json.getJSONArray(k).let { StickerUse(it.getInt(0), it.getLong(1)) } }
        }.getOrDefault(emptyMap())
    }

    fun record(key: String) {
        if (account.isEmpty()) return
        uses.value = recordUse(uses.value, key, System.currentTimeMillis())
        save()
    }

    fun forget(key: String) {
        if (uses.value.containsKey(key)) { uses.value = uses.value - key; save() }
    }

    fun clear() {
        prefs.edit().clear().apply()
        uses.value = emptyMap()
        account = ""
    }

    /** N58: forget one account's history, leaving the other signed-in accounts' alone. */
    fun clear(account: String) {
        prefs.edit().remove(account).apply()
        if (account == this.account) { uses.value = emptyMap(); this.account = "" }
    }

    /** Forget what is in memory (switching accounts); the saved history stays. */
    fun unload() {
        uses.value = emptyMap()
        account = ""
    }

    private fun save() {
        val json = JSONObject()
        uses.value.forEach { (k, v) -> json.put(k, org.json.JSONArray().put(v.count).put(v.last)) }
        prefs.edit().putString(account, json.toString()).apply()
    }
}
