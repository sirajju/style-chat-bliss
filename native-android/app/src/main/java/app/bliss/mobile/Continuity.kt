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
    if (any { it.id == serverId }) this
    else this + item.bubble(serverId).copy(expires = if (timer > 0) item.time + timer else 0L)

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
