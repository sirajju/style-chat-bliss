package app.bliss.mobile

import android.app.Application
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

internal val timers = linkedMapOf(0L to "Off", 86400L to "24 hours", 604800L to "7 days", 7776000L to "90 days")
data class Reminder(val chat: String, val message: String, val due: Long)
data class Report(val id: String, val author: String, val reason: String, val text: String)
class Scheduled(val id: String, val due: Long, val revision: Long, val state: String, val envelope: JSONObject?,
                val preview: String? = null)

internal class PendingText(val id: String, val chat: String, val fingerprint: String, val envelope: JSONObject,
                         val reply: String?, val status: String = "Queued") {
    fun marked(value: String) = PendingText(id, chat, fingerprint, envelope, reply, value)
    fun json() = JSONObject().put("id", id).put("chat", chat).put("fingerprint", fingerprint)
        .put("e2ee", envelope).put("reply", reply).put("status", status)
}

internal fun decodeQueue(raw: String) = JSONArray(raw).rows {
    PendingText(it.getString("id"), it.getString("chat"), it.getString("fingerprint"),
        it.getJSONObject("e2ee"), it.optString("reply").ifBlank { null }, it.getString("status"))
}

// Keep FIFO within a chat. A rejected item must not block cancellation or other chats.
internal fun List<PendingText>.nextDelivery() = firstOrNull { it.status == "Cancelling" }
    ?: distinctBy { it.chat }.firstOrNull { it.status != "Needs review" }

// Only signed envelopes are persisted. A cancellation is durable until the server
// confirms its outcome, even after a lost response or an app restart.
internal class DeliveryQueue(private val app: Application) {
    private val rows = MutableStateFlow<List<PendingText>>(emptyList())
    val items = rows.asStateFlow()
    private var tag: String? = null
    private fun store() = SealedFile(app, "pending", "bliss.pending.v1", tag.orEmpty())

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
        if (item.status == "Cancelling") return api.submit(owner, item, "DELETE")
        if (item.status != "Queued") {
            try { return api.submit(owner, item, "GET") }
            catch (e: ApiFailure) { if (e.reason != "OUTBOX_NOT_FOUND") throw e }
        }
        val chat = api.chats().singleOrNull { it.id == item.chat && it.encrypted && !it.group && !it.self && !it.blocked }
            ?: throw MessagingError("Chat unavailable")
        val security = api.directory(owner, chat).security(keys.linked(), keys.approved(chat.id))
        if (!security.linked || !security.approved || security.warning != null || security.fingerprint != item.fingerprint)
            throw MessagingError("Device review required")
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        replace(item, item.marked("Sending"))
        return api.submit(owner, item, "POST")
    }
}
