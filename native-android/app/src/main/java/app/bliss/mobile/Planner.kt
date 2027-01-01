package app.bliss.mobile

import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.text.format.DateFormat
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal fun localTime(seconds: Long): String = Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))

/** "today at 8:00 PM", "tomorrow at 9:00 AM", "on Monday, January 4 at 9:00 AM". */
internal fun soonTime(seconds: Long, today: java.time.LocalDate = java.time.LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val at = Instant.ofEpochSecond(seconds).atZone(zone)
    val day = when (at.toLocalDate()) {
        today -> "today"
        today.plusDays(1) -> "tomorrow"
        else -> "on " + at.format(DateTimeFormatter.ofPattern(if (at.year == today.year) "EEEE, MMMM d" else "MMMM d, yyyy"))
    }
    return "$day at ${at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))}"
}

/** The times people mostly mean; one that is over or nearly so is left out. */
internal fun quickTimes(now: ZonedDateTime): List<Pair<String, ZonedDateTime>> {
    fun at(days: Long, hour: Int) = now.plusDays(days).withHour(hour).withMinute(0).withSecond(0).withNano(0)
    val monday = (8L - now.dayOfWeek.value).let { if (it == 1L) 8L else it }
    return listOfNotNull("In 1 hour" to now.plusHours(1).withSecond(0).withNano(0),
        ("Tonight" to at(0, 20)).takeIf { now.hour < 19 },
        "Tomorrow morning" to at(1, 9),
        ("Next Monday morning" to at(monday, 9)))
}

@Composable
internal fun TimeChoice(title: String, close: () -> Unit, confirm: (Long) -> Unit) {
    val context = LocalContext.current
    var time by remember { mutableStateOf(ZonedDateTime.now().plusHours(1).withSecond(0).withNano(0)) }
    var picker by remember { mutableStateOf("") }
    val look = pickerTheme
    DisposableEffect(picker) {
        val dialog = when (picker) {
            "date" -> DatePickerDialog(context, look, { _, year, month, day ->
                time = time.withDayOfMonth(1).withYear(year).withMonth(month + 1).withDayOfMonth(day)
            }, time.year, time.monthValue - 1, time.dayOfMonth)
            "time" -> TimePickerDialog(context, look, { _, hour, minute ->
                time = time.withHour(hour).withMinute(minute)
            }, time.hour, time.minute, DateFormat.is24HourFormat(context))
            else -> null
        }
        dialog?.setOnDismissListener { picker = "" }
        dialog?.show()
        onDispose { dialog?.dismiss() }
    }
    val valid = time.toEpochSecond() - Instant.now().epochSecond in 60..31536000L
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        TimeRows(ZonedDateTime.now(), time, valid, { picker = it }, confirm)
    }, confirmButton = { Button({ confirm(time.toEpochSecond()) }, enabled = valid) { Text("Set this time") } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

/** One tap on a usual time is all it takes; below it any other. */
@Composable
internal fun TimeRows(now: ZonedDateTime, time: ZonedDateTime, valid: Boolean, change: (String) -> Unit, confirm: (Long) -> Unit) =
    Column(Modifier.verticalScroll(rememberScrollState())) {
        quickTimes(now).forEach { (label, at) ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable { confirm(at.toEpochSecond()) }.padding(horizontal = 10.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = webType.bodyLarge.webLine(), color = MaterialTheme.colorScheme.onSurface)
                Text(chatTime(at.toEpochSecond()), style = webType.bodyMedium.webLine(), color = subtle)
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = edge)
        Text(localTime(time.toEpochSecond()), Modifier.padding(start = 10.dp, top = 4.dp), style = webType.titleMedium, color = MaterialTheme.colorScheme.onSurface)
        Row {
            TextButton({ change("date") }) { Text("Change date") }
            TextButton({ change("time") }) { Text("Change time") }
        }
        if (!valid) Text("Choose a time between one minute and a year from now.")
    }

@Composable
internal fun DeliveryPanel(s: Screen, model: BlissModel, panel: String, close: () -> Unit) {
    val reminders by model.reminders.collectAsStateWithLifecycle()
    val queue by model.outbox.collectAsStateWithLifecycle()
    val waits by model.deliveryWaits.collectAsStateWithLifecycle()
    val offline by model.deliveryOffline.collectAsStateWithLifecycle()
    var reminder by remember { mutableStateOf<Reminder?>(null) }
    var schedule by remember { mutableStateOf<Scheduled?>(null) }
    val title = when (panel) {
        "timer" -> "Disappearing messages"
        "outbox" -> "Outbox"
        "scheduled" -> "Scheduled messages"
        else -> "Reminders"
    }
    fun name(id: String) = s.chats.find { it.id == id }?.name ?: "Unavailable chat"
    reminder?.let { item ->
        TimeChoice("Change reminder", { reminder = null }) { model.remind(item, it); close() }
        return
    }
    schedule?.let { item ->
        TimeChoice("Reschedule message", { schedule = null }) { model.changeSchedule(item, it); schedule = null }
        return
    }
    if (panel == "timer") {
        AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Applies to new messages for everyone in this chat. Saved copies can remain.", Modifier.padding(bottom = 8.dp), style = webType.bodyMedium)
                timers.forEach { (seconds, label) ->
                    Choice(label, s.selected?.timer == seconds, !s.busy, side = 0.dp) { model.timer(seconds); close() }
                }
            }
        }, confirmButton = { TextButton(close) { Text("Close") } })
        return
    }
    @Composable fun Item(title: String, detail: String, due: Boolean = false, body: String? = null, actions: @Composable RowScope.() -> Unit) = SettingsCard {
        Column(Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp)) {
            Text(title, style = webType.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = webText(13, 18), color = if (due) accentInk else subtle)
            body?.let { Text(it, Modifier.padding(top = 6.dp), style = webType.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis) }
            Row(Modifier.align(Alignment.End).horizontalScroll(rememberScrollState()), content = actions)
        }
    }
    FullPage(title, close) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 32.dp)) {
            if (s.notice != null) item { CardNote(s.notice) }
            when (panel) {
                "outbox" -> {
                    item { if (queue.isEmpty()) EmptyState(R.drawable.ic_send, "Nothing waiting", "Messages you send without a connection wait here.", Modifier.padding(top = 48.dp))
                        else CardNote("Retries run while Bliss is open and unlocked. Signing out clears this phone’s queue.") }
                    items(queue, key = { it.id }) { item ->
                        val wait = waits[item.id]
                        val detail = when {
                            item.status == "Needs review" -> "Needs review"
                            offline -> "Waiting for network"
                            wait != null -> "Retry in ${wait}s"
                            item.status != "Cancelling" && queue.first { it.chat == item.chat }.id != item.id ->
                                "Waiting for earlier message"
                            else -> item.status
                        }
                        val action = if (item.status == "Cancelling" && detail != item.status) "Cancelling · " else ""
                        Item(name(item.chat), "$action$detail · ${item.id.take(8)}") {
                            if (item.status == "Needs review") TextButton({ model.updateQueue(item, false) },
                                enabled = !s.busy) { Text("Retry") }
                            if (item.status != "Cancelling") TextButton({ model.updateQueue(item, true) },
                                enabled = !s.busy) { Text("Cancel send") }
                        }
                    }
                }
                "scheduled" -> {
                    val rows = s.scheduled.orEmpty()
                    if (rows.isEmpty()) item { EmptyState(R.drawable.ic_clock, "No scheduled messages", "Write a message and hold Send to pick a time.", modifier = Modifier.padding(top = 48.dp)) }
                    items(rows, key = { it.id }) { item ->
                        Item(localTime(item.due), when (item.state) {
                            "pending" -> "Goes out by itself"
                            "review" -> if (item.reason == "BLOCKED") "Not sent: this chat is blocked" else if (item.reason == "MISSED_WINDOW") "Not sent: the server was away at that time" else "Not sent: pick a new time"
                            else -> item.state.replaceFirstChar { it.uppercase() }
                        }, item.state == "review", body = item.preview) {
                            if (item.state in listOf("pending", "review")) {
                                TextButton({ schedule = item }, enabled = !s.busy && item.preview != null) { Text("Reschedule") }
                                TextButton({ model.changeSchedule(item, 0) }, enabled = !s.busy) { Text("Cancel send") }
                            }
                        }
                    }
                }
                else -> {
                    item { if (reminders.isEmpty()) EmptyState(R.drawable.ic_bell, "No reminders", "Select a message and tap Remind me.", Modifier.padding(top = 48.dp))
                        else CardNote(if (Alerts.allowed(LocalContext.current)) "Bliss reminds you at the time, also when it is closed."
                            else "Notifications are off for Bliss, so reminders only show here.") }
                    items(reminders, key = { it.message }) { item ->
                        val chat = s.chats.find { it.id == item.chat }
                        Item(name(item.chat), localTime(item.due), item.due <= Instant.now().epochSecond) {
                            if (chat != null) TextButton({ model.openReminder(chat, item); close() }, enabled = !s.busy) { Text("Open") }
                            TextButton({ reminder = item }, enabled = !s.busy) { Text("Snooze") }
                            TextButton({ model.remind(item, 0) }, enabled = !s.busy) { Text("Done") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DeliveryBar(s: Screen, model: BlissModel) {
    val queue by model.outbox.collectAsStateWithLifecycle()
    val reminders by model.reminders.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(Instant.now().epochSecond) }
    var panel by remember { mutableStateOf("") }
    LaunchedEffect(reminders) {
        while (true) {
            now = Instant.now().epochSecond
            val next = reminders.firstOrNull { it.due > now } ?: break
            delay((next.due - now) * 1000)
        }
    }
    val due = reminders.count { it.due <= now }
    @Composable fun Notice(icon: Int, text: String, open: () -> Unit) =
        Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Glyph(icon, size = 18, color = emerald)
            Text(text, Modifier.weight(1f).padding(start = 14.dp), style = webType.bodyMedium)
            Text("View", style = webType.labelLarge, color = accentInk)
        }
    if (due > 0) Notice(R.drawable.ic_bell, if (due == 1) "1 reminder due" else "$due reminders due") { panel = "reminders" }
    if (queue.isNotEmpty()) Notice(R.drawable.ic_clock, if (queue.size == 1) "1 message waiting to send" else "${queue.size} messages waiting to send") { panel = "outbox" }
    if (panel.isNotEmpty()) DeliveryPanel(s, model, panel) { panel = "" }
}

internal fun chatTime(seconds: Long): String = Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault())
    .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

/** The chat list's date column, like WhatsApp: a time today, then Yesterday, a weekday this week, then a short date. */
internal fun listTime(seconds: Long, today: java.time.LocalDate = java.time.LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val at = Instant.ofEpochSecond(seconds).atZone(zone)
    val date = at.toLocalDate()
    return when {
        date == today || date.isAfter(today) -> at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
        date == today.minusDays(1) -> "Yesterday"
        date.isAfter(today.minusDays(7)) -> date.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault())
        else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))
    }
}

/** WhatsApp's call log time: "Today, 10:57 PM", "Yesterday, 9:04 AM", then "December 20, 9:04 AM". */
internal fun callTime(seconds: Long, today: java.time.LocalDate = java.time.LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val at = Instant.ofEpochSecond(seconds).atZone(zone)
    val date = at.toLocalDate()
    val time = at.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
    val day = when {
        date == today -> "Today"
        date == today.minusDays(1) -> "Yesterday"
        date.year == today.year -> date.format(DateTimeFormatter.ofPattern("MMMM d"))
        else -> date.format(DateTimeFormatter.ofPattern("MMMM d, yyyy"))
    }
    return "$day, $time"
}

internal fun messageDay(seconds: Long): String {
    val date = Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = java.time.LocalDate.now()
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
    }
}
