package app.bliss.mobile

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

@Composable
internal fun TimeChoice(title: String, close: () -> Unit, confirm: (Long) -> Unit) {
    val context = LocalContext.current
    var time by remember { mutableStateOf(ZonedDateTime.now().plusHours(1).withSecond(0).withNano(0)) }
    var picker by remember { mutableStateOf("") }
    DisposableEffect(picker) {
        val dialog = when (picker) {
            "date" -> DatePickerDialog(context, { _, year, month, day ->
                time = time.withDayOfMonth(1).withYear(year).withMonth(month + 1).withDayOfMonth(day)
            }, time.year, time.monthValue - 1, time.dayOfMonth)
            "time" -> TimePickerDialog(context, { _, hour, minute ->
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
        Column {
            Text(localTime(time.toEpochSecond()), style = MaterialTheme.typography.titleMedium)
            Text(time.zone.id, style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton({ picker = "date" }) { Text("Change date") }
                TextButton({ picker = "time" }) { Text("Change time") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                listOf(15L to "15 min", 60L to "1 hour", 1440L to "24 hours").forEach { (minutes, label) ->
                    TextButton({ time = ZonedDateTime.now().plusMinutes(minutes).withSecond(0).withNano(0) }) { Text(label) }
                }
            }
            if (!valid) Text("Choose a time between one minute and a year from now.")
        }
    }, confirmButton = { Button({ confirm(time.toEpochSecond()) }, enabled = valid) { Text("Save") } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

@Composable
internal fun DeliveryPanel(s: Screen, model: BlissModel, panel: String, close: () -> Unit) {
    val reminders by model.reminders.collectAsStateWithLifecycle()
    val queue by model.outbox.collectAsStateWithLifecycle()
    val waits by model.deliveryWaits.collectAsStateWithLifecycle()
    val offline by model.deliveryOffline.collectAsStateWithLifecycle()
    var reminder by remember { mutableStateOf<Reminder?>(null) }
    var schedule by remember { mutableStateOf<Scheduled?>(null) }
    var report by remember { mutableStateOf<Report?>(null) }
    val title = when (panel) {
        "timer" -> "Disappearing messages"
        "outbox" -> "Outbox"
        "reports" -> "Group reports"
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
    report?.let { item ->
        AlertDialog(onDismissRequest = { report = null }, title = { Text("Remove for everyone?") },
            text = { Text(item.text, maxLines = 5, overflow = TextOverflow.Ellipsis) },
            confirmButton = { TextButton({ model.moderate(item, true); report = null }, enabled = !s.busy) { Text("Remove") } },
            dismissButton = { TextButton({ report = null }) { Text("Cancel") } })
        return
    }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.notice != null) item { Text(s.notice, style = MaterialTheme.typography.bodySmall) }
            when (panel) {
                "timer" -> {
                    item { Text("Applies to new messages for everyone in this chat. Saved copies can remain.") }
                    items(timers.keys.toList()) { seconds ->
                        TextButton({ model.timer(seconds); close() }, enabled = !s.busy) {
                            Text((if (s.selected?.timer == seconds) "✓  " else "") + timers[seconds])
                        }
                    }
                }
                "outbox" -> {
                    item { Text(if (queue.isEmpty()) "Nothing queued." else
                        "Retries run while Bliss is open and unlocked. Signing out clears this phone’s queue.") }
                    items(queue, key = { it.id }) { item ->
                        Text(name(item.chat), style = MaterialTheme.typography.titleSmall)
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
                        Text("$action$detail · ${item.id.take(8)}")
                        Row {
                            if (item.status == "Needs review") TextButton({ model.updateQueue(item, false) },
                                enabled = !s.busy) { Text("Retry") }
                            if (item.status != "Cancelling") TextButton({ model.updateQueue(item, true) },
                                enabled = !s.busy) { Text("Cancel send") }
                        }
                        HorizontalDivider()
                    }
                }
                "scheduled" -> {
                    val rows = s.scheduled.orEmpty()
                    if (rows.isEmpty()) item { Text("No scheduled messages.") }
                    items(rows, key = { it.id }) { item ->
                        Text(localTime(item.due), style = MaterialTheme.typography.titleSmall)
                        Text(item.state.replaceFirstChar { it.uppercase() }, color = MaterialTheme.colorScheme.primary)
                        item.preview?.let { Text(it, maxLines = 4, overflow = TextOverflow.Ellipsis) }
                        if (item.state in listOf("pending", "review")) Row {
                            TextButton({ schedule = item }, enabled = !s.busy && item.preview != null) { Text("Reschedule") }
                            TextButton({ model.changeSchedule(item, 0) }, enabled = !s.busy) { Text("Cancel send") }
                        }
                        HorizontalDivider()
                    }
                }
                "reports" -> {
                    val reports = s.reports.orEmpty()
                    item { Text(if (reports.isEmpty()) "No reports to review." else
                        "Encrypted excerpts are supplied by the reporter. Verify the context before removing a message.") }
                    items(reports, key = { it.id }) { item ->
                        Text("${item.author} · ${item.reason}", style = MaterialTheme.typography.titleSmall)
                        Text(item.text)
                        Row {
                            TextButton({ model.moderate(item, false) }, enabled = !s.busy) { Text("Dismiss") }
                            TextButton({ report = item }, enabled = !s.busy) { Text("Remove message") }
                        }
                        HorizontalDivider()
                    }
                }
                else -> {
                    item { Text(if (reminders.isEmpty()) "Select a message and tap Remind me." else
                        "Due reminders appear in Bliss while the app is open.") }
                    items(reminders, key = { it.message }) { item ->
                        val chat = s.chats.find { it.id == item.chat }
                        Text(name(item.chat), style = MaterialTheme.typography.titleSmall)
                        Text(localTime(item.due), color = if (item.due <= Instant.now().epochSecond)
                            MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            if (chat != null) TextButton({ model.openReminder(chat, item); close() }, enabled = !s.busy) { Text("Open") }
                            TextButton({ reminder = item }, enabled = !s.busy) { Text("Snooze") }
                            TextButton({ model.remind(item, 0) }, enabled = !s.busy) { Text("Done") }
                        }
                        HorizontalDivider()
                    }
                }
            }
        }
    }, confirmButton = { TextButton(close) { Text("Close") } })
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
    if (queue.isNotEmpty() || due > 0) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (due > 0) TextButton({ panel = "reminders" }) { Text("$due reminders due") }
        if (queue.isNotEmpty()) TextButton({ panel = "outbox" }) { Text("Outbox · ${queue.size}") }
    }
    if (panel.isNotEmpty()) DeliveryPanel(s, model, panel) { panel = "" }
}

internal fun chatTime(seconds: Long): String {
    val date = Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault())
    val today = java.time.LocalDate.now()
    return when (date.toLocalDate()) {
        today -> date.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT))
    }
}

internal fun messageDay(seconds: Long): String {
    val date = Instant.ofEpochSecond(seconds).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = java.time.LocalDate.now()
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
}
