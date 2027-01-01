package app.bliss.mobile

import org.json.JSONArray
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// N58: pure rules shared by the status replies, text size, events, photo quality and accounts features.

/** The six quick reactions under someone else's status, in the web order. */
internal val statusReactions = listOf("😂", "😮", "😍", "😢", "👏", "🔥")

/** Status cards name a status as "<owner user id>:<created unix seconds>", the same as the web (the server lists no id). */
internal val statusIdPattern = Regex("[A-Za-z0-9:_-]{1,100}")
internal fun StatusRow.statusId(): String = "$author:$created"

/** Whether a status card points at [row]: the same owner and creation time. */
internal fun MessageCard.Status.matches(row: StatusRow) = row.author == owner && status == row.statusId()

internal fun statusPreview(text: String) = text.replace(Regex("\\s+"), " ").trim().take(120)

// Settings › Chats › Text size and Chat font. Device settings, not synced.
internal enum class ChatTextSize(val label: String, val scale: Float) {
    Small("Small", 0.875f), Default("Default", 1f), Large("Large", 1.15f), ExtraLarge("Extra large", 1.3f)
}
internal enum class ChatFont(val label: String) { System("System"), Rounded("Rounded"), Serif("Serif"), Monospace("Monospace") }
internal data class ChatTextSetting(val size: ChatTextSize = ChatTextSize.Default, val font: ChatFont = ChatFont.System)

/** A font size in sp for message text at this setting: only chat text scales, not the rest of the UI. */
internal fun chatTextSp(base: Float, size: ChatTextSize) = base * size.scale

internal fun chatTextSetting(size: String?, font: String?) = ChatTextSetting(
    ChatTextSize.entries.find { it.name == size } ?: ChatTextSize.Default,
    ChatFont.entries.find { it.name == font } ?: ChatFont.System)

// Settings › Storage and data › Photo upload quality.
internal enum class PhotoQuality(val label: String, val longest: Int, val jpeg: Int) {
    Standard("Standard", 1600, 80), HD("HD", 4096, 92)
}

/** Photos this phone re-encodes before sending. GIFs, stickers and documents are never touched. */
internal fun recompressible(mime: String, kind: String?, photo: Boolean) =
    photo && kind == null && mime.lowercase() in setOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif")

/** The size a photo is sent at: the longest side at most the quality's limit, never upscaled. */
internal fun photoTarget(width: Int, height: Int, quality: PhotoQuality): Pair<Int, Int> {
    require(width > 0 && height > 0)
    val longest = maxOf(width, height)
    if (longest <= quality.longest) return width to height
    val scale = quality.longest.toDouble() / longest
    return maxOf(1, Math.round(width * scale).toInt()) to maxOf(1, Math.round(height * scale).toInt())
}

/** The power-of-two decode step that keeps at least [target] pixels on the longest side. */
internal fun decodeStep(longest: Int, target: Int): Int {
    var step = 1
    while (longest / (step * 2) >= target) step *= 2
    return step
}

// Events with RSVP.
internal val rsvpAnswers = listOf("going", "maybe", "no")
internal fun rsvpLabel(answer: String) = when (answer) { "going" -> "Going"; "maybe" -> "Maybe"; else -> "Can't go" }

internal data class RsvpTally(val going: Int = 0, val maybe: Int = 0, val no: Int = 0, val mine: String? = null) {
    /** "2 going · 1 maybe"; empty when nobody answered. */
    val summary get() = listOfNotNull("$going going".takeIf { going > 0 }, "$maybe maybe".takeIf { maybe > 0 },
        "$no can't go".takeIf { no > 0 }).joinToString(" · ")
}

private fun rsvpPerson(row: Entry) = if (row.own) "\u0000me" else row.authorId.ifBlank { row.author.ifBlank { "\u0000them" } }

/** The latest RSVP per person wins (by time, then message id). Deleted RSVPs do not count. */
internal fun rsvpTally(entries: List<Entry>, event: String): RsvpTally {
    val latest = LinkedHashMap<String, String>()
    entries.filter { !it.deleted && (it.card as? MessageCard.Rsvp)?.event == event }
        .sortedWith(compareBy<Entry>({ it.timestamp }, { it.id.toLongOrNull() ?: Long.MAX_VALUE }))
        .forEach { latest[rsvpPerson(it)] = (it.card as MessageCard.Rsvp).answer }
    val answers = latest.values
    return RsvpTally(answers.count { it == "going" }, answers.count { it == "maybe" }, answers.count { it == "no" },
        latest["\u0000me"])
}

/** All-day events use local midnight of the chosen day, as Unix seconds (UTC). */
internal fun localMidnight(year: Int, month: Int, day: Int, zone: TimeZone = TimeZone.getDefault()): Long =
    java.util.Calendar.getInstance(zone).run {
        clear()
        set(year, month - 1, day, 0, 0, 0)
        timeInMillis / 1000
    }

/** The event's date and time in the viewer's locale. */
internal fun eventWhen(start: Long, end: Long?, allDay: Boolean, locale: Locale = Locale.getDefault(),
                       zone: TimeZone = TimeZone.getDefault()): String {
    val date = DateFormat.getDateInstance(DateFormat.FULL, locale).apply { timeZone = zone }
    val time = DateFormat.getTimeInstance(DateFormat.SHORT, locale).apply { timeZone = zone }
    val day = date.format(Date(start * 1000))
    if (allDay) return "$day · All day"
    val from = time.format(Date(start * 1000))
    if (end == null) return "$day · $from"
    val sameDay = date.format(Date(end * 1000)) == day
    return if (sameDay) "$day · $from – ${time.format(Date(end * 1000))}"
        else "$day · $from – ${date.format(Date(end * 1000))} ${time.format(Date(end * 1000))}"
}

/** The day on an event's tile: a short month and the number. */
internal fun eventDay(start: Long, locale: Locale = Locale.getDefault(), zone: TimeZone = TimeZone.getDefault()): Pair<String, String> {
    fun part(pattern: String) = java.text.SimpleDateFormat(pattern, locale).apply { timeZone = zone }.format(Date(start * 1000))
    return part("MMM").removeSuffix(".") to part("d")
}

/** The time next to that tile, which already says the date: "Fri, 1:00 – 2:00 PM". In full when it runs over days or is in another year. */
internal fun eventTime(start: Long, end: Long?, allDay: Boolean, now: Long = System.currentTimeMillis() / 1000, locale: Locale = Locale.getDefault(),
                       zone: TimeZone = TimeZone.getDefault()): String {
    fun part(pattern: String, at: Long) = java.text.SimpleDateFormat(pattern, locale).apply { timeZone = zone }.format(Date(at * 1000))
    if (part("yyyy", start) != part("yyyy", now) || end != null && !allDay && part("yyyyDDD", start) != part("yyyyDDD", end)) return eventWhen(start, end, allDay, locale, zone)
    val day = part("EEEE", start)
    if (allDay) return "$day, all day"
    val time = DateFormat.getTimeInstance(DateFormat.SHORT, locale).apply { timeZone = zone }
    val from = time.format(Date(start * 1000))
    val to = end?.let { time.format(Date(it * 1000)) } ?: return "${part("EEE", start)}, $from"
    // "1:00 – 2:00 PM": the half of the day is said once when both share it.
    val half = Regex("[\\s\\u00a0\\u202f]\\D+$")
    val shared = half.find(from)?.value?.let { it == half.find(to)?.value } == true
    return "${part("EEE", start)}, ${if (shared) from.replace(half, "") else from} – $to"
}

/** Ended (as on the web): after the end; with no end, at the start for timed events and at the end of the local day when all day. */
internal fun eventEnded(card: MessageCard.Event, now: Long, zone: TimeZone = TimeZone.getDefault()) = now >= when {
    card.end != null -> card.end
    card.allDay -> java.util.Calendar.getInstance(zone).run {
        timeInMillis = card.start * 1000
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        add(java.util.Calendar.DAY_OF_MONTH, 1)
        timeInMillis / 1000
    }
    else -> card.start
}

// Several accounts on one phone (up to five).
internal const val MAX_ACCOUNTS = 5
internal data class SavedAccount(val slot: Int, val id: String, val name: String, val email: String = "", val avatar: String = "")

/** Each slot has its own files: slot 0 keeps the original names so an upgrade keeps the signed-in account. */
internal fun slotSpace(slot: Int): String {
    require(slot in 0 until MAX_ACCOUNTS)
    return if (slot == 0) "" else "-a$slot"
}

internal fun encodeAccounts(list: List<SavedAccount>) = JSONArray(list.map {
    JSONObject().put("slot", it.slot).put("id", it.id).put("name", it.name).put("email", it.email).put("avatar", it.avatar)
}).toString()

internal fun decodeAccounts(raw: String?): List<SavedAccount> = runCatching {
    JSONArray(raw ?: return emptyList()).rows {
        SavedAccount(it.getInt("slot"), it.getString("id"), it.optString("name"), it.optString("email"), it.optString("avatar"))
    }.filter { it.slot in 0 until MAX_ACCOUNTS && it.id.isNotBlank() }.distinctBy { it.slot }.distinctBy { it.id }
}.getOrDefault(emptyList())

/** A slot for "Add account": not signed in and not the one on screen. Null when five are in use. */
internal fun freeSlot(list: List<SavedAccount>, active: Int): Int? =
    (0 until MAX_ACCOUNTS).firstOrNull { slot -> slot != active && list.none { it.slot == slot } }

/** Saves [account] in [slot]; the same person in another slot is dropped there (signed in again here). */
internal fun rememberAccount(list: List<SavedAccount>, account: SavedAccount): Pair<List<SavedAccount>, List<SavedAccount>> {
    val replaced = list.filter { it.id == account.id && it.slot != account.slot }
    val kept = list.filterNot { it.slot == account.slot || it.id == account.id }
    return (kept + account).sortedBy { it.slot } to replaced
}

/** The text shown when an RSVP is the latest message of a chat. */
internal fun rsvpPreview(name: String, card: MessageCard.Rsvp) = "$name: ${rsvpLabel(card.answer)}"

/** The centred timeline line for an RSVP: "Sam: Going · 📅 Dinner" (the title when the event is loaded). */
internal fun rsvpLine(name: String, card: MessageCard.Rsvp, event: String?) =
    rsvpPreview(name, card) + (event?.let { " · $it" } ?: "")
