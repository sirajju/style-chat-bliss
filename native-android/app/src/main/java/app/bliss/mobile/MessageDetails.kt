package app.bliss.mobile

import org.json.JSONObject
import java.io.IOException

internal data class SharedGroup(val id: String, val name: String)
internal data class ContactDetails(
    val id: String, val name: String, val avatar: String, val about: String,
    val email: String, val phone: String, val location: String, val hidden: Boolean,
    val blocked: Boolean, val direct: String, val groups: List<SharedGroup>
)

internal fun contactFrom(data: JSONObject): ContactDetails {
    val blocked = data.optBoolean("blocked")
    val hidden = data.optBoolean("infoHidden") || blocked
    fun field(key: String) = if (hidden || data.isNull(key)) "" else data.getString(key)
    return ContactDetails(data.getString("id"), data.getString("name"),
        if (blocked) "" else data.optString("avatar"), field("about"), field("email"),
        field("phone"), field("location"), hidden, blocked, data.optString("directChat"),
        data.optJSONArray("commonGroups")?.rows { SharedGroup(it.getString("id"), it.getString("name")) }.orEmpty())
}

internal data class Receipt(val name: String, val avatar: String, val delivered: Boolean, val read: Boolean,
                            val deliveredAt: Long?, val readAt: Long?)
internal data class MessageDetails(val sent: Long, val recipients: List<Receipt>)

internal fun detailsFrom(data: JSONObject) = MessageDetails(data.getLong("sentAt"),
    data.getJSONArray("recipients").rows {
        val read = it.getBoolean("read")
        val delivered = it.getBoolean("delivered") || read
        Receipt(it.getString("name"), it.optString("avatar"), delivered, read,
            it.optLong("deliveredAt").takeIf { time -> delivered && time > 0 },
            it.optLong("readAt").takeIf { time -> read && time > 0 })
    })

internal val Entry.canForward get() = readable && !deleted && !system && expires == 0L &&
    once == null && media?.once != true && (media != null || text.isNotBlank())

internal fun forwardRows(entries: List<Entry>, ids: Set<String>): List<Entry> {
    val rows = entries.filter { it.id in ids }
    if (ids.size !in 1..500 || rows.size != ids.size || !rows.all { it.canForward })
        throw MessagingError("Selection changed or contains a message that cannot be forwarded.")
    return rows
}

// Send in timeline order. The server does not provide an atomic batch endpoint.
internal fun forwardBatch(service: BlissApi, owner: String, me: Identity, approved: String?,
                          source: Chat, target: Chat, rows: List<Entry>, progress: (Int) -> Unit) {
    require(!source.group && !target.group && !target.blocked && target.id != source.id)
    require(rows.isNotEmpty() && rows.all { it.canForward })
    var confirmed = 0
    for (row in rows) {
        var submitting = false
        try {
            progress(confirmed + 1)
            val directory = service.directory(owner, target)
            val security = directory.security(me, approved)
            if (!security.linked || !security.approved || security.warning != null)
                throw MessagingError("Open the destination and review its encryption devices.")
            val upload = row.media?.let { media ->
                val plain = service.download(source, row.id, media)
                val (info, bytes) = try {
                    MediaInfo.seal(media.name, media.mime, plain, kind = media.kind)
                } finally { plain.fill(0) }
                info to service.upload(target, bytes)
            }
            val latest = if (upload == null) directory else service.directory(owner, target)
            val envelope = latest.encrypt(me, approved, row.text, upload?.first)
            submitting = true
            service.send(target, envelope, null, upload?.second, upload?.first)
            confirmed++
        } catch (e: Exception) {
            if (e is ApiFailure && e.status == 401 || e is java.util.concurrent.CancellationException) throw e
            val reason = when {
                e is MessagingError -> e.detail
                submitting && (e !is ApiFailure || e.status >= 500) ->
                    "The next send is unconfirmed. Check the destination before retrying."
                e is IOException -> "Delivery stopped. Check the destination before retrying."
                else -> "Delivery stopped. Review the remaining messages."
            }
            throw MessagingError("$confirmed of ${rows.size} confirmed for ${target.name}. $reason")
        }
    }
}
