package app.bliss.mobile

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*
import java.text.DateFormat
import java.util.Date

private fun nowSeconds() = System.currentTimeMillis() / 1000

@Composable
internal fun UpdatesScreen(s: Screen, model: BlissModel, inline: Boolean = false, me: Profile? = s.profile) {
    key(s.server, s.account?.id) { UpdatesContent(s, model, inline, me) }
}

@Composable
private fun UpdatesContent(s: Screen, model: BlissModel, inline: Boolean, me: Profile?) {
    val sample = LocalSample.current as? StatusClient
    val client = remember { sample ?: runCatching { model.statusClient() }.getOrNull() }
    val scope = rememberCoroutineScope()
    val app = LocalContext.current.applicationContext
    val resolver = LocalContext.current.contentResolver
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Starts from the list read earlier this session, so the page opens without a loader.
    var rows by remember { mutableStateOf(model.statusRows) }
    var refresh by remember { mutableIntStateOf(0) }
    var unavailable by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(nowSeconds()) }
    var opened by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var paper by remember { mutableIntStateOf(6) }
    var font by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf<StatusDraft?>(null) }
    var cut by remember(draft) { mutableStateOf(Cut()) }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var confirming by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf("") }
    var operation by remember { mutableStateOf<Job?>(null) }
    var committing by remember { mutableStateOf(false) }
    var composing by remember { mutableStateOf(false) }
    val busy = operation != null
    val contacts = s.chats.filter { it.statusEligible }
    val audience = contacts.filter { it.id in chosen }
    val active = rows.orEmpty().filter { it.active(now) }
    val mine = active.any { it.own }

    fun back() {
        if (!busy) model.navigate(Page.Chats)
    }
    // As a tab, Back is handled by the home screen: this page stays composed while another tab shows.
    BackHandler(!inline) { back() }
    if (client == null) {
        TextButton(::back) { Text("Back to chats") }
        Text("Session unavailable. Refresh your chats and sign in again.")
        return
    }
    LaunchedEffect(refresh, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (isActive) {
                now = nowSeconds()
                try {
                    val latest = withContext(Dispatchers.IO) { client.api.statuses() }
                    rows = latest
                    model.statusRows = latest
                    if (latest.none { it.key == opened }) opened = null
                    unavailable = false
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    // Keep showing what was already loaded; say "unavailable" only when there is nothing.
                    if (rows == null) { rows = emptyList(); opened = null; unavailable = true }
                }
                delay(30000)
            }
        }
    }
    // N58: a status quote tapped in a chat opens that status here.
    val pendingStatus by model.pendingStatus.collectAsState()
    LaunchedEffect(pendingStatus, rows) {
        val key = pendingStatus ?: return@LaunchedEffect
        if (rows.orEmpty().any { it.key == key && it.active(nowSeconds()) }) { opened = key; model.pendingStatus.value = null }
    }
    LaunchedEffect(rows) {
        while (true) {
            now = nowSeconds()
            val next = rows.orEmpty().filter { it.active(now) }.minOfOrNull { it.created + 86400 } ?: break
            delay((next * 1000 - System.currentTimeMillis()).coerceAtLeast(1))
        }
    }

    // A photo or video from the camera button (or its gallery) opens as a new status.
    val shot by model.statusShot.collectAsState()
    LaunchedEffect(shot) {
        val taken = shot ?: return@LaunchedEffect
        if (busy) return@LaunchedEffect
        stage = "Reading media…"
        notice = ""
        operation = scope.launch {
            try {
                draft = withContext(Dispatchers.IO) {
                    val mime: String
                    val bytes: ByteArray
                    if (taken.file != null) {
                        mime = if (taken.video) "video/mp4" else "image/jpeg"
                        bytes = taken.file.inputStream().use { readDocument(it, taken.file.length()) }
                    } else {
                        val doc = model.document(checkNotNull(taken.uri))
                        if (doc.mime !in statusTypes) throw MessagingError("Choose a supported photo or video.")
                        mime = doc.mime
                        bytes = checkNotNull(resolver.openInputStream(taken.uri)).use { readDocument(it, doc.size) }
                    }
                    // Turned upright and without the photo's hidden details, like photos sent in chats.
                    val photo = if (mime.startsWith("image/")) { scaledPhoto(bytes, 256); recompressPhoto(bytes, mime, PhotoQuality.Standard) } else null
                    if (photo != null) StatusDraft("image/jpeg", photo) else StatusDraft(mime, bytes)
                }
                composing = true
            } catch (e: CancellationException) { throw e }
            catch (e: MessagingError) { notice = e.detail }
            catch (_: Exception) { notice = "Could not read this file. Choose another photo or video." }
            finally {
                operation = null
                model.statusShot.compareAndSet(taken, null)
                taken.discard()
            }
        }
    }

    fun submit(delete: Boolean) {
        if (busy) return
        notice = ""
        committing = delete
        stage = if (delete) "Deleting…" else "Preparing…"
        val file = draft
        val piece = cut
        val caption = text
        val look = paper to font
        operation = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val job = currentCoroutineContext().job
                    if (delete) commitStatus { client.api.deleteStatus() }
                    else client.publish(caption, if (file != null && piece.changes && file.mime.startsWith("video/")) {
                        stage = "Preparing video…"
                        StatusDraft("video/mp4", editClip(app, file.bytes, piece) { !job.isActive })
                    } else file, audience, look.first, look.second, beforeCommit = {
                        committing = true
                        job.ensureActive()
                        stage = "Saving status…"
                    }) { label, percent ->
                        stage = if (label == "Uploading") "$label · $percent%" else "$label…"
                        job.ensureActive()
                    }
                }
                if (!delete) {
                    text = ""
                    chosen = emptySet()
                    draft = null
                    composing = false
                }
                rows = rows?.filterNot { it.own }
                notice = if (delete) "Status deleted." else "Status shared for 24 hours."
            } catch (e: CancellationException) {
                notice = if (committing) "Check your status before trying again." else "Cancelled before sharing."
                throw e
            } catch (_: TransferStopped) { notice = "Cancelled before sharing." }
            catch (e: MessagingError) { notice = e.detail }
            catch (e: ApiFailure) {
                notice = when (e.status) {
                    401 -> "Session expired. Refresh your chats."
                    403 -> "Review the selected contacts and try again."
                    413 -> "This file exceeds the server limit."
                    else -> "Status change rejected (${e.status})."
                }
            } catch (_: Exception) { notice = "Unable to share. Check your connection and review devices in each chat." }
            finally {
                committing = false
                operation = null
                refresh++
            }
        }
    }

    val mineRow = active.firstOrNull { it.own }
    val watched by model.watchedStatuses.collectAsState()
    val others = active.filter { !it.own }.sortedByDescending { it.created }
    fun write() { if (!busy) { draft = null; notice = ""; composing = true } }
    PanelOrPage(inline, 8, 12, ::back) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp, bottom = 168.dp)) {
                item {
                    if (!inline) Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { PanelHeading("Status updates", !busy, ::back) }
                }
                item {
                    // WhatsApp's "My status": your photo with a + badge, or a green ring while an update is live.
                    SettingsCard { Row(Modifier.fillMaxWidth().clickable(enabled = !busy) { if (mineRow != null) opened = mineRow.key else write() }
                        .padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            StatusRing(mineRow != null) { Avatar(model, me?.name ?: s.account?.name.orEmpty(), me?.avatar.orEmpty(), 48, own = true) }
                            if (mineRow == null) Box(Modifier.align(Alignment.BottomEnd).size(22.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.background).padding(2.dp).clip(CircleShape).background(Look.lime2),
                                contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_plus, size = 14, color = onAccent) }
                        }
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text("My status", style = webType.bodyLarge.webLine())
                            Text(mineRow?.let { callTime(it.created) } ?: "Tap to add status update",
                                style = webType.bodyMedium.webLine(), color = subtle)
                        }
                    } }
                }
                item {
                    if (others.isNotEmpty()) CardTitle("Recent updates")
                    when {
                        unavailable -> Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Updates unavailable.", Modifier.weight(1f), style = webType.bodyMedium, color = subtle)
                            TextButton({ refresh++ }) { Text("Retry") }
                        }
                        rows == null -> SlowLoader(Modifier.fillMaxWidth().padding(16.dp))
                        others.isEmpty() -> EmptyState(R.drawable.ic_circledashed, "No recent updates", "Photos, videos and text your contacts share show here for 24 hours.")
                    }
                }
                items(others, key = { it.key }) { row ->
                    val chat = s.chats.find { it.id == row.chat }
                    Row(Modifier.animateItem().fillMaxWidth().clickable(enabled = !busy) { opened = row.key }
                        .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusRing(row.watchKey !in watched) { Avatar(model, row.name, chat?.avatar.orEmpty(), 48) }
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(row.name.replace(Regex("\\s+"), " "), style = webType.bodyLarge.webLine(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(callTime(row.created), style = webType.bodyMedium.webLine(), color = subtle)
                        }
                    }
                }
                if (notice.isNotEmpty() && !composing) item {
                    Text(notice, Modifier.padding(16.dp), style = webType.bodyMedium.webLine(), color = subtle)
                }
            }
            if (busy && !composing) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
            // A pencil for a text update. Photos and videos come from the camera button in the bar below.
            Column(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                FloatingActionButton(::write, Modifier.size(52.dp), shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.surface) {
                    Glyph(R.drawable.ic_pencil, "Text status", 20, MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }

    if (composing) StatusComposer(draft, text, { if (validStatusText(it)) text = it }, contacts, chosen, { chosen = it },
        busy, stage, committing, notice, cancel = { if (!committing) operation?.cancel() },
        canSend = validAudience(audience) && chosen.size == audience.size && (draft != null || text.isNotBlank()),
        send = { submit(false) }, close = { if (!busy) { composing = false; draft = null; notice = "" } },
        paper = paper, font = font, restyle = { p, f -> paper = p; font = f }, cut = cut, recut = { cut = it },
        avatar = { Avatar(model, me?.name ?: s.account?.name.orEmpty(), me?.avatar.orEmpty(), 38, own = true) })
    active.firstOrNull { it.key == opened }?.let { row ->
        val chat = contacts.find { it.id == row.chat }
        key(row.key) {
            StatusViewer(row, chat, { report -> loadStatus(client, row, checkNotNull(chat), report) }, model, if (row.own) me?.avatar.orEmpty() else chat?.avatar.orEmpty(),
                if (row.own) ({ confirming = "delete" }) else null) { opened = null }
        }
    }
    if (confirming == "delete") AlertDialog(onDismissRequest = { confirming = "" }, title = { Text("Delete status?") },
        text = { Text("Your update will be removed for everyone who can see it.") },
        confirmButton = { TextButton({ confirming = ""; opened = null; submit(true) }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ confirming = "" }) { Text("Cancel") } })
}

private fun statusPaper(i: Int) = Color(statusPapers.getOrElse(i) { statusPapers[0] })

/** WhatsApp's status fonts: plain, serif, typewriter, script and bold. */
private fun statusStyle(font: Int, size: Int = 30) = TextStyle(color = Color.White, fontSize = size.sp, lineHeight = (size + 8).sp,
    textAlign = TextAlign.Center, fontFamily = when (font) {
        1 -> androidx.compose.ui.text.font.FontFamily.Serif
        2 -> androidx.compose.ui.text.font.FontFamily.Monospace
        3 -> androidx.compose.ui.text.font.FontFamily.Cursive
        else -> androidx.compose.ui.text.font.FontFamily.SansSerif
    }, fontWeight = if (font == 4) androidx.compose.ui.text.font.FontWeight.Black else null)

@Composable
private fun StatusRing(on: Boolean, content: @Composable () -> Unit) =
    Box(Modifier.border(2.5.dp, if (on) emerald else Color.Transparent, CircleShape).padding(3.dp)) { content() }

@Composable
private fun pageInsets(): Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp> {
    val view = androidx.compose.ui.platform.LocalView.current
    val density = androidx.compose.ui.platform.LocalDensity.current
    val raw = remember(view) { androidx.core.view.ViewCompat.getRootWindowInsets(view)
        ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()) }
    return with(density) {
        maxOf(WindowInsets.statusBars.getTop(this), raw?.top ?: 0).toDp() to
            maxOf(WindowInsets.navigationBars.getBottom(this), raw?.bottom ?: 0).toDp()
    }
}

/** WhatsApp's status composer: a full-screen coloured page for text, or the photo with a caption, and who can see it. */
@Composable
internal fun StatusComposer(file: StatusDraft?, text: String, edit: (String) -> Unit, contacts: List<Chat>, chosen: Set<String>,
                           choose: (Set<String>) -> Unit, busy: Boolean, stage: String, committing: Boolean, notice: String,
                           cancel: () -> Unit, canSend: Boolean, send: () -> Unit, close: () -> Unit,
                           paper: Int = 0, font: Int = 0, restyle: (Int, Int) -> Unit = { _, _ -> }, cut: Cut = Cut(), recut: (Cut) -> Unit = {},
                           avatar: @Composable () -> Unit = {}) {
    // Keyboard and navigation bar heights, read in the activity's window: the dialog window doesn't receive them.
    val density = androidx.compose.ui.platform.LocalDensity.current
    val bottom = with(density) { maxOf(WindowInsets.ime.getBottom(this), WindowInsets.navigationBars.getBottom(this)).toDp() }
    val statusBar = systemBarSpace().first
    val host = androidx.compose.ui.platform.LocalView.current
    val light = !night
    val typing = WindowInsets.ime.getBottom(density) > 0
    var picking by remember { mutableStateOf(false) }
    // The keyboard opens with a text status, as in WhatsApp.
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(file == null) { if (file == null) { delay(150); runCatching { focus.requestFocus() } } }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // Edge to edge, but without FLAG_LAYOUT_NO_LIMITS (with it the system
        // shifts the window up when the keyboard opens). The window never resizes, so pad for the keyboard or the bar.
        val window = (androidx.compose.ui.platform.LocalView.current.parent as? androidx.compose.ui.window.DialogWindowProvider)?.window
        SideEffect {
            window?.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT)
            window?.setDimAmount(0f)
            window?.setWindowAnimations(R.style.BlissPageWindow)
            window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            window?.attributes = window?.attributes?.apply {
                if (android.os.Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode =
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                if (android.os.Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            }
            @Suppress("DEPRECATION")
            window?.apply { statusBarColor = android.graphics.Color.TRANSPARENT; navigationBarColor = android.graphics.Color.TRANSPARENT }
            window?.let { androidx.core.view.WindowCompat.getInsetsController(it, it.decorView).apply {
                isAppearanceLightStatusBars = file != null && light
                isAppearanceLightNavigationBars = file != null && light
            } }
            window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
        }
        // Where Android still starts the window below the status bar, part of it hangs below the screen.
        val page = androidx.compose.ui.platform.LocalView.current
        var overhang by remember { mutableIntStateOf(0) }
        var above by remember { mutableIntStateOf(0) }
        DisposableEffect(page) {
            val measure = android.view.ViewTreeObserver.OnGlobalLayoutListener {
                val mine = IntArray(2).also(page::getLocationOnScreen)
                val screen = IntArray(2).also(host.rootView::getLocationOnScreen)
                above = maxOf(0, mine[1] - screen[1])
                overhang = maxOf(0, mine[1] + page.height - (screen[1] + host.rootView.height))
            }
            page.viewTreeObserver.addOnGlobalLayoutListener(measure)
            onDispose { page.viewTreeObserver.removeOnGlobalLayoutListener(measure) }
        }
        val top = (statusBar - with(density) { above.toDp() }).coerceAtLeast(0.dp)
        val low = bottom + with(density) { overhang.toDp() }
        val backdrop by androidx.compose.animation.animateColorAsState(statusPaper(paper), label = "paper")
        if (file != null) StatusMediaSend(file, cut, recut, text, edit, chosen.size, { picking = true }, busy, stage, notice, if (committing) null else cancel,
            typing, top, low, avatar, canSend, send, close)
        else Column(Modifier.fillMaxSize().background(backdrop)
            .padding(top = top, bottom = low)) {
            Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RoundTool(R.drawable.ic_x, "Close", !busy, close)
                Spacer(Modifier.weight(1f))
                // Like WhatsApp: "T" changes the font, the palette changes the colour.
                run {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(Color.White.copy(alpha = .1f)).clickable(enabled = !busy, onClickLabel = "Change font") {
                        restyle(paper, (font + 1) % STATUS_FONTS)
                    }, contentAlignment = Alignment.Center) { Text("T", style = statusStyle(font, 20)) }
                    RoundTool(R.drawable.ic_palette, "Change colour", !busy) {
                        restyle((paper + 1) % statusPapers.size, font)
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                BasicTextField(text, edit, Modifier.fillMaxWidth().padding(28.dp)
                    .then(Modifier.focusRequester(focus)), enabled = !busy,
                    textStyle = statusStyle(font), keyboardOptions = sentenceKeys,
                    cursorBrush = SolidColor(Color.White), decorationBox = { inner ->
                        Box(contentAlignment = Alignment.Center) {
                            if (text.isEmpty()) Text("Type a status", style = statusStyle(font).copy(color = Color.White.copy(alpha = .6f)),
                                modifier = Modifier.fillMaxWidth())
                            inner()
                        }
                    })
            }
            if (notice.isNotEmpty()) Text(notice, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), color = Color.White, style = webType.bodyMedium)
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Color.White, trackColor = Color.White.copy(alpha = .25f))
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stage, Modifier.weight(1f), color = Color.White, style = webType.bodyMedium)
                    if (!committing) TextButton(cancel) { Text("Cancel", color = Color.White) }
                }
            }
            // Who can see it, and send: WhatsApp's bottom bar.
            Row(Modifier.fillMaxWidth().background(Color(0x26000000)).padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).clip(CircleShape).background(Color(0x29ffffff)).clickable(enabled = !busy) { picking = true }
                    .padding(horizontal = 18.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_users, size = 16, color = Color.White)
                    Text(if (chosen.isEmpty()) "Choose who can see it" else "Shared with ${chosen.size} " + if (chosen.size == 1) "contact" else "contacts",
                        Modifier.padding(start = 8.dp), color = Color.White, style = webType.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(12.dp))
                // With nobody chosen yet, sending asks who can see it.
                LimeSend("Share status", !busy && (canSend || chosen.isEmpty()), busy) { if (canSend) send() else picking = true }
            }
        }
        if (picking) AlertDialog(onDismissRequest = { picking = false }, title = { Text("Who can see this") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Sharing replaces your current status. It disappears after 24 hours.", style = webType.bodySmall, color = subtle)
                    AudiencePicker(contacts, chosen, busy, choose)
                }
            }, confirmButton = { TextButton({ picking = false }) { Text("Done") } })
    }
}

@Composable
private fun AudiencePicker(contacts: List<Chat>, selected: Set<String>, busy: Boolean, change: (Set<String>) -> Unit) {
    var query by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Share with (${selected.size}/10)", style = webType.titleSmall)
        Text("Only selected contacts can open the update.", style = webType.bodySmall, color = subtle)
        if (contacts.size > 5) WebInput(query, "Find a contact", Modifier.fillMaxWidth(), icon = R.drawable.ic_search) { query = it }
        if (contacts.isEmpty()) Text("Start a direct chat to share a status.", style = webType.bodyMedium)
        LazyColumn(Modifier.heightIn(max = 260.dp)) {
            items(contacts.filter { it.name.contains(query.trim(), true) }, key = { it.id }) { chat ->
                val checked = chat.id in selected
                val enabled = !busy && (checked || selected.size < 10)
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled, Role.Checkbox) {
                    change(if (checked) selected - chat.id else selected + chat.id)
                }, verticalAlignment = Alignment.CenterVertically) {
                    Text(chat.name, Modifier.weight(1f).padding(end = 12.dp), style = webType.bodyLarge.webLine(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    PickMark(checked)
                }
            }
        }
    }
}

/** Opens a status: its words, look, and the photo or video if it has one. */
private suspend fun loadStatus(client: StatusClient, row: StatusRow, chat: Chat, report: (String) -> Unit): Pair<StatusContent, StatusDraft?> =
    withContext(Dispatchers.IO) {
        val content = client.open(row, chat)
        val job = currentCoroutineContext().job
        content to content.file?.let { media ->
            StatusDraft(media.mime, client.media(checkNotNull(row.mediaId), media) { label, percent ->
                job.ensureActive()
                check(row.active(nowSeconds()))
                report("$label · $percent%")
            })
        }
    }

/** A contact's update, opened from their photo in the chat list. */
@Composable
internal fun StatusPeek(row: StatusRow, chat: Chat, model: BlissModel, close: () -> Unit) = key(row.key) {
    val client = remember { runCatching { model.statusClient() }.getOrNull() }
    StatusViewer(row, chat, { report -> loadStatus(checkNotNull(client), row, chat, report) }, model, chat.avatar, null, close)
}

/** WhatsApp's status viewer: full screen, a progress bar along the top, the poster and time, and the update itself. */
@Composable
internal fun StatusViewer(row: StatusRow, chat: Chat?, load: suspend ((String) -> Unit) -> Pair<StatusContent, StatusDraft?>, model: BlissModel, avatar: String,
                         delete: (() -> Unit)?, close: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var caption by remember { mutableStateOf("") }
    var look by remember { mutableStateOf(0 to 0) }
    var file by remember { mutableStateOf<StatusDraft?>(null) }
    var progress by remember { mutableStateOf("Verifying…") }
    var failed by remember { mutableStateOf(false) }
    val shown = remember { Animatable(0f) }
    // N58: reply and react. Typing, sending or "Sent" pause the status; it continues afterwards.
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(false) }
    var typing by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf<String?>(null) }
    var sentNote by remember { mutableStateOf("") }
    var reply by remember { mutableStateOf("") }
    // Your own update: who opened it. Null until the server has answered.
    var views by remember { mutableStateOf<StatusViews?>(null) }
    var listing by remember { mutableStateOf(false) }
    if (row.own) LaunchedEffect(Unit) {
        while (true) {
            withContext(Dispatchers.IO) { runCatching { model.statusClient().api.statusViews() }.getOrNull() }?.let { views = it }
            delay(8000)
        }
    }
    // A finger held on the update stops it, and clears everything off the picture.
    var held by remember { mutableStateOf(false) }
    val chrome by androidx.compose.animation.core.animateFloatAsState(if (held) 0f else 1f, tween(160), label = "chrome")
    val paused = typing || sending != null || sentNote.isNotEmpty() || held || listing
    LaunchedEffect(ready, paused) {
        if (!ready || paused) return@LaunchedEffect
        shown.animateTo(1f, tween(((1f - shown.value) * 5000).toInt().coerceAtLeast(1), easing = LinearEasing))
        close()
    }
    fun send(emoji: String) {
        val target = chat ?: return
        val text = if (emoji.isEmpty()) reply.trim() else ""
        if (sending != null || emoji.isEmpty() && text.isEmpty()) return
        sending = emoji.ifEmpty { "reply" }
        val media = file
        scope.launch {
            try {
                val kind = when { media == null -> "text"; media.mime.startsWith("video/") -> "video"; else -> "image" }
                val thumb = withContext(Dispatchers.IO) { runCatching { statusThumb(statusFrame(media)) }.getOrDefault("") }
                val card = runCatching { MessageCard.Status(row.statusId(), row.author, kind, statusPreview(caption), thumb, emoji) }
                    .getOrElse { throw MessagingError("Can't reply to this status.") }
                model.postCard(target.id, card, text)
                if (emoji.isEmpty()) reply = ""
                sentNote = "Sent"
                delay(1200)
            } catch (e: CancellationException) { throw e }
            catch (e: MessagingError) { sentNote = e.detail; delay(2500) }
            catch (_: Exception) { sentNote = "Not sent. Check your connection."; delay(2500) }
            finally { sending = null; sentNote = "" }
        }
    }
    LaunchedEffect(attempt) {
        failed = false
        progress = "Verifying…"
        try {
            val (content, media) = load { progress = it }
            caption = content.text
            look = content.paper to content.font
            file = media
            progress = ""
            model.watched(row)
            // Text and photos show for five seconds, then close; videos play until you close them.
            if (file?.mime?.startsWith("video/") != true) ready = true
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    val (top, bottom) = pageInsets()
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullScreenWindow(darkIcons = false)
        val textOnly = file == null && progress.isEmpty() && !failed
        val replying = !row.own && chat != null && progress.isEmpty() && !failed
        Box(Modifier.fillMaxSize().background(if (textOnly) statusPaper(look.first) else viewerInk)) {
            // A photo or video keeps clear of the reply bar.
            Box(Modifier.fillMaxSize().holdStill { held = it }.padding(top = top + 76.dp, bottom = bottom + if (replying) 132.dp else if (row.own) 72.dp else 0.dp), contentAlignment = Alignment.Center) {
                when {
                    failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Couldn’t open this update. Check your connection.", color = Color.White, textAlign = TextAlign.Center,
                            modifier = Modifier.padding(24.dp))
                        RoundTool(R.drawable.ic_refreshcw, "Retry") { attempt++ }
                    }
                    progress.isNotEmpty() -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(Modifier.size(32.dp), color = Look.lime1, strokeWidth = 3.dp)
                        Text(progress, Modifier.padding(top = 12.dp), color = Color.White.copy(alpha = .8f))
                    }
                    file != null -> StatusPreview(checkNotNull(file), held, close)
                    else -> Text(caption, Modifier.padding(28.dp).verticalScroll(rememberScrollState()), style = statusStyle(look.second))
                }
            }
            if (replying) Column(Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = chrome }.fillMaxWidth().background(if (textOnly) Color(0x33000000) else viewerInk.copy(alpha = .85f)).imePadding()
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = bottom + 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (file != null && caption.isNotBlank()) Text(caption, Modifier.fillMaxWidth(), color = Color.White,
                    style = webType.bodyLarge, textAlign = TextAlign.Center)
                if (sentNote.isNotEmpty()) Text(sentNote, Modifier.fillMaxWidth(), color = Color.White, style = webType.labelLarge,
                    textAlign = TextAlign.Center)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    statusReactions.forEach { emoji ->
                        Box(Modifier.size(44.dp).clip(CircleShape).clickable(enabled = sending == null, onClickLabel = "React $emoji") { send(emoji) },
                            contentAlignment = Alignment.Center) {
                            if (sending == emoji) CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                            else Text(emoji, fontSize = 26.sp)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BasicTextField(reply, { reply = it.take(1000) }, Modifier.weight(1f).clip(RoundedCornerShape(24.dp))
                        .background(Color.White.copy(alpha = .16f)).padding(horizontal = 18.dp, vertical = 13.dp)
                        .onFocusChanged { typing = it.isFocused }, enabled = sending == null, maxLines = 4, keyboardOptions = sentenceKeys,
                        textStyle = webType.bodyLarge.copy(color = Color.White), cursorBrush = SolidColor(Color.White),
                        decorationBox = { field ->
                            if (reply.isEmpty()) Text("Reply", style = webType.bodyLarge, color = Color.White.copy(alpha = .7f))
                            field()
                        })
                    LimeSend("Send reply", reply.isNotBlank() && sending == null, sending == "reply", 48) { send("") }
                }
            }
            if (!replying && file != null && caption.isNotBlank()) Text(caption, Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = chrome }.fillMaxWidth()
                .background(Color(0x99000000)).padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = bottom + if (row.own) 84.dp else 18.dp),
                color = Color.White, style = webType.bodyLarge, textAlign = TextAlign.Center)
            if (row.own && views != null) Row(Modifier.align(Alignment.BottomCenter).padding(bottom = bottom + 20.dp).graphicsLayer { alpha = chrome }
                .clip(CircleShape).background(Color(0x66000000)).clickable(role = Role.Button) { listing = true }.heightIn(min = 48.dp).padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Glyph(R.drawable.ic_eye, size = 20, color = Color.White)
                Text(viewsLabel(views), color = Color.White, style = webType.bodyLarge.webLine())
            }
            androidx.compose.animation.AnimatedVisibility(held, Modifier.align(Alignment.BottomCenter).padding(bottom = bottom + 28.dp),
                enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
                Text("Paused", Modifier.clip(CircleShape).background(Color(0xB3000000)).padding(horizontal = 18.dp, vertical = 9.dp),
                    color = Color.White, style = webType.labelLarge.webLine())
            }
            Column(Modifier.graphicsLayer { alpha = chrome }.fillMaxWidth().padding(top = top + 8.dp)) {
                LinearProgressIndicator({ shown.value }, Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(3.dp).clip(RoundedCornerShape(2.dp)),
                    color = Color.White, trackColor = Color.White.copy(alpha = .35f), drawStopIndicator = {})
                Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    RoundTool(R.drawable.ic_arrowleft, "Back", click = close)
                    Spacer(Modifier.width(10.dp))
                    Avatar(model, row.name, avatar, 40, own = row.own)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(if (row.own) "My status" else row.name.replace(Regex("\\s+"), " "), color = Color.White,
                            style = webType.bodyLarge.webLine(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(callTime(row.created), color = Color.White.copy(alpha = .75f), style = webType.bodySmall.webLine())
                    }
                    if (delete != null) RoundTool(R.drawable.ic_trash2, "Delete status", click = delete)
                }
            }
            BackHandler(listing) { listing = false }
            androidx.compose.animation.AnimatedVisibility(listing, enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
                Box(Modifier.fillMaxSize().background(Color(0x80000000))
                    .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null, onClickLabel = "Close") { listing = false })
            }
            androidx.compose.animation.AnimatedVisibility(listing, Modifier.align(Alignment.BottomCenter),
                enter = androidx.compose.animation.slideInVertically { it }, exit = androidx.compose.animation.slideOutVertically { it }) {
                val people by model.screen.collectAsState()
                ViewsSheet(views, model, { id -> people.chats.find { it.id == id }?.avatar.orEmpty() }, bottom)
            }
        }
    }
}

/** Reports a finger resting here, from a moment after it lands until it lifts. Buttons and sliders on top keep their own touches. */
private fun Modifier.holdStill(held: (Boolean) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        val down = awaitFirstDown()
        var resting = false
        try { withTimeout(200) { waitForUpOrCancellation() } }
        catch (_: androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException) { resting = true }
        if (!resting) return@awaitEachGesture
        held(true)
        try {
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                change.consume()
                if (!change.pressed) break
            }
        } finally { held(false) }
    }
}

/** Who opened your update, newest first. */
@Composable
internal fun ViewsSheet(views: StatusViews?, model: BlissModel, photo: (String) -> String, bottom: androidx.compose.ui.unit.Dp) {
    val list = views?.views.orEmpty()
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)).background(webCard)
        .pointerInput(Unit) { detectTapGestures { } }.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = bottom + 20.dp)) {
        Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).background(edge, CircleShape))
        Text(viewsLabel(views), Modifier.padding(top = 14.dp, bottom = 6.dp), style = webText(19, 26, FontWeight.SemiBold).webLine(),
            color = MaterialTheme.colorScheme.onSurface)
        if (views?.enabled == false) Text("Read receipts are off in Privacy, so you don't see who opened your updates, and they don't see that you opened theirs.",
            Modifier.padding(vertical = 6.dp), style = webType.bodyMedium, color = subtle)
        else if (list.isEmpty()) Text("Names show here as people open it.", Modifier.padding(vertical = 6.dp), style = webType.bodyMedium, color = subtle)
        LazyColumn(Modifier.heightIn(max = 360.dp)) {
            items(list, key = { it.user }) { view ->
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(model, view.name, photo(view.chat), 42)
                    Text(view.name.replace(Regex("\\s+"), " "), Modifier.weight(1f).padding(horizontal = 14.dp), style = webType.bodyLarge.webLine(),
                        color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(callTime(view.viewed), style = webType.bodyMedium.webLine(), color = subtle)
                }
            }
        }
        if (views?.enabled != false) Text("People who turned read receipts off, or use an older Bliss, aren't listed.", Modifier.padding(top = 8.dp),
            style = webType.bodySmall, color = subtle)
    }
}

/** A still of a status for the reply card's thumbnail: the photo, or a video's first frame. */
private fun statusFrame(file: StatusDraft?): android.graphics.Bitmap? {
    file ?: return null
    if (!file.mime.startsWith("video/")) return scaledPhoto(file.bytes, 192)
    if (android.os.Build.VERSION.SDK_INT < 27) return null
    val retriever = android.media.MediaMetadataRetriever()
    return try {
        retriever.setDataSource(MemorySource(file.bytes))
        retriever.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 192, 192)
    } finally { retriever.release() }
}

@Composable
private fun StatusPreview(file: StatusDraft, held: Boolean = false, close: () -> Unit) = key(file) {
    if (file.mime.startsWith("video/")) CompositionLocalProvider(LocalContentColor provides Color.White) { InlinePlayer(file.bytes, true, close, fullScreen = true, held = held) }
    else {
        var photo by remember(file) { mutableStateOf<Result<android.graphics.Bitmap>?>(null) }
        LaunchedEffect(file) {
            photo = withContext(Dispatchers.IO) { runCatching { scaledPhoto(file.bytes, 1280) } }
        }
        if (photo == null) SlowLoader()
        else photo?.getOrNull()?.let { Image(it.asImageBitmap(), "Status photo", Modifier.fillMaxSize()) }
            ?: Text("Photo preview unavailable")
    }
}
