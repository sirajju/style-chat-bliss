package app.bliss.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import kotlinx.coroutines.*

internal fun homeChats(rows: List<Chat>, input: String, view: String): List<Chat> {
    val term = input.trim()
    return rows.filter { chat ->
        if (term.isNotEmpty()) chat.name.contains(term, true) || chat.preview.contains(term, true) ||
            chat.self && "message yourself you".contains(term, true)
        else when (view) {
            "Archived" -> chat.archived
            "Unread" -> !chat.archived && (chat.unread > 0 || chat.marked)
            "Groups" -> !chat.archived && chat.group
            else -> !chat.archived
        }
    }
}

internal fun chatCountText(count: Int, searching: Boolean) = when {
    searching -> if (count == 1) "1 match" else "$count matches"
    count == 0 -> "Welcome"
    count == 1 -> "1 chat"
    else -> "$count chats"
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ChatList(s: Screen, model: BlissModel) {
    val chatScroll = rememberLazyListState()
    var query by remember { mutableStateOf("") }
    var view by remember { mutableStateOf("") }
    var panel by remember { mutableStateOf("") }
    var managing by remember { mutableStateOf<String?>(null) }
    var options by remember { mutableStateOf<String?>(null) }
    var quick by remember { mutableStateOf(false) }
    var section by remember { mutableStateOf("") }
    var profile by remember(s.account?.id) { mutableStateOf(model.homeProfile) }
    LaunchedEffect(s.account?.id) {
        if (s.account != null) profile = withContext(Dispatchers.IO) { runCatching { model.homeProfile ?: model.loadHomeProfile() }.getOrNull() ?: profile }
    }
    if (panel.isNotEmpty()) DeliveryPanel(s, model, panel) { panel = "" }
    s.chats.find { it.id == managing }?.let { chat -> ChatControls(chat, model, true) { managing = null } }
    fun home() { section = "" }
    when (section) {
        "Search" -> { MessageSearch(s, model, query, ::home); return }
        "New" -> { NewChat(s, model, ::home); return }
        "Settings" -> {
            SettingsHome(s, model, profile, ::home) {
                when (it) {
                    "Outbox" -> panel = "outbox"
                    "Unread", "Groups" -> { view = it; query = ""; home() }
                    else -> section = it
                }
            }
            return
        }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(s.chats) {
        while (true) {
            now = System.currentTimeMillis() / 1000
            val end = s.chats.map { it.mutedUntil }.filter { it > now }.minOrNull() ?: break
            delay((end - now) * 1000)
        }
    }
    val drafts by model.draftState.collectAsStateWithLifecycle()
    val pending by model.localTexts.collectAsStateWithLifecycle()
    val archived = s.chats.filter { it.archived }
    val visible = homeChats(s.chats.map { it.namedFor(s.account) }, query, view)
    val searching = query.isNotBlank()
    val enabled = !s.busy && s.account != null
    BackHandler(query.isNotEmpty() || view.isNotEmpty()) { if (query.isNotEmpty()) query = "" else view = "" }
    if (quick) QuickSwitch(s, model) { quick = false }
    Column(Modifier.fillMaxSize().background(sidebar)) {
        // WhatsApp's chat list: the app name with a menu, a rounded search bar and filter chips.
        val tab = when (s.page) { Page.Updates -> "updates"; Page.Calls -> "calls"; else -> "chats" }
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(when (tab) { "updates" -> "Updates"; "calls" -> "Calls"; else -> "Bliss" }, Modifier.weight(1f),
                style = webText(24, 32, FontWeight.Bold), color = if (tab == "chats") teal else MaterialTheme.colorScheme.onSurface)
            Box {
                var menu by remember { mutableStateOf(false) }
                Tool(R.drawable.ic_ellipsisvertical, "More options", !s.busy, 20, 44, MaterialTheme.colorScheme.onSurface) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("New chat") }, { menu = false; section = "New" }, enabled = enabled)
                    DropdownMenuItem({ Text("Starred messages") }, { menu = false; model.stars() }, enabled = enabled)
                    DropdownMenuItem({ Text("Reminders") }, { menu = false; panel = "reminders" }, enabled = enabled)
                    DropdownMenuItem({ Text("Switch conversation") }, { menu = false; quick = true }, enabled = enabled)
                    DropdownMenuItem({ Text("Settings") }, { menu = false; section = "Settings" }, enabled = !s.busy)
                }
            }
        }
        if (tab == "chats") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(46.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(23.dp)).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Glyph(R.drawable.ic_search, size = 18, color = subtle)
                androidx.compose.foundation.text.BasicTextField(query, { query = it }, Modifier.weight(1f).padding(start = 12.dp),
                    singleLine = true, textStyle = webType.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(teal), decorationBox = { field ->
                        if (query.isEmpty()) Text("Search", style = webType.bodyLarge, color = subtle)
                        field()
                    })
                if (query.isNotEmpty()) Tool(R.drawable.ic_x, "Clear search", true, 16, 32, subtle) { query = "" }
            }
            if (!searching) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val unreadCount = s.chats.count { !it.archived && (it.unread > 0 || it.marked) }
                listOf("" to "All", "Unread" to (if (unreadCount > 0) "Unread $unreadCount" else "Unread"), "Groups" to "Groups").forEach { (id, label) ->
                    val on = view == id
                    Text(label, Modifier.clip(RoundedCornerShape(18.dp))
                        .background(if (on) teal.copy(alpha = .22f) else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable { view = id }.padding(horizontal = 14.dp, vertical = 7.dp),
                        style = webType.labelLarge, color = if (on) teal else subtle)
                }
            }
        }
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (tab == "calls") CallsScreen(s, model, inline = true)
            else if (tab == "updates") UpdatesScreen(s, model, inline = true)
            else LazyColumn(Modifier.fillMaxSize(), state = chatScroll, contentPadding = PaddingValues(8.dp,8.dp,8.dp,96.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (s.account == null) item { TextButton(model::refresh, enabled = !s.busy) { Text("Retry loading chats") } }
                if (searching) item { TextButton({ section = "Search" }, enabled = enabled) { Text("Search messages") } }
                else if (view == "Archived") item {
                    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Tool(R.drawable.ic_arrowleft, "Back to conversations", size = 16, box = 36) { view = "" }
                        Column {
                            Text(view, style = webType.titleSmall)
                            if (view == "Archived") Text("Archived chats stay here when new messages arrive and don't notify you.",
                                style = webType.bodySmall, color = subtle)
                        }
                    }
                } else if (archived.isNotEmpty()) item {
                    Row(Modifier.fillMaxWidth().clickable { view = "Archived" }.padding(12.dp,10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_archive, color = teal) }
                        Text("Archived", Modifier.weight(1f), style = webType.titleSmall)
                        val unread = archived.count { it.unread > 0 || it.marked }
                        Text((unread.takeIf { it != 0 } ?: archived.size).toString(), style = webType.labelMedium, color = if (unread > 0) teal else subtle)
                    }
                }
                if (visible.isEmpty() && s.account != null) item {
                    EmptyChats(query, view, archived.isNotEmpty(), { query = "" }) { section = "New" }
                }
                items(visible, key = { it.id }) { chat ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).combinedClickable(enabled = enabled,
                        onClick = { model.open(chat) }, onLongClickLabel = "Manage chat", onLongClick = { options = chat.id })
                        .padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        PresenceAvatar(model, chat, sidebar)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(Modifier.heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(chat.name, Modifier.weight(1f, false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = webText(15,22,FontWeight.Bold).webLine())
                                    if (chat.self) SelfBadge()
                                }
                                if (chat.timestamp > 0) Text(chatTime(chat.timestamp), color = if ((chat.marked || chat.unread > 0) && !chat.muted(now)) teal else subtle, style = webText(13,19))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val draft = drafts[chat.id]?.takeIf { it.text.isNotBlank() || it.file != null || it.card != null || it.reply != null }
                                val local = pending.lastOrNull { it.chat == chat.id }
                                if (local != null && draft == null) Glyph(if (local.failure == null) R.drawable.ic_clock else R.drawable.ic_x,
                                    if (local.failure == null) "Sending" else "Not sent", 14, subtle)
                                // The server can't read encrypted previews; show the newest readable copy saved on this phone.
                                val readable by produceState(model.cachedPreview(chat), chat.id, chat.timestamp, chat.preview) {
                                    value = if (chat.preview != "Encrypted message") null
                                        else withContext(Dispatchers.IO) { model.readablePreview(chat) }
                                }
                                val preview = if (draft == null) local?.draft?.text ?: (readable ?: chat.preview).ifBlank { if (chat.self) "Private notes and files" else "" }
                                    else draft.text.ifBlank { draft.card?.title ?: draft.file?.name ?: "Reply" }
                                Text(buildAnnotatedString {
                                    if (draft == null) append(preview) else {
                                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("Draft · ") }
                                        append(preview)
                                    }
                                }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = webType.bodyMedium,
                                    color = if (night) subtle else Color(0xff4b5563))
                                if (chat.muted(now)) Glyph(R.drawable.ic_belloff, "Muted", 14)
                                if (chat.pinned) Box(Modifier.rotate(45f)) { Glyph(R.drawable.ic_pin, "Pinned", 14) }
                                val marker = if (chat.muted(now)) subtle else Color(0xff00a884)
                                if (chat.unread > 0) Text(if (chat.unread > 99) "99+" else chat.unread.toString(), Modifier.background(marker, CircleShape).padding(8.dp,2.dp),
                                    color = Color.White, style = webText(12,16,FontWeight.Bold))
                                else if (chat.marked) Box(Modifier.size(12.dp).background(marker, CircleShape))
                                // Long-press opens the options, like WhatsApp; the menu anchors here.
                                Box { if (options == chat.id) ChatOptions(chat, now, model, { options = null }) { managing = chat.id } }
                            }
                        }
                    }
                }
            }
            if (enabled && tab == "chats") FloatingActionButton({ section = "New" }, Modifier.align(Alignment.BottomEnd).padding(16.dp).size(56.dp),
                shape = RoundedCornerShape(16.dp), containerColor = Color(0xff00a884)) {
                Glyph(R.drawable.ic_messagesquareplus, "New chat", 24, Color.White)
            }
        }
        HomeTabs(tab, !s.busy && s.account != null, s.chats.count { !it.archived && it.unread > 0 }) { next ->
            when (next) {
                "chats" -> model.navigate(Page.Chats)
                "updates" -> model.navigate(Page.Updates)
                "calls" -> model.calls()
            }
        }
    }
}

/** WhatsApp's bottom navigation: Chats, Updates and Calls, with an unread count on Chats. */
@Composable
internal fun HomeTabs(current: String, enabled: Boolean, unread: Int, pick: (String) -> Unit) {
    HorizontalDivider(color = edge)
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).navigationBarsPadding().padding(vertical = 8.dp)) {
        listOf(Triple("chats", "Chats", R.drawable.ic_messagesquareplus), Triple("updates", "Updates", R.drawable.ic_circledashed),
            Triple("calls", "Calls", R.drawable.ic_phone)).forEach { (id, label, icon) ->
            val on = id == current
            Column(Modifier.weight(1f).clickable(enabled = enabled && !on, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = null) { pick(id) }, horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.Center) {
                    Box(Modifier.size(64.dp, 32.dp).background(if (on) teal.copy(alpha = .22f) else Color.Transparent, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center) { Glyph(icon, label, 22, if (on) MaterialTheme.colorScheme.onSurface else subtle) }
                    if (id == "chats" && unread > 0) Text(if (unread > 99) "99+" else unread.toString(),
                        Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-2).dp).background(Color(0xff00a884), CircleShape)
                            .padding(horizontal = 5.dp), color = Color.White, style = webText(11, 15, FontWeight.Bold))
                }
                Text(label, Modifier.padding(top = 4.dp), style = webType.labelMedium,
                    color = if (on) MaterialTheme.colorScheme.onSurface else subtle, fontWeight = if (on) FontWeight.Bold else null)
            }
        }
    }
}

@Composable
private fun ChatOptions(chat: Chat, now: Long, model: BlissModel, close: () -> Unit, manage: () -> Unit) {
    var durations by remember { mutableStateOf(false) }
    fun update(key: String, value: Any) {
        close()
        model.chatPreference(chat, key, value)
    }
    DropdownMenu(true, close, Modifier.width(256.dp), shape = RoundedCornerShape(12.dp), containerColor = webCard) {
        if (durations) {
            listOf(28800L to "8 hours", 604800L to "1 week", -1L to "Always").forEach { (seconds, label) ->
                DropdownMenuItem({ Text(label) }, { update("mute", seconds) })
            }
        } else {
            val muted = chat.muted(now)
            if (!chat.self) DropdownMenuItem({ Text(if (muted) "Unmute notifications" else "Mute notifications") },
                { if (muted) update("mute", 0L) else durations = true },
                leadingIcon = { Glyph(if (muted) R.drawable.ic_bell else R.drawable.ic_belloff, size = 16) })
            DropdownMenuItem({ Text(if (chat.archived) "Unarchive chat" else "Archive chat") },
                { update("archived", !chat.archived) },
                leadingIcon = { Glyph(if (chat.archived) R.drawable.ic_archiverestore else R.drawable.ic_archive, size = 16) })
            DropdownMenuItem({ Text(if (chat.pinned) "Unpin chat" else "Pin chat") },
                { update("pinned", !chat.pinned) },
                leadingIcon = { Glyph(if (chat.pinned) R.drawable.ic_pinoff else R.drawable.ic_pin, size = 16) })
            // Server preferences only clear a manual mark. Opening a conversation handles actual receipts.
            if (chat.marked || chat.unread == 0) DropdownMenuItem(
                { Text(if (chat.marked) "Clear unread mark" else "Mark as unread") },
                { update("unread", !chat.marked) },
                leadingIcon = { Glyph(if (chat.marked) R.drawable.ic_mailopen else R.drawable.ic_mailcheck, size = 16) })
            DropdownMenuItem({ Text("Manage chat") }, { close(); manage() },
                leadingIcon = { Glyph(R.drawable.ic_settings, size = 16) })
        }
    }
}

@Composable
internal fun SelfBadge() {
    Text("YOU", Modifier.background(selectedBg, RoundedCornerShape(4.dp)).padding(4.dp,1.dp),
        color = selectedInk, style = webText(10,14,FontWeight.SemiBold))
}

@Composable
private fun EmptyChats(query: String, view: String, archived: Boolean, clear: () -> Unit, create: () -> Unit) {
    val empty = query.isBlank() && !archived && view.isEmpty()
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.padding(horizontal = 8.dp, vertical = if (empty) 16.dp else 48.dp).fillMaxWidth()
        .then(if (empty) Modifier.background(Brush.linearGradient(if (night) listOf(Color(0xff082a25),Color(0xff0a2022))
            else listOf(Color(0xffecfdf5),Color(0xfff0fdfa))), shape).border(1.dp, emerald.copy(alpha = .25f), shape) else Modifier)
        .padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(if (empty) 48.dp else 56.dp).background(if (empty) Color(0xff059669) else MaterialTheme.colorScheme.surfaceVariant,
            if (empty) shape else CircleShape), contentAlignment = Alignment.Center) {
            Glyph(if (empty) R.drawable.ic_messagesquareplus else if (query.isNotBlank()) R.drawable.ic_searchx else R.drawable.ic_archive,
                size = if (empty) 24 else 28, color = if (empty) Color.White else subtle)
        }
        Text(when { empty -> "No chats yet"; query.isNotBlank() -> "No chats match “$query”"
            view.isNotEmpty() -> "No matching chats"; else -> "All your chats are archived" },
            Modifier.padding(top = 12.dp), style = webType.titleMedium, textAlign = TextAlign.Center)
        Text(when { empty -> "Find a friend by the email they signed up with and say hello."
            query.isNotBlank() -> "Search looks at names and the latest message in each chat."
            else -> "Open another conversation or start a new chat." },
            Modifier.padding(top = 6.dp), textAlign = TextAlign.Center, color = subtle, style = webType.bodyMedium)
        if (empty) Button(create, Modifier.fillMaxWidth().padding(top = 16.dp), shape = RoundedCornerShape(6.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xff059669), contentColor = Color.White)) { Text("Find a friend") }
        else if (query.isNotBlank()) OutlinedButton(clear) { Text("Clear search") }
    }
}

@Composable
internal fun QuickSwitch(s: Screen, model: BlissModel, close: () -> Unit) {
    var text by remember { mutableStateOf("") }
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 448.dp).fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Switch conversation", Modifier.weight(1f), style = webType.titleLarge)
                    Tool(R.drawable.ic_x, "Close") { close() }
                }
                Text("Find a chat by name. Your drafts stay in their conversations.", color = subtle, style = webType.bodyMedium)
                WebInput(text, "Search chats", Modifier.fillMaxWidth(), icon = R.drawable.ic_search) { text = it }
                val rows = s.chats.map { it.namedFor(s.account) }.filter { it.name.contains(text.trim(), true) }
                if (rows.isEmpty()) Text("No matches", color = subtle)
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(rows, key = { it.id }) { chat ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = !s.busy) { close(); model.open(chat) }.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Avatar(model, chat.name, chat.avatar, 40)
                            Text(chat.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (chat.self) SelfBadge()
                            if (chat.archived) Glyph(R.drawable.ic_archive, "Archived", 16)
                            if (chat.pinned) Glyph(R.drawable.ic_pin, "Pinned", 16)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NewChat(s: Screen, model: BlissModel, back: () -> Unit) {
    var email by remember { mutableStateOf("") }
    var create by remember { mutableStateOf(false) }
    val enabled = !s.busy && s.account != null
    if (create) NewGroup(s, model) { create = false }
    BackHandler { back() }
    Row(Modifier.fillMaxWidth().background(actionBrush).padding(16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tool(R.drawable.ic_arrowleft, "Back", !s.busy, color = Color.White, click = back)
        Text("New Chat", style = webType.titleLarge, color = Color.White)
    }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(16.dp).fillMaxWidth().clickable(enabled = enabled) { model.startChat(null) }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(48.dp).background(selectedBg, CircleShape), contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ic_notebookpen, size = 24, color = selectedInk)
            }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(s.account?.name.orEmpty().ifBlank { "Message yourself" }, Modifier.weight(1f, false), maxLines = 1, overflow = TextOverflow.Ellipsis, style = webType.titleMedium)
                    SelfBadge()
                }
                Text("Private notes and files", color = subtle, style = webType.bodyMedium)
            }
        }
        HorizontalDivider()
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Start a chat", style = webType.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WebInput(email, "Their email address", Modifier.weight(1f), enabled, KeyboardType.Email, icon = R.drawable.ic_mail) { email = it }
                Button({ model.startChat(email.trim()) }, Modifier.height(44.dp), enabled = enabled && email.isNotBlank(),
                    shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xff059669))) { Text("Chat") }
            }
            Text("Use the email they signed up to Bliss with. They'll see your name and photo.", color = subtle, style = webType.bodySmall)
        }
        HorizontalDivider()
        Row(Modifier.padding(16.dp).fillMaxWidth().clickable(enabled = enabled) { create = true }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(48.dp).background(Color(0xff10b981), CircleShape), contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ic_users, size = 24, color = Color.White)
            }
            Text("New Group", fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun SettingsHome(s: Screen, model: BlissModel, profile: Profile?, back: () -> Unit, section: (String) -> Unit) {
    BackHandler { back() }
    PanelTitle("Settings", back, !s.busy)
    val enabled = !s.busy && s.account != null
    val mode by model.theme.collectAsStateWithLifecycle()
    var theme by remember { mutableStateOf(false) }
    if (theme) AlertDialog(onDismissRequest = { theme = false }, title = { Text("Theme") }, text = {
        Column {
            ThemeMode.entries.forEach { option ->
                Row(Modifier.fillMaxWidth().clickable { model.setTheme(option) }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(option == mode, { model.setTheme(option) })
                    Text(option.name)
                }
            }
        }
    }, confirmButton = { TextButton({ theme = false }) { Text("Done") } })
    // WhatsApp's settings: your profile on top, then plain rows that open their own pages.
    var sub by remember { mutableStateOf("") }
    if (sub.isNotEmpty()) {
        BackHandler { sub = "" }
        val title = mapOf("account" to "Account", "chats" to "Chats", "storage" to "Storage and data", "lists" to "Lists")[sub].orEmpty()
        val top = with(androidx.compose.ui.platform.LocalDensity.current) { WindowInsets.statusBars.getTop(this).toDp() }
        Dialog({ sub = "" }, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            FullScreenWindow()
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = top)) {
                PanelTitle(title, { sub = "" }, true)
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    fun go(action: () -> Unit) { sub = ""; action() }
                    when (sub) {
                        "account" -> {
                            SettingLink(R.drawable.ic_user, "Profile", "Name, about, photo, phone number", enabled) { go(model::profile) }
                            SettingLink(R.drawable.ic_shieldcheck, "Linked devices", "Phones and computers that can read your messages", enabled) { go(model::preferences) }
                            SettingLink(R.drawable.ic_server, "Server", s.server, !s.busy) { go(model::refresh) }
                            SettingLink(R.drawable.ic_logout, "Sign out", "Sign out of Bliss on this phone", !s.busy) { go { model.leave(false) } }
                        }
                        "chats" -> {
                            SettingLink(R.drawable.ic_palette, "Theme", mode.name, enabled) { theme = true }
                            SettingLink(R.drawable.ic_search, "Search messages", "Search messages saved on this phone", enabled) { go { section("Search") } }
                            SettingLink(R.drawable.ic_filearchive, "Chat backup", "Export or import a Bliss ZIP", enabled) { go(model::backup) }
                            SettingLink(R.drawable.ic_phone, "Call history", "Recent audio and video calls", enabled) { go(model::calls) }
                            SettingLink(R.drawable.ic_circledashed, "Status updates", "Share for 24 hours", enabled) { go { model.navigate(Page.Updates) } }
                        }
                        "storage" -> {
                            SettingLink(R.drawable.ic_archive, "Offline history", "Read conversations saved on this phone", enabled) { go(model::offlineHistory) }
                            SettingLink(R.drawable.ic_send, "Outbox", "Messages waiting to send", enabled) { go { section("Outbox") } }
                        }
                        "lists" -> {
                            SettingLink(R.drawable.ic_mail, "Unread", "Chats with unread messages", enabled) { go { section("Unread") } }
                            SettingLink(R.drawable.ic_users, "Groups", "Group conversations", enabled) { go { section("Groups") } }
                        }
                    }
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().clickable(enabled = enabled) { model.profile() }.padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            val name = profile?.name ?: s.account?.name.orEmpty()
            Avatar(model, name, profile?.avatar.orEmpty(), 64)
            Column(Modifier.weight(1f)) {
                Text(name, style = webText(20, 28, FontWeight.Medium).webLine(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(profile?.about?.takeIf { it.isNotBlank() } ?: "Hey there! I am using Bliss.", Modifier.padding(top = 2.dp),
                    style = webType.bodyMedium.webLine(), color = subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        HorizontalDivider(color = edge)
        Spacer(Modifier.height(6.dp))
        SettingLink(R.drawable.ic_user, "Account", "Profile, linked devices, sign out", enabled) { sub = "account" }
        SettingLink(R.drawable.ic_lock, "Privacy", "Blocked contacts, read receipts, app lock", enabled, model::preferences)
        SettingLink(R.drawable.ic_messagesquareplus, "Chats", "Theme, backup, call history", enabled) { sub = "chats" }
        SettingLink(R.drawable.ic_bell, "Notifications", "Message and call alerts", enabled) { model.notifications() }
        SettingLink(R.drawable.ic_harddrive, "Storage and data", "Offline history, outbox", enabled) { sub = "storage" }
        SettingLink(R.drawable.ic_alignleft, "Lists", "Unread chats and groups", enabled) { sub = "lists" }
        Text("Connected to ${s.server.removePrefix("https://").removeSuffix("/")}", Modifier.fillMaxWidth().padding(24.dp),
            style = webType.bodySmall, color = subtle, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

@Composable
private fun SettingsHeading(label: String) {
    HorizontalDivider(Modifier.padding(bottom = 16.dp), color = edge)
    Text(label, Modifier.padding(start = 16.dp, bottom = 12.dp), color = subtle, style = webType.titleSmall.webLine())
}

@Composable
private fun SettingLink(icon: Int, label: String, detail: String, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, size = 22, color = subtle)
        Column(Modifier.weight(1f).padding(start = 24.dp)) {
            Text(label, style = webType.bodyLarge)
            Text(detail, style = webType.bodyMedium, color = subtle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun PresenceAvatar(model: BlissModel, chat: Chat, background: Color, connected: Boolean? = null) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var online by remember(chat.id, chat.blocked) { mutableStateOf(false) }
    if (connected == null && !chat.self && !chat.group && !chat.blocked) {
        LaunchedEffect(chat.id, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    delay(500) // Avoid requests for rows scrolled past quickly.
                    while (isActive) {
                        online = withContext(Dispatchers.IO) {
                            runCatching { model.callApi().connected(chat) }.getOrNull() == true
                        }
                        delay(30000)
                    }
                } finally { online = false }
            }
        }
    }
    Box {
        Avatar(model, chat.name, chat.avatar, 44)
        if ((connected ?: online) && !chat.blocked && !chat.group && !chat.self)
            Box(Modifier.align(Alignment.BottomEnd).offset(if (connected == null) 2.dp else 4.dp, if (connected == null) 2.dp else 4.dp)
                .size(if (connected == null) 14.dp else 12.dp)
                .background(Color(0xff22c55e), CircleShape).border(2.dp, background, CircleShape))
    }
}

@Composable
private fun StatusShortcut(model: BlissModel, enabled: Boolean) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var count by remember { mutableIntStateOf(0) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                count = withContext(Dispatchers.IO) {
                    runCatching {
                        val now = System.currentTimeMillis() / 1000
                        activePeerCount(model.callApi().statuses(), now)
                    }.getOrDefault(0)
                }
                delay(30000)
            }
        }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(12.dp))
        .clickable(enabled = enabled) { model.navigate(Page.Updates) }.padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            Glyph(R.drawable.ic_circledashed, size = 24, color = if (count > 0) teal else subtle)
            if (count > 0) Box(Modifier.align(Alignment.TopEnd).size(10.dp).background(teal, CircleShape))
        }
        Text("Status updates", Modifier.weight(1f).padding(start = 2.dp), style = webType.bodyMedium, color = LocalContentColor.current.copy(alpha = .8f))
        if (count > 0) Text("$count active", Modifier.background(selectedBg, CircleShape).padding(8.dp,2.dp),
            style = webType.labelMedium, color = selectedInk)
    }
}


@Composable
private fun QuickPreference(model: BlissModel, enabled: Boolean, field: String, title: String, description: String) {
    // Start from the last known value so the switch doesn't flip when the server answers.
    val store = LocalContext.current.getSharedPreferences("bliss-quick-settings", android.content.Context.MODE_PRIVATE)
    val storeKey = (model.screen.value.account?.id ?: "") + ":" + field
    var value by remember { mutableStateOf(if (store.contains(storeKey)) store.getBoolean(storeKey, false) else null) }
    var failed by remember { mutableStateOf(false) }
    var request by remember { mutableIntStateOf(0) }
    var pending by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(request) {
        failed = false
        val change = pending
        try {
            val service = model.callApi()
            value = withContext(Dispatchers.IO) {
                model.quickPreference(service, field, change)
            }.also { store.edit().putBoolean(storeKey, it).apply() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
            if (!store.contains(storeKey)) value = null
        } finally {
            pending = null
        }
    }
    val checked = pending ?: (value == true)
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = edge)
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)
        .then(if (value == null) Modifier else Modifier.toggleable(checked, enabled && pending == null, Role.Switch) {
            pending = it
            request++
        }).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = webType.bodyLarge.webLine())
            Text(description, style = webType.bodyMedium.webLine(), color = subtle)
        }
        when {
            failed -> TextButton({ request++ }) { Text("Retry") }
            value == null -> Text("Loading…", color = subtle)
            else -> Box(Modifier.size(44.dp, 24.dp).background(
                if (checked) teal else Color(0xff657d7b), CircleShape).padding(2.dp),
                contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart) {
                Box(Modifier.size(20.dp).background(MaterialTheme.colorScheme.surface, CircleShape))
            }
        }
    }
}
