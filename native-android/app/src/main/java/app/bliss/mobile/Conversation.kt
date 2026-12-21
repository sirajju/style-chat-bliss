package app.bliss.mobile

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bliss.prototype.design.BlissTokens
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

@Composable
internal fun NewChat(s: Screen, model: BlissModel) {
    var show by remember { mutableStateOf(false) }
    TextButton({ show = true }, enabled = !s.busy && s.account != null) { Text("New") }
    if (!show) return
    var email by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { show = false }, title = { Text("New chat") },
        text = {
            Column {
                Field("Contact email", email, true, KeyboardType.Email) { email = it }
                TextButton({ show = false; model.startChat(null) }) { Text("Message yourself") }
            }
        },
        confirmButton = {
            Button({ show = false; model.startChat(email) }, enabled = email.isNotBlank()) { Text("Open chat") }
        },
        dismissButton = { TextButton({ show = false }) { Text("Cancel") } })
}

@Composable
private fun SecurityDialog(sec: Security, self: Boolean, model: BlissModel, close: () -> Unit) {
    var recovery by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    val supported = Build.VERSION.SDK_INT >= 31
    AlertDialog(onDismissRequest = close,
        title = { Text(if (recovery) "Unlock history" else "Encryption") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when {
                    recovery -> {
                        Text("Enter your 24-character Bliss encryption recovery key. It stays on this phone. Only messages addressed to this key can be restored.")
                        Field("Recovery key", code, true, KeyboardType.Password) { code = it }
                    }
                    !supported -> Text("Sending requires Android 12 or later. You can still unlock older messages with a recovery key.")
                    !sec.linked -> Text("Link this phone as a new device. Your contacts may see a security code change. Your existing devices keep their keys.")
                    else -> {
                        sec.warning?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        Text(if (self) "Only your account’s devices can receive these notes." else
                            "Compare this safety number with your contact through another channel before approving the device list.")
                        Text(sec.number.chunked(5).joinToString("  "), style = MaterialTheme.typography.titleMedium)
                        Text("${sec.count} active recipients, including any recovery keys.", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (!recovery) TextButton({ recovery = true }) { Text("Unlock older messages") }
            }
        },
        confirmButton = {
            when {
                recovery -> Button({ close(); model.recover(code) }, enabled = code.isNotBlank()) { Text("Unlock") }
                !supported -> Unit
                !sec.linked -> Button({ close(); model.link() }) { Text("Link phone") }
                sec.canApprove ->
                    Button({ close(); model.approve(sec.fingerprint) }) { Text("Approve devices") }
                else -> Unit
            }
        },
        dismissButton = { TextButton(close) { Text("Close") } })
}

@Composable
internal fun History(s: Screen, model: BlissModel) {
    val chat = checkNotNull(s.selected)
    val colors = MaterialTheme.colorScheme
    val sec = s.security
    val drafts by model.draftState.collectAsStateWithLifecycle()
    val draft = drafts[chat.id] ?: Draft()
    var review by remember(chat.id, sec?.fingerprint) { mutableStateOf(false) }
    var selected by remember(chat.id) { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    val entries = s.entries.filter { it.expires == 0L || it.expires > now }
    val expiry = entries.filter { it.expires > 0 }.minOfOrNull { it.expires }
    LaunchedEffect(expiry) {
        if (expiry != null) {
            delay((expiry * 1000 - System.currentTimeMillis()).coerceAtLeast(1))
            now = System.currentTimeMillis() / 1000
        }
    }
    val active = entries.find { it.id == selected && !it.deleted }
    val ready = sec?.linked == true && sec.approved && sec.warning == null
    val reply = entries.find { it.id == draft.reply && !it.deleted }
    BackHandler { if (active != null) selected = null else model.navigate(Page.Chats) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ model.navigate(Page.Chats) }, enabled = !s.busy) { Text("Chats") }
        Column(Modifier.weight(1f)) {
            Text(chat.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            if (sec != null) Text(if (ready) "End-to-end encrypted" else "Encryption setup",
                Modifier.clickable(enabled = !s.busy) { review = true }, color = colors.primary,
                style = MaterialTheme.typography.labelSmall)
        }
        TextButton({ model.open(chat) }, enabled = !s.busy) { Text("Refresh") }
    }
    if (review && sec != null) SecurityDialog(sec, chat.self, model) { review = false }
    val list = rememberLazyListState()
    LaunchedEffect(entries.lastOrNull()?.id) {
        if (entries.isNotEmpty() && (entries.last().own || list.firstVisibleItemIndex <= 1))
            list.scrollToItem(0)
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().background(colors.primary.copy(alpha = 0.05f))) {
            if (entries.isEmpty()) Text("No messages yet", Modifier.align(Alignment.Center), color = colors.onSurfaceVariant)
            LazyColumn(Modifier.fillMaxSize(), state = list, reverseLayout = true,
                contentPadding = PaddingValues(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.Bottom)) {
                items(entries.asReversed(), key = { it.id }) { entry ->
                    val quoted = entry.reply?.let { id -> entries.find { it.id == id }?.text ?: "Original message unavailable" }
                    MessageRow(entry, quoted, entry == active, ready && !s.busy) {
                        selected = if (entry == active) null else entry.id
                    }
                }
            }
        }
        if (active != null && ready) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ selected = null; model.editDraft(draft.text, active.id) }) { Text("Reply") }
                listOf("👍", "❤️", "😂", "😮", "😢", "🙏").forEach { emoji ->
                    val mine = active.reactions.any { it.emoji == emoji && it.mine }
                    TextButton({
                        selected = null
                        model.react(active.id, if (mine) "" else emoji)
                    }, Modifier.width(48.dp), enabled = !s.busy, contentPadding = PaddingValues(0.dp)) {
                        Text(emoji, style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.background(if (mine) colors.surfaceVariant else Color.Transparent, CircleShape))
                    }
                }
            }
        }
        if (draft.reply != null && ready) {
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(reply?.text ?: "Original unavailable", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                TextButton({ model.editDraft(draft.text, null) }) { Text("Cancel reply") }
            }
        }
        when {
            sec == null -> Text("Group conversations are read-only.", Modifier.padding(16.dp))
            !ready -> Column(Modifier.padding(12.dp)) {
                Text(sec.warning ?: "Check the safety number before sending.", style = MaterialTheme.typography.bodySmall)
                TextButton({ review = true }, enabled = !s.busy) { Text("Review encryption") }
            }
            else -> Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(draft.text, { model.editDraft(it, draft.reply) }, Modifier.weight(1f),
                    enabled = !s.busy, placeholder = { Text("Message") }, maxLines = 5, shape = RoundedCornerShape(24.dp))
                Spacer(Modifier.width(8.dp))
                Button({ selected = null; model.send() }, enabled = !s.busy && draft.text.isNotBlank() &&
                    (draft.reply == null || reply != null)) { Text("Send") }
            }
        }
    }
}

@Composable
private fun MessageRow(entry: Entry, quoted: String?, selected: Boolean, enabled: Boolean, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val palette = if (isSystemInDarkTheme()) BlissTokens.DarkBubbles.Emerald else BlissTokens.LightBubbles.Emerald
    val outgoing = entry.own && !entry.system
    Box(Modifier.fillMaxWidth().background(if (selected) colors.primary.copy(alpha = 0.18f) else Color.Transparent)
        .padding(horizontal = 12.dp, vertical = 2.dp), contentAlignment = when {
            entry.system -> Alignment.Center
            outgoing -> Alignment.CenterEnd
            else -> Alignment.CenterStart
        }) {
        Surface(Modifier.widthIn(max = 306.dp), shape = RoundedCornerShape(14.dp),
            color = if (outgoing) Color(palette.bg) else colors.surfaceVariant,
            contentColor = if (outgoing) Color(palette.fg) else colors.onSurface) {
            Column(Modifier.clickable(enabled = enabled && !entry.system && !entry.deleted,
                onClickLabel = "Reply or react", onClick = toggle).padding(horizontal = 11.dp, vertical = 6.dp)) {
                if (!entry.own && entry.author.isNotBlank()) Text(entry.author, style = MaterialTheme.typography.labelMedium)
                if (quoted != null) Text(quoted, Modifier.background(Color.Black.copy(alpha = 0.06f),
                    RoundedCornerShape(6.dp)).padding(6.dp), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall)
                val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(entry.timestamp * 1000))
                val ticks = when {
                    !outgoing || entry.deleted -> ""
                    entry.status == "sent" -> " ✓"
                    entry.status == "delivered" || entry.status == "read" -> " ✓✓"
                    else -> ""
                }
                val metadata = androidx.compose.ui.text.SpanStyle(fontSize = MaterialTheme.typography.labelSmall.fontSize,
                    color = LocalContentColor.current.copy(alpha = 0.74f))
                Text(androidx.compose.ui.text.buildAnnotatedString {
                    append(entry.text)
                    pushStyle(metadata)
                    append("   $time")
                    if (entry.status == "read") pushStyle(androidx.compose.ui.text.SpanStyle(color = Color(palette.read)))
                    append(ticks)
                }, style = MaterialTheme.typography.bodyMedium)
                if (entry.reactions.isNotEmpty()) Text(entry.reactions.joinToString("  ") {
                    it.emoji + if (it.count > 1) " ${it.count}" else ""
                }, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
