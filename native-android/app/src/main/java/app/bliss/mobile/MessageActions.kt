package app.bliss.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import android.text.format.Formatter

internal val reportReasons = listOf("Spam", "Harassment", "Scam", "Inappropriate content", "Other")
internal val Entry.editable get() = own && encrypted && readable && !deleted && !system && media == null && card == null && once == null
internal val Entry.reportable get() = !own && readable && !deleted && !system && once == null && text.isNotBlank()
internal fun validEdit(text: String) = text.isNotBlank() && '\u0000' !in text && text.toByteArray().size <= 16000

internal val Entry.category: String? get() {
    val file = media ?: return null
    if (!readable || deleted || viewOnce || once != null || file.once) return null
    return when {
        file.image -> "Photos"
        file.video -> "Videos"
        file.playable -> "Audio"
        else -> "Files"
    }
}

internal fun historyMatches(rows: List<Entry>, query: String, filter: String) =
    if (query.isBlank() && filter.isEmpty()) rows else rows.filter {
        it.matchesSearch(query) && when (filter) {
            "" -> true
            "Pinned" -> it.pinned && !it.deleted
            "All media" -> it.category != null
            else -> it.category == filter
        }
    }

// Keep actions in conversation order even when the display is sorted by size.
internal fun displayRows(rows: List<Entry>, largest: Boolean) =
    if (largest) rows.asReversed().sortedByDescending { it.media?.size ?: 0 } else rows.asReversed()

@Composable
internal fun HistoryFilter(filter: String, results: List<Entry>, largest: Boolean, sort: () -> Unit,
                          search: () -> Unit, change: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TextButton({ change("") }) { Text("Close") }
        listOf("All media", "Photos", "Videos", "Audio", "Files", "Pinned").forEach {
            FilterChip(filter == it, { change(it) }, label = { Text(it) })
        }
    }
    val size = Formatter.formatFileSize(LocalContext.current, results.sumOf { it.media?.size?.toLong() ?: 0L })
    Row(Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState()),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text("${results.size} loaded" + if (filter == "Pinned") "" else " · $size shared",
            style = MaterialTheme.typography.bodySmall)
        TextButton(search) { Text("Search") }
        if (filter != "Pinned") FilterChip(largest, sort, label = { Text("Largest first") })
    }
}

@Composable
internal fun ContactDialog(chat: Chat, model: BlissModel, busy: Boolean, close: () -> Unit) {
    val verb = if (chat.blocked) "Unblock" else "Block"
    AlertDialog(onDismissRequest = close, title = { Text("$verb ${chat.name}?") },
        text = { Text(if (chat.blocked) "Allow direct messages and calls again."
            else "Stop direct messages and calls. Your existing conversation will stay here.") },
        confirmButton = { TextButton({ model.block(chat); close() }, enabled = !busy) { Text(verb) } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

@Composable
internal fun MessageDialog(action: String, row: Entry, busy: Boolean, close: () -> Unit, submit: (Entry, String) -> Unit) {
    val original = remember(action, row.id) { row }
    var value by remember(action, row.id) { mutableStateOf(if (action == "edit") row.text else "") }
    val changed = row.text != original.text || row.pinned != original.pinned
    val title = when (action) {
        "edit" -> "Edit message"
        "report" -> "Report message"
        else -> if (original.pinned) "Unpin for everyone" else "Pin for everyone"
    }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            when (action) {
                "edit" -> OutlinedTextField(value, { value = it }, label = { Text("Message") },
                    isError = !validEdit(value), supportingText = { Text("${value.toByteArray().size} / 16,000 bytes") })
                "report" -> {
                    Text("This sends the following text in plain text to the server operator with your reason. Group admins can also see reports in their group. Attachments stay private.")
                    Text(original.text, Modifier.padding(vertical = 12.dp))
                    reportReasons.forEach { FilterChip(value == it, { value = it }, label = { Text(it) }) }
                }
                else -> Text("Pins are shared in this chat. Stars are private.")
            }
            if (changed) Text("Message changed. Select it again.", color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        TextButton({ submit(original, value) }, enabled = !busy && !changed && when (action) {
            "edit" -> validEdit(value) && value.trim() != original.text
            "report" -> value in reportReasons
            else -> true
        }) { Text(if (action == "report") "Send report" else if (action == "edit") "Save" else "Confirm") }
    }, dismissButton = { TextButton(close) { Text("Cancel") } })
}
