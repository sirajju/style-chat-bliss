package app.bliss.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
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

/** A message encrypted only for devices linked before this phone; it can never be read here. */
internal val Entry.preLink get() = !deleted && !system && !readable && media == null && text.startsWith("Encrypted message")

/**
 * Timeline rows, newest first, as the list shows them: repeated system notes appear once, and a run of two or
 * more messages sent before this phone was linked becomes one note. [Timeline.alias] maps each folded message
 * to the row that stands for it, so a jump to that message lands on the note.
 */
internal class Timeline(val rows: List<Entry>, val alias: Map<String, String>) {
    fun position(id: String): Int = rows.indexOfFirst { it.id == (alias[id] ?: id) }
}

internal fun timelineRows(results: List<Entry>, largest: Boolean, pending: List<Entry>, browsing: Boolean,
                          /** One's own theme for this chat, noted among the messages of its time. */ theme: Entry? = null): Timeline {
    val all = displayRows(results, largest).let { rows ->
        val at = if (theme == null || largest || browsing) -1 else rows.indexOfFirst { it.timestamp <= theme.timestamp }
        if (at < 0) rows else rows.take(at) + checkNotNull(theme) + rows.drop(at)
    }
    val alias = mutableMapOf<String, String>()
    // The newest of several theme changes in a row stands for them all.
    var stands: Entry? = null
    val deduped = all.filterIndexed { i, row ->
        val before = all.getOrNull(i - 1)
        val about = !largest && !browsing && row.aboutTheme
        if (about && before?.aboutTheme == true) { stands?.let { alias[row.id] = it.id }; return@filterIndexed false }
        stands = row.takeIf { about }
        !(row.system && before?.system == true && before.text == row.text)
    }
    val rows = if (largest) deduped else buildList {
        var i = 0
        while (i < deduped.size) {
            val row = deduped[i]
            var end = i
            while (row.preLink && end + 1 < deduped.size && deduped[end + 1].preLink) end++
            if (end > i) {
                val count = end - i + 1
                (i + 1..end).forEach { alias[deduped[it].id] = row.id }
                add(row.copy(system = true, text = "\uD83D\uDD12 $count messages were sent before this phone was linked",
                    reactions = emptyList(), reply = null, starred = false, pinned = false))
            } else add(row)
            i = end + 1
        }
    }
    return Timeline(if (browsing || pending.isEmpty()) rows else pending + rows, alias)
}

// Keep actions in conversation order even when the display is sorted by size.
internal fun displayRows(rows: List<Entry>, largest: Boolean) =
    if (largest) rows.asReversed().sortedByDescending { it.media?.size ?: 0 } else rows.asReversed()

@Composable
internal fun PinnedBar(count: Int, search: () -> Unit, close: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).island().padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Glyph(R.drawable.ic_pin, size = 18)
        Text(if (count == 1) "1 pinned message" else "$count pinned messages", Modifier.weight(1f).padding(start = 12.dp), style = webType.titleSmall)
        Tool(R.drawable.ic_search, "Search pinned messages", click = search)
        Tool(R.drawable.ic_x, "Back to conversation", click = close)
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
    if (action == "edit") {
        // WhatsApp's edit: the chat dims, your message shows above, and you edit it in a composer with a check button.
        val focus = remember { androidx.compose.ui.focus.FocusRequester() }
        var field by remember(row.id) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(row.text,
            androidx.compose.ui.text.TextRange(row.text.length))) }
        value = field.text
        LaunchedEffect(Unit) { focus.requestFocus() }
        // Read the keyboard height here, in the activity's window: a dialog window does not receive it.
        val density = androidx.compose.ui.platform.LocalDensity.current
        val keyboard = with(density) { WindowInsets.ime.getBottom(this).toDp() }
        val bars = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
        androidx.compose.ui.window.Dialog(close, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            // A dialog window doesn't resize for the keyboard by default; make it, so the editor sits on top of it.
            val window = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
            SideEffect {
                @Suppress("DEPRECATION")
                window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                window?.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            }
            Column(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = .72f))
                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = close)) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Tool(R.drawable.ic_x, "Cancel editing", true, 20, 44, androidx.compose.ui.graphics.Color.White) { close() }
                    Text("Edit message", Modifier.padding(start = 8.dp), style = webType.titleMedium, color = androidx.compose.ui.graphics.Color.White)
                }
                Spacer(Modifier.weight(1f))
                Surface(Modifier.align(androidx.compose.ui.Alignment.End).padding(horizontal = 12.dp, vertical = 8.dp).widthIn(max = 300.dp),
                    shape = RoundedCornerShape(12.dp, 2.dp, 12.dp, 12.dp), color = if (night) androidx.compose.ui.graphics.Color(Look.nightBubble.bg) else androidx.compose.ui.graphics.Color(0xff005c4b)) {
                    Text(original.text, Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = androidx.compose.ui.graphics.Color.White,
                        style = webType.bodyMedium)
                }
                if (changed) Text("Message changed. Select it again.", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error)
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(8.dp)
                    .padding(bottom = maxOf(keyboard, bars)),
                    verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(24.dp))
                        .padding(horizontal = 18.dp, vertical = 12.dp), contentAlignment = androidx.compose.ui.Alignment.CenterStart) {
                        androidx.compose.foundation.text.BasicTextField(field, { field = it }, Modifier.fillMaxWidth().focusRequester(focus),
                            maxLines = 6, keyboardOptions = sentenceKeys, textStyle = webType.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = androidx.compose.ui.graphics.SolidColor(teal))
                    }
                    Spacer(Modifier.width(8.dp))
                    val ok = !busy && !changed && validEdit(field.text) && field.text.trim() != original.text
                    Box(Modifier.size(48.dp).clip(CircleShape).background(emerald.copy(alpha = if (ok) 1f else .45f))
                        .clickable(enabled = ok, onClickLabel = "Save edit") { submit(original, field.text) },
                        contentAlignment = androidx.compose.ui.Alignment.Center) {
                        Glyph(R.drawable.ic_check, size = 22, color = androidx.compose.ui.graphics.Color.White)
                    }
                }
            }
        }
        return
    }
    val title = when (action) {
        "edit" -> "Edit message"
        "report" -> "Report message"
        else -> if (original.pinned) "Unpin message?" else "Pin message?"
    }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            when (action) {
                "edit" -> OutlinedTextField(value, { value = it }, label = { Text("Message") }, keyboardOptions = sentenceKeys,
                    isError = !validEdit(value), supportingText = { Text("${value.toByteArray().size} / 16,000 bytes") })
                "report" -> {
                    Text("This sends the following text in plain text to the server operator with your reason. Group admins can also see reports in their group. Attachments stay private.")
                    Text(original.text, Modifier.padding(vertical = 12.dp))
                    reportReasons.forEach { Choice(it, value == it, side = 0.dp) { value = it } }
                }
                else -> Text(if (original.pinned) "It will no longer show at the top of this chat for everyone."
                    else "Everyone in this chat will see it at the top of the chat.")
            }
            if (changed) Text("Message changed. Select it again.", color = MaterialTheme.colorScheme.error)
        }
    }, confirmButton = {
        TextButton({ submit(original, value) }, enabled = !busy && !changed && when (action) {
            "edit" -> validEdit(value) && value.trim() != original.text
            "report" -> value in reportReasons
            else -> true
        }) { Text(if (action == "report") "Send report" else if (action == "edit") "Save" else if (original.pinned) "Unpin" else "Pin") }
    }, dismissButton = { TextButton(close) { Text("Cancel") } })
}
