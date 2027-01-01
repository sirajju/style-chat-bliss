package app.bliss.mobile

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

internal val statusId = Regex("[a-f0-9]{32}")
internal val statusTypes = setOf("image/jpeg", "image/png", "image/webp", "image/gif",
    "video/mp4", "video/webm", "video/quicktime")
internal val Chat.statusEligible get() = !self && !group && !blocked
internal fun validAudience(chats: List<Chat>) = chats.size in 1..10 &&
    chats.all { it.statusEligible && it.id.isNotBlank() } && chats.distinctBy { it.id }.size == chats.size

internal class StatusRow(val author: String, val name: String, val chat: String, val created: Long,
                         val own: Boolean, val envelope: JSONObject, val mediaId: String?, val id: String? = null) {
    val key = "$author:$chat:$created:${envelope.getString("sig")}:${mediaId.orEmpty()}"
    fun active(now: Long) = created > now - 86400
}

/** The live update to open from each contact's photo in the chat list: their newest one, by chat. */
internal fun liveStatuses(rows: List<StatusRow>, chats: List<Chat>, now: Long): Map<String, StatusRow> {
    val able = chats.filter { it.statusEligible }.map { it.id }.toSet()
    return rows.filter { !it.own && it.active(now) && it.chat in able }.sortedBy { it.created }.associateBy { it.chat }
}

/** Which update this is, for remembering that it was watched: a contact has one at a time. */
internal val StatusRow.watchKey get() = "$author:$created"

/** Watched updates worth remembering: the ones still there, plus the one just opened. */
internal fun keepWatched(watched: Set<String>, rows: List<StatusRow>, now: Long): Set<String> {
    val live = rows.filter { !it.own && it.active(now) }.map { it.watchKey }.toSet()
    return watched.filterTo(mutableSetOf()) { it in live }
}

/** Someone who opened your update. */
internal data class StatusView(val user: String, val name: String, val chat: String, val viewed: Long)
/** [enabled] is your own read receipts setting: with it off, nobody's views are shown. */
internal data class StatusViews(val enabled: Boolean, val views: List<StatusView>)

internal fun statusViews(body: JSONObject) = StatusViews(body.getBoolean("enabled"), body.getJSONArray("views").rows {
    StatusView(it.getString("user"), it.getString("name"), it.getString("chat"), it.getLong("viewed"))
})

internal fun viewsLabel(views: StatusViews?): String = when {
    views == null -> "Views"
    !views.enabled -> "Views are off"
    views.views.isEmpty() -> "No views yet"
    else -> "Seen by ${views.views.size}"
}

internal fun activePeerCount(rows: List<StatusRow>, now: Long) = rows.asSequence()
    .filter { !it.own && it.author.isNotBlank() && it.active(now) }.map { it.author }.distinct().count()

internal fun statusRow(item: JSONObject) = StatusRow(item.getString("author"), item.getString("name"),
    item.getString("chat"), item.getLong("created"), item.getBoolean("own"), item.getJSONObject("envelope"),
    if (item.has("media")) item.getString("media") else null, item.optString("id").ifBlank { null })

internal class StatusContent(val text: String, val file: MediaInfo?, val paper: Int = 0, val font: Int = 0)

/** Text status backgrounds and fonts, shared with the web client by index (payload "bg" and "f"). 0 is the original look. */
internal val statusPapers = listOf(0xff1f6f64, 0xff5c6bc0, 0xffc2185b, 0xffef6c00, 0xff7cb342,
    0xff8e24aa, 0xff546e7a, 0xffd32f2f, 0xff00897b, 0xff3949ab)
internal const val STATUS_FONTS = 5

private fun lookIndex(payload: JSONObject, key: String, count: Int): Int {
    val value = payload.opt(key) as? Number ?: return 0
    val i = value.toDouble()
    return if (i == Math.floor(i) && i >= 0 && i < count) i.toInt() else 0
}

internal fun validStatusText(text: String) = text.length <= 500 && '\u0000' !in text

// The web status schema differs from the attachment schema. Only copy known fields.
internal fun statusContent(payload: JSONObject, id: String?): StatusContent {
    val text = if (payload.has("t")) payload.get("t") as String else ""
    require(validStatusText(text))
    if (id == null) {
        require(!payload.has("statusMedia") && text.isNotBlank())
        return StatusContent(text, null, lookIndex(payload, "bg", statusPapers.size), lookIndex(payload, "f", STATUS_FONTS))
    }
    val media = payload.getJSONObject("statusMedia")
    require(statusId.matches(id) && media.get("id") == id)
    val mime = media.get("mime") as String
    val size = (media.get("size") as Number).toDouble()
    require(mime in statusTypes && size in 1.0..MEDIA_LIMIT.toDouble() && size == size.toInt().toDouble())
    val fields = JSONObject().put("m", mime).put("s", size.toInt()).put("n", "Status")
        .put("k", media.get("k") as String).put("iv", media.get("iv") as String)
    if (media.has("v")) {
        require((media.get("v") as Number).toDouble() == 2.0)
        fields.put("v", 2)
    }
    return StatusContent(text, MediaInfo.parse(fields))
}

internal fun MediaInfo.statusMetadata(id: String): JSONObject {
    require(statusId.matches(id) && mime in statusTypes && !once && kind == null)
    val file = metadata()
    return JSONObject().put("id", id).put("size", size).put("mime", mime)
        .put("iv", file.getString("iv")).put("k", file.getString("k")).apply {
            if (file.has("v")) put("v", file.getInt("v"))
        }
}

internal class StatusDraft(val mime: String, val bytes: ByteArray) {
    init { require(mime in statusTypes && bytes.size in 1..MEDIA_LIMIT) }
}

internal class StatusClient(val api: BlissApi, private val owner: String,
                            private val linked: () -> Identity?, private val approval: (String) -> String?,
                            private val recovery: ReaderKey?,
                            /** This phone's saved copy of status files (still encrypted): read, or save when given bytes. */
                            val saved: (String, ByteArray?) -> ByteArray? = { _, _ -> null }) {
    /** A status photo or video, downloaded once and then opened from the phone. */
    fun media(id: String, file: MediaInfo, report: (String, Int) -> Unit): ByteArray {
        saved(id, null)?.let { sealed -> runCatching { return file.open(sealed) } }
        val sealed = api.statusCipher(id, file, report)
        val plain = file.open(sealed)
        runCatching { saved(id, sealed) }
        return plain
    }
    fun open(row: StatusRow, chat: Chat): StatusContent =
        api.directory(owner, chat).openStatus(row, linked(), recovery)

    fun publish(text: String, file: StatusDraft?, audience: List<Chat>, paper: Int = 0, font: Int = 0,
                beforeCommit: () -> Unit = {}, report: (String, Int) -> Unit) {
        require(paper in statusPapers.indices && font in 0 until STATUS_FONTS)
        require(validAudience(audience) && validStatusText(text) && (file != null || text.isNotBlank()))
        val me = linked() ?: throw MessagingError("Link this phone in a conversation first.")
        val approved = audience.associate { chat ->
            chat.id to (approval(chat.id) ?: throw MessagingError("Review encryption in the chat with ${chat.name} first."))
        }
        val payload = JSONObject().put("t", text.trim())
        // Older clients ignore these and show the default look.
        if (file == null && paper != 0) payload.put("bg", paper)
        if (file == null && font != 0) payload.put("f", font)
        val body = JSONObject()
        if (file != null) {
            report("Encrypting", 0)
            val (info, encrypted) = MediaInfo.seal("Status", file.mime, file.bytes)
            report("Uploading", 0)
            val id = api.uploadStatus(encrypted, report)
            payload.put("statusMedia", info.statusMetadata(id))
            body.put("media", id)
        }
        val entries = JSONArray()
        audience.forEachIndexed { index, chat ->
            report("Checking devices", index * 100 / audience.size)
            val directory = api.directory(owner, chat)
            val envelope = try { directory.wrapStatus(me, approved.getValue(chat.id), payload) }
            catch (e: MessagingError) { throw MessagingError("${chat.name} · ${e.detail}") }
            entries.put(JSONObject().put("chat", chat.id).put("envelope", envelope))
        }
        body.put("entries", entries)
        beforeCommit()
        commitStatus { api.publishStatus(body) }
    }
}

// An interrupted response can arrive after the server committed. Do not replay the request.
internal fun commitStatus(action: () -> Unit) {
    try { action() }
    catch (e: IOException) {
        if (e is ApiFailure && e.status in 400..499) throw e
        throw MessagingError("Change unconfirmed. Refresh and check your status before retrying.")
    }
}
