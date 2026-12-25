package app.bliss.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T : Any> DetailSheet(title: String, model: BlissModel, close: () -> Unit,
                                  request: (BlissApi) -> T, full: Boolean = false, content: @Composable (T) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var details by remember(attempt) { mutableStateOf<T?>(null) }
    var failed by remember(attempt) { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        try {
            val client = model.callApi()
            details = withContext(Dispatchers.IO) { request(client) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    if (full) {
        // WhatsApp's info pages: full screen, a back arrow and the title, content below.
        val view = androidx.compose.ui.platform.LocalView.current
        val density = androidx.compose.ui.platform.LocalDensity.current
        val raw = remember(view) { androidx.core.view.ViewCompat.getRootWindowInsets(view)
            ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
        val top = with(density) { maxOf(WindowInsets.statusBars.getTop(this), raw?.top ?: 0).toDp() }
        val bottom = with(density) { maxOf(WindowInsets.navigationBars.getBottom(this), raw?.bottom ?: 0).toDp() }
        Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            FullScreenWindow()
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = top, bottom = bottom)) {
                Row(Modifier.fillMaxWidth().height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tool(R.drawable.ic_arrowleft, "Back", true, 22, 48, MaterialTheme.colorScheme.onSurface, click = close)
                    Text(title, Modifier.weight(1f).padding(start = 8.dp), style = webType.titleMedium)
                }
                Column(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        failed -> Column {
                            Text("Details unavailable. Check your connection and try again.")
                            OutlinedButton({ attempt++ }) { Text("Try again") }
                        }
                        details == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        else -> content(checkNotNull(details))
                    }
                }
            }
        }
        return
    }
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
            contentAlignment = if (full) Alignment.CenterEnd else Alignment.Center) {
            val bounds = if (full) Modifier.widthIn(max = 448.dp).fillMaxSize()
                else Modifier.padding(12.dp).widthIn(max = 448.dp).fillMaxWidth().heightIn(max = maxHeight * .9f)
            Surface(bounds, shape = RoundedCornerShape(if (full) 0.dp else 16.dp),
                color = MaterialTheme.colorScheme.background) {
                Column {
                    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 20.dp, end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), style = webText(18, 28, FontWeight.Bold))
                        Tool(R.drawable.ic_x, "Close", box = 44, color = LocalContentColor.current, click = close)
                    }
                    if (full) HorizontalDivider()
                    Column(Modifier.padding(horizontal = 16.dp).padding(bottom = if (full) 0.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        when {
                            failed -> Column {
                                Text("Details unavailable. Check your connection and try again.")
                                OutlinedButton({ attempt++ }) { Text("Try again") }
                            }
                            details == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            else -> content(checkNotNull(details))
                        }
                    }
                }
            }
        }
    }
}

internal data class SharedItems(val visuals: List<Entry>, val docs: Int, val links: Int)

private val link = Regex("""(?i)\b(?:https?://|www\.)\S+""")

internal fun sharedItems(entries: List<Entry>, memberId: String?): SharedItems {
    val live = entries.filter { it.readable && !it.deleted && !it.system && !it.viewOnce && it.once == null &&
        it.media?.once != true && it.media?.kind == null && (memberId == null || it.own || it.authorId == memberId) }
    return SharedItems(live.filter { it.category == "Photos" || it.category == "Videos" }.asReversed(),
        live.count { it.category == "Files" || it.category == "Audio" },
        live.count { it.media == null && link.containsMatchIn(it.text) })
}

@Composable
private fun ContactField(icon: Int, label: String, value: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(value) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(1500)
            copied = false
        }
    }
    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Glyph(icon)
        Column(Modifier.weight(1f)) {
            Text(label, color = subtle, style = webType.bodyMedium.webLine())
            SelectionContainer { Text(value, style = webText(16,24,FontWeight.Medium).webLine()) }
        }
        Tool(if (copied) R.drawable.ic_check else R.drawable.ic_copy, if (copied) "Copied" else "Copy $label",
            size = 16, box = 44, color = if (copied) teal else LocalContentColor.current) {
            copied = true
            clipboard.setText(AnnotatedString(value))
        }
    }
}

@Composable
private fun ContactNotifications(model: BlissModel, chat: Chat, enabled: Boolean) {
    val context = LocalContext.current
    val tag = remember(chat.id) { model.notificationTag(chat) } ?: return
    val alerts = remember(context) { MessageAlerts(context) }
    var mode by remember(tag) { mutableStateOf(alerts.mode(tag)) }
    var open by remember { mutableStateOf(false) }
    fun label(value: AlertMode) = if (value == AlertMode.Normal) "Default" else value.label
    // WhatsApp: a "Notifications" row in Contact info that opens its own page.
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled) { open = true }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Glyph(if (mode == AlertMode.Off) R.drawable.ic_belloff else R.drawable.ic_bell)
        Column(Modifier.weight(1f)) {
            Text("Notifications", style = webType.bodyLarge.webLine())
            Text(label(mode), color = subtle, style = webType.bodyMedium.webLine())
        }
        Glyph(R.drawable.ic_chevronright, size = 16)
    }
    HorizontalDivider()
    if (open) {
        val view = androidx.compose.ui.platform.LocalView.current
        val top = with(androidx.compose.ui.platform.LocalDensity.current) {
            (androidx.core.view.ViewCompat.getRootWindowInsets(view)?.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars())?.top ?: 0).toDp()
        }
        Dialog({ open = false }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            FullScreenWindow()
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = top)) {
                PanelTitle("Notifications", { open = false }, true)
                Text("Message alerts from ${chat.name}", Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp),
                    style = webType.labelLarge, color = subtle)
                AlertMode.entries.forEach { value ->
                    Row(Modifier.fillMaxWidth().clickable { alerts.change(tag, value); mode = value }.padding(horizontal = 8.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(mode == value, { alerts.change(tag, value); mode = value },
                            colors = RadioButtonDefaults.colors(selectedColor = Color(0xff00a884)))
                        Text(label(value), Modifier.padding(start = 8.dp), style = webType.bodyLarge)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp), color = edge)
                Row(Modifier.fillMaxWidth().clickable(enabled = mode != AlertMode.Off) {
                    val service = Alerts(context)
                    service.channels()
                    val sent = service.preview(if (mode == AlertMode.Quiet) QUIET_CHANNEL else "messages")
                    if (!sent) android.widget.Toast.makeText(context, "Allow notifications in Android settings to test this channel.",
                        android.widget.Toast.LENGTH_SHORT).show()
                }.padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_volume2, color = if (mode == AlertMode.Off) subtle else LocalContentColor.current)
                    Text("Play a test notification", Modifier.padding(start = 20.dp), style = webType.bodyLarge,
                        color = if (mode == AlertMode.Off) subtle else LocalContentColor.current)
                }
                Text("Saved on this phone. Tone and vibration follow Android's settings for Bliss.", Modifier.padding(20.dp),
                    style = webType.bodySmall, color = subtle)
            }
        }
    }
}

@Composable
internal fun ContactInfo(chat: Chat, user: String?, s: Screen, model: BlissModel, thumbnails: ChatThumbnails,
                         autoPhotos: Boolean, verify: () -> Unit, timer: () -> Unit, block: () -> Unit,
                         gallery: () -> Unit, search: (() -> Unit)? = null, close: () -> Unit) = key(chat.id, user) {
    // Your own name in a group opens your profile, like WhatsApp.
    if (user != null && user == s.account?.id) LaunchedEffect(Unit) { close(); model.profile() }
    else DetailSheet("Contact info", model, close, { model.contactDetails(it, chat, user) }, full = true) { person ->
        val shared = remember(s.entries, user) { sharedItems(s.entries, user) }
        var photo by remember { mutableStateOf(false) }
        // WhatsApp opens the photo full screen on black, with the name in a top bar.
        if (photo) Dialog({ photo = false }, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
            FullScreenWindow()
            val view = androidx.compose.ui.platform.LocalView.current
            val top = with(androidx.compose.ui.platform.LocalDensity.current) {
                (androidx.core.view.ViewCompat.getRootWindowInsets(view)?.getInsets(androidx.core.view.WindowInsetsCompat.Type.statusBars())?.top ?: 0).toDp()
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Avatar(model, person.name, person.avatar, minOf(maxWidth.value, maxHeight.value).toInt())
                }
                Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = .5f)).padding(top = top).height(56.dp)
                    .padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tool(R.drawable.ic_arrowleft, "Back", true, 20, 48, Color.White) { photo = false }
                    Text(person.name, Modifier.padding(start = 8.dp), color = Color.White, style = webType.titleMedium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
        }
        LazyColumn {
            item {
                // WhatsApp's contact header: a large centred photo, the name, the email, then action tiles.
                Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.clip(CircleShape).clickable(enabled = person.avatar.isNotBlank()) { photo = true }) {
                        Avatar(model, person.name, person.avatar, 120, own = !night)
                    }
                    Text(person.name, Modifier.padding(top = 14.dp), style = webText(24, 32, FontWeight.Medium),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    if (person.email.isNotBlank()) SelectionContainer {
                        Text(person.email, Modifier.padding(top = 2.dp), style = webType.bodyLarge.webLine(), color = subtle)
                    }
                    if (person.blocked) Text("Blocked", color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 8.dp).background(MaterialTheme.colorScheme.errorContainer,
                            CircleShape).padding(horizontal = 10.dp, vertical = 3.dp), style = webType.labelMedium)
                    val direct = if (chat.group) s.chats.find { it.id == person.direct && !it.blocked && !it.group && !it.self } else null
                    val callable = !chat.group && !chat.self && !chat.blocked && !person.blocked
                    if (callable || direct != null || search != null) Row(Modifier.fillMaxWidth().padding(top = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                        @Composable fun Tile(icon: Int, label: String, click: () -> Unit) {
                            Column(Modifier.width(96.dp).clip(RoundedCornerShape(14.dp))
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                .clickable(enabled = !s.busy, onClick = click).padding(vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Glyph(icon, size = 22, color = teal)
                                Text(label, Modifier.padding(top = 6.dp), style = webType.labelLarge)
                            }
                        }
                        if (direct != null) Tile(R.drawable.ic_messagesquareplus, "Message") { close(); model.open(direct) }
                        if (callable) {
                            Tile(R.drawable.ic_phone, "Audio") { close(); model.requestCall(chat, false) }
                            Tile(R.drawable.ic_video, "Video") { close(); model.requestCall(chat, true) }
                        } else if (direct != null) Tile(R.drawable.ic_phone, "Audio") { close(); model.requestCall(direct) }
                        if (search != null && !chat.group) Tile(R.drawable.ic_search, "Search") { close(); search() }
                    }
                }
                HorizontalDivider()
                if (person.about.isNotBlank() || person.hidden) {
                    Column(Modifier.padding(vertical = 16.dp)) {
                        Text("About", color = subtle, style = webType.titleSmall.webLine())
                        Spacer(Modifier.height(4.dp))
                        SelectionContainer { Text(person.about.ifBlank { "${person.name} keeps their details private." }, style = webType.bodyLarge.webLine()) }
                    }
                    HorizontalDivider()
                }
                if (person.phone.isNotBlank() || person.location.isNotBlank()) {
                    Spacer(Modifier.height(16.dp))
                    if (person.phone.isNotBlank()) ContactField(R.drawable.ic_phone, "Phone", person.phone)
                    if (person.phone.isNotBlank() && person.location.isNotBlank()) HorizontalDivider()
                    if (person.location.isNotBlank()) ContactField(R.drawable.ic_mappin, "Location", person.location)
                    Spacer(Modifier.height(16.dp))
                    HorizontalDivider()
                }
            }
            item {
                val total = shared.visuals.size + shared.docs + shared.links
                Row(Modifier.fillMaxWidth().clickable(enabled = !s.busy && total > 0) { close(); gallery() }.padding(top = 16.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("Media, links and docs", Modifier.weight(1f), style = webType.titleSmall.webLine(), color = subtle)
                    Text(if (total == 0) "None" else total.toString(), color = subtle, style = webType.bodyMedium.webLine())
                    if (total > 0) Glyph(R.drawable.ic_chevronright, size = 16)
                }
                if (shared.visuals.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    shared.visuals.take(12).forEach { entry ->
                        Box(Modifier.size(88.dp).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                            mediaThumbnail(model, chat, entry, thumbnails, autoPhotos && !chat.blocked, "", !s.busy,
                                { close(); model.fetchMedia(chat.id, entry.id) }, { close(); model.jumpTo(entry.id) })
                        }
                    }
                }
                HorizontalDivider()
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth().clickable(enabled = !s.busy) { close(); verify() }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Glyph(if (chat.encrypted) R.drawable.ic_lock else R.drawable.ic_shieldcheck,
                        color = if (chat.encrypted) emerald else subtle)
                    Column(Modifier.weight(1f)) {
                        Text("Encryption", style = webType.bodyLarge.webLine())
                        Text(if (chat.encrypted) "Messages are end-to-end encrypted. Tap to verify." else "Not encrypted yet. Tap to see why.",
                            style = webType.bodyMedium.webLine(), color = subtle)
                    }
                    Glyph(R.drawable.ic_chevronright)
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().clickable(enabled = !s.busy) { close(); model.stars() }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Glyph(R.drawable.ic_star)
                    Text("Starred messages", Modifier.weight(1f), style = webType.bodyLarge.webLine())
                    val starred = s.entries.count { it.starred }
                    if (starred > 0) Text(starred.toString(), color = subtle, style = webType.bodyMedium.webLine())
                    Glyph(R.drawable.ic_chevronright, size = 16)
                }
                HorizontalDivider()
                if (!chat.group) {
                    ContactNotifications(model, chat, !s.busy)
                    Row(Modifier.fillMaxWidth().clickable(enabled = !s.busy) { close(); timer() }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Glyph(R.drawable.ic_timer)
                        Column {
                            Text("Disappearing messages", style = webType.bodyLarge.webLine())
                            Text(timers[chat.timer] ?: "Off", color = subtle, style = webType.bodyMedium.webLine())
                        }
                    }
                    HorizontalDivider()
                }
            }
            if (person.groups.isNotEmpty()) item {
                val count = person.groups.size
                Text(if (count == 1) "1 group in common" else "$count groups in common",
                    Modifier.padding(vertical = 16.dp), style = webType.titleSmall.webLine(), color = subtle)
            }
            items(person.groups) { group ->
                val other = s.chats.find { it.group && it.id == group.id }
                Row(Modifier.fillMaxWidth().clickable(enabled = other != null && !s.busy) {
                    close()
                    if (other != null && other.id != chat.id) model.open(other)
                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(model, group.name, other?.avatar.orEmpty(), 44)
                    Text(group.name, Modifier.weight(1f).padding(start = 12.dp))
                    Glyph(R.drawable.ic_chevronright)
                }
            }
            if (!chat.group) item {
                HorizontalDivider()
                Text("Safety", Modifier.padding(top = 16.dp), style = webType.titleSmall.webLine(), color = subtle)
                Row(Modifier.fillMaxWidth().clickable(enabled = !s.busy) { close(); block() }.padding(vertical = 16.dp)) {
                    val ink = if (chat.blocked) LocalContentColor.current else MaterialTheme.colorScheme.error
                    Glyph(R.drawable.ic_ban, color = ink)
                    Text((if (chat.blocked) "Unblock " else "Block ") + person.name, Modifier.padding(start = 12.dp), color = ink)
                }
            }
        }
    }
}

@Composable
internal fun MessageInfo(chat: Chat, row: Entry, model: BlissModel, design: Int = 24, dim: Int = 30,
                         close: () -> Unit) = key(chat.id, row.id) {
    DetailSheet("Message info", model, close, { model.receiptDetails(it, chat, row) }, full = true) { info ->
        val palette = bubble(design % 6)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                // WhatsApp shows the message as it looks in the chat: its bubble on the chat's wallpaper.
                Box(Modifier.fillMaxWidth().heightIn(min = 140.dp).clip(RoundedCornerShape(12.dp))) {
                    Box(Modifier.matchParentSize()) { Paper(design / 6, Color(palette.wave), dim) }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 20.dp),
                        horizontalAlignment = if (row.own) Alignment.End else Alignment.Start) {
                        Surface(shape = bubbleShape(row.own, false), color = if (row.own) Color(palette.bg) else webCard,
                            contentColor = if (row.own) Color(palette.fg) else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.widthIn(max = 300.dp)) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                val muted = if (row.own) Color(palette.muted) else subtle
                                if (row.forwarded) Row(verticalAlignment = Alignment.CenterVertically) {
                                    Glyph(R.drawable.ic_forward, size = 12, color = muted)
                                    Text("Forwarded", Modifier.padding(start = 4.dp), style = webType.labelSmall.copy(
                                        fontStyle = androidx.compose.ui.text.font.FontStyle.Italic), color = muted)
                                }
                                val label = row.text.ifBlank {
                                    row.card?.title ?: row.media?.let { if (it.kind == "sticker") "Sticker" else if (it.kind == "gif") "GIF" else if (it.image) "📷 Photo" else if (it.video) "🎥 Video"
                                        else if (it.playable) "🎤 Voice message" else "📎 " + it.name } ?: "Message"
                                }
                                val time = chatTime(row.timestamp)
                                TimedMessage(androidx.compose.ui.text.AnnotatedString(label.take(600)),
                                    if (row.edited) "Edited  $time" else time, muted, if (row.own) row.status else "", Color(palette.read),
                                    listOfNotNull(R.drawable.ic_timer.takeIf { row.expires > 0 }, R.drawable.ic_pin.takeIf { row.pinned },
                                        R.drawable.star_filled.takeIf { row.starred }))
                            }
                        }
                    }
                }
            }
            if (chat.group) {
                val sections = listOf("Read by" to info.recipients.filter { it.read },
                    "Delivered to" to info.recipients.filter { it.delivered && !it.read },
                    "Waiting" to info.recipients.filterNot { it.delivered })
                sections.forEach { (label, people) ->
                    if (people.isNotEmpty()) {
                        item { Text("${label.uppercase()} · ${people.size}", color = subtle, style = webType.labelMedium) }
                        items(people) { person ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Avatar(model, person.name, person.avatar, 36)
                                Column(Modifier.padding(start = 12.dp)) {
                                    Text(person.name, style = webType.labelLarge)
                                    (if (person.read) person.readAt else person.deliveredAt)?.let {
                                        Text(localTime(it), color = subtle, style = webType.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (chat.self) item {
                ReceiptRow("Saved", true, info.sent, subtle, R.drawable.ic_check)
            } else info.recipients.firstOrNull()?.let { person ->
                item {
                    Column {
                        ReceiptRow("Read", person.read, person.readAt, Color(0xff53bdeb))
                        HorizontalDivider(color = edge)
                        ReceiptRow("Delivered", person.delivered, person.deliveredAt, subtle)
                    }
                }
            }
            item { Text(if (chat.self) "Saved to your private chat. Delivery and read receipts do not apply."
                else "If read receipts are turned off, a message shows as delivered.", color = subtle, style = webType.bodySmall) }
        }
    }
}

@Composable
/** WhatsApp's receipt row: the ticks, the label, and the time under it (a dash until it happens). */
private fun ReceiptRow(label: String, confirmed: Boolean, time: Long?, color: Color, icon: Int = R.drawable.ic_checkcheck) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, size = 20, color = if (confirmed) color else subtle)
        Column(Modifier.weight(1f)) {
            Text(label, style = webType.bodyLarge)
            Text(if (!confirmed) "—" else time?.let(::localTime) ?: "Yes", style = webType.bodyMedium, color = subtle)
        }
    }
}

@Composable
internal fun ForwardDialog(chat: Chat, selection: List<Entry>, s: Screen, model: BlissModel, close: (Boolean) -> Unit) {
    val original = remember { selection }
    var targetId by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var reviewing by remember { mutableStateOf<Chat?>(null) }
    val targets = s.chats.filter { it.canReceiveForward(chat) && it.name.contains(query.trim(), true) }
    val target = targets.find { it.id == targetId }
    val changed = !sameSelection(original, selection)
    reviewing?.let { group ->
        DetailSheet("Forward to group", model, { reviewing = null }, { it.members(group) }, full = true) { members ->
            val valid = target?.name == group.name && target.group && members.count { it.self } == 1 && !changed
            Text(group.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${members.size} members · ${original.size} selected")
            if (!valid) Text("Group or selection changed. Choose again.", color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton({ reviewing = null }) { Text("Back") }
                Button({
                    model.forward(original, group, members)
                    close(true)
                }, enabled = valid && !s.busy) { Text("Forward") }
            }
            LazyColumn {
                items(members, key = { it.id }) { member ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Avatar(model, member.name, member.avatar, 32)
                        Text(if (member.self) "You" else member.name, Modifier.weight(1f).padding(start = 12.dp))
                        if (member.admin) Text("Admin", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        return
    }
    // WhatsApp's "Forward to" page: full screen, chats with round checks, the picked names and a send button at the bottom.
    var picked by remember { mutableStateOf(listOf<String>()) }
    var searching by remember { mutableStateOf(false) }
    var limitHit by remember { mutableIntStateOf(0) }
    LaunchedEffect(limitHit) { if (limitHit > 0) { kotlinx.coroutines.delay(2_500); limitHit = 0 } }
    val view = androidx.compose.ui.platform.LocalView.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val raw = remember(view) { androidx.core.view.ViewCompat.getRootWindowInsets(view)
        ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    val bars = with(density) {
        maxOf(WindowInsets.statusBars.getTop(this), raw?.top ?: 0).toDp() to
            maxOf(WindowInsets.navigationBars.getBottom(this), raw?.bottom ?: 0).toDp()
    }
    val green = Color(0xff00a884)
    Dialog({ close(false) }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullScreenWindow()
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(top = bars.first)
                .height(60.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Tool(R.drawable.ic_arrowleft, "Back", true, 22, 48, MaterialTheme.colorScheme.onSurface) {
                    if (searching) { searching = false; query = "" } else close(false)
                }
                if (searching) androidx.compose.foundation.text.BasicTextField(query, { query = it }, Modifier.weight(1f).padding(start = 8.dp),
                    singleLine = true, textStyle = webType.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(green), decorationBox = { field ->
                        if (query.isEmpty()) Text("Search…", style = webType.bodyLarge, color = subtle)
                        field()
                    })
                else {
                    Text("Forward to…", Modifier.weight(1f).padding(start = 8.dp), style = webType.titleMedium)
                    Tool(R.drawable.ic_search, "Search", true, 20, 48, MaterialTheme.colorScheme.onSurface) { searching = true }
                }
            }
            if (changed) Text("Selection changed. Select messages again.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
            LazyColumn(Modifier.weight(1f)) {
                item {
                    Text("Recent chats", Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp),
                        style = webType.labelMedium, color = subtle)
                }
                if (targets.isEmpty()) item {
                    Text("No chats found", Modifier.padding(20.dp), style = webType.bodyMedium, color = subtle)
                }
                items(targets, key = { it.id }) { other ->
                    val chosen = other.id in picked
                    Row(Modifier.fillMaxWidth().clickable(enabled = !changed && !s.busy) {
                        if (other.group) { targetId = other.id; reviewing = other }
                        else picked = if (chosen) picked - other.id else if (picked.size < 5) picked + other.id else { limitHit++; picked }
                    }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            Avatar(model, other.name, other.avatar, 48)
                            if (chosen) Box(Modifier.align(Alignment.BottomEnd).size(20.dp)
                                .border(2.dp, MaterialTheme.colorScheme.background, CircleShape).background(green, CircleShape),
                                contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_check, size = 12, color = Color.White) }
                        }
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(if (other.self) "${other.name} (You)" else other.name, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, style = webType.bodyLarge)
                        }
                        Box(Modifier.size(22.dp).then(if (chosen) Modifier.background(green, CircleShape)
                            else Modifier.border(2.dp, subtle, CircleShape)), contentAlignment = Alignment.Center) {
                            if (chosen) Glyph(R.drawable.ic_check, size = 14, color = Color.White)
                        }
                    }
                }
            }
            // WhatsApp's limit notice, floating just above the send bar.
            androidx.compose.animation.AnimatedVisibility(limitHit > 0, Modifier.fillMaxWidth(),
                enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
                Text("You can only share with up to 5 chats", Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
                    .background(Color(0xff323739), RoundedCornerShape(8.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
                    color = Color.White, style = webType.bodyMedium)
            }
            androidx.compose.animation.AnimatedVisibility(picked.isNotEmpty(),
                enter = androidx.compose.animation.slideInVertically { it }, exit = androidx.compose.animation.slideOutVertically { it }) {
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                    .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 16.dp + bars.second),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(picked.mapNotNull { id -> s.chats.find { it.id == id }?.name }.joinToString(", "), Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = webType.bodyMedium)
                    Box(Modifier.size(52.dp).clip(CircleShape).background(green)
                        .clickable(enabled = !changed && !s.busy, onClickLabel = "Send") {
                            model.forwardAll(original, picked.mapNotNull { id -> s.chats.find { it.id == id } })
                            close(true)
                        }, contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_send, size = 22, color = Color.White) }
                }
            }
        }
    }
}

/** Inside a Dialog: lets its window cover the whole screen, behind the status and navigation bars, so pages pad themselves. */
@Composable
internal fun FullScreenWindow() {
    val window = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
    SideEffect {
        window?.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
        window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        window?.setDimAmount(0f)
    }
}

@Composable
internal fun QuotePreview(text: String, modifier: Modifier, author: String? = null) {
    Row(modifier.clip(RoundedCornerShape(if (author == null) 12.dp else 4.dp))
        .background(if (night) Color(0x66022c22) else Color(0xffecfdf5)).height(IntrinsicSize.Min)) {
        Spacer(Modifier.width(4.dp).fillMaxHeight().background(Color(0xff10b981)))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = if (author == null) 12.dp else 8.dp)) {
            if (author != null) Text(author, color = emerald, style = webType.labelMedium.webLine(), maxLines = 1,
                overflow = TextOverflow.Ellipsis)
            Text(text, style = webType.bodyMedium.webLine(), color = if (author == null) LocalContentColor.current else subtle,
                maxLines = if (author == null) 3 else 1, overflow = TextOverflow.Ellipsis)
        }
    }
}


@Composable
private fun SharedCounts(docs: Int, links: Int) {
    val style = webType.bodyMedium.webLine()
    androidx.compose.ui.layout.Layout(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 16.dp),
        content = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Glyph(R.drawable.ic_filetext, size = 16)
                Text("$docs docs", style = style, color = subtle)
                Spacer(Modifier.width(8.dp))
                Glyph(R.drawable.ic_link2, size = 16)
                Text("$links links", style = style, color = subtle)
            }
            Text("From loaded messages", style = style, color = subtle)
        }
    ) { children, constraints ->
        val loose = constraints.copy(minWidth = 0)
        val counts = children.first().measure(loose)
        val note = children.last().measure(loose)
        val wrap = counts.width + 16.dp.roundToPx() + note.width > constraints.maxWidth
        val top = if (wrap) counts.height + 8.dp.roundToPx() else 0
        layout(constraints.maxWidth, maxOf(counts.height, top + note.height)) {
            counts.placeRelative(0, 0)
            note.placeRelative(constraints.maxWidth - note.width, top)
        }
    }
}
