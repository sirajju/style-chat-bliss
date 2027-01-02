package app.bliss.mobile

internal fun Chat.namedFor(account: Account?): Chat =
    if (self && account != null && account.name.isNotBlank()) copy(name = account.name) else this

internal data class LocalText(val id: String, val chat: String, val draft: Draft, val time: Long,
                              val failure: String? = null, val queued: Boolean = false) {
    fun bubble(serverId: String? = null) = Entry(serverId ?: id, draft.text.trim(), true, time, false,
        status = when {
            serverId != null -> "sent"
            failure != null -> "failed"
            else -> "sending"
        }, reply = draft.reply, encrypted = true, fx = draft.fx, card = draft.card)
}

internal fun List<Entry>.acknowledge(item: LocalText, serverId: String, timer: Long = 0): List<Entry> =
    place(item.bubble(serverId).copy(expires = if (timer > 0) item.time + timer else 0L))

/** Adds a sent message where its number puts it, unless it is there already: a live update may have brought it first. */
internal fun List<Entry>.place(row: Entry): List<Entry> {
    if (any { it.id == row.id }) return this
    val id = row.id.toLongOrNull() ?: return this + row
    val at = indexOfLast { (it.id.toLongOrNull() ?: 0L) < id } + 1
    return if (at == size) this + row else take(at) + row + drop(at)
}

/** The server refused a message, unsent, because it wasn't for the devices of now. */
internal val ApiFailure.staleDevices get() = reason == "DEVICES_CHANGED" || reason == "INVALID_ENVELOPE" ||
    reason == "INVALID_JSON" // an older server than the one that gave the list

/**
 * What went out from this phone lately, or was pushed to it, in the order the server took it. An answer that was asked for before a message
 * went out doesn't know that message; without this it would take it off the screen until the next one.
 */
internal class SentRows {
    private class Sent(val number: Long, val chat: String, val row: Entry)
    private val rows = ArrayDeque<Sent>()
    private var count = 0L

    /** Take this before asking the server, and hand it to [since] with the answer. */
    @Synchronized fun mark() = count
    @Synchronized fun add(chat: String, row: Entry) {
        rows.addLast(Sent(++count, chat, row))
        while (rows.size > 200) rows.removeFirst()
    }
    @Synchronized fun since(mark: Long, chat: String) = rows.filter { it.number > mark && it.chat == chat }.map { it.row }
    @Synchronized fun clear() = rows.clear()
}

internal fun List<Entry>.withSent(sent: List<Entry>) = sent.fold(this) { rows, row -> rows.place(row) }

/** What a view-once message shows in the chat in place of its picture. */
internal fun onceLabel(video: Boolean, opened: Boolean) =
    (if (opened) "Opened · " else "View once · ") + if (video) "Video" else "Photo"

/** The message a file or card became, as the server will return it. A view-once file leaves only its label. */
internal fun sentRow(id: String, text: String, time: Long, timer: Long, reply: String?, media: MediaInfo?, card: MessageCard?): Entry {
    val row = Entry(id, text, true, time, false, status = "sent", encrypted = true, reply = reply,
        expires = if (timer > 0) time + timer else 0L)
    return if (media?.once == true) row.copy(text = onceLabel(media.video, false), readable = false, viewOnce = true)
        else row.copy(media = media, card = card)
}

/** The sending bubbles whose message is in the chat already. Each message shows once: its bubble or itself. */
internal val Screen.arrived: Set<String> get() =
    if (bubbleKeys.isEmpty()) emptySet() else entries.mapNotNullTo(HashSet()) { bubbleKeys[it.id] }

/** The bubble of the file that is going out now; the next file of a batch has its own. */
internal val Upload.bubbleKey get() = "upload-${job.key}-${draft.sentCount}"

/** What still has to show as sending, once the messages in [arrived] have taken over from their bubbles. */
internal fun List<Upload>.stillSending(arrived: Set<String>): List<Upload> = mapNotNull { upload ->
    if (upload.bubbleKey !in arrived) upload else upload.draft.afterAcknowledgement()?.let { upload.copy(draft = it) }
}

internal fun receiptIcon(status: String) = when (status) {
    "sending" -> R.drawable.ic_clock
    "sent" -> R.drawable.ic_check
    "delivered", "read" -> R.drawable.ic_checkcheck
    "failed" -> R.drawable.ic_x
    else -> null
}

// A slow history response cannot undo Back or replace a newer chat. Session expiry always wins.
internal fun Screen.acceptsResult(current: Screen, result: Screen) =
    !opening || current.openingId == openingId || result.page == Page.Login
