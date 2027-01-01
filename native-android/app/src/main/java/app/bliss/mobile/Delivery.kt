package app.bliss.mobile

import android.app.Application
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

internal val timers = linkedMapOf(0L to "Off", 86400L to "24 hours", 604800L to "7 days", 7776000L to "90 days")
data class Reminder(val chat: String, val message: String, val due: Long)
data class Report(val id: String, val author: String, val reason: String, val text: String, val created: Long = 0)
class Scheduled(val id: String, val due: Long, val revision: Long, val state: String, val envelope: JSONObject?,
                val preview: String? = null, val chat: String = "", /** Why it waits for you: "DEVICE_REVIEW", "BLOCKED", "MISSED_WINDOW". */ val reason: String = "")

internal class PendingText(val id: String, val chat: String, val fingerprint: String, val envelope: JSONObject,
                         val reply: String?, val status: String = "Queued") {
    fun marked(value: String) = PendingText(id, chat, fingerprint, envelope, reply, value)
    fun json() = JSONObject().put("id", id).put("chat", chat).put("fingerprint", fingerprint)
        .put("e2ee", envelope).put("reply", reply).put("status", status)
}

/** Encrypted again when the chat's devices changed while it waited, so the new ones can read it too. */
internal fun PendingText.sealedFor(directory: Directory, me: Identity, devices: String): PendingText {
    if (devices == fingerprint) return this
    val content = directory.decrypt(JSONObject().put("isOwn", true).put("e2ee", envelope), me, null)
    require(content.readable && content.card == null && content.media == null && content.once == null)
    return PendingText(id, chat, devices, directory.encrypt(me, devices, content.text, fx = content.fx), reply, status)
}

internal fun decodeQueue(raw: String) = JSONArray(raw).rows {
    PendingText(it.getString("id"), it.getString("chat"), it.getString("fingerprint"),
        it.getJSONObject("e2ee"), it.optString("reply").ifBlank { null }, it.getString("status"))
}

// Keep FIFO within a chat. A rejected item must not block cancellation or other chats.
internal fun List<PendingText>.nextDelivery(ready: (PendingText) -> Boolean = { true }) =
    firstOrNull { it.status == "Cancelling" && ready(it) }
        ?: distinctBy { it.chat }.firstOrNull { it.status != "Needs review" && ready(it) }

// In-memory deadlines use elapsed time. The sealed operation and its ID survive restarts.
internal class DeliveryRetries {
    private data class Attempt(val due: Long, val delay: Long, val cancelling: Boolean)
    private val attempts = mutableMapOf<String, Attempt>()

    fun failed(item: PendingText, now: Long) {
        val wait = minOf((attempts[item.id]?.delay ?: 2500L) * 2, 60_000L)
        attempts[item.id] = Attempt(now + wait, wait, item.status == "Cancelling")
    }

    fun waits(rows: List<PendingText>, now: Long, reconnected: Boolean): Map<String, Int> {
        if (reconnected) attempts.clear()
        val byId = rows.associateBy { it.id }
        attempts.entries.removeAll { (id, attempt) ->
            val item = byId[id]
            item == null || item.status == "Needs review" || (item.status == "Cancelling") != attempt.cancelling
        }
        return attempts.filterValues { it.due > now }.mapValues { ((it.value.due - now + 999) / 1000).toInt() }
    }
}

// Only an explicit missing receipt permits another send after an ambiguous POST.
internal fun PendingText.confirmOutcome(api: BlissApi, owner: String): String? {
    if (status == "Cancelling") return api.submit(owner, this, "DELETE")
    if (status == "Queued") return null
    return try {
        api.submit(owner, this, "GET")
    } catch (e: ApiFailure) {
        if (e.status != 404 || e.reason != "OUTBOX_NOT_FOUND") throw e
        null
    }
}

// Only signed envelopes are persisted. A cancellation is durable until the server
// confirms its outcome, even after a lost response or an app restart.
internal class DeliveryQueue(private val app: Application) {
    private val rows = MutableStateFlow<List<PendingText>>(emptyList())
    val items = rows.asStateFlow()
    private var tag: String? = null
    // N58: each account slot keeps its own outbox file.
    private var space = ""
    private fun store() = SealedFile(app, "pending$space", "bliss.pending.v1$space", tag.orEmpty())

    /** Switch to another account's outbox. Its rows load on the next [restore]. */
    fun use(next: String) {
        if (next == space) return
        space = next
        tag = null
        rows.value = emptyList()
    }

    fun restore(scope: String) {
        if (tag == scope) return
        tag = scope
        rows.value = store().read()?.let(::decodeQueue).orEmpty()
    }

    fun clear() {
        store().clear()
        rows.value = emptyList()
        tag = null
    }

    fun replace(item: PendingText, next: PendingText?) {
        check(tag != null)
        val updated = rows.value.toMutableList()
        val index = updated.indexOfFirst { it.id == item.id }
        if (index < 0 && next != null) updated.add(next)
        else if (index >= 0 && next == null) updated.removeAt(index)
        else if (index >= 0 && next != null) updated[index] = next
        if (updated.size > 50) throw MessagingError("Outbox full. Finish queued messages first.")
        store().write(JSONArray(updated.map { it.json() }).toString())
        rows.value = updated
    }

    suspend fun deliver(api: BlissApi, owner: String, keys: DeviceKeys, item: PendingText): String {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        item.confirmOutcome(api, owner)?.let { return it }
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        val chat = api.chats().singleOrNull { it.id == item.chat && it.encrypted && !it.group && !it.blocked }
            ?: throw MessagingError("Chat unavailable")
        val directory = api.directory(owner, chat)
        val me = keys.linked() ?: throw MessagingError("Link this phone first.")
        val security = keys.settle(directory, me)
        if (!security.linked || !security.approved || security.warning != null)
            throw MessagingError("Device review required")
        val current = item.sealedFor(directory, me, security.fingerprint)
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        replace(item, current.marked("Sending"))
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        return api.submit(owner, current, "POST")
    }
}
