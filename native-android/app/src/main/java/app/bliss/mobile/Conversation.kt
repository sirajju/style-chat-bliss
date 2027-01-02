package app.bliss.mobile

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.collectLatest
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bliss.prototype.design.BlissTokens
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

@Composable
private fun SecurityDialog(sec: Security, self: Boolean, members: List<Member>, model: BlissModel, close: () -> Unit) {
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
                        Text(if (members.isNotEmpty()) "To be sure nobody is in between, check these members and compare the safety number with them.\n" + members.joinToString { it.name } else if (self) "Only your account’s devices can receive these notes." else
                            "To be sure nobody is in between, compare this number with your contact in person or on a call. It changes when one of you gets a new phone, reinstalls Bliss or links a browser.")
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
                else -> Unit
            }
        },
        dismissButton = { TextButton(close) { Text("Close") } })
}

@Composable
internal fun History(s: Screen, model: BlissModel) {
    val bars = remember { ChatBars() }
    ChatStack(bars, bottom = false) { ChatPage(s, model, bars) }
}

/** The chat: its messages fill the page, and the header and message box float over them like the home bar. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatPage(s: Screen, model: BlissModel, bars: ChatBars) {
    val chat = checkNotNull(s.selected).namedFor(s.account)
    val colors = MaterialTheme.colorScheme
    val sec = s.security
    val drafts by model.draftState.collectAsStateWithLifecycle()
    val draft = drafts[chat.id] ?: Draft()
    val sendingMedia by model.sendingMedia.collectAsStateWithLifecycle()
    // The attachments uploading now, separate from the editable composer draft above.
    val uploading by model.uploads.collectAsStateWithLifecycle()
    val uploads = uploading.filter { it.job.chat == chat.id }
    val pending by model.localTexts.collectAsStateWithLifecycle()
    val local = remember(pending, chat.id, s.bubbleKeys) {
        pending.filter { it.chat == chat.id && it.id !in s.bubbleKeys.values }.asReversed()
    }
    val appearance = LocalContext.current.getSharedPreferences("appearance", 0)
    val appearanceKey = remember(s.server, s.account?.id, chat.id) { "${s.server}|${s.account?.id}|${chat.id}".digest() }
    // This chat's own choice, or -1: then the app's style decides, which is a plain canvas in Classic.
    var chosen by remember(appearanceKey) { mutableIntStateOf(appearance.getInt(appearanceKey, -1)) }
    // A style shared in this chat comes first, until one's own is picked after it.
    var ownRev by remember(appearanceKey) { mutableLongStateOf(appearance.getLong("rev.$appearanceKey", 0)) }
    val shared = sharedDesign(chat, ownRev)
    val design = (shared ?: if (chosen < 0) usualDesign() else chosen).coerceIn(0, maxDesign)
    var dim by remember(appearanceKey) { mutableIntStateOf(appearance.getInt("dim.$appearanceKey", 30).coerceIn(0, 80)) }
    val palette = bubble(design % 6)
    var autoPhotos by remember(appearanceKey) {
        mutableStateOf(appearance.getBoolean("photos.$appearanceKey", true))
    }
    val thumbnails = remember(appearanceKey) { model.thumbnails(chat.id) }
    val currentEntries by rememberUpdatedState(s.entries)
    DisposableEffect(thumbnails) {
        onDispose {
            thumbnails.snapshot().keys.forEach { id ->
                if (currentEntries.none { it.id == id && it.cacheable }) thumbnails.remove(id)
            }
        }
    }
    var customizing by remember { mutableStateOf(false) }
    var fxOpen by remember { mutableStateOf(false) }
    var effect by remember { mutableStateOf<PlaybackEffect?>(null) }
    val played = remember(chat.id) { mutableSetOf<String>() }
    val context = LocalContext.current
    var expressionTab by remember { mutableIntStateOf(0) }
    var expressions by remember { mutableStateOf(false) }
    // The message an emoji is being looked for, to react with.
    /** Opened to record a voice message. */
    var speaking by remember(chat.id) { mutableStateOf(false) }
    var placing by remember(chat.id) { mutableStateOf(false) }
    var reacting by remember(chat.id) { mutableStateOf<String?>(null) }
    var editing by remember(chat.id) { mutableStateOf<Entry?>(null) }
    var stash by remember(chat.id) { mutableStateOf<Draft?>(null) }
    fun finishEdit(save: Boolean, text: String = "") {
        val original = editing ?: return
        editing = null
        model.editDraft(stash?.text.orEmpty(), stash?.reply)
        stash = null
        if (save && validEdit(text) && text.trim() != original.text) model.changeMessage(chat, original, "edit", text)
    }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val imeBottom = WindowInsets.ime.getBottom(density)
    val navBottom = WindowInsets.navigationBars.getBottom(density)
    // The panel takes the keyboard's place at the keyboard's full height. Keep the tallest height seen in
    // this orientation: frames of the keyboard's open and close animations must not shrink it.
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val landscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    // Leave the conversation visible: at most 45% of the screen (36% in landscape).
    val panelCap = (configuration.screenHeightDp * (if (landscape) .36f else .45f)).dp
    var keyboardPeak by remember(landscape) { mutableIntStateOf(0) }
    var panelHeight by remember(landscape) { mutableStateOf(minOf(300.dp, panelCap)) }
    val keyboardOpen = imeBottom - navBottom
    if (keyboardOpen > 200 && keyboardOpen > keyboardPeak) {
        keyboardPeak = keyboardOpen
        panelHeight = minOf(with(density) { keyboardOpen.toDp() }, panelCap)
    }
    // Typing (keyboard opened by tapping the box) closes the panel, like WhatsApp. The panel's own
    // search box (GIFs, stickers) opens the keyboard too; that keeps the panel.
    var composerFocused by remember { mutableStateOf(false) }
    LaunchedEffect(imeBottom > 0, composerFocused) { if (imeBottom > 0 && composerFocused) { expressions = false; reacting = null } }
    var viewing by remember(chat.id) { mutableStateOf<Entry?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.attach(chat.id, uri)
    }
    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) model.attachMedia(chat.id, uris, append = false)
    }
    // The system photo picker, like WhatsApp's gallery: up to 30 photos and videos at once.
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        if (uris.isNotEmpty()) model.attachMedia(chat.id, uris, append = false)
    }
    val oncePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.attach(chat.id, uri, viewOnce = true)
    }
    var attaching by remember { mutableStateOf(false) }
    var cardPicker by remember(chat.id) { mutableStateOf("") }
    val stage: (MessageCard) -> Unit = {
        model.stageCard(chat.id, it)
        cardPicker = ""
    }
    when (cardPicker) {
        "contact" -> ContactPicker(s, model, { cardPicker = "" }, stage)
        "location" -> LocationPicker({ cardPicker = "" }, stage)
        "event" -> EventPicker({ cardPicker = "" }, stage)
    }
    val camera = rememberCameraAction(chat, model)
    var saving by rememberSaveable(chat.id) { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val id = saving
        saving = null
        if (uri != null && id != null) model.fetchMedia(chat.id, id, uri)
    }
    var savingText by rememberSaveable(chat.id) { mutableStateOf<String?>(null) }
    val saveText = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val id = savingText
        savingText = null
        if (uri != null && id != null) model.saveMessageText(chat.id, id, uri)
    }
    var review by remember(chat.id, sec?.fingerprint) { mutableStateOf(false) }
    var selected by remember(chat.id) { mutableStateOf(setOf<String>()) }
    var action by remember(chat.id) { mutableStateOf("") }
    var through by remember(chat.id) { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    val entries = remember(s.entries, now) { s.entries.filter { it.expires == 0L || it.expires > now } }
    val byId = remember(entries) { entries.associateBy { it.id } }
    // A voice note playing inline is not a preview: the chat stays fully usable, as in WhatsApp.
    val viewer = s.preview?.takeUnless { p -> p.bitmap == null && byId[p.id]?.media?.let { it.playable && !it.video } == true }
    val byBubble = remember(entries, s.bubbleKeys) {
        if (s.bubbleKeys.isEmpty()) byId else entries.associateBy { s.bubbleKeys[it.id] ?: it.id }
    }
    LaunchedEffect(thumbnails, byId, s.opening) {
        if (s.opening) return@LaunchedEffect
        thumbnails.snapshot().keys.forEach { id ->
            if (byId[id]?.category !in listOf("Photos", "Videos")) thumbnails.remove(id)
        }
    }
    val expiry = remember(entries) { entries.asSequence().map { it.expires }.filter { it > 0 }.minOrNull() }
    LaunchedEffect(expiry) {
        if (expiry != null) {
            delay((expiry * 1000 - System.currentTimeMillis()).coerceAtLeast(1))
            now = System.currentTimeMillis() / 1000
        }
    }
    var search by remember(chat.id) { mutableStateOf<String?>(null) }
    var filter by remember(chat.id) { mutableStateOf("") }
    val canSchedule by model.scheduledEnabled.collectAsStateWithLifecycle()
    val canQueue by model.outboxEnabled.collectAsStateWithLifecycle()
    val reminders by model.reminders.collectAsStateWithLifecycle()
    var planner by remember(chat.id) { mutableStateOf("") }
    val photo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.groupPhoto(chat, uri)
    }
    val admin = s.members.any { it.self && it.admin }
    var contact by remember(chat.id) { mutableStateOf<String?>(null) }
    var groupInfo by rememberSaveable(chat.id) { mutableStateOf(false) }
    var blocking by remember(chat.id) { mutableStateOf(false) }
    // The shared media page: null when closed, "" for the whole chat, else the group member it is about.
    var sharedOf by remember(chat.id) { mutableStateOf<String?>(null) }
    val browsing = search != null || filter.isNotEmpty()
    val results = remember(entries, search, filter) { historyMatches(entries, search.orEmpty(), filter) }
    var ownTheme by remember(appearanceKey) { mutableStateOf(appearance.getString("theme.$appearanceKey", null)) }
    val themeRow = remember(ownTheme) { ownThemeRow(ownTheme) }
    val displayed = remember(results, local, browsing, themeRow) {
        timelineRows(results, false, local.map { it.bubble() }, browsing, themeRow).rows
    }
    // Where a message sits in the full (unfiltered) timeline, counting the uploads below it.
    fun timelinePosition(id: String): Int {
        val at = timelineRows(entries, false, local.map { it.bubble() }, false, themeRow).position(id)
        return if (at < 0) -1 else at + uploads.size
    }
    // Photos and videos sent together show as one album (not while selecting or searching, like the web).
    val albums = remember(displayed, browsing, selected.isEmpty(), local) {
        if (browsing || selected.isNotEmpty()) emptyMap() else albumGroups(displayed, local.mapTo(HashSet()) { it.id })
    }
    val shownRows = remember(displayed, albums) { foldAlbums(displayed, albums) }
    val selection = remember(results, selected) {
        if (selected.isEmpty()) emptyList() else results.filter { it.id in selected && !it.deleted }
    }
    var exposed by remember(chat.id) { mutableStateOf<String?>(null) }
    var picking by remember(chat.id) { mutableStateOf(false) }
    val selecting = picking || selection.isNotEmpty()
    val active = selection.singleOrNull()
    val canForward = sec?.linked == true && selection.isNotEmpty() && selection.all { it.canForward }
    LaunchedEffect(selection.map { it.id }) {
        if (selection.isEmpty()) action = ""
        selected = selection.map { it.id }.toSet()
    }
    val ready = !chat.blocked && sec?.linked == true && (sec.approved && sec.warning == null || sec.canApprove)
    // Devices changed (a reinstall, a new phone): said once, for as long as this visit lasts. Nothing waits for it.
    val devicesChanged = sec?.changed == true
    if (devicesChanged) DisposableEffect(chat.id) { onDispose { model.devicesSeen(chat.id) } }
    val activity = rememberChatActivity(chat, model, !chat.blocked && viewing == null && viewer == null)
    val focus = LocalFocusManager.current
    val composer = remember(chat.id) { FocusRequester() }
    var focusReply by remember(chat.id) { mutableStateOf(false) }
    LaunchedEffect(s.focusAlert) {
        if (s.focusAlert) {
            picking = false
            selected = emptySet()
            search = null
            filter = ""
            menu = false
            focusReply = true
            model.alertFocused()
        }
    }
    // A tapped sticker opens its own sheet: it is already on screen, there is nothing to load.
    var sticker by remember(chat.id) { mutableStateOf<String?>(null) }
    fun beginReply(entry: Entry) {
        selected = emptySet()
        search = null
        filter = ""
        model.editDraft(draft.text, entry.id)
        focusReply = true
    }
    fun chooseMessage(entry: Entry, command: String) {
        if (s.busy) return
        if (s.preview != null && command != "save") model.closePreview()
        // From the photo viewer: these happen in the chat, so the pages over it close.
        if (command != "save" && command != "star") { sharedOf = null; contact = null }
        when (command) {
            "reply" -> beginReply(entry)
            "star" -> model.toggleStar(chat, entry)
            "save" -> if (entry.category != null) {
                saving = entry.id
                save.launch(checkNotNull(entry.media).name)
            } else if (entry.canExportText) {
                savingText = entry.id
                saveText.launch("message.txt")
            }
            else -> {
                picking = command == "select"
                selected = setOf(entry.id)
                action = if (picking) "" else command
                focus.clearFocus()
            }
        }
    }
    LaunchedEffect(selection.isNotEmpty(), draft.text.isEmpty(), ready) {
        if (selection.isNotEmpty()) focus.clearFocus()
        if (!ready || selection.isNotEmpty() || draft.text.isEmpty()) activity.edited(false)
    }
    val reply = byId[draft.reply]?.takeUnless { it.deleted }
    LaunchedEffect(selecting, browsing) { exposed = null }
    BackHandler { if (editing != null) finishEdit(false) else if (exposed != null) exposed = null else if (selecting) { picking = false; selected = emptySet() } else if (search != null) search = null else if (filter.isNotEmpty()) filter = "" else model.navigate(Page.Chats) }
    if (selecting) {
        Row(Modifier.riseIn().fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).island().height(52.dp).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Tool(R.drawable.ic_x, "Cancel selection", size = 16, color = colors.onSurface) { picking = false; selected = emptySet() }
            Text(if (picking) "${selection.size} selected" else "${selection.size}", Modifier.weight(1f).padding(start = 8.dp), style = webType.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val clip = androidx.compose.ui.platform.LocalClipboardManager.current
            if (active != null && !picking && ready && active.readable && !active.deleted && draft.file?.once != true)
                Tool(R.drawable.ic_reply, "Reply", !s.busy, 18, color = colors.onSurface) { selected = emptySet(); beginReply(active) }
            if (active != null && !picking && !active.deleted)
                Tool(if (active.starred) R.drawable.ic_staroff else R.drawable.ic_star, if (active.starred) "Unstar" else "Star", !s.busy, 18,
                    color = colors.onSurface) { selected = emptySet(); model.toggleStar(chat, active) }
            if (active != null && !picking && active.readable && active.text.isNotBlank() && !active.deleted)
                Tool(R.drawable.ic_copy, "Copy", !s.busy, 18, color = colors.onSurface) {
                    clip.setText(androidx.compose.ui.text.AnnotatedString(active.text)); selected = emptySet()
                }
            Tool(R.drawable.ic_trash2, "Delete selected", !s.busy && selection.isNotEmpty(), 18, color = colors.onSurface) { action = "delete" }
            Tool(R.drawable.ic_forward, "Forward selected", canForward && !s.busy, 18, color = colors.onSurface) { action = "forward" }
            if (active != null && !picking) Box {
                var options by remember(active.id) { mutableStateOf(false) }
                fun choose(value: String) { options = false; action = value }
                Tool(R.drawable.ic_ellipsisvertical, "More message actions", !s.busy) { options = true }
                DropdownMenu(options, { options = false }) {
                    if (browsing) DropdownMenuItem({ Text("Show in chat") }, {
                        options = false
                        search = null
                        filter = ""
                        model.jumpTo(active.id)
                    })
                    active.media?.takeIf { active.category != null }?.let { file ->
                        DropdownMenuItem({ Text("Save file") }, {
                            options = false
                            saving = active.id
                            save.launch(file.name)
                        })
                    }
                    if (active.own && !active.system) DropdownMenuItem({ Text("Message info") }, { choose("info") })
                    if (ready && active.editable) DropdownMenuItem({ Text("Edit") }, { choose("edit") })
                    DropdownMenuItem({ Text(if (active.pinned) "Unpin" else "Pin") }, { choose("pin") })
                    if (!chat.group && active.readable && active.expires == 0L && active.once == null)
                        DropdownMenuItem({
                            Text(if (reminders.any { it.message == active.id }) "Change reminder" else "Remind me")
                        }, { choose("remind") })
                    if (!chat.self && active.reportable) DropdownMenuItem({ Text("Report") }, { choose("report") })
                }
            }
        }
    }
    var switching by remember(chat.id) { mutableStateOf(false) }
    if (switching) QuickSwitch(s, model) { switching = false }
    // Landscape with the keyboard up leaves about 140 dp: the header steps aside so the composer and messages fit.
    val compactTyping = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE && imeBottom > 0
    // The name comes first: with little room (a small phone, large text) the lock and then the video button give way.
    // Both stay in the menu.
    val room = configuration.screenWidthDp / configuration.fontScale
    val callable = !chat.group && !chat.self && !chat.blocked && !chat.official
    val canCount = chat.countdown != null && ready && !chat.blocked && !chat.official && (!chat.group || admin)
    var counting by remember(chat.id) { mutableStateOf(false) }
    if (!selecting && !compactTyping) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Tool(R.drawable.ic_arrowleft, "Back to chats", !s.busy || s.opening, 20, 52, colors.onSurface, Modifier.island(CircleShape).clip(CircleShape)) { model.navigate(Page.Chats) }
        fun showContact() { if (chat.group) groupInfo = true else contact = "" }
        Row(Modifier.weight(1f).island().clip(RoundedCornerShape(26.dp)).clickable(enabled = !s.busy && !chat.self) { showContact() }.height(52.dp).padding(start = 4.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (chat.self) Box(Modifier.size(44.dp).background(selectedBg, CircleShape), contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ic_notebookpen, size = 22, color = selectedInk)
            } else PresenceAvatar(model, chat, colors.surface, activity.online && !chat.blocked)
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(chat.name, Modifier.weight(1f, fill = false), maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = webText(16,24,FontWeight.Bold).webLine())
                    if (chat.self) SelfBadge()
                    else if (room >= 390 && ready && chat.encrypted && !sec.offline) Tool(R.drawable.ic_shieldcheck, "Encryption and devices", !s.busy, 14, 22, emerald) { review = true }
                }
                // The line under the name cross-fades between online, typing and recording.
                androidx.compose.animation.Crossfade(when {
                    chat.blocked -> "Blocked"
                    chat.self -> "Private notes & files"
                    activity.peer == "recording" -> "Recording audio…"
                    activity.typing -> "Typing…"
                    chat.group -> groupSubtitle(s.members)
                    activity.online -> "online"
                    else -> "Tap for info"
                }, animationSpec = androidx.compose.animation.core.tween(160), label = "subtitle") { line ->
                    Text(line, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (line == "Typing…" || line == "Recording audio…") emerald else subtle, style = webType.bodyMedium.webLine())
                }
            }
        }
        // Search is the first thing in the menu, so the name keeps its room.
        Row(Modifier.island().height(52.dp).padding(horizontal = if (callable) 4.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (chat.group) {
            Tool(R.drawable.ic_users, "Group settings", !s.busy, 18, color = colors.onSurface) { groupInfo = true }
        } else if (callable) {
            Tool(R.drawable.ic_phone, "Voice call", !s.busy, 18, 38, color = colors.onSurface) { model.requestCall(chat, false) }
            if (room >= 340) Tool(R.drawable.ic_video, "Video call", !s.busy, 18, 38, color = colors.onSurface) { model.requestCall(chat, true) }
        }
        Box {
            Tool(R.drawable.ic_ellipsisvertical, "Chat options", !s.busy, 18, if (callable) 38 else 40, color = colors.onSurface) { menu = true }
            // "More tools" replaces the menu instead of growing it; Back (the row, the phone's Back or a tap outside) returns.
            var more by remember(menu) { mutableStateOf(false) }
            val menuScroll = remember(menu, more) { androidx.compose.foundation.ScrollState(0) }
            if (menu) ActionMenu({ if (more) more = false else menu = false },
                chatMenuWidth(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp), 12, scroll = menuScroll) {
                if (!more) {
                    MenuHeading("Conversation")
                    if (callable && room < 340) MenuAction(R.drawable.ic_video, "Video call") { menu = false; model.requestCall(chat, true) }
                    MenuAction(R.drawable.ic_search, "Search messages") { menu = false; search = "" }
                    MenuAction(R.drawable.ic_arrowleftright, "Switch conversation") { menu = false; switching = true }
                    MenuAction(R.drawable.ic_squarecheck, "Select messages", enabled = entries.any { !it.deleted && !it.system }) {
                        menu = false
                        picking = true
                        focus.clearFocus()
                    }
                    if (!chat.self && !chat.group) {
                        if (canSchedule) MenuAction(R.drawable.ic_calendarclock, "Scheduled messages") {
                            menu = false
                            if (canSchedule) model.scheduled() else planner = "disabled"
                        }
                        if (draft.file == null && draft.card == null && draft.text.isNotBlank() && ready) {
                            if (draft.reply == null) MenuAction(R.drawable.ic_clock, "Send later") {
                                menu = false
                                planner = if (canSchedule) "schedule" else "disabled"
                            }
                            if (chat.encrypted) MenuAction(R.drawable.ic_send, "Queue for delivery") {
                                menu = false
                                planner = if (canQueue) "queue" else "noQueue"
                            }
                        }
                    }
                    MenuAction(R.drawable.ic_filearchive, "Export chat") { menu = false; model.backup(chat) }
                    HorizontalDivider()
                    MenuHeading("Chat preferences")
                    MenuAction(R.drawable.ic_lock, "Encryption", if (chat.encrypted) "On" else "Pending") { menu = false; review = true }
                    MenuAction(R.drawable.ic_palette, "Chat theme") { menu = false; customizing = true }
                    if (canCount) MenuAction(R.drawable.ic_calendarclock, "Countdown") { menu = false; counting = true }
                    if ((callable || chat.countdown.orEmpty() !in listOf("", "0")) && Widgets.canAdd(context)) MenuAction(R.drawable.ic_plus, "Add to home screen") { menu = false; placing = true }
                    if (!chat.group || admin) MenuAction(R.drawable.ic_timer, "Disappearing messages", timers[chat.timer]) {
                        menu = false
                        planner = "timer"
                    }
                    if (!chat.self) {
                        val muted = chat.muted(System.currentTimeMillis() / 1000)
                        MenuAction(if (muted) R.drawable.ic_bell else R.drawable.ic_belloff,
                            if (muted) "Unmute notifications" else "Mute notifications") {
                            menu = false
                            if (muted) model.chatPreference(chat, "mute", 0L) else planner = "mute"
                        }
                    }
                    MenuAction(R.drawable.ic_archive, if (chat.archived) "Unarchive chat" else "Archive chat") {
                        menu = false
                        model.chatPreference(chat, "archived", !chat.archived)
                    }
                    HorizontalDivider()
                    MenuHeading("Chat management")
                    MenuAction(R.drawable.ic_trash2, "Clear chat", danger = true, enabled = entries.isNotEmpty()) {
                        menu = false
                        through = entries.last().id
                    }
                    if (!chat.self && !chat.group) MenuAction(R.drawable.ic_ban,
                        (if (chat.blocked) "Unblock " else "Block ") + chat.name, danger = !chat.blocked) {
                        menu = false
                        blocking = true
                    }
                    HorizontalDivider()
                    MenuAction(R.drawable.ic_ellipsisvertical, "More tools", next = true) { more = true }
                } else Column(Modifier.riseIn()) {
                    MenuAction(R.drawable.ic_arrowleft, "Back") { more = false }
                    HorizontalDivider()
                    MenuHeading("More tools")
                    if (!canSchedule && !chat.self && !chat.group) MenuAction(R.drawable.ic_calendarclock, "Scheduled messages") {
                        menu = false
                        planner = "disabled"
                    }
                    if (!chat.self) MenuAction(if (chat.group) R.drawable.ic_users else R.drawable.ic_userround,
                        if (chat.group) "Group info" else "Contact info") { menu = false; showContact() }
                    MenuAction(R.drawable.ic_image, "Media, links and files") { menu = false; sharedOf = "" }
                    MenuAction(R.drawable.ic_pin, "Pinned messages") { menu = false; filter = "Pinned"; search = null }
                    MenuAction(R.drawable.ic_settings, "Manage chat") { menu = false; planner = "manage" }
                    DropdownMenuItem({ Text("Auto-download photo and video previews", style = webType.bodyMedium) }, {
                        autoPhotos = !autoPhotos
                        appearance.edit().putBoolean("photos.$appearanceKey", autoPhotos).apply()
                        menu = false
                    }, trailingIcon = { Checkbox(autoPhotos, onCheckedChange = null) })
                    MenuAction(R.drawable.ic_refreshcw, "Refresh") { menu = false; model.open(chat) }
                }
            }
        }
        }
    }
    val waitingFor by model.countdowns.collectAsStateWithLifecycle()
    val waited = waitingFor[chat.id]?.takeIf { it.message == chat.countdown }
    LaunchedEffect(chat.id, chat.countdown, chat.countdownWho, if (waited == null && chat.countdown != "0") entries.size else 0) { model.readCountdown(chat) }
    val daysLeft = waited?.left(rememberToday())
    if (waited != null && daysLeft != null && !selecting && !browsing && !compactTyping) Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
        var options by remember(chat.id) { mutableStateOf(false) }
        var little by remember(appearanceKey) { mutableStateOf(appearance.getBoolean("countdown-small.$appearanceKey", false)) }
        // The keyboard needs the room.
        CountdownCard(waited, daysLeft, little || imeBottom > 0, Modifier.riseIn().fillMaxWidth()) { options = true }
        CountdownMenu(options, little, canCount, { options = false }, { little = !little; appearance.edit().putBoolean("countdown-small.$appearanceKey", little).apply() },
            { model.jumpTo(waited.message) }, { counting = true }, { model.setCountdown(chat, null) })
    }
    if (counting) CountdownForm(chat, waited, { counting = false }) { name, start, who ->
        counting = false
        model.setCountdown(chat, Countdown("", name, start, who))
    }
    // WhatsApp's pinned banner: under the header, the latest pin; tap to jump to it.
    val pinnedRows = remember(entries) { entries.filter { it.pinned && !it.deleted && !it.system } }
    pinnedRows.lastOrNull()?.let { pin ->
        Row(Modifier.riseIn().fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).island(RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp))
            .clickable(enabled = !s.busy) { model.jumpTo(pin.id) }
            .padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.heightIn(min = 30.dp), contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_pin, size = 18, color = accentInk) }
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                if (pinnedRows.size > 1) Text("${pinnedRows.size} pinned messages", style = webType.labelSmall, color = teal)
                Text(quoteWords(pin).second, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = webType.bodyMedium)
            }
        }
    }
    // Asked for from this chat's contact page in the chat list.
    val intent by model.chatIntent.collectAsStateWithLifecycle()
    LaunchedEffect(intent) {
        val ask = intent?.takeIf { it.chat == chat.id } ?: return@LaunchedEffect
        model.chatIntent.value = null
        when (ask.what) {
            "verify" -> review = true
            "timer" -> planner = "timer"
            "gallery" -> sharedOf = ask.value
            "media" -> model.openMedia(chat.id, ask.value)
            "search" -> search = ""
            "group" -> groupInfo = true
            "voice" -> speaking = true
        }
    }
    if (placing) AlertDialog(onDismissRequest = { placing = false }, title = { Text("Add to home screen") }, confirmButton = {},
        dismissButton = { TextButton({ placing = false }) { Text("Cancel") } }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                widgetKinds.filter { it.personal && if (it.receiver == CountdownWidget::class.java) chat.countdown.orEmpty() !in listOf("", "0") else !chat.group && !chat.self }.forEach { kind ->
                    SettingLink(null, kind.name, kind.about, true) {
                        placing = false
                        val owner = s.account?.id
                        if (owner == null || !Widgets.add(context, kind.receiver, chatToken(owner, chat.id))) context.say("Your home screen can't add widgets from here.")
                    }
                }
            }
        })
    if (groupInfo && chat.group) GroupInfo(chat, s, model, { photo.launch(arrayOf("image/*")) },
        { contact = it }) { model.closePanel(); groupInfo = false }
    contact?.let { id ->
        if (!chat.group || s.members.any { it.id == id && !it.self })
            ContactInfo(chat, id.ifEmpty { null }, s.copy(entries = entries), model, thumbnails, autoPhotos,
                verify = { review = true }, timer = { planner = "timer" }, block = { blocking = true },
                gallery = { sharedOf = id }, search = { search = "" }) { contact = null }
        else LaunchedEffect(id) { contact = null }
    }
    sharedOf?.let { member ->
        SharedMediaPage(chat, member.ifEmpty { null }, entries, s, model, thumbnails, autoPhotos, save = { chooseMessage(it, "save") },
            show = { sharedOf = null; contact = null; model.closePreview(); model.jumpTo(it.id) }) { model.closePreview(); sharedOf = null }
    }
    if (s.scheduled != null) DeliveryPanel(s, model, "scheduled", model::closePanel)
    when (planner) {
        "mute" -> ChatControls(chat, model, false, muteOnly = true) { planner = "" }
        "manage" -> ChatControls(chat, model, false) { planner = "" }
        "timer" -> DeliveryPanel(s, model, planner) { planner = "" }
        "schedule" -> TimeChoice("Send later", { planner = "" }) { model.deferText(it); planner = "" }
        "queue" -> AlertDialog(onDismissRequest = { planner = "" }, title = { Text("Queue encrypted text?") },
            text = { Text("Bliss will retry while open and unlocked. Signing out clears pending messages.") },
            confirmButton = { TextButton({ model.deferText(0); planner = "" }, enabled = !s.busy) { Text("Queue") } },
            dismissButton = { TextButton({ planner = "" }) { Text("Cancel") } })
        "disabled", "noQueue" -> AlertDialog(onDismissRequest = { planner = "" },
            text = { Text((if (planner == "disabled") "Scheduling" else "Offline sending") +
                " is unavailable. Check your connection and the server feature settings.") },
            confirmButton = { TextButton({ planner = "" }) { Text("OK") } })
    }
    if (action == "remind" && active != null) {
        val existing = reminders.find { it.message == active.id } ?: Reminder(chat.id, active.id, 0)
        TimeChoice(if (existing.due == 0L) "Remind me" else "Change reminder", { action = "" }) {
            model.remind(existing, it)
            selected = emptySet()
            action = ""
        }
    }
    if (blocking) ContactDialog(chat, model, s.busy) { blocking = false }
    // The voice message that is playing, once its bubble is out of sight or when it belongs to another chat.
    var tuneInView by remember(chat.id) { mutableStateOf<Boolean?>(null) }
    VoicePlayer.now?.takeIf { barInChat(it, chat.id, tuneInView) }?.let { tune ->
        NowPlaying {
            if (tune.chat == chat.id) { filter = ""; search = null; model.jumpTo(tune.id) }
            else s.chats.find { it.id == tune.chat }?.let(model::open)
        }
    }
    if (filter.isNotEmpty()) PinnedBar(results.size, search = { if (search == null) search = "" }) { filter = ""; search = null }
    if (search != null) Row(Modifier.riseIn().padding(horizontal = 12.dp, vertical = 4.dp).island().padding(start = 6.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val searchBox = remember { FocusRequester() }
        LaunchedEffect(Unit) { runCatching { searchBox.requestFocus() } }
        WebInput(search.orEmpty(), "Search messages and filenames", Modifier.weight(1f).focusRequester(searchBox),
            icon = R.drawable.ic_search, search = { focus.clearFocus() }) { search = it }
        if (!search.isNullOrBlank()) Text(results.size.toString(), style = webType.labelMedium, color = subtle)
        Tool(R.drawable.ic_x, "Close search") { search = null }
    }
    if (customizing) ChatThemePage(chat.name, design, dim, { customizing = false },
        share = if (chat.sharesStyle && !chat.self && !chat.official && !chat.blocked && (!chat.group || admin)) StyleShare(shared != null, chat.group) {
            customizing = false
            model.shareStyle(chat, null)
        } else null) { next, darkness, everyone ->
        dim = darkness
        val edit = appearance.edit().putInt("dim.$appearanceKey", darkness)
        val other = next != design || shared != null && !everyone
        if (everyone) {
            ownRev = 0
            edit.remove("rev.$appearanceKey")
            if (shared != next) model.shareStyle(chat, next)
        } else {
            chosen = if (next == usualDesign()) -1 else next
            ownRev = chat.sharedStyleRev
            if (chosen < 0) edit.remove(appearanceKey) else edit.putInt(appearanceKey, next)
            edit.putLong("rev.$appearanceKey", ownRev)
            if (other) {
                ownTheme = "$chosen|${System.currentTimeMillis() / 1000}"
                edit.putString("theme.$appearanceKey", ownTheme)
            }
        }
        edit.apply()
        customizing = false
    }
    // The expression panel replaces the keyboard (see the composer); Back closes it first.
    BackHandler(expressions) { expressions = false }
    BackHandler(reacting != null) { reacting = null }
    LaunchedEffect(reacting, byId[reacting]?.canReact, ready) { if (reacting != null && (!ready || byId[reacting]?.canReact != true)) reacting = null }
    viewing?.let { item ->
        if (entries.any { it.id == item.id && !it.deleted }) OnceViewer(chat, item, model) { viewing = null }
        else LaunchedEffect(item.id) { viewing = null }
    }
    if (through.isNotEmpty()) AlertDialog(onDismissRequest = { through = "" },
        title = { Text("Clear this chat?") },
        text = { Text("This removes history from your account only. Messages arriving after this prompt will stay.") },
        confirmButton = { TextButton({
            model.delete(listOf(through), "clear")
            ownTheme = null
            appearance.edit().remove("theme.$appearanceKey").apply()
            through = ""
            selected = emptySet()
        }) { Text("Clear for me", color = colors.error) } },
        dismissButton = { TextButton({ through = "" }) { Text("Cancel") } })
    // Like WhatsApp, editing happens in the composer: your draft is set aside and comes back afterwards.
    LaunchedEffect(action, active?.id) {
        if (action == "edit" && active != null) {
            stash = draft
            editing = active
            model.editDraft(active.text, null)
            action = ""
            selected = emptySet()
            focusReply = true
        }
    }
    if (active != null && action in listOf("pin", "report")) {
        MessageDialog(action, active, s.busy, { action = "" }) { original, value ->
            model.changeMessage(chat, original, action, value)
            action = ""
            selected = emptySet()
        }
    }
    if (action == "delete" && selection.isNotEmpty()) {
        fun remove(scope: String) {
            picking = false
            model.delete(selection.map { it.id }, scope)
            action = ""
            selected = emptySet()
        }
        // WhatsApp's delete dialog: a short question and stacked text actions, right-aligned.
        fun canDeleteForEveryone() = selection.all {
            it.own && !it.system && System.currentTimeMillis() / 1000 - it.timestamp < 60 * 3600
        }
        val green = ButtonDefaults.textButtonColors(contentColor = accentInk)
        AlertDialog(onDismissRequest = { action = "" }, containerColor = colors.surface, shape = RoundedCornerShape(24.dp),
            text = { Text(if (selection.size == 1) "Delete message?" else "Delete ${selection.size} messages?",
                style = webText(16, 24), color = colors.onSurface) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    if (canDeleteForEveryone()) TextButton({ if (canDeleteForEveryone()) remove("everyone") }, enabled = !s.busy,
                        colors = green) { Text("Delete for everyone") }
                    TextButton({ remove("me") }, enabled = !s.busy, colors = green) { Text("Delete for me") }
                    TextButton({ action = "" }, colors = green) { Text("Cancel") }
                }
            })
    }
    if (action == "forward" && selection.isNotEmpty()) ForwardDialog(chat, selection, s, model) { sent ->
        action = ""
        if (sent) { picking = false; selected = emptySet() }
    }
    if (action == "info" && active != null) MessageInfo(chat, active, model, design, dim) { action = ""; selected = emptySet() }
    if (review && sec != null) SecurityDialog(sec, chat.self, s.members, model) { review = false }
    var dismissingMedia by remember(chat.id) { mutableStateOf(false) }
    LaunchedEffect(dismissingMedia, s.busy) {
        if (dismissingMedia && !s.busy) {
            model.closePreview()
            dismissingMedia = false
        }
    }
    byId[sticker]?.takeIf { !it.deleted && it.media != null }?.let { row ->
        StickerSheet(model, "sticker:${row.id}", thumbnails.get(row.id) ?: model.sentThumbs[row.id], { model.mediaBytes(model.callApi(), chat, row) },
            send = if (!ready || chat.blocked) null else { { id, plain -> model.attachLibrary(chat, "sticker", id.orEmpty(), preview = thumbnails.get(row.id), data = plain) } },
            close = { sticker = null }) { done ->
            fun act(command: String) { done(); chooseMessage(row, command) }
            SettingsCard(inset = 0.dp) {
                if (ready && row.readable && draft.file?.once != true) SettingLink(R.drawable.ic_reply, "Reply", "", !s.busy) { act("reply") }
                if (sec?.linked == true && row.canForward) SettingLink(R.drawable.ic_forward, "Forward", "", !s.busy) { act("forward") }
                SettingLink(if (row.starred) R.drawable.ic_staroff else R.drawable.ic_star, if (row.starred) "Unstar message" else "Star message", "", !s.busy) { act("star") }
                SettingLink(R.drawable.ic_download, "Save as a picture", "", !s.busy) { act("save") }
                SettingLink(R.drawable.ic_trash2, "Delete message", "", !s.busy, danger = true) { act("delete") }
            }
        }
    }
    if (!dismissingMedia) s.preview?.let { shown ->
        val row = byId[shown.id]?.takeIf { !it.deleted && it.media != null }
        if (row == null) LaunchedEffect(shown.id) { model.closePreview() }
        else if (row.media?.let { it.image || it.video } == true)
            MediaViewer(row, shown, galleryItems(if (sharedOf != null || contact != null) sharedItems(entries, (sharedOf ?: contact).orEmpty().ifEmpty { null }).visuals.asReversed() else results, now), s.busy, { TransferBar(s, model) },
                sender = if (row.own) "You" else row.author.ifBlank { chat.name },
                actions = {
                    MessageOptions(row, chat, !s.busy, ready && row.readable && draft.file?.once != true,
                        sec?.linked == true && row.canForward, reminders.any { it.message == row.id }, ready,
                        inViewer = true) { chooseMessage(row, it) }
                },
                download = { chooseMessage(row, "save") },
                open = { model.openMedia(chat.id, it.id) },
                retry = { model.openMedia(chat.id, shown.id) },
                thumb = { thumbnails.get(it.id) ?: model.sentThumbs[it.id] },
                close = {
                    if (s.busy) {
                        model.transfers.active.value?.cancel()
                        dismissingMedia = true
                    } else model.closePreview()
                })
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var today by remember { mutableStateOf(java.time.LocalDate.now()) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                today = java.time.LocalDate.now()
                delay(60_000)
            }
        }
    }
    val timeline = key(chat.id) { rememberLazyListState() }
    val list = if (browsing) key(chat.id, filter, search) { rememberLazyListState() } else timeline
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress }.collectLatest { if (it) exposed = null }
    }
    val playingId = VoicePlayer.now?.takeIf { it.chat == chat.id }?.id
    LaunchedEffect(playingId, list, s.bubbleKeys) {
        tuneInView = null
        if (playingId != null) snapshotFlow { list.layoutInfo.visibleItemsInfo.takeIf { it.isNotEmpty() }?.any { it.key == playingId || it.key == s.bubbleKeys[playingId] } }
            .collect { tuneInView = it }
    }
    val incoming = remember(entries) { entries.lastOrNull { !it.own && !it.deleted } }
    val eligible = !fxOpen && !switching && contact == null && sharedOf == null && selection.isEmpty() && planner.isEmpty() && s.scheduled == null && !attaching && cardPicker.isEmpty() && !blocking && filter.isEmpty() && viewing == null && !expressions && !customizing && search == null && !chat.self && !chat.blocked && !review && action.isEmpty() && through.isEmpty() && !menu && !s.busy &&
        viewer == null && (chat.unread > 0 || chat.marked) && incoming != null
    // The list key the newest incoming message shows under: photos sent together fold into one album under
    // the album's first id, so a burst of photos at the end must be looked up through its album.
    val incomingKey = remember(incoming, albums, s.bubbleKeys) {
        incoming?.let { m -> (albums.entries.firstOrNull { (_, items) -> items.any { it.id == m.id } }?.key ?: m.id).let { s.bubbleKeys[it] ?: it } }
    }
    LaunchedEffect(lifecycle, chat.id, incoming?.id, eligible, incomingKey) {
        if (!eligible) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Above the message box, not hidden behind it: only a message you can see counts as read.
            snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.key == incomingKey && it.offset + it.size > 0 } }
                .distinctUntilChanged().collectLatest { visible ->
                    if (visible) {
                        delay(450)
                        model.visible(chat, incoming.id)
                    }
                }
        }
    }
    // WhatsApp opens a chat at the first unread message under an "N unread messages" divider,
    // which stays until you leave the chat.
    val unreadAtOpen = remember(chat.id) { chat.unread }
    val firstUnread = remember(chat.id, entries.isNotEmpty()) {
        if (unreadAtOpen <= 0) null else entries.filter { !it.own && !it.system }.takeLast(unreadAtOpen).firstOrNull()?.id
    }
    LaunchedEffect(chat.id, firstUnread) {
        val target = firstUnread ?: return@LaunchedEffect
        val index = timelinePosition(target)
        if (index <= 0 || s.focusMessage != null) return@LaunchedEffect
        snapshotFlow { timeline.layoutInfo.totalItemsCount }.first { count -> count > index }
        timeline.scrollToItem(index)
        val info = timeline.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index }
        if (item != null) timeline.scrollBy(-(info.viewportSize.height - info.beforeContentPadding - info.afterContentPadding - item.size - 160).coerceAtLeast(0).toFloat())
    }
    // Sample the old position before Compose anchors the new rows by key.
    val latest = entries.lastOrNull()?.id
    // A new message at the bottom: ask for the bottom in the same frame the row is added. Scrolling a frame later
    // (scrollToItem) resets the list's item animations, which made every bubble fade out and back in after a send.
    val pendingStickers by model.pendingStickers.collectAsStateWithLifecycle()
    val stickersOut = pendingStickers.filter { it.chat == chat.id }
    val head = remember(chat.id) { arrayOfNulls<Any>(3) }
    val headKey = listOf(displayed.firstOrNull()?.id, stickersOut.size, sendingMedia, uploads.lastOrNull()?.job?.key)
    if (head[0] != headKey) {
        val ownNew = (local.firstOrNull()?.id != null && local.firstOrNull()?.id != head[1]) || (sendingMedia && head[0] != null) ||
            (uploads.isNotEmpty() && head[0] != null && uploads.last().job.key != head[2])
        val atBottom = androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
            timeline.firstVisibleItemIndex == 0 && timeline.firstVisibleItemScrollOffset == 0
        }
        if (head[0] != null && !browsing && (atBottom || ownNew && !selecting)) timeline.requestScrollToItem(0)
        head[0] = headKey
        head[1] = local.firstOrNull()?.id
        head[2] = uploads.lastOrNull()?.job?.key
    }
    LaunchedEffect(local.firstOrNull()?.id, sendingMedia, uploads.lastOrNull()?.job?.key) {
        // Only when the bottom request above could not apply (for example while a fling was running).
        if ((local.isNotEmpty() || sendingMedia || uploads.isNotEmpty()) && !browsing && !selecting && timeline.firstVisibleItemIndex != 0) timeline.scrollToItem(0)
    }
    val follow = remember(timeline, latest) {
        !timeline.canScrollBackward && !timeline.isScrollInProgress && selection.isEmpty() && !browsing
    }
    LaunchedEffect(timeline, latest, s.focusMessage) {
        val focus = s.focusMessage
        if (focus != null) {
            search = null
            filter = ""
            val index = timelinePosition(focus)
            if (index >= 0) {
                selected = setOf(focus)
                timeline.scrollToItem(index)
            }
            model.clearFocus()
        } else if (follow && latest != null && selection.isEmpty() && !browsing && timeline.firstVisibleItemIndex != 0) {
            timeline.scrollToItem(0)
        }
    }
    Box(Modifier.underBars().fillMaxSize()) {
    ChatStack(bars, bottom = true) {
        Box(Modifier.underBars().fillMaxSize()) {
            Paper(design / 6, Color(palette.wave), dim)
            if (!s.opening && results.isEmpty() && local.isEmpty() && !sendingMedia && uploads.isEmpty() && stickersOut.isEmpty()) Text(if (search == null && filter.isEmpty()) "No messages yet" else "No matches in loaded history", Modifier.align(Alignment.Center), color = colors.onSurfaceVariant)
            // Opening with nothing saved on the phone yet: a spinner instead of an empty wallpaper.
            // Saved chats open from the phone at once; a spinner only if this chat truly has nothing yet after a moment.
            var slowOpen by remember(chat.id) { mutableStateOf(false) }
            LaunchedEffect(chat.id, s.opening) { slowOpen = false; if (s.opening) { delay(700); slowOpen = true } }
            if (s.opening && slowOpen && results.isEmpty() && local.isEmpty() && !sendingMedia && uploads.isEmpty() && stickersOut.isEmpty())
                Surface(Modifier.align(Alignment.Center).size(44.dp), shape = CircleShape, color = webCard, shadowElevation = 2.dp) {
                    Box(contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), color = emerald, strokeWidth = 2.5.dp) }
                }
            LazyColumn(Modifier.fillMaxSize().fadeUnder(bars), state = list, reverseLayout = true,
                contentPadding = remember(bars, density) { BarPadding(bars, density) }, verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.Top)) {
                // Newest at the bottom: the list is drawn bottom-up unless the screen is large.
                if (!browsing) items(stickersOut.reversed(), key = { "sticker-sending-${it.key}" }) { stickerOut ->
                    // A sticker or GIF on its way: shown at once like any message, with an X to stop it.
                    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), contentAlignment = Alignment.CenterEnd) {
                        Box(Modifier.size(if (stickerOut.gif) 180.dp else 150.dp).clip(RoundedCornerShape(14.dp))
                            .background(if (stickerOut.preview == null) colors.surfaceContainerHigh else Color.Transparent)) {
                            val still = stickerOut.preview
                            if (still != null) Image(still.asImageBitmap(), "Sticker", Modifier.fillMaxSize().padding(4.dp).alpha(.7f))
                            else Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                                Glyph(R.drawable.ic_sticker, size = 28, color = subtle)
                                Text(if (stickerOut.gif) "GIF" else "Sticker", style = webType.labelMedium, color = subtle)
                            }
                            Row(Modifier.align(Alignment.BottomEnd).padding(6.dp).background(Color(0x99000000), RoundedCornerShape(10.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Glyph(R.drawable.ic_clock, "Sending", 12, Color.White)
                                Text("Sending", Modifier.padding(start = 4.dp), style = webType.labelSmall, color = Color.White)
                            }
                            Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(30.dp).clip(CircleShape).background(Color(0x99000000))
                                .clickable(onClickLabel = "Stop sending") { model.cancelSticker(stickerOut.key) }, contentAlignment = Alignment.Center) {
                                Glyph(R.drawable.ic_x, "Stop sending", 16, Color.White)
                            }
                        }
                    }
                }
                if (!browsing) items(uploads.asReversed(), key = { "upload-${it.job.key}" }) { upload ->
                    // What you're sending shows at once, from the phone, like WhatsApp: the picture with a ring.
                    SendingBubble(upload.draft, palette, model, job = upload.job)
                }
                itemsIndexed(shownRows, key = { _, row -> s.bubbleKeys[row.id] ?: row.id }) { index, entry ->
                    val sending = local.firstOrNull { it.id == entry.id }
                    val before = shownRows.getOrNull(index + 1)
                    val album = albums[entry.id]
                    val day = remember(entry.timestamp, today) { messageDay(entry.timestamp) }
                    // reverseLayout reverses sibling placeables too. Keep each date above its first bubble.
                    // A new message fades in; nothing else moves on its own, so the keyboard never makes bubbles drift.
                    Column(Modifier.animateItem(fadeInSpec = if (stillMotion) null else androidx.compose.animation.core.tween(160), placementSpec = null,
                        fadeOutSpec = androidx.compose.animation.core.tween(120))) {
                        if (before == null || remember(before.timestamp, today) { messageDay(before.timestamp) } != day) {
                            MessageDate(day)
                        }
                        if (entry.id == firstUnread) Box(Modifier.fillMaxWidth().padding(vertical = 6.dp)
                            .background(colors.surface.copy(alpha = .55f)).padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
                            Text(if (unreadAtOpen == 1) "1 unread message" else "$unreadAtOpen unread messages",
                                Modifier.background(colors.surface, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 4.dp),
                                style = webType.labelMedium, color = colors.onSurfaceVariant)
                        }
                        val quoted = entry.reply?.let { id -> byId[id]?.label ?: "Tap to find original message" }
                        val quotedEntry = entry.reply?.let { byId[it] }
                        val quotedAuthor = quotedEntry?.let { if (it.own) "You" else it.author.ifBlank { chat.name } }
                        if (album != null) AlbumBubble(album, model, chat, thumbnails, autoPhotos && !chat.blocked, palette, !s.busy,
                            open = { model.openMedia(chat.id, it.id) }, select = { if (!it.deleted) selected = setOf(it.id) })
                        else if (sending != null && (sending.draft.file != null || sending.draft.card != null))
                            SendingBubble(sending.draft, palette, model, queuedId = sending.id.takeIf { sending.queued },
                                voiceId = sending.id.takeIf { !sending.queued })
                        else ReplyGesture(sending == null && ready && !selecting && !s.busy && !entry.deleted && !entry.system &&
                            entry.readable && draft.file?.once != true && viewer == null, { beginReply(entry) }) {
                            val fx = entry.fx?.effect
                            // Like the web: an effect plays once, the first time it's seen on this phone.
                            // Your own messages play when sent (the pending bubble), not again on reopening.
                            val pendingOwn = entry.id.startsWith("local") || s.bubbleKeys.containsKey(entry.id)
                            val giftKey = chat.id + ":" + entry.id
                            var wrapped by remember(entry.id) { mutableStateOf(entry.fx?.gift == true && !entry.own && !EffectHistory.giftOpened(context, giftKey)) }
                            if (sending == null && fx != null && !browsing && !wrapped && EffectHistory.auto(context) && (!entry.own || pendingOwn)) LaunchedEffect(entry.id) {
                                val key = chat.id + ":" + (s.bubbleKeys[entry.id] ?: entry.id)
                                if (played.add(key) && EffectHistory.first(context, key)) effect = PlaybackEffect(fx, entry.text)
                            }
                            var menuOpen by remember(entry.id) { mutableStateOf(false) }
                            if (entry.aboutTheme) ThemeNote(entry, chat.group, if (chat.blocked || chat.official) null else { { customizing = true } })
                            else if (wrapped) WrappedGift(entry) {
                                EffectHistory.openGift(context, giftKey)
                                val key = chat.id + ":" + entry.id
                                played.add(key)
                                EffectHistory.first(context, key)
                                // Opening is the gift's moment: its effect (or a party popper) always plays now.
                                effect = PlaybackEffect(fx ?: "popper", entry.text)
                                wrapped = false
                            } else MessageRow(entry, model, groupedWith(before, entry), quoted, entry.id in selected, menuOpen, s.busy || sending != null, palette, search.orEmpty(),
                                selecting = selecting && sending == null, showActions = sending == null && !picking && selected.size == 1 && action.isEmpty() && !menu && entry.id in selected && !entry.deleted && !entry.system,
                                options = {
                                    MessageOptions(entry, chat, !s.busy && !selecting,
                                        ready && entry.readable && draft.file?.once != true, sec?.linked == true && entry.canForward,
                                        reminders.any { it.message == entry.id }, ready, highlight = { menuOpen = it }) { command ->
                                        exposed = null
                                        chooseMessage(entry, command)
                                    }
                                },
                                react = if (!ready || !entry.canReact) null else { emoji ->
                                    exposed = null
                                    selected = emptySet()
                                    model.react(entry.id, reactionValue(entry.reactions, emoji))
                                },
                                find = {
                                    selected = emptySet()
                                    expressions = false
                                    keyboard?.hide()
                                    reacting = entry.id
                                },
                                author = { if (chat.group && s.members.any { !it.self && it.id == entry.authorId }) contact = entry.authorId },
                                replay = { if (fx != null) effect = PlaybackEffect(fx, entry.text) },
                                jump = {
                                    entry.reply?.let { id ->
                                        selected = emptySet()
                                        filter = ""
                                        search = null
                                        model.jumpTo(id)
                                    }
                                },
                                message = { model.startChat(it) },
                                thumbnail = { look, open, select ->
                                    mediaThumbnail(model, chat, entry, thumbnails, autoPhotos && !chat.blocked,
                                        look, !s.busy && !selecting, open, select)
                                },
                                once = { model.closePreview(); viewing = entry },
                                playback = s.preview?.takeIf { it.id == entry.id && entry.media?.video != true }?.playback,
                                close = model::closePreview,
                                preview = { if (entry.media?.kind == "sticker") sticker = entry.id else model.openMedia(chat.id, entry.id) },
                                save = {
                                    saving = entry.id
                                    save.launch(checkNotNull(entry.media).name)
                                }, quotedAuthor = quotedAuthor, quotedEntry = quotedEntry,
                                quotedPicture = quotedEntry?.takeIf { it.category in listOf("Photos", "Videos") }?.let { thumbnails.get(it.id) ?: model.sentThumbs[it.id] },
                                tally = if (entry.card is MessageCard.Event) remember(entries, entry.id) { rsvpTally(entries, entry.id) } else null,
                                answer = if (entry.card is MessageCard.Event && !chat.group && ready && entry.id.toLongOrNull()?.let { it > 0 } == true)
                                    { a -> model.rsvp(chat, entry, a) } else null,
                                openStatus = { model.openStatus(it) }, myId = s.account?.id.orEmpty(), peerName = chat.name,
                                rsvpEvent = (entry.card as? MessageCard.Rsvp)?.let { r -> (entries.find { it.id == r.event }?.card as? MessageCard.Event)?.name }) {
                                // Like WhatsApp: long-press selects the message; while selecting, taps add or remove.
                                if (!selecting) { if (!entry.system && !entry.deleted || entry.deleted && entry.own) selected = setOf(entry.id) }
                                else selected = when {
                                    entry.id in selected -> selected - entry.id
                                    selected.size < 500 -> selected + entry.id
                                    else -> selected
                                }
                            }
                        }
                        if (sending?.failure != null) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalAlignment = Alignment.End) {
                                Text(sending.failure, style = webType.bodySmall, color = colors.error)
                                Row {
                                    TextButton({ model.editFailed(sending, false) }) { Text("Edit draft") }
                                    TextButton({ model.editFailed(sending, true) }) { Text("Dismiss") }
                                }
                            }
                        }
                    }
                }
                if (s.older) item(key = "older") {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        TextButton(model::older, enabled = !s.busy) { Text("Load earlier messages") }
                    }
                }
            }

            FloatingDate(list, byBubble, today, Modifier.align(Alignment.TopCenter).offset { androidx.compose.ui.unit.IntOffset(0, bars.top + 8.dp.roundToPx()) })
            LatestButton(timeline, entries, !browsing && selection.isEmpty(),
                Modifier.align(Alignment.BottomEnd).offset { androidx.compose.ui.unit.IntOffset(0, -bars.bottom) }.padding(12.dp))
        }
        if (false && !picking && active != null && ready) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                if (active.readable && draft.file?.once != true)
                    TextButton({ beginReply(active) }, enabled = !s.busy) { Text("Reply") }
                quickReactions.forEach { emoji ->
                    val mine = active.reactions.any { it.emoji == emoji && it.mine }
                    TextButton({
                        selected = emptySet()
                        model.react(active.id, if (mine) "" else emoji)
                    }, Modifier.width(48.dp), enabled = !s.busy, contentPadding = PaddingValues(0.dp)) {
                        Text(emoji, style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.background(if (mine) colors.surfaceVariant else Color.Transparent, CircleShape))
                    }
                }
            }
        }
        if (ready && draft.file != null) Box(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).island().padding(vertical = 6.dp)) { AttachmentDraft(draft.file, chat, draft, s.busy, model, s.notice,
            draft.card == null && (draft.reply == null || reply != null)) {
            activity.edited(false)
            picking = false
            selected = emptySet()
            model.send()
        } }
        if (ready) draft.card?.let { Box(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).island().padding(vertical = 8.dp)) {
            CardDraft(it, s.busy) { model.stageCard(chat.id, null) } } }
        val byteLimit = if (draft.file == null && draft.card == null) 16000 else 2048
        val byteCount = draft.text.trim().toByteArray().size
        val invalid = byteCount > byteLimit || '\u0000' in draft.text
        if (ready && (invalid || byteCount > byteLimit * 9 / 10))
            Text(if ('\u0000' in draft.text) "Remove invalid characters." else "$byteCount / $byteLimit bytes",
                Modifier.padding(start = 16.dp, bottom = 6.dp).island(CircleShape).padding(horizontal = 10.dp, vertical = 4.dp), color = if (invalid) colors.error else colors.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall)
        val later by model.waiting.collectAsStateWithLifecycle()
        val mine = later.filter { it.chat == chat.id }
        Strip(mine.isNotEmpty() && filter.isEmpty()) {
            val stuck = mine.any { it.state == "review" }
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp).island(RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp))
                .clickable(enabled = !s.busy, onClickLabel = "Scheduled messages") { model.scheduled() }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Glyph(R.drawable.ic_clock, size = 15, color = if (stuck) colors.error else accentInk)
                Text(if (stuck) "A message couldn't go out. Tap to pick a new time."
                    else mine.firstOrNull()?.let { (if (mine.size == 1) "1 message goes out " else "${mine.size} messages, the next ") + soonTime(it.due) }.orEmpty(),
                    style = webType.bodyMedium.webLine(), color = colors.onSurface, maxLines = 2)
            }
        }
        when {
            filter.isNotEmpty() -> BarNote { TextButton({ filter = ""; search = null }) { Text("Back to conversation") } }
            chat.blocked -> BarNote { TextButton({ blocking = true }) { Text("Unblock to send messages") } }
            chat.official -> Text("Only Bliss can send messages.", Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp).island().padding(16.dp),
                textAlign = TextAlign.Center, style = webType.bodySmall, color = subtle)
            // While the chat opens the real composer shows at once; only sending waits for the encryption check.
            sec == null && !s.opening -> Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp).island().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                CircularProgressIndicator(Modifier.size(14.dp), color = subtle, strokeWidth = 2.dp)
                Text("Waiting for network…", Modifier.padding(start = 8.dp), color = subtle, style = webType.bodySmall)
            }
            !ready && !s.opening -> Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp).island()) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Glyph(R.drawable.ic_lock, size = 18, color = emerald)
                    Text(sec?.warning ?: "Check the safety number before sending.", Modifier.weight(1f),
                        style = webType.bodyMedium, color = colors.onSurface)
                    TextButton({ review = true }, enabled = !s.busy) { Text("Details") }
                }
            }
            else -> Column {
                Strip(devicesChanged) { Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 8.dp).island(RoundedCornerShape(20.dp))
                    .clip(RoundedCornerShape(20.dp)).clickable { model.devicesSeen(chat.id); review = true }.background(Color(0x1Ff59e0b)).padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Glyph(R.drawable.ic_lock, size = 14, color = Color(0xfff59e0b))
                    Text("Security code changed, for example by a new phone. Tap to check it.", style = webType.bodySmall, color = colors.onSurfaceVariant)
                } }
                if (draft.fx != null && draft.file == null && draft.card == null) {
                    Row(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp).fillMaxWidth().island(RoundedCornerShape(20.dp)).padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        val previewId = draft.fx.effect
                        if (previewId != null) Tool(R.drawable.ic_sparkles, "Preview effect", !s.busy, 16, 32,
                            Color(0xffd97706)) { effect = PlaybackEffect(previewId, draft.text) }
                        else Glyph(R.drawable.ic_sparkles, size = 16, color = Color(0xffd97706))
                        Text(draft.text.ifBlank { draft.fx.label }, Modifier.weight(1f).padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = webType.bodyMedium.merge(fxSpan(draft.fx.style)))
                        Tool(R.drawable.ic_x, "Remove style and effect", !s.busy, 16, 32) { model.styleDraft(chat.id, null) }
                    }
                }
                VoiceComposer(!s.busy && !(s.opening && sec == null) && draft.file == null && draft.card == null && draft.text.isBlank() && viewer == null,
                    { model.sendVoice(chat.id, it) }, { if (s.preview != null) model.closePreview() },
                    { activity.recording = it }, speaking, { speaking = false }) { microphone, holding ->
                    Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val plain = draft.file == null && draft.card == null
                        val composing = !s.busy || s.opening
                        // While the mic is held the recording strip shows through; keep only the mic, under the finger.
                        if (holding) Spacer(Modifier.weight(1f).height(52.dp))
                        if (!holding) {
                        if (plain) Box {
                            Tool(R.drawable.ic_paperclip, "Attach file", !s.busy, 18, 52, colors.onSurface, Modifier.island(CircleShape).clip(CircleShape)) { attaching = true }
                            if (attaching && !s.busy) AttachPicker(camera,
                                if (!chat.group && !chat.self && draft.text.isBlank()) {
                                    { oncePicker.launch(arrayOf("image/*", "video/*")) }
                                } else null, { cardPicker = it }, {
                                    if (it.contentEquals(arrayOf("image/*", "video/*")))
                                        gallery.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                                    else if (it.size > 1) mediaPicker.launch(it) else picker.launch(it)
                                }, events = !chat.group) {
                                attaching = false
                            }
                        }
                        LaunchedEffect(focusReply, s.busy) {
                            if (focusReply && !s.busy) {
                                composer.requestFocus()
                                focusReply = false
                            }
                        }
                        // Keeps the cursor: when the app changes the text (edit, emoji, restored draft) it moves to the end.
                        var field by remember(chat.id) { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(draft.text,
                            androidx.compose.ui.text.TextRange(draft.text.length))) }
                        if (field.text != draft.text) field = androidx.compose.ui.text.input.TextFieldValue(draft.text,
                            androidx.compose.ui.text.TextRange(draft.text.length))
                        // WhatsApp keeps the reply quote and the edit header inside the input pill.
                        Column(Modifier.weight(1f).island().padding(vertical = 4.dp)) {
                        // WhatsApp's ":" emoji search: type ":smi" and tap one of the matches.
                        val colon = if (editing == null && field.selection.collapsed) colonQuery(field.text, field.selection.end) else null
                        val emojiNames by produceState(emptyList<EmojiName>(), colon != null) {
                            if (colon != null && value.isEmpty()) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { loadEmojiNames(context) }
                        }
                        val matches = remember(colon, emojiNames) { if (colon == null) emptyList() else emojiSuggestions(emojiNames, colon.term) }
                        if (colon != null && matches.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            .padding(start = 6.dp, end = 6.dp, top = 6.dp)) {
                            matches.forEach { emoji ->
                                Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Insert $emoji") {
                                    val text = field.text
                                    val next = text.substring(0, colon.start) + emoji + text.substring(colon.start + colon.term.length + 1)
                                    field = androidx.compose.ui.text.input.TextFieldValue(next, androidx.compose.ui.text.TextRange(colon.start + emoji.length))
                                    model.editDraft(next, draft.reply)
                                    activity.edited(next.isNotBlank())
                                    rememberEmoji(context, emoji)
                                }, contentAlignment = Alignment.Center) { Text(emoji, fontSize = 26.sp) }
                            }
                        }
                        // The reply/edit quote sits inside the input pill as a quiet header: a slim lime
                        // accent, a label, then the quoted line — no detached card.
                        val quoting = draft.reply != null && editing == null
                        androidx.compose.animation.AnimatedVisibility(visible = quoting || editing != null) {
                            val original = editing
                            val who = if (original != null) "Editing message"
                                else "Replying to " + (if (reply?.own == true) "you"
                                    else reply?.author?.ifBlank { chat.name } ?: chat.name)
                            val (icon, words) = (original ?: reply)?.let(::quoteWords) ?: (null to "Original unavailable")
                            CompositionLocalProvider(LocalBubble provides BubbleTone(false, panel(false), accentInk, subtle)) {
                                QuoteBlock(who, if (original != null) R.drawable.ic_pencil else icon, words,
                                    Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 6.dp), lines = 1, radius = 20.dp,
                                    picture = (original ?: reply)?.let { row -> (thumbnails.get(row.id) ?: model.sentThumbs[row.id])?.takeIf { row.category in listOf("Photos", "Videos") } }?.let { { SmallPicture(it) } },
                                    trailing = { Tool(R.drawable.ic_x, if (original != null) "Cancel editing" else "Cancel reply", !s.busy, 16, 40, colors.onSurface) {
                                        if (original != null) finishEdit(false) else model.editDraft(draft.text, null)
                                    } })
                            }
                        }
                        val emptyBox = draft.text.isBlank() && draft.fx == null && !fxOpen && editing == null
                        // With large text on a small phone the camera stays in the attach menu only.
                        val roomy = emptyBox && androidx.compose.ui.platform.LocalConfiguration.current.run { screenWidthDp / fontScale } >= 300
                        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                            androidx.compose.foundation.text.BasicTextField(field, {
                                field = it
                                if (it.text != draft.text) {
                                    model.editDraft(it.text, draft.reply)
                                    activity.edited(it.text.isNotBlank())
                                }
                            }, Modifier.fillMaxWidth().align(Alignment.CenterStart).focusRequester(composer)
                                .onFocusChanged { composerFocused = it.isFocused }
                                .padding(start = 18.dp, end = if (!plain) 16.dp else if (roomy) 118.dp else 82.dp, top = 10.dp, bottom = 10.dp),
                                // Typing only changes the draft on the phone: never wait for the server (a new chat, a refresh).
                                enabled = draft.file?.once != true, maxLines = 7, keyboardOptions = sentenceKeys,
                                textStyle = chatStyle(webType.bodyLarge).copy(color = colors.onSurface),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(teal),
                                decorationBox = { field ->
                                    if (draft.text.isEmpty()) Text(when {
                                        plain -> "Message"
                                        draft.file?.once == true -> "View once"
                                        else -> "Caption"
                                    }, maxLines = 1, overflow = TextOverflow.Ellipsis, color = subtle, style = webType.bodyLarge.webLine().copy(letterSpacing = 0.5.sp))
                                    field()
                                })
                            if (plain) Row(Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 4.dp)) {
                                // One place, two tools: stickers and GIFs while the box is empty, text effects once there are words for them.
                                if (emptyBox)
                                    Tool(R.drawable.ic_sticker, "Stickers and GIFs", composing, 18, 36, colors.onSurface, Modifier.popIn()) {
                                        expressionTab = 1
                                        selected = emptySet()
                                        keyboard?.hide()
                                        expressions = true
                                    }
                                else Box(Modifier.popIn()) {
                                    Tool(R.drawable.ic_sparkles, "Text style and effects", composing, 18, 36,
                                        if (draft.fx != null) Color(0xffd97706) else subtle) { fxOpen = true }
                                    if (fxOpen) FxMenu(draft.fx, { fxOpen = false }, preview = { id ->
                                        effect = PlaybackEffect(id, draft.text)
                                    }) { next -> model.styleDraft(chat.id, next) }
                                }
                                if (expressions) Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Keyboard") {
                                    expressions = false
                                    composer.requestFocus()
                                    keyboard?.show()
                                }, contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_keyboard, "Keyboard", 18, colors.onSurface) }
                                else Tool(R.drawable.ic_smile, "Emoji", true, 18, 36, colors.onSurface) {
                                    expressionTab = 0
                                    selected = emptySet()
                                    keyboard?.hide()
                                    expressions = true
                                }
                                // Gone while there are words, like the sticker button: then the room is for them.
                                if (roomy) Tool(R.drawable.ic_camera, "Camera", !s.busy, 18, 36, colors.onSurface, Modifier.popIn(), click = camera)
                            }
                        }
                        }
                        }
                        val sendHaptic = androidx.compose.ui.platform.LocalHapticFeedback.current
                        if (draft.file == null && draft.card == null && draft.text.isBlank() && viewer == null) {
                            // The bubble shows an upload's progress; the mic stays, so a voice note can go out meanwhile.
                            Box(if (holding) Modifier.size(52.dp) else Modifier.size(52.dp).popIn().island(CircleShape), contentAlignment = Alignment.Center) { microphone() }
                        }
                        else Tool(if (editing != null) R.drawable.ic_check else R.drawable.ic_send, if (editing != null) "Save edit" else "Send", enabled = (!s.busy || editing == null) && (ready || chat.self || ((s.busy || s.opening) && sec == null)) && !invalid &&
                            (draft.text.isNotBlank() || !plain) && (draft.reply == null || reply != null),
                            size = 20, box = 52, color = Look.limeInk,
                            modifier = Modifier.popIn().shadow(10.dp, CircleShape, clip = false).background(Look.limeBrush, CircleShape).clip(CircleShape),
                            hold = if (editing != null || !canSchedule || chat.group || chat.self) null else "Send later" to {
                                sendHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                                if (plain && draft.reply == null && draft.text.isNotBlank()) { keyboard?.hide(); planner = "schedule" }
                                else android.widget.Toast.makeText(context, "Send later works for text on its own.", android.widget.Toast.LENGTH_SHORT).show()
                            }) {
                            sendHaptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            activity.edited(false)
                            picking = false
                            selected = emptySet()
                            if (editing != null) finishEdit(true, draft.text)
                            else model.send()
                        }
                    }
                }
                val target = reacting?.let(byId::get)
                // The keyboard belongs to the panel's search box, and isn't just on its way out.
                val searching = keyboardOpen > 200 && !composerFocused
                if (target != null) ReactionPanel(if (searching) EMOJI_SEARCH else panelHeight, searching, { reacting = null }) { emoji ->
                    reacting = null
                    focus.clearFocus()
                    model.react(target.id, reactionValue(target.reactions, emoji))
                }
                else if (expressions && (ready || s.opening)) ExpressionPanel(chat, model, expressionTab,
                    // Searching GIFs or stickers: a shorter panel above the keyboard keeps results in view.
                    if (expressionTab == 0) (if (searching) EMOJI_SEARCH else panelHeight) else if (keyboardOpen > 200) minOf(panelHeight, 260.dp) else panelHeight, { expressionTab = it },
                    insert = { model.editDraft(draft.text + it, draft.reply); activity.edited(true) },
                    backspace = { model.editDraft(dropLastGrapheme(draft.text), draft.reply) },
                    attached = {}, typing = searching)
            }
        }
    }
    effect?.let { playing -> EffectLayer(playing) { if (effect === playing) effect = null } }
    }
}

/** A single action in the message box's place. */
@Composable
private fun BarNote(content: @Composable () -> Unit) = Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp).island()
    .heightIn(min = 52.dp), contentAlignment = Alignment.Center) { content() }

@Composable
internal fun MessageDate(day: String) {
    Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 11.dp), contentAlignment = Alignment.Center) {
        Text(day, Modifier.background(webCard, CircleShape).border(1.dp, edge, CircleShape)
            .padding(horizontal = 13.dp, vertical = 6.dp), color = MaterialTheme.colorScheme.onSurface,
            style = webText(12,16,FontWeight.Bold))
    }
}

internal fun groupSubtitle(members: List<Member>): String {
    val names = members.filterNot { it.self }.map { it.name.trim().substringBefore(' ') }.filter { it.isNotBlank() }
    return (names + if (members.any { it.self }) listOf("You") else emptyList()).joinToString(", ").ifBlank { "Group" }
}

// Softer, rounder bubbles with a small tail only on the sender's near corner of the last in a run.
internal fun bubbleShape(outgoing: Boolean, grouped: Boolean) = RoundedCornerShape(
    22.dp, 22.dp, if (outgoing && !grouped) 7.dp else 22.dp, if (!outgoing && !grouped) 7.dp else 22.dp)

internal fun groupedWith(previous: Entry?, current: Entry) =
    previous != null && !previous.system && !current.system && previous.own == current.own &&
        previous.author == current.author && previous.deleted == current.deleted &&
        messageDay(previous.timestamp) == messageDay(current.timestamp)

private val Entry.label get() = text.ifBlank { card?.title ?: media?.name ?: "Message" }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(entry: Entry, model: BlissModel, grouped: Boolean, quoted: String?, selected: Boolean, menuOpen: Boolean, busy: Boolean,
                       palette: BlissTokens.BubblePalette, query: String, selecting: Boolean, showActions: Boolean, options: @Composable () -> Unit, react: ((String) -> Unit)?, find: () -> Unit, author: () -> Unit, replay: () -> Unit, jump: () -> Unit, message: (String) -> Unit, thumbnail: @Composable (PictureLook, () -> Unit, () -> Unit) -> Boolean, once: () -> Unit, playback: ByteArray?, close: () -> Unit, preview: () -> Unit, save: () -> Unit, quotedAuthor: String? = null, quotedEntry: Entry? = null, quotedPicture: android.graphics.Bitmap? = null,
                       tally: RsvpTally? = null, answer: ((String) -> Unit)? = null, openStatus: (MessageCard.Status) -> Unit = {},
                       myId: String = "", peerName: String = "", rsvpEvent: String? = null, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val call = if (entry.system) callEvent(entry.text) else null
    if (call != null) {
        // "Missed video call" (red when you missed it), and the time.
        val id = entry.notice?.removePrefix("call:").orEmpty()
        val live by model.liveCall.collectAsStateWithLifecycle()
        live?.takeIf { it.id == id }?.let { now -> LiveCallNote(now) { model.callReturns.value++ }; return }
        val lengths by CallLengths.known.collectAsStateWithLifecycle()
        val length = if (call.outcome == "answered") (lengths ?: CallLengths.read(LocalContext.current))[id.take(16)] else null
        val missed = !entry.own && call.outcome in setOf("missed", "declined")
        ChatNote(if (call.video) R.drawable.ic_video else R.drawable.ic_phone, callSummary(entry.text, entry.own).orEmpty() + if (length != null) " · ${callClock(length.toLong())}" else "", chatTime(entry.timestamp),
            if (missed) colors.error else subtle)
        return
    }
    // N58: an RSVP is a small centred line, not a bubble.
    (entry.card as? MessageCard.Rsvp)?.takeIf { !entry.deleted }?.let { card ->
        RsvpLine(if (entry.own) "You" else entry.author.ifBlank { peerName.ifBlank { "They" } }, card, rsvpEvent, chatTime(entry.timestamp))
        return
    }
    val blissKind = entry.notice
    if (entry.system && blissKind != null && (blissKind.startsWith("approval") || blissKind == "notice" || blissKind == "recovery-tip")) {
        BlissNote(entry, blissKind, busy, model::decideRequest) { model.startRecoverySetup() }
        return
    }
    if (entry.system) {
        val locked = entry.text.startsWith("\uD83D\uDD12")
        ChatNote(R.drawable.ic_lock.takeIf { locked || entry.text.contains("security code", true) },
            entry.text.removePrefix("\uD83D\uDD12").trim().replace(Regex("\\s+"), " ").removeSuffix(" Tap to verify."), tint = accentInk, quiet = true)
        return
    }
    val outgoing = entry.own && !entry.system
    val selectable = selecting && !entry.system && !entry.deleted
    val marked by androidx.compose.animation.animateColorAsState(if (menuOpen) selectedBg else if (selected) Look.lime1.copy(alpha = .3f)
        else Look.lime1.copy(alpha = 0f), androidx.compose.animation.core.tween(140), label = "marked")
    // Only a reaction that arrives while you watch pops; scrolling past older ones stays calm.
    val reactedBefore = remember(entry.id) { entry.reactions.isNotEmpty() }
    Box(Modifier.fillMaxWidth().padding(top = if (grouped) 2.dp else 14.dp)
        .background(marked)) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp).padding(vertical = 2.dp), contentAlignment = when {
                entry.system -> Alignment.Center
                outgoing -> Alignment.CenterEnd
                else -> Alignment.CenterStart
            }) {
            val actionWidth = 0.dp
            // Like WhatsApp: one to three emoji on their own are shown large, without a bubble.
            val jumbo = remember(entry.text) { jumboEmoji(entry.text) }.takeIf {
                entry.media == null && entry.card == null && quoted == null && entry.once == null && !entry.deleted && entry.fx?.style == null
            } ?: 0
            val bare = jumbo > 0 || entry.media?.kind == "sticker" && entry.text.isBlank() && quoted == null
            Row(if (selectable) Modifier.clearAndSetSemantics {} else Modifier, verticalAlignment = Alignment.Top) {
                val file = entry.media
                val voice = file != null && file.playable && !file.video && !file.image
                val document = file != null && !file.playable && !file.image && !file.video
                // Drawn as a picture that runs to the bubble's edge. Stickers stand free; Android 8.0 can't show a video's picture.
                val picture = file != null && file.kind != "sticker" && entry.category in listOf("Photos", "Videos") && !(file.video && android.os.Build.VERSION.SDK_INT < 27)
                val onceWords = onceWords(entry)
                val headed = !grouped && !entry.own && entry.author.isNotBlank() || entry.forwarded && !entry.deleted || entry.fx?.gift == true || quoted != null
                val card = entry.card
                val plain = !(voice || document || onceWords != null || card is MessageCard.Contact || card is MessageCard.Event)
                val padX = if (bare) 2.dp else if (plain) 15.dp else 12.dp
                val padY = if (bare) 2.dp else if (plain) 10.dp else 12.dp
                CompositionLocalProvider(LocalBubble provides bubbleTone(outgoing, palette, padX, padY, headed, !grouped)) {
                Box {
                Surface(Modifier.padding(bottom = if (entry.reactions.isNotEmpty()) 16.dp else 0.dp)
                    .widthIn(max = (this@BoxWithConstraints.maxWidth * .82f - actionWidth).let { if (picture || card is MessageCard.Place) minOf(it, PICTURE_BUBBLE) else it }),
                    shape = bubbleShape(outgoing, grouped || entry.system),
                    border = if (bare) null else BorderStroke(1.dp, if (outgoing) Color(palette.border) else edge),
                    color = if (bare) Color.Transparent else if (outgoing) Color(palette.bg) else webCard,
                    contentColor = if (outgoing) Color(palette.fg) else colors.onSurface) {
                    Column(Modifier.semantics { this.selected = selected }.combinedClickable(
                        enabled = !busy && !entry.system && !entry.deleted,
                        onLongClickLabel = "Select message", onLongClick = toggle,
                        onClick = { if (selecting) toggle() })
                        .padding(horizontal = padX, vertical = padY)) {
                        if (!grouped && !entry.own && entry.author.isNotBlank()) Text(entry.author,
                            Modifier.clickable(enabled = !busy && entry.authorId.isNotBlank(), onClick = author).padding(bottom = 4.dp),
                            style = webType.labelMedium, fontWeight = FontWeight.SemiBold, color = accentInk)
                        if (entry.forwarded && !entry.deleted) Row(Modifier.padding(bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Glyph(R.drawable.ic_forward, size = 13, color = LocalContentColor.current.copy(alpha = .6f))
                            Text("Forwarded", Modifier.padding(start = 4.dp), style = webText(12, 16).copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                                color = LocalContentColor.current.copy(alpha = .6f))
                        }
                        if (entry.fx?.gift == true) Row(Modifier.padding(bottom = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Glyph(R.drawable.ic_gift, size = 13, color = LocalBubble.current.accent)
                            Text(if (outgoing) "Sent as a gift" else "Gift", style = webType.labelMedium.webLine(), color = LocalBubble.current.accent)
                        }
                        if (quoted != null) {
                            val (icon, words) = quotedEntry?.let(::quoteWords) ?: (null to quoted)
                            QuoteBlock(quotedAuthor, icon, words, Modifier.bleed(minOf(padX, 5.dp)).padding(bottom = 7.dp).widthIn(min = 170.dp).clip(RoundedCornerShape(14.dp))
                                .clickable(enabled = !busy, onClickLabel = "Jump to message", onClick = jump), picture = quotedPicture?.let { { SmallPicture(it) } })
                        }
                        val time = remember(entry.timestamp) {
                            DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(entry.timestamp * 1000))
                        }
                        val matchStyle = androidx.compose.ui.text.SpanStyle(
                            background = Color(0xFFFDE68A), color = Color(0xFF020617))
                        val marks = listOfNotNull(R.drawable.ic_timer.takeIf { entry.expires > 0 }, R.drawable.ic_pin.takeIf { entry.pinned }, R.drawable.star_filled.takeIf { entry.starred })
                        val stamp = Stamp(if (entry.edited) "Edited  $time" else time, if (outgoing && !entry.deleted) entry.status else "", marks)
                        // Without words of its own, a card keeps the time on its last line.
                        val stampInCard = entry.text.isBlank() && (voice || document || card is MessageCard.Event) || onceWords != null
                        val stampLine: (@Composable () -> Unit)? = if (stampInCard) { { StampLine(stamp) } } else null
                        when (card) {
                            null -> Unit
                            is MessageCard.Event -> EventBubble(card, tally, !busy && !selected && !selecting, answer, stampLine)
                            is MessageCard.Status -> StatusQuote(card, card.owner == myId, outgoing, !busy && !selecting) { openStatus(card) }
                            is MessageCard.Rsvp -> Unit
                            else -> CardBubble(card, !busy && !selected, message, query, matchStyle, outgoing)
                        }
                        if (onceWords != null) {
                            val open = entry.once != null
                            Row(Modifier.width(210.dp).then(if (open) Modifier.combinedClickable(enabled = !busy, onClickLabel = "Open once",
                                onLongClick = toggle, onClick = { if (selecting) toggle() else once() }) else Modifier),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CardTile { OnceMark(if (open || onceWords.second != "Opened") LocalBubble.current.accent else LocalBubble.current.muted) }
                                CardWords(androidx.compose.ui.text.AnnotatedString(onceWords.first), onceWords.second, stampLine, Modifier.weight(1f))
                            }
                        }
                        var overlay = false
                        if (file != null) {
                            if (voice) VoiceNote(file, entry.id, !busy, LocalBubble.current.accent, LocalBubble.current.muted, { if (selecting) toggle() else preview() }, stampLine)
                            else if (document) FileCard(highlighted(file.name, query, matchStyle),
                                android.text.format.Formatter.formatShortFileSize(LocalContext.current, file.size.toLong()), !busy, stampLine,
                                { if (selecting) toggle() else save() }, toggle,
                                // Your own file is already on this phone; the whole card still saves it.
                                if (outgoing) null else { { CardRound("Save ${file.name}", !busy, click = { if (selecting) toggle() else save() }) { Glyph(R.drawable.ic_download, size = 19, color = it) } } })
                            else {
                                val foot = entry.text.isBlank() || file.frame.writes(entry.text)
                                val onPicture = stamp.takeIf { foot }
                                if (picture) Box(Modifier.pictureEdge(foot).padding(bottom = if (foot) 0.dp else 7.dp)) { overlay = thumbnail(PictureLook(pictureShape(foot), onPicture), preview, toggle) }
                                else overlay = thumbnail(PictureLook(androidx.compose.ui.graphics.RectangleShape, onPicture), preview, toggle)
                            }
                            if (!voice && !document && (!overlay || query.isNotBlank() && file.name.contains(query.trim(), true)))
                                Text(highlighted(file.name, query, matchStyle), maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                            if (!voice && !document && !overlay) {
                                Text(android.text.format.Formatter.formatShortFileSize(LocalContext.current, file.size.toLong()),
                                    style = MaterialTheme.typography.bodySmall)
                                if (playback != null) InlinePlayer(playback, file.video, close)
                                Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (file.playable && playback == null) CardButton("Play", enabled = !busy, click = preview)
                                    if (file.image) CardButton("View", enabled = !busy, click = preview)
                                    CardButton("Save", enabled = !busy, click = save)
                                }
                            }
                        }
                        // Everything a picture without words has to say is on the picture.
                        val footer = !stampInCard && !(overlay && (entry.text.isBlank() || file?.frame.writes(entry.text)))
                        // Like the web: a preview card for the first link of a plain (not end-to-end encrypted) text.
                        val previewChat = model.screen.value.selected?.id
                        if (previewChat != null && remember(entry) { wantsPreview(entry) })
                            LinkPreviewCard(model, previewChat, entry, outgoing, !busy && !selecting)
                        val linkContext = LocalContext.current
                        if (footer) {
                            val body = androidx.compose.ui.text.buildAnnotatedString {
                                // A message encrypted only for your other devices: say so quietly, like WhatsApp's notices.
                                val sealed = entry.deleted || (!entry.readable && entry.media == null && entry.text.startsWith("Encrypted message"))
                                if (sealed) {
                                    pushStyle(androidx.compose.ui.text.SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                                        color = (if (outgoing) Color(palette.muted) else subtle)))
                                    append(when {
                                        entry.deleted && outgoing -> "You deleted this message"
                                        entry.deleted -> "This message was deleted"
                                        else -> "Sent before this phone was linked"
                                    })
                                    pop()
                                }
                                pushStyle(fxSpan(entry.fx?.style))
                                if (jumbo > 0) pushStyle(androidx.compose.ui.text.SpanStyle(fontSize = when (jumbo) { 1 -> 46.sp; 2 -> 38.sp; else -> 32.sp }))
                                val textStart = length
                                if (!sealed) append(highlighted(if (entry.fx?.style == "strong") entry.text.uppercase() else entry.text,
                                    query, matchStyle))
                                // Tappable http(s) links; while selecting, a tap selects instead.
                                if (!sealed && entry.fx?.style != "strong" && jumbo == 0)
                                    addLinks(entry.text, textStart, Color.Unspecified) { href -> if (selecting) toggle() else openLink(linkContext, href) }
                                if (jumbo > 0) pop()
                                pop()
                            }
                            val sealed = entry.deleted || (!entry.readable && entry.media == null && entry.text.startsWith("Encrypted message"))
                            TimedMessage(body, stamp.time, if (outgoing) Color(palette.muted) else subtle, stamp.status, Color(palette.read),
                                marks, if (entry.text.isBlank() && !sealed) Modifier.align(Alignment.End).padding(top = if (card != null) 8.dp else 0.dp)
                                    else if (voice || document || card != null && card !is MessageCard.Status) Modifier.padding(top = 7.dp) else Modifier,
                                icon = if (!sealed) null else if (entry.deleted) R.drawable.ic_ban else R.drawable.ic_lock)
                        }
                    }
                }
                // Like WhatsApp: reactions sit in a pill overlapping the bubble's bottom edge.
                if (entry.reactions.isNotEmpty()) Surface(Modifier.align(if (outgoing) Alignment.BottomEnd else Alignment.BottomStart)
                    .popIn(!reactedBefore).bumpOn(entry.reactions.map { it.emoji }).padding(horizontal = 10.dp), shape = RoundedCornerShape(14.dp), color = webPopover,
                    border = BorderStroke(1.5.dp, colors.background), shadowElevation = 1.dp) {
                    Box(Modifier.padding(horizontal = 2.dp)) { ReactionChips(entry, model, if (busy || selecting) null else react) }
                }
                entry.fx?.effect?.let { id ->
                    Box(Modifier.align(if (outgoing) Alignment.TopStart else Alignment.TopEnd)
                        .offset(x = if (outgoing) (-10).dp else 10.dp, y = (-8).dp).size(26.dp)
                        .background(webCard, CircleShape).border(1.dp, edge, CircleShape)
                        .clip(CircleShape).clickable(enabled = !busy, onClickLabel = "Replay " + sendEffects[id], onClick = replay),
                        contentAlignment = Alignment.Center) {
                        Glyph(R.drawable.ic_sparkles, size = 14, color = accentInk)
                    }
                }
                }

                }
                if (showActions && react != null) ReactionBar(entry, outgoing, react, find)
            }
        }
        if (selectable) Box(Modifier.matchParentSize().semantics { this.selected = selected; contentDescription = entry.label }
            .clickable(enabled = !busy, onClickLabel = if (selected) "Deselect message" else "Select message", onClick = toggle)
            .padding(start = 12.dp), contentAlignment = Alignment.CenterStart) {}
    }
}

@Composable
private fun BubbleActions(entry: Entry, model: BlissModel, busy: Boolean, react: ((String) -> Unit)?,
                          options: @Composable () -> Unit, outgoing: Boolean) {
    if (outgoing) options()
    Spacer(Modifier.width(8.dp))
    if (react != null) {
        ReactionButton(entry, model, !busy, react)
        Spacer(Modifier.width(8.dp))
    }
    if (!outgoing) options()
}

internal fun chatMenuWidth(screenWidth: Int) = (screenWidth - 152).coerceIn(168, 320)

@Composable
internal fun MenuHeading(label: String) {
    Text(label, Modifier.padding(15.dp, 6.dp), style = webText(12,16,FontWeight.Bold).webLine(), color = subtle)
}

@Composable
internal fun MenuAction(icon: Int, label: String, detail: String? = null, danger: Boolean = false,
                       enabled: Boolean = true, next: Boolean = false, click: () -> Unit) {
    val ink = if (!enabled) subtle else if (danger) MaterialTheme.colorScheme.error else LocalContentColor.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 7.dp).heightIn(min = 40.dp)
        .clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, onClick = click).padding(10.dp, 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Glyph(icon, size = 16, color = ink)
        Text(label, Modifier.weight(1f), color = ink, style = webType.bodyMedium.webLine())
        if (detail != null) Text(detail, color = subtle, style = webType.bodySmall.webLine())
        if (next) Glyph(R.drawable.ic_chevronright, size = 16, color = subtle)
    }
}

// Measure the time and receipt together so a narrow bubble never strands a checkmark.
@Composable
internal fun TimedMessage(body: androidx.compose.ui.text.AnnotatedString, time: String, muted: Color,
                         status: String, read: Color, marks: List<Int> = emptyList(), modifier: Modifier = Modifier, /** A symbol before the words. */ icon: Int? = null) {
    androidx.compose.ui.layout.Layout(modifier = modifier, content = {
        if (body.isNotEmpty() && icon != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Glyph(icon, size = 15, color = muted)
            Text(body, style = chatStyle(webType.bodyMedium.webLine().copy(letterSpacing = .2.sp)))
        }
        else if (body.isNotEmpty()) Text(body, style = chatStyle(webType.bodyMedium.webLine().copy(letterSpacing = .2.sp)))
        if (time.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            marks.forEach { Glyph(it, size = 12, color = muted) }
            Text(time, color = muted, style = webType.bodySmall.webLine(), maxLines = 1)
            receiptIcon(status)?.let { icon ->
                // Like WhatsApp: grey ticks for sent and delivered, bright blue once read, whatever the bubble colour.
                Glyph(icon, status, 16, when (status) {
                    "read" -> if (night) Color(0xFF53BDEB) else Color(0xFF0B93E0)
                    "failed" -> MaterialTheme.colorScheme.error
                    "sending" -> muted
                    else -> if (night) Color(0x99FFFFFF) else Color(0xFF667781)
                })
            }
        }
    }) { children, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val text = if (body.isEmpty()) null else children.first().measure(loose)
        val stamp = if (time.isEmpty()) null else children.last().measure(loose)
        val gap = if (text != null && stamp != null) 8.dp.roundToPx() else 0
        val combined = (text?.width ?: 0) + gap + (stamp?.width ?: 0)
        val wrap = combined > constraints.maxWidth
        val width = if (wrap) constraints.maxWidth else combined.coerceAtLeast(constraints.minWidth)
        val line = maxOf(stamp?.height ?: 0, 20.sp.roundToPx())
        val height = if (wrap) (text?.height ?: 0) + line else maxOf(text?.height ?: 0, line)
        layout(width, height.coerceIn(constraints.minHeight, constraints.maxHeight)) {
            text?.placeRelative(0, 0)
            stamp?.placeRelative(width - stamp.width, height - line + (line - stamp.height) / 2)
        }
    }
}

/** How many emoji a message is, when it is only one to three emoji; otherwise 0. */
internal fun jumboEmoji(text: String): Int {
    val t = text.trim()
    if (t.isEmpty() || t.length > 40) return 0
    val it = java.text.BreakIterator.getCharacterInstance()
    it.setText(t)
    var count = 0
    var start = it.first()
    var end = it.next()
    while (end != java.text.BreakIterator.DONE) {
        val g = t.substring(start, end)
        if (g.isBlank()) { start = end; end = it.next(); continue }
        val cp = g.codePointAt(0)
        val emoji = cp >= 0x1F000 || cp in 0x2300..0x2BFF || cp in 0x3030..0x303D || cp == 0x00A9 || cp == 0x00AE ||
            cp in 0x2100..0x21FF && g.length > 1 || (cp in 0x30..0x39 || cp == 0x23 || cp == 0x2A) && g.contains('\u20E3')
        if (!emoji) return 0
        if (++count > 3) return 0
        start = end; end = it.next()
    }
    return count
}

/** A gift from someone else, still wrapped: tap to unwrap it, like the web. */
@Composable
private fun WrappedGift(entry: Entry, unwrap: () -> Unit) {
    var opening by remember { mutableStateOf(false) }
    val idle = androidx.compose.animation.core.rememberInfiniteTransition(label = "gift")
    val tilt by idle.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(
        androidx.compose.animation.core.tween(2400, easing = androidx.compose.animation.core.LinearEasing)), label = "tilt")
    val open = remember { androidx.compose.animation.core.Animatable(0f) }
    LaunchedEffect(opening) {
        if (opening) { open.animateTo(1f, androidx.compose.animation.core.tween(650)); unwrap() }
    }
    // Idle: a short wiggle every 2.4 s. Opening: squash, then grow and fade out.
    val wiggle = if (tilt >= .7f) (kotlin.math.sin(((tilt - .7f) / .3f * 6f * Math.PI).toDouble()) * 8.0 * ((1f - tilt) / .3f)).toFloat() else 0f
    val p = open.value
    val scale = if (p < .3f) 1f - p / .3f * .15f else .85f + (p - .3f) / .7f * 1.35f
    val time = remember(entry.timestamp) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(entry.timestamp * 1000)) }
    Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 13.dp), contentAlignment = Alignment.CenterStart) {
        Column(Modifier.width(232.dp).clip(bubbleShape(false, false)).background(webCard).border(1.dp, edge, bubbleShape(false, false))
            .clickable(enabled = !opening, onClickLabel = "Unwrap gift") { opening = true }
            .semantics { contentDescription = "Gift message. Tap to unwrap" }.padding(start = 12.dp, end = 12.dp, top = 22.dp, bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.graphicsLayer {
                rotationZ = if (opening) (if (p < .55f) -6f + p / .55f * 14f else 8f * (1 - p)) else wiggle
                scaleX = scale; scaleY = scale; alpha = if (p > .6f) 1f - (p - .6f) / .4f else 1f
            }.size(76.dp).background(Look.limeBrush, CircleShape), contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_gift, size = 36, color = Look.limeInk) }
            Text(if (opening) "Unwrapping…" else "You got a gift", Modifier.padding(top = 14.dp), style = webType.bodyLarge.webLine(), fontWeight = FontWeight.SemiBold)
            Text("Tap to unwrap", style = webType.bodySmall.webLine(), color = subtle)
            Text(time, Modifier.align(Alignment.End), style = webType.bodySmall.webLine(), color = subtle)
        }
    }
}

/** WhatsApp's reaction bar: floats above a long-pressed message, with + for every emoji in the keyboard's place. */
@Composable
private fun ReactionBar(entry: Entry, outgoing: Boolean, react: (String) -> Unit, find: () -> Unit) {
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.roundToPx() }
    val position = remember(outgoing, gap) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset {
                val x = if (outgoing) anchorBounds.right - popupContentSize.width else anchorBounds.left
                val above = anchorBounds.top - gap - popupContentSize.height
                val y = if (above > windowSize.height / 8) above else anchorBounds.bottom + gap
                return androidx.compose.ui.unit.IntOffset(x.coerceIn(gap, maxOf(gap, windowSize.width - popupContentSize.width - gap)),
                    y.coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height)))
            }
        }
    }
    androidx.compose.ui.window.Popup(position, properties = androidx.compose.ui.window.PopupProperties(focusable = false)) {
        val enter = remember { androidx.compose.animation.core.Animatable(.6f) }
        LaunchedEffect(Unit) { enter.animateTo(1f, androidx.compose.animation.core.spring(.55f, 700f)) }
        Surface(Modifier.graphicsLayer { scaleX = enter.value; scaleY = enter.value; alpha = ((enter.value - .6f) / .4f).coerceIn(0f, 1f)
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (outgoing) 1f else 0f, 1f) },
            shape = RoundedCornerShape(28.dp), color = webPopover, shadowElevation = 8.dp, border = BorderStroke(1.dp, edge)) {
            Column(Modifier.padding(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    quickReactions.forEach { ReactionChoice(it, entry, react) }
                    Box(Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
                        .clickable(onClickLabel = "More reactions", onClick = find), contentAlignment = Alignment.Center) {
                        Glyph(R.drawable.ic_plus, size = 18)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReactionChoice(emoji: String, entry: Entry, react: (String) -> Unit) {
    val mine = entry.reactions.any { it.mine && it.emoji == emoji }
    Box(Modifier.size(44.dp).clip(CircleShape).background(if (mine) selectedBg else Color.Transparent)
        .clickable(onClickLabel = if (mine) "Remove $emoji" else "React with $emoji") { react(emoji) },
        contentAlignment = Alignment.Center) { Text(emoji, fontSize = 26.sp) }
}

/** The bubble for a file, voice note or card on its way: its own preview with a round progress ring and an X. */
@Composable
private fun SendingBubble(draft: Draft, palette: BlissTokens.BubblePalette, model: BlissModel,
                          /** A message waiting in the offline outbox (clock; X removes it). */ queuedId: String? = null,
                          /** A voice note sent beside other uploads: its X stops only itself. */ voiceId: String? = null,
                          /** Attachments uploading: their own progress and X. */ job: Outgoing? = null) {
    val uploaded = job?.percent?.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val file = draft.file
    val percent = uploaded?.value
    val preview by produceState<android.graphics.Bitmap?>(null, file, queuedId) {
        if (queuedId != null) {
            val op = model.offlineOps.value.firstOrNull { it.id == queuedId } ?: return@produceState
            value = model.queuedPreview(op)
            return@produceState
        }
        if (file == null || file.once || !(file.visual)) return@produceState
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val bytes = file.bytes ?: file.uri?.let { context.contentResolver.openInputStream(it)?.use { s -> s.readBytes() } }
                    ?: return@runCatching null
                if (file.mime.startsWith("image/")) scaledPhoto(bytes, 480)
                else clipFrame(bytes, 480, file.cut?.start ?: 0)
            }.getOrNull()
        }
    }
    val stopLabel = if (queuedId != null) "Remove from outbox" else "Stop sending"
    fun stop() { if (queuedId != null) model.cancelOp(queuedId) else if (voiceId != null) model.cancelVoice(voiceId) else job?.cancel() }
    // Waiting for a connection there is no ring (nothing is happening yet), just a way to remove it.
    @Composable fun BoxScope.Stopper(tint: Color, size: Int) {
        if (queuedId == null) ProgressRing(percent, tint, size.dp)
        Glyph(R.drawable.ic_x, stopLabel, 16, tint)
    }
    @Composable fun StopRound() = CardRound(stopLabel, click = ::stop) { Stopper(it, 36) }
    val waiting = if (queuedId != null) "Waiting" else if (percent != null && percent in 1..99) "$percent%" else "Sending"
    val left = if (draft.remaining.isNotEmpty() || draft.sentCount > 0) (if (draft.sentCount > 0) "${draft.sentCount} sent · " else "") + "${draft.remaining.size + 1} left" else null
    val picture = file != null && file.visual && !file.once
    val written = draft.text.isNotBlank() && !file?.frame.writes(draft.text)
    val small = picture || draft.card is MessageCard.Place
    Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 2.dp), contentAlignment = Alignment.CenterEnd) {
        CompositionLocalProvider(LocalBubble provides bubbleTone(true, palette, if (small) 15.dp else 12.dp, if (small) 10.dp else 12.dp)) {
            val tone = LocalBubble.current
            @Composable fun Clock() = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (left != null) Text(left, style = webType.bodySmall.webLine(), color = tone.muted)
                Glyph(R.drawable.ic_clock, "Sending", 14, tone.muted)
            }
            Surface(shape = bubbleShape(true, false), color = Color(palette.bg), contentColor = Color(palette.fg), border = BorderStroke(1.dp, Color(palette.border))) {
                Column(Modifier.widthIn(max = if (small) PICTURE_BUBBLE else CARD_WIDTH + 24.dp).padding(horizontal = tone.padX, vertical = tone.padY)) {
                    val image = preview
                    when {
                        draft.card != null -> Box {
                            CardBubble(draft.card, false, {}, "", androidx.compose.ui.text.SpanStyle(), true)
                            (draft.card as? MessageCard.Event)?.let { EventBubble(it, null, false, null) }
                            PictureDisc(44.dp, Modifier.align(Alignment.Center).clip(CircleShape).clickable(onClickLabel = stopLabel, onClick = ::stop)) { Stopper(Color.White, 36) }
                        }
                        picture && file?.frame != null && image != null -> Framed(file.frame, framedRatio(image), Modifier.heightIn(max = 320.dp), draft.text) {
                            SmallPicture(image)
                            PictureDisc(modifier = Modifier.align(Alignment.Center).clip(CircleShape).clickable(onClickLabel = stopLabel, onClick = ::stop)) { Stopper(Color.White, 46) }
                            if (!written) PictureChip(Modifier.align(Alignment.BottomEnd)) { ChipText(left ?: waiting); Glyph(R.drawable.ic_clock, size = 14, color = Color.White) }
                        }
                        picture && file != null -> Box(Modifier.pictureEdge(!written).width(PICTURE_BUBBLE - 8.dp).aspectRatio(
                            // The same frame as the sent bubble, so nothing resizes when it goes out.
                            if (file.kind == "gif" && image != null && image.height > 0) (image.width.toFloat() / image.height).coerceIn(.6f, 1.8f) else 1.2f)
                            .clip(pictureShape(!written)).background(tone.tile), contentAlignment = Alignment.Center) {
                            if (image != null) SmallPicture(image)
                            PictureDisc(modifier = Modifier.clip(CircleShape).clickable(onClickLabel = stopLabel, onClick = ::stop)) { Stopper(Color.White, 46) }
                            if (!written) PictureChip(Modifier.align(Alignment.BottomEnd)) { ChipText(left ?: waiting); Glyph(R.drawable.ic_clock, size = 14, color = Color.White) }
                        }
                        file != null && file.recording -> Row(Modifier.width(CARD_WIDTH), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StopRound()
                            CardWords(androidx.compose.ui.text.AnnotatedString("Voice message"), voiceClock((file.duration ?: 0).toLong()), { Clock() }, Modifier.weight(1f))
                        }
                        file != null && file.once -> Row(Modifier.width(CARD_WIDTH), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CardTile { OnceMark(tone.accent) }
                            CardWords(androidx.compose.ui.text.AnnotatedString(if (file.mime.startsWith("video/")) "Video" else "Photo"), "View once · $waiting", { Clock() }, Modifier.weight(1f))
                            StopRound()
                        }
                        file != null -> FileCard(androidx.compose.ui.text.AnnotatedString(file.name), waiting, false, if (written) null else { { Clock() } }, null, null) { StopRound() }
                    }
                    if (written) Text(draft.text, Modifier.padding(top = 7.dp), style = chatStyle(webType.bodyMedium), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (written || draft.card != null) Box(Modifier.align(Alignment.End).padding(top = 4.dp)) { Clock() }
                }
            }
        }
    }
}
