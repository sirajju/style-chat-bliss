package app.bliss.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.input.nestedscroll.nestedScroll
import kotlin.math.abs
import androidx.compose.foundation.pager.rememberPagerState
import kotlinx.coroutines.flow.first
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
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
    val savedEpoch by model.savedEpoch.collectAsStateWithLifecycle()
    val chatScroll = rememberLazyListState()
    var query by remember { mutableStateOf("") }
    var view by remember { mutableStateOf("") }
    var panel by remember { mutableStateOf("") }
    var managing by remember { mutableStateOf<String?>(null) }
    var options by remember { mutableStateOf<String?>(null) }
    var quick by remember { mutableStateOf(false) }
    // Screens opened over the home, deepest last. Settings screens stay open while Profile, Privacy or Backup
    // covers them, so Back returns there; New chat, Search and the like close when a chat opens.
    var stack by rememberSaveable(s.account?.id, stateSaver = settingsStack) { mutableStateOf(emptyList<String>()) }
    fun open(name: String) { if (stack.lastOrNull() != name) stack = stack + name }
    fun up() { stack = stack.dropLast(1) }
    var profile by remember(s.account?.id) { mutableStateOf(model.homeProfile) }
    LaunchedEffect(s.account?.id) {
        if (s.account != null) profile = withContext(Dispatchers.IO) { runCatching { model.homeProfile ?: model.loadHomeProfile() }.getOrNull() ?: profile }
        if (s.account != null) model.preload()
    }
    if (panel.isNotEmpty()) DeliveryPanel(s, model, panel) { panel = "" }
    s.chats.find { it.id == managing }?.let { chat -> ChatControls(chat, model, true) { managing = null } }
    fun home() { stack = emptyList() }
    // N58: after a reset, close Settings and show the empty chat list with its notice.
    val resets by model.resetEpoch.collectAsStateWithLifecycle()
    LaunchedEffect(resets) { if (resets > 0) home() }
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    val feed by model.statusFeed.collectAsStateWithLifecycle()
    LaunchedEffect(s.chats, feed) {
        while (true) {
            now = System.currentTimeMillis() / 1000
            // Wakes when a mute or a contact's update runs out.
            val end = (s.chats.map { it.mutedUntil } + feed.orEmpty().map { it.created + 86400 }).filter { it > now }.minOrNull() ?: break
            delay((end - now) * 1000)
        }
    }
    val drafts by model.draftState.collectAsStateWithLifecycle()
    val pending by model.localTexts.collectAsStateWithLifecycle()
    // A photo with a ring opens that contact's update; any other photo opens the contact or group details.
    val live = remember(feed, s.chats, now) { liveStatuses(feed.orEmpty(), s.chats, now) }
    val watched by model.watchedStatuses.collectAsStateWithLifecycle()
    var watching by remember(s.account?.id) { mutableStateOf<String?>(null) }
    watching?.let { id ->
        val row = live[id]
        val chat = s.chats.find { it.id == id }
        if (row != null && chat != null) StatusPeek(row, chat.namedFor(s.account), model) { watching = null }
        else LaunchedEffect(id) { watching = null }
    }
    var info by rememberSaveable(s.account?.id) { mutableStateOf<String?>(null) }
    var infoMember by rememberSaveable(s.account?.id) { mutableStateOf<String?>(null) }
    var blocking by remember { mutableStateOf<String?>(null) }
    s.chats.find { it.id == info }?.let { InfoPeek(it.namedFor(s.account), infoMember, s, model, member = { id -> info = it.id; infoMember = id },
        block = { blocking = it.id }) { info = null; infoMember = null } }
    s.chats.find { it.id == blocking }?.let { ContactDialog(it.namedFor(s.account), model, s.busy) { blocking = null } }
    val archived = s.chats.filter { it.archived }
    val visible = homeChats(s.chats.map { it.namedFor(s.account) }, query, view)
    val searching = query.isNotBlank()
    val enabled = !s.busy && s.account != null
    BackHandler(query.isNotEmpty() || view.isNotEmpty()) { if (query.isNotEmpty()) query = "" else view = "" }
    if (quick) QuickSwitch(s, model) { quick = false }
    var camera by rememberSaveable(s.account?.id) { mutableStateOf(false) }
    // Opened from Updates, the camera makes a status; from the other tabs, a message.
    var cameraStatus by rememberSaveable(s.account?.id) { mutableStateOf(false) }
    if (camera) CameraPage(model, if (cameraStatus) "My status" else "",
        if (cameraStatus) ({ taken -> model.statusShot.value = taken }) else null, effects = handsAble) { camera = false }
    val shot by model.captured.collectAsStateWithLifecycle()
    val tab = when (s.page) { Page.Updates -> "updates"; Page.Calls -> "calls"; else -> "chats" }
    // The tabs live in a pager, so they slide: swipe or tap. The pager decides which tab shows and tells the
    // model once it settles; it is never driven back by its own navigation.
    val scope = rememberCoroutineScope()
    var button by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Unspecified) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val mic = remember(model) { MicRig(context.applicationContext, context::say) { model.voiceTaken.value = it } }
    // A chat opening over the list ends the recording; it waits here for when you come back.
    DisposableEffect(mic) { onDispose { mic.end(true, quiet = true) } }
    val spoken by model.voiceTaken.collectAsStateWithLifecycle()
    spoken?.let { SendVoiceTo(it, s, model) { model.voiceTaken.value = null } }
    val pages = listOf("chats", "updates", "calls", "you")
    val pager = rememberPagerState(initialPage = pages.indexOf(tab).coerceAtLeast(0)) { pages.size }
    val shownTab = pages[pager.currentPage]
    // Over the camera: Back from here returns to it to take another.
    shot?.let { SendTo(it, s, model, picked = { camera = false }, status = {
        camera = false
        model.statusShot.value = it
        model.captured.value = null
        scope.launch { pager.animateScrollToPage(1) }
    }) { model.captured.value = null; it.discard() } }
    // Back from any tab other than Chats returns to Chats (so Back works on the You/Settings tab too).
    BackHandler(stack.isEmpty() && pager.currentPage != 0) { scope.launch { pager.animateScrollToPage(0) } }
    // Fire after the slide fully settles: the pages show cached data as they slide in (Updates from
    // model.statusRows, Calls from cachedCalls), so the network refresh and state churn wait until the
    // motion has stopped — otherwise the refresh janks the tail of the slide.
    LaunchedEffect(pager.settledPage) {
        snapshotFlow { pager.isScrollInProgress }.first { !it }
        when (pages.getOrNull(pager.settledPage)) {
            "chats" -> if (s.page != Page.Chats) model.navigate(Page.Chats)
            "updates" -> if (s.page != Page.Updates) model.navigate(Page.Updates)
            "calls" -> if (s.page != Page.Calls) model.calls()
        }
    }
    // Follow the model only when navigation comes from elsewhere (a notification, back from a chat).
    // Never yank away from the You tab (page 3), which has no model page of its own.
    LaunchedEffect(tab) {
        val target = pages.indexOf(tab).coerceAtLeast(0)
        if (!pager.isScrollInProgress && pager.currentPage != target && pager.targetPage != target && pager.currentPage != 3)
            pager.animateScrollToPage(target)
    }
    /** A settings row: a tab, a panel, a chat list filter, or a screen of its own. */
    fun setting(name: String) {
        when (name) {
            "Tour" -> { home(); scope.launch { pager.scrollToPage(0) }; model.tourSteps = tourWhole; model.tour.value = true }
            "Outbox" -> panel = "outbox"
            "Unread", "Groups" -> { view = name; query = ""; home(); scope.launch { pager.scrollToPage(0) } }
            "Updates" -> { home(); scope.launch { pager.scrollToPage(1) } }
            "Calls" -> { home(); scope.launch { pager.scrollToPage(2) } }
            else -> open(name)
        }
    }
    val screen = androidx.compose.ui.platform.LocalConfiguration.current
    val wide = screen.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    // The style's scene needs a tall phone; anywhere else the list keeps the room.
    val style = Look.style
    val scenery = style != AppStyle.Classic && Look.scenery && !wide && screen.screenWidthDp < 600 && screen.screenHeightDp >= 560
    val density = androidx.compose.ui.platform.LocalDensity.current
    val room = with(density) { sceneRoom.toPx() }
    val fold = rememberSaveable(room, saver = androidx.compose.runtime.saveable.Saver({ it.gone }, { SceneFold(room, it) })) { SceneFold(room, 0f) }
    fold.long = { chatScroll.canScrollForward }
    var titleHeight by remember { mutableIntStateOf(with(density) { 56.dp.roundToPx() }) }
    // How much of the screen above belongs to the clock; 0 while a bar of ours is in between.
    val clock = WindowInsets.statusBars.getTop(density)
    var above by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().background(sidebar).pointerInput(model) {
        // Any touch wakes the character on the bar; the touch itself goes on to where it belongs.
        awaitPointerEventScope { while (true) if (awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).type == androidx.compose.ui.input.pointer.PointerEventType.Press) model.buddy.touch() }
    }.onGloballyPositioned { val y = it.positionInWindow().y.roundToInt(); above = if (y in 0..clock + 1) y else 0 }) {
    if (scenery) {
        val live by model.screen.collectAsStateWithLifecycle()
        StyleBackdrop(style, { titleHeight }, fold, above, stack.isNotEmpty() || live.page !in listOf(Page.Chats, Page.Updates, Page.Calls)) {
            pager.currentPage + pager.currentPageOffsetFraction
        }
    }
    Column(Modifier.fillMaxSize()) {
        // WhatsApp's chat list: the app name with a menu, a rounded search bar and filter chips.
        // Landscape: search and filters sit in the title row, so the list keeps the height.
        val searchBar: @Composable (Modifier) -> Unit = { m ->
            Row(m.padding(horizontal = 16.dp, vertical = 6.dp).height(46.dp)
                .background(if (scenery) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(23.dp)).padding(horizontal = 16.dp),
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
        }
        val filters: @Composable (Modifier) -> Unit = { m ->
            if (!searching) Row(m.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val unreadCount = s.chats.count { !it.archived && (it.unread > 0 || it.marked) }
                listOf("" to "All", "Unread" to (if (unreadCount > 0) "Unread $unreadCount" else "Unread"), "Groups" to "Groups").forEach { (id, label) ->
                    val on = view == id
                    Pill(label, on) { view = id }
                }
            }
        }
        Row(Modifier.fillMaxWidth().onSizeChanged { titleHeight = it.height }.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(when (shownTab) { "updates" -> "Updates"; "calls" -> "Calls"; "you" -> "Settings"; else -> "Bliss" }, if (wide && shownTab == "chats") Modifier else Modifier.weight(1f),
                style = webText(24, 32, FontWeight.Bold), color = if (shownTab == "chats") teal else MaterialTheme.colorScheme.onSurface)
            if (wide && shownTab == "chats") {
                searchBar(Modifier.weight(1f))
                filters(Modifier)
            }
            Box {
                var menu by remember { mutableStateOf(false) }
                Tool(R.drawable.ic_ellipsisvertical, "More options", !s.busy, 20, 44, MaterialTheme.colorScheme.onSurface) { menu = true }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text("New chat") }, { menu = false; open("New") }, enabled = enabled)
                    DropdownMenuItem({ Text("Starred messages") }, { menu = false; model.stars() }, enabled = enabled)
                    DropdownMenuItem({ Text("Reminders") }, { menu = false; panel = "reminders" }, enabled = enabled)
                    DropdownMenuItem({ Text("Switch conversation") }, { menu = false; quick = true }, enabled = enabled)
                    DropdownMenuItem({ Text("Accounts") }, { menu = false; open("Accounts") }, enabled = !s.busy)
                    DropdownMenuItem({ Text("Settings") }, { menu = false; scope.launch { pager.animateScrollToPage(3) } }, enabled = !s.busy)
                }
            }
        }
        VoicePlayer.now?.let { tune -> NowPlaying { s.chats.find { it.id == tune.chat }?.let(model::open) } }
        // The search bar and filters live inside the Chats page (below), so they slide away with it.
        // beyondViewportPageCount = 2 keeps all three pages composed, so their data is preloaded.
        HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), beyondViewportPageCount = 2,
            key = { pages[it] }) { page ->
            when (pages[page]) {
                "updates" -> UpdatesScreen(s, model, inline = true, me = profile)
                "calls" -> CallsScreen(s, model, inline = true)
                "you" -> SettingsHome(s, model, profile, ::setting)
                else -> Column(Modifier.fillMaxSize().then(if (scenery) Modifier.nestedScroll(fold) else Modifier)) {
                    if (scenery) Spacer(Modifier.layout { measurable, limits ->
                        val gap = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(0, fold.left.roundToInt()))
                        layout(limits.minWidth, gap.height) { gap.place(0, 0) }
                    })
                    if (!wide) {
                        searchBar(Modifier.fillMaxWidth())
                        filters(Modifier.fillMaxWidth())
                    }
                    if (s.account != null) DeliveryBar(s, model)
                    LazyColumn(Modifier.fillMaxWidth().weight(1f), state = chatScroll,
                    contentPadding = PaddingValues(8.dp,8.dp,8.dp,96.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                // Keep a way back in: shown while a recovery code or key is missing, unless put off for a week.
                if (s.account != null && !searching && view.isEmpty()) item(key = "recovery-reminder", contentType = "reminder") { RecoveryReminderCard(s, model) }
                if (s.account == null) item { TextButton(model::refresh, enabled = !s.busy) { Text("Retry loading chats") } }
                if (searching) item { TextButton({ open("Search") }, enabled = enabled) { Text("Search messages") } }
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
                    EmptyChats(query, view, archived.isNotEmpty(), { query = "" }) { open("New") }
                }
                items(visible, key = { it.id }, contentType = { "chat" }) { chat ->
                    // Rows glide to their new place when a chat moves to the top.
                    Row(Modifier.animateItem().fillMaxWidth().clip(RoundedCornerShape(8.dp)).combinedClickable(enabled = enabled,
                        onClick = { model.open(chat) }, onLongClickLabel = "Manage chat", onLongClick = { options = chat.id })
                        .padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val status = live[chat.id]?.let { it.watchKey !in watched } == true
                        // Your own notes have no details page: their photo opens the chat, like the rest of the row.
                        Box(if (chat.self) Modifier else Modifier.combinedClickable(remember(chat.id) { MutableInteractionSource() },
                            ripple(bounded = false, radius = 28.dp), enabled = enabled, role = Role.Button,
                            onClickLabel = if (status) "View update" else if (chat.group) "Group info" else "Contact info",
                            onLongClickLabel = "Manage chat", onLongClick = { options = chat.id }) {
                            if (status) watching = chat.id else { infoMember = null; info = chat.id }
                        }) { PresenceAvatar(model, chat, sidebar, ring = status) }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(Modifier.heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(chat.name, Modifier.weight(1f, false), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = webText(15,22,FontWeight.Bold).webLine())
                                    if (chat.self) SelfBadge()
                                }
                                if (chat.timestamp > 0) Text(listTime(chat.timestamp), color = if ((chat.marked || chat.unread > 0) && !chat.muted(now)) Look.lime2 else subtle, style = webText(13,19))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                val draft = drafts[chat.id]?.takeIf { it.text.isNotBlank() || it.file != null || it.card != null || it.reply != null }
                                val local = pending.lastOrNull { it.chat == chat.id }
                                if (local != null && draft == null) Glyph(if (local.failure == null) R.drawable.ic_clock else R.drawable.ic_x,
                                    if (local.failure == null) "Sending" else "Not sent", 14, subtle)
                                // The server can't read encrypted previews; show the newest readable copy saved on this phone.
                                val readable by produceState(model.cachedPreview(chat), chat.id, chat.timestamp, chat.preview, savedEpoch) {
                                    value = if (chat.preview != "Encrypted message") null
                                        else withContext(Dispatchers.IO) { model.readablePreview(chat) }
                                }
                                // The last event was incoming when it is also the newest incoming message.
                                val callOwn = chat.lastOwn ?: if (chat.incoming <= 0) null else chat.incoming < chat.timestamp
                                val callText = callSummary(chat.preview, callOwn) ?: themeNotice(chat.preview)?.name?.takeIf { callOwn == true }?.let { "You set the $it theme" }
                                val preview = if (draft == null) local?.draft?.let { if (it.file?.recording == true) "Voice message" else it.text } ?: callText ?: (readable ?: chat.preview).ifBlank { if (chat.self) "Private notes and files" else "" }
                                    else draft.text.ifBlank { draft.card?.title ?: draft.file?.name ?: "Reply" }
                                Text(buildAnnotatedString {
                                    if (draft == null) append(preview) else {
                                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append("Draft · ") }
                                        append(preview)
                                    }
                                }, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = webType.bodyMedium,
                                    color = subtle)
                                if (chat.muted(now)) Glyph(R.drawable.ic_belloff, "Muted", 14)
                                if (chat.pinned) Box(Modifier.rotate(45f)) { Glyph(R.drawable.ic_pin, "Pinned", 14) }
                                val muted = chat.muted(now)
                                val unreadBefore = remember(chat.id) { chat.unread > 0 }
                                if (chat.unread > 0) Text(if (chat.unread > 99) "99+" else chat.unread.toString(),
                                    Modifier.popIn(!unreadBefore).bumpOn(chat.unread).background(if (muted) subtle else Look.lime2, CircleShape).padding(8.dp, 2.dp),
                                    color = Color.White, style = webText(12, 16, FontWeight.Bold))
                                else if (chat.marked) Box(Modifier.size(12.dp).background(if (muted) subtle else Look.lime2, CircleShape))
                                // Long-press opens the options, like WhatsApp; the menu anchors here.
                                Box { if (options == chat.id) ChatOptions(chat, now, model, { options = null }) { managing = chat.id } }
                            }
                        }
                    }
                }
                }
            }
            }
        }
        // The nav dot tracks the pager live. Pages map to slots 0,1,3 (slot 2 is the camera).
        val pagerPos = pager.currentPage + pager.currentPageOffsetFraction
        // Pages 0,1,2,3 map to nav slots 0,1,3,4 (slot 2 is the camera), so the dot skips the camera.
        val slotPos = when {
            pagerPos <= 1f -> pagerPos
            pagerPos <= 2f -> 1f + (pagerPos - 1f) * 2f
            else -> 3f + (pagerPos - 2f)
        }
        // Tabs stay tappable even while something loads — switching is never blocked.
        // The friend needs the empty end of the list: it never sits on a chat.
        val resting by remember { derivedStateOf { pager.currentPage == 0 && abs(pager.currentPageOffsetFraction) < .1f &&
            chatScroll.layoutInfo.totalItemsCount > 0 && !chatScroll.canScrollForward } }
        val selfie by model.selfie.collectAsStateWithLifecycle()
        LaunchedEffect(selfie) { if (selfie) camera = false }
        // A snapshot is one frame, before the list knows its length.
        val nothingOver = stack.isEmpty() && !camera && shot == null && info == null && watching == null
        // Read where it is drawn: scrolling and the keyboard must not draw the whole page again.
        val day: @Composable () -> BuddyDay = {
            val filming by model.filming.collectAsStateWithLifecycle()
            val shownPage by model.screen.collectAsStateWithLifecycle()
            val ime = WindowInsets.ime
            val typing by remember(ime, density) { derivedStateOf { ime.getBottom(density) > 0 } }
            BuddyDay(listOf(0, 1, 3, 4)[pager.currentPage],
                nothingOver && shownPage.page in listOf(Page.Chats, Page.Updates, Page.Calls),
            if (stillMotion) visible.size < 8 else resting, chatScroll.isScrollInProgress, filming == true, filming != null, typing,
                if (s.chats.isEmpty()) -1 else s.chats.sumOf { if (it.archived || it.self || it.muted(now)) 0 else it.unread }, s.account?.id.orEmpty())
        }
        val buddies = style != AppStyle.Classic && !wide
        HomeTabs(slotPos, s.account != null, s.chats.count { !it.archived && it.unread > 0 },
            friend = if (!buddies) null else ({ cell -> BuddyLayer(model.buddy, style, day(), cell, false) {
                s.chats.filter { !it.archived && !it.muted(now) && it.unread > 0 }.maxByOrNull { it.timestamp }?.let(model::open) } }),
            over = if (!buddies) null else ({ cell -> BuddyLayer(model.buddy, style, day(), cell, true) }),
            camera = { place -> CameraButton(model, s.account != null, mic, place.onGloballyPositioned { button = it.boundsInRoot().center }, status = shownTab == "updates",
                newChat = { if (!s.busy) open("New") }) { cameraStatus = shownTab == "updates"; camera = true } }) { next ->
            when (next) {
                // Tapping a tab slides the pager; the pager then tells the model (see targetPage above).
                "chats" -> scope.launch { pager.animateScrollToPage(0) }
                "updates" -> scope.launch { pager.animateScrollToPage(1) }
                "calls" -> scope.launch { pager.animateScrollToPage(2) }
                "you" -> scope.launch { pager.animateScrollToPage(3) }
            }
        }
    }
        // The tour waits until nothing else asks for attention, and for a screen tall enough to show it.
        val touring by model.tour.collectAsStateWithLifecycle()
        val calling by model.callOnScreen.collectAsStateWithLifecycle()
        if (touring && !stillMotion && s.account != null && !calling && stack.isEmpty() && !camera && shot == null && info == null && watching == null &&
            !NotifyAsk.showing.value && !NotifyAsk.fullScreen.value && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 520)
            Tour(model, button, pager, model.tourSteps) { model.tourDone(); scope.launch { pager.animateScrollToPage(0) } }
        VoiceOverlay(mic, button)
        AnimatedContent(stack, Modifier.fillMaxSize(), contentKey = { it.lastOrNull() }, label = "screen",
            transitionSpec = { slideOver(initialState.size, targetState.size) }) { shown ->
            val name = shown.lastOrNull()
            if (name == null) Spacer(Modifier.fillMaxSize())
            else Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                Column(Modifier.fillMaxSize()) {
                    when (name) {
                        "Accounts" -> AccountsPage(s, model, ::up)
                        "Reset" -> ResetAccountPage(s, model, ::up)
                        "Search" -> MessageSearch(s, model, query, ::up)
                        "New" -> NewChat(s, model, ::up)
                        else -> SettingsPage(name, s, model, ::up, ::home, ::setting)
                    }
                }
            }
        }
    }
}

/** The redesign's floating navigation: Chats, Updates, a raised camera button, Calls and You.
 *  [slotPos] is the live pager position in slot space (pages map to slots 0, 1 and 3), driving the dot. */
@Composable
internal fun HomeTabs(slotPos: Float, enabled: Boolean, unread: Int, friend: (@Composable (androidx.compose.ui.unit.Dp) -> Unit)? = null, over: (@Composable (androidx.compose.ui.unit.Dp) -> Unit)? = null,
                      camera: @Composable (Modifier) -> Unit, pick: (String) -> Unit) {
    val active = slotPos.roundToInt()
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 12.dp)) {
        // Before the bar, which hides it when it ducks.
        if (friend != null) BoxWithConstraints(Modifier.matchParentSize()) { friend(maxWidth / 5) }
        BoxWithConstraints(Modifier.fillMaxWidth().height(64.dp)
            .shadow(18.dp, RoundedCornerShape(26.dp), clip = false,
                ambientColor = Look.ink.copy(alpha = .20f), spotColor = Look.ink.copy(alpha = .20f))
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(26.dp))
            .border(1.dp, edge, RoundedCornerShape(26.dp))) {
            val cell = maxWidth / 5
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                NavSlot(Modifier.weight(1f), "Chats", R.drawable.ic_messagecircle, active == 0, unread, enabled) { pick("chats") }
                NavSlot(Modifier.weight(1f), "Updates", R.drawable.ic_circledashed, active == 1, 0, enabled) { pick("updates") }
                Spacer(Modifier.weight(1f))
                NavSlot(Modifier.weight(1f), "Calls", R.drawable.ic_phone, active == 3, 0, enabled) { pick("calls") }
                NavSlot(Modifier.weight(1f), "You", R.drawable.ic_userround, active == 4, 0, enabled) { pick("you") }
            }
            // The lime indicator slides under the active tab, following the pager live.
            Box(Modifier.align(Alignment.BottomStart).offset(x = cell * slotPos + cell / 2 - 3.dp, y = (-7).dp)
                .size(6.dp).background(Look.lime2, CircleShape))
        }
        // Drawn after the bar so the solid circle covers the bar's top edge — no seam across the button.
        camera(Modifier.align(Alignment.TopCenter).offset(y = (-26).dp))
        if (over != null) BoxWithConstraints(Modifier.matchParentSize()) { over(maxWidth / 5) }
    }
}

@Composable
private fun NavSlot(modifier: Modifier, label: String, icon: Int, on: Boolean, badge: Int, enabled: Boolean, click: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val pressed by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .86f else 1f, label = "navpress")
    val tint by animateColorAsState(if (on) teal else faint, label = "navtint")
    Column(modifier.fillMaxHeight()
        .clickable(enabled = enabled, interactionSource = press, indication = null, onClick = click)
        .graphicsLayer { scaleX = scale; scaleY = scale },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(contentAlignment = Alignment.Center) {
            Glyph(icon, label, 22, tint)
            if (badge > 0) Text(if (badge > 99) "99+" else badge.toString(),
                Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-7).dp).popIn().bumpOn(badge)
                    .background(Look.limeBrush, CircleShape).padding(horizontal = 5.dp, vertical = 1.dp),
                color = Look.limeInk, style = webText(10, 13, FontWeight.Bold))
        }
        Spacer(Modifier.height(3.dp))
        Text(label, style = webText(10, 13, if (on) FontWeight.SemiBold else FontWeight.Normal), color = tint)
    }
}

@Composable
private fun ChatOptions(chat: Chat, now: Long, model: BlissModel, close: () -> Unit, manage: () -> Unit) {
    var durations by remember { mutableStateOf(false) }
    fun update(key: String, value: Any) {
        close()
        model.chatPreference(chat, key, value)
    }
    DropdownMenu(true, close, Modifier.width(256.dp), shape = RoundedCornerShape(18.dp), containerColor = webCard) {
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
    EmptyState(if (empty) R.drawable.ic_messagesquareplus else if (query.isNotBlank()) R.drawable.ic_searchx else R.drawable.ic_archive,
        when { empty -> "No chats yet"; query.isNotBlank() -> "No chats match “$query”"
            view.isNotEmpty() -> "No matching chats"; else -> "All your chats are archived" },
        when { empty -> "Find a friend by the email they signed up with and say hello."
            query.isNotBlank() -> "Search looks at names and the latest message in each chat."
            else -> "Open another conversation or start a new chat." }) {
        if (empty) Button(create) { Text("Find a friend") }
        else if (query.isNotBlank()) OutlinedButton(clear) { Text("Clear search") }
    }
}

@Composable
internal fun QuickSwitch(s: Screen, model: BlissModel, close: () -> Unit) {
    var text by remember { mutableStateOf("") }
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(16.dp).widthIn(max = 448.dp).fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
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
                        PersonRow(model, chat.name, chat.avatar, enabled = !s.busy, line = false, trailing = {
                            if (chat.self) SelfBadge()
                            if (chat.archived) Glyph(R.drawable.ic_archive, "Archived", 16)
                            if (chat.pinned) Glyph(R.drawable.ic_pin, "Pinned", 16)
                        }) { close(); model.open(chat) }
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
    PanelTitle("New chat", back, !s.busy)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        CardTitle("Start a chat")
        Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            WebInput(email, "Their email address", Modifier.fillMaxWidth(), enabled, KeyboardType.Email, 52, icon = R.drawable.ic_mail) { email = it }
            ActionButton("Start chat", enabled && email.isNotBlank(), s.busy && email.isNotBlank()) { model.startChat(email.trim()) }
        }
        CardNote("Use the email they signed up to Bliss with. They'll see your name and photo.")
        SettingsCard {
            SettingLink(R.drawable.ic_users, "New group", "Chat with up to 100 people", enabled) { create = true }
            SettingLink(R.drawable.ic_notebookpen, "Message yourself", "Private notes and files", enabled) { model.startChat(null) }
        }
        val people = s.chats.filter { !it.group && !it.self && !it.official && !it.blocked }
        if (people.isNotEmpty()) SettingsCard("Your contacts") {
            people.forEach { chat -> PersonRow(model, chat.name, chat.avatar, enabled = enabled) { model.open(chat) } }
        }
    }
}

/** The settings pages kept while another page covers them; anything else on the stack closes. */
private val settingsPages = mapOf("account" to "Account", "server" to "Server", "passkeys" to "Passkeys", "chats" to "Chats",
    "storage" to "Storage and data", "look" to "Appearance", "lists" to "Lists", "button" to "Main button")
private val settingsStack = androidx.compose.runtime.saveable.Saver<List<String>, ArrayList<String>>(
    save = { ArrayList(if (it.all(settingsPages::containsKey)) it else emptyList()) }, restore = { it.toList() })

/** One page opened from Settings. [open] opens another page or tab; [home] closes them all. */
@Composable
private fun SettingsPage(name: String, s: Screen, model: BlissModel, up: () -> Unit, home: () -> Unit, open: (String) -> Unit) {
    BackHandler { up() }
    PanelTitle(settingsPages[name].orEmpty(), up)
    val enabled = !s.busy && s.account != null
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        when (name) {
            "account" -> {
                val security by model.accountSecurity.collectAsStateWithLifecycle()
                LaunchedEffect(Unit) { model.loadSecurity() }
                var recoveryCode by remember { mutableStateOf(false) }
                var verifying by remember { mutableStateOf(false) }
                if (recoveryCode) RecoveryCodeDialog(model) { recoveryCode = false }
                if (verifying) VerifyEmailDialog(model) { verifying = false }
                SettingsCard {
                    SettingLink(R.drawable.ic_user, "Profile", "Name, about, photo, phone number", enabled) { model.profile() }
                    SettingLink(R.drawable.ic_userplus, "Accounts", "Add, switch or sign out of accounts", !s.busy) { open("Accounts") }
                    SettingLink(R.drawable.ic_server, "Server", s.server.removePrefix("https://").removeSuffix("/"), !s.busy) { open("server") }
                }
                SettingsCard("Security") {
                    SettingLink(R.drawable.ic_shieldcheck, "Linked devices", "Phones and computers that can read your messages", enabled) { model.openPrivacy("devices") }
                    SettingLink(R.drawable.ic_keyround, "Passkeys", "Sign in with your fingerprint or screen lock", enabled) { open("passkeys") }
                    SettingLink(R.drawable.ic_lock, "Recovery code", when (security?.recoveryCode) {
                        true -> "Saved. Make a new one to replace it."
                        false -> "Not set up. Resets your password without email."
                        null -> "Reset your password without email"
                    }, enabled) { recoveryCode = true }
                    if (security?.canVerify == true)
                        SettingLink(R.drawable.ic_mail, "Verify email", "Confirm your email with a six-digit code", enabled) { verifying = true }
                }
                SettingsCard("Leave") {
                    SettingLink(R.drawable.ic_logout, "Sign out", "Sign out of Bliss on this phone", !s.busy) { home(); model.leave(false) }
                    // N58: below the sign-out style actions, in red.
                    SettingLink(R.drawable.ic_rotateccw, "Reset account", "Delete your chats, statuses and stickers and start fresh. You stay signed in.",
                        enabled, danger = true) { open("Reset") }
                }
            }
            "passkeys" -> PasskeysPage(model, enabled)
            "look" -> {
                var textSize by remember { mutableStateOf(false) }
                if (textSize) TextSizeDialog { textSize = false }
                AppearancePage(model) { textSize = true }
            }
            "chats" -> {
                SettingsCard { SettingLink(R.drawable.ic_palette, "Appearance", "Light or dark, colours, text size", enabled) { open("look") } }
                val confirmStickers by model.confirmStickers.collectAsStateWithLifecycle()
                SettingsCard("Sending") {
                    SettingSwitch("Confirm stickers and GIFs", "Preview before sending", confirmStickers, enabled, R.drawable.ic_sticker) {
                        model.setConfirmStickers(it)
                    }
                }
                SettingsCard("History") {
                    SettingLink(R.drawable.ic_search, "Search messages", "Search messages saved on this phone", enabled) { open("Search") }
                    SettingLink(R.drawable.ic_filearchive, "Chat backup", "Export or import a Bliss ZIP", enabled) { model.backup() }
                    SettingLink(R.drawable.ic_phone, "Call history", "Recent audio and video calls", enabled) { open("Calls") }
                    SettingLink(R.drawable.ic_circledashed, "Status updates", "Share for 24 hours", enabled) { open("Updates") }
                }
            }
            "server" -> {
                var switching by remember { mutableStateOf(false) }
                SettingsCard {
                    Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconTile(R.drawable.ic_server)
                        Column(Modifier.weight(1f)) {
                            androidx.compose.foundation.text.selection.SelectionContainer {
                                Text(s.server.removePrefix("https://").removeSuffix("/"), style = webType.titleMedium.webLine())
                            }
                            Text(if (s.account != null) "Connected as ${s.account.name}" else "Not signed in", style = webText(13, 18), color = subtle)
                        }
                    }
                }
                CardNote("Your messages are end-to-end encrypted. This server stores encrypted copies and delivers them; it can't read them.")
                SettingsCard {
                    SettingLink(R.drawable.ic_refreshcw, "Refresh now", "Reload chats and settings from the server", !s.busy) { home(); model.refresh() }
                    SettingLink(R.drawable.ic_logout, "Switch server", "Sign out here and connect to another Bliss server", !s.busy) { switching = true }
                }
                if (switching) AlertDialog(onDismissRequest = { switching = false }, title = { Text("Switch server?") },
                    text = { Text("Every account on this phone will be signed out, and messages saved offline will be removed.") },
                    confirmButton = { TextButton({ switching = false; home(); model.leave(true) }) { Text("Sign out and switch") } },
                    dismissButton = { TextButton({ switching = false }) { Text("Cancel") } })
            }
            "storage" -> {
                val hd by model.photoHd.collectAsStateWithLifecycle()
                var quality by remember { mutableStateOf(false) }
                if (quality) PhotoQualityDialog(model) { quality = false }
                SettingsCard {
                    SettingLink(R.drawable.ic_send, "Outbox", "Messages waiting to send", enabled) { open("Outbox") }
                    SettingLink(R.drawable.ic_image, "Photo upload quality", if (hd) "HD" else "Standard", enabled) { quality = true }
                }
            }
            "button" -> {
                val first by model.mainButton.collectAsStateWithLifecycle()
                SettingsCard {
                    HomeButton.entries.forEach { button ->
                        SettingLink(button.icon, button.label, button.detail, true, trailing = {
                            Box(Modifier.semantics { if (button == first) contentDescription = "Chosen" }) { PickMark(button == first) }
                        }) { model.setMainButton(button) }
                    }
                }
                CardNote("This is the button in the middle when you open Bliss. Swipe it left or right any time to reach the other two.")
                if (handsAble) HandEffectsChoice(model)
            }
            "lists" -> SettingsCard {
                SettingLink(R.drawable.ic_mail, "Unread", "Chats with unread messages", enabled) { open("Unread") }
                SettingLink(R.drawable.ic_users, "Groups", "Group conversations", enabled) { open("Groups") }
            }
        }
    }
}

/** The You tab: your profile on top, then rows that open their own pages. */
@Composable
internal fun SettingsHome(s: Screen, model: BlissModel, profile: Profile?, open: (String) -> Unit) {
    val enabled = !s.busy && s.account != null
    Column(Modifier.fillMaxSize().background(sidebar).verticalScroll(rememberScrollState())) {
        Spacer(Modifier.height(8.dp))
        // Profile card.
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surface)
            .border(1.dp, edge, RoundedCornerShape(18.dp))
            .clickable(enabled = enabled) { model.profile() }.padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val name = profile?.name ?: s.account?.name.orEmpty()
            Avatar(model, name, profile?.avatar.orEmpty(), 60)
            Column(Modifier.weight(1f)) {
                Text(name, style = webText(19, 26, FontWeight.SemiBold).webLine(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(profile?.about?.takeIf { it.isNotBlank() } ?: "Hey there! I am using Bliss.", Modifier.padding(top = 2.dp),
                    style = webType.bodyMedium.webLine(), color = subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Glyph(R.drawable.ic_chevronright, size = 18, color = faint)
        }
        val signedIn by model.accounts.collectAsStateWithLifecycle()
        SettingsCard {
            SettingLink(R.drawable.ic_user, "Account", "Profile, linked devices, sign out", enabled) { open("account") }
            SettingLink(R.drawable.ic_userplus, "Accounts", if (signedIn.size > 1) "${signedIn.size} accounts on this phone" else "Add another account", !s.busy) { open("Accounts") }
        }
        SettingsCard {
            val mode by model.theme.collectAsStateWithLifecycle()
            SettingLink(R.drawable.ic_palette, "Appearance", "${Look.paint.name} · ${if (mode == ThemeMode.System) "Automatic" else mode.name}", enabled) { open("look") }
            SettingLink(R.drawable.ic_lock, "Privacy", "Blocked contacts, read receipts, app lock", enabled, onClick = model::preferences)
            SettingLink(R.drawable.ic_messagesquareplus, "Chats", "Sending, backup, call history", enabled) { open("chats") }
            val first by model.mainButton.collectAsStateWithLifecycle()
            SettingLink(first.icon, "Main button", "Starts with ${first.label}", enabled) { open("button") }
            SettingLink(R.drawable.ic_bell, "Notifications", "Message and call alerts", enabled) { model.notifications() }
            SettingLink(R.drawable.ic_harddrive, "Storage and data", "Storage used, photo quality", enabled) { open("storage") }
            SettingLink(R.drawable.ic_alignleft, "Lists", "Unread chats and groups", enabled) { open("lists") }
        }
        SettingsCard { SettingLink(R.drawable.ic_sparkles, "Show the tour", "The camera button, swipes and what's new", enabled) { open("Tour") } }
        if (BuildConfig.AUTO_UPDATE) {
            val update by AppUpdater.state.collectAsStateWithLifecycle()
            val context = androidx.compose.ui.platform.LocalContext.current
            SettingsCard {
                SettingLink(R.drawable.ic_refreshcw, "App updates", updateDetail(update), update !is UpdateState.Checking && update !is UpdateState.Downloading) {
                    AppUpdater.start(context.applicationContext, s.server.ifBlank { BuildConfig.DEFAULT_SERVER }, force = true, mobileData = true)
                }
            }
        }
        Text("Connected to ${s.server.removePrefix("https://").removeSuffix("/")}", Modifier.fillMaxWidth().padding(24.dp),
            style = webType.bodySmall, color = subtle, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Spacer(Modifier.height(100.dp))
    }
}

@Composable
internal fun PresenceAvatar(model: BlissModel, chat: Chat, background: Color, connected: Boolean? = null, ring: Boolean = false) {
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
    Box(contentAlignment = Alignment.Center) {
        // With an update to see: the camera button's lime ring. The photo shrinks a little, so rows stay lined up.
        RingedAvatar(model, chat.name, chat.avatar, ring, if (connected == null) Look.style else AppStyle.Classic) // the chat's header has no room around it
        if ((connected ?: online) && !chat.blocked && !chat.group && !chat.self)
            Box(Modifier.align(Alignment.BottomEnd).offset(if (connected == null) 2.dp else 4.dp, if (connected == null) 2.dp else 4.dp)
                .size(if (connected == null) 14.dp else 12.dp)
                .background(Look.presence, CircleShape).border(2.dp, background, CircleShape))
    }
}


/** A photo in a list, with the lime ring that says there is a new update behind it. */
@Composable
internal fun RingedAvatar(model: BlissModel, name: String, avatar: String, ring: Boolean, style: AppStyle = Look.style) = Box(Modifier.styled(style, Look.avatarTint(name, night).first)) {
    if (ring) Box(Modifier.size(44.dp).drawBehind {
        drawCircle(Look.limeBrush, 23.25.dp.toPx(), style = androidx.compose.ui.graphics.drawscope.Stroke(2.5.dp.toPx()))
    }, contentAlignment = Alignment.Center) { Avatar(model, name, avatar, 40) }
    else Avatar(model, name, avatar, 44)
}

/** Contact or group details over the chat list. The chat itself stays closed, so looking never marks messages as read;
 *  only actions that need the chat (its media, encryption, timer, search) open it. */
@Composable
private fun InfoPeek(chat: Chat, user: String?, s: Screen, model: BlissModel, member: (String) -> Unit, block: () -> Unit, close: () -> Unit) {
    if (chat.group && user == null) {
        var members by remember(chat.id) { mutableStateOf(emptyList<Member>()) }
        var failed by remember(chat.id) { mutableStateOf(false) }
        LaunchedEffect(chat.id) { failed = !model.peekMembers(chat) { members = it } }
        GroupInfo(chat, s.copy(members = members), model, {}, member, manage = { model.openAt(chat, "group") }, failed = failed, close = close)
        return
    }
    val rows by produceState(emptyList<Entry>(), chat.id, chat.timestamp) { value = model.savedRows(chat) }
    val thumbnails = remember(chat.id) { model.thumbnails(chat.id) }
    val seen by rememberUpdatedState(rows)
    // Pictures that may not stay on the phone (disappearing ones) leave memory with the page.
    DisposableEffect(thumbnails) { onDispose { seen.forEach { if (!it.cacheable) thumbnails.remove(it.id) } } }
    val looks = LocalContext.current.getSharedPreferences("appearance", 0)
    val photos = remember(chat.id) { looks.getBoolean("photos." + "${s.server}|${s.account?.id}|${chat.id}".digest(), true) }
    ContactInfo(chat, user, s.copy(entries = rows), model, thumbnails, photos,
        verify = { model.openAt(chat, "verify") }, timer = { model.openAt(chat, "timer") }, block = block,
        gallery = { close(); model.openAt(chat, "gallery", user.orEmpty()) }, search = { model.openAt(chat, "search") },
        show = { close(); model.openAt(chat, "media", it.id) }, close = close)
}
