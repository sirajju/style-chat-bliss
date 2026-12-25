package app.bliss.mobile

import android.Manifest
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.io.File

internal class Share(val text: String, val uri: Uri?)

@Suppress("DEPRECATION")
internal fun BlissModel.receiveShare(intent: Intent, context: Context) {
    if (intent.action != Intent.ACTION_SEND) return
    incomingShare.value = runCatching {
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        if (uri != null) {
            require(uri.scheme == "content" && uri.authority?.substringAfterLast('@') != context.packageName + ".camera")
            require(context.checkUriPermission(uri, android.os.Process.myPid(), android.os.Process.myUid(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED)
        }
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
        require(uri != null || text.isNotBlank())
        Share(text, uri)
    }.getOrNull()
}

@Composable
internal fun SharePicker(s: Screen, model: BlissModel) {
    val share by model.incomingShare.collectAsStateWithLifecycle()
    val item = share ?: return
    if (s.account == null || s.page == Page.Offline) return
    val drafts by model.draftState.collectAsStateWithLifecycle()
    var query by remember(item) { mutableStateOf("") }
    fun cancel() { if (!s.busy) model.incomingShare.compareAndSet(item, null) }
    AlertDialog(onDismissRequest = ::cancel, title = { Text("Share as a draft") }, text = {
        Column {
            if (item.uri != null) Text("One attachment")
            if (item.text.isNotBlank()) Text(item.text, maxLines = 3)
            s.notice?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Find a chat") })
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(s.chats.filter { !it.blocked && it.name.contains(query.trim(), true) }, key = { it.id }) { chat ->
                    val draft = drafts[chat.id]
                    val occupied = draft != null && draft != Draft()
                    TextButton({ model.importShare(chat, item) }, enabled = !s.busy && !occupied) {
                        Text(chat.name + if (occupied) " · Existing draft" else "")
                    }
                }
            }
        }
    }, confirmButton = { TextButton(::cancel, enabled = !s.busy) { Text("Cancel") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun rememberCameraAction(chat: Chat, model: BlissModel): () -> Unit {
    val context = LocalContext.current
    val directory = File(context.cacheDir, "capture")
    var name by rememberSaveable(chat.id) { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf("") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = name?.let { File(directory, it) }
        name = null
        if (file != null) {
            if (ok && file.isFile && file.length() > 0) model.capture(chat.id, file)
            else file.delete()
        }
    }
    fun take() {
        try {
            directory.mkdirs()
            val photo = File.createTempFile("bliss-", ".jpg", directory)
            name = photo.name
            camera.launch(FileProvider.getUriForFile(context, context.packageName + ".camera", photo))
        } catch (_: Exception) {
            name?.let { File(directory, it).delete() }
            name = null
            error = "Could not open a camera on this phone."
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) take() else error = "Camera permission is required to take a photo."
    }
    if (error.isNotEmpty()) AlertDialog(onDismissRequest = { error = "" }, text = { Text(error) },
        confirmButton = { TextButton({ error = "" }) { Text("OK") } })
    return {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) take()
        else permission.launch(Manifest.permission.CAMERA)
    }
}

@Composable
internal fun AttachPicker(camera: () -> Unit, viewOnce: (() -> Unit)?, card: (String) -> Unit, choose: (Array<String>) -> Unit,
                          events: Boolean = false, close: () -> Unit) {
    // WhatsApp's attachment sheet: a full-width card above the composer with a grid of round icons.
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.roundToPx() }
    val position = remember(gap) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize) =
                androidx.compose.ui.unit.IntOffset((windowSize.width - popupContentSize.width) / 2,
                    (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(0))
        }
    }
    val choices = buildList {
        add(Triple("Document", R.drawable.ic_filetext, Color(0xff7c5cfc)) to { choose(arrayOf("*/*")) })
        add(Triple("Camera", R.drawable.ic_camera, Color(0xffff2e74)) to camera)
        add(Triple("Gallery", R.drawable.ic_image, Color(0xffc861f9)) to { choose(arrayOf("image/*", "video/*")) })
        add(Triple("Audio", R.drawable.ic_mic, Color(0xfff96533)) to { choose(arrayOf("audio/*")) })
        add(Triple("Location", R.drawable.ic_mappin, Color(0xff1fa855)) to { card("location") })
        add(Triple("Contact", R.drawable.ic_user, Color(0xff009de2)) to { card("contact") })
        // N58: events in direct chats and your own chat (groups stay on hold).
        if (events) add(Triple("Event", R.drawable.ic_calendar, Color(0xffe11d48)) to { card("event") })
        if (viewOnce != null) add(Triple("View once", R.drawable.ic_eye, Color(0xff0d9488)) to viewOnce)
    }
    androidx.compose.ui.window.Popup(position, onDismissRequest = close,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true)) {
        val enter = remember { androidx.compose.animation.core.Animatable(0f) }
        LaunchedEffect(Unit) { enter.animateTo(1f, androidx.compose.animation.core.tween(180)) }
        Surface(Modifier.fillMaxWidth().padding(horizontal = 8.dp).graphicsLayer {
            alpha = enter.value; translationY = (1 - enter.value) * 40f
            scaleX = .92f + .08f * enter.value; scaleY = .92f + .08f * enter.value
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f)
        }, shape = RoundedCornerShape(20.dp), color = webPopover, shadowElevation = 8.dp, border = BorderStroke(1.dp, edge)) {
            Column(Modifier.padding(vertical = 18.dp)) {
                choices.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        repeat(3) { i ->
                            val choice = row.getOrNull(i)
                            if (choice == null) Spacer(Modifier.weight(1f)) else {
                                val (info, act) = choice
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { close(); act() }.padding(vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.size(54.dp).background(info.third, CircleShape), contentAlignment = Alignment.Center) {
                                        Glyph(info.second, size = 24, color = Color.White)
                                    }
                                    Text(info.first, style = webType.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun validCaption(text: String) = '\u0000' !in text && text.trim().toByteArray().size <= 2048

@Composable
internal fun AttachmentDraft(file: Document, chat: Chat, draft: Draft, busy: Boolean, model: BlissModel,
                             notice: String?, canSend: Boolean, send: () -> Unit) {
    val context = LocalContext.current
    val items = draft.attachments
    var selected by remember(chat.id) { mutableStateOf<Document?>(null) }
    var previousSize by remember(chat.id) { mutableIntStateOf(items.size) }
    LaunchedEffect(items.size) {
        if (items.size > previousSize) selected = items[previousSize].file
        previousSize = items.size
    }
    val index = items.indexOfFirst { it.file === selected }.coerceAtLeast(0)
    val current = items[index]
    val media = current.file
    val add = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) model.attachMedia(chat.id, uris, append = true)
    }
    var playing by remember(media) { mutableStateOf(false) }
    var preview by remember(media) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(media.uri, media.bytes) {
        if (!media.visual) return@LaunchedEffect
        preview = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    media.mime.startsWith("image/") && media.bytes != null -> scaledPhoto(media.bytes, 720)
                    media.uri != null && android.os.Build.VERSION.SDK_INT >= 29 ->
                        context.contentResolver.loadThumbnail(media.uri, android.util.Size(720, 720), null)
                    media.uri != null && media.mime.startsWith("image/") ->
                        context.contentResolver.openInputStream(media.uri)?.use {
                            scaledPhoto(readDocument(it, media.size), 720)
                        }
                    else -> null
                }
            }.getOrNull()
        }
    }
    if (file.recording && file.bytes != null) {
        // Shown while the voice note uploads, and kept with Send and Discard if it could not be sent.
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(22.dp)).padding(horizontal = 14.dp, vertical = 6.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Glyph(R.drawable.ic_mic, size = 18, color = teal)
                Text(if (busy) "Sending voice message…" else "Voice message · " + voiceClock((file.duration ?: 0).toLong()),
                    Modifier.weight(1f), style = webType.bodyMedium, maxLines = 1)
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else {
                    if (!playing) TextButton({ playing = true }) { Text("Play") }
                    TextButton(model::removeFile) { Text("Discard") }
                    TextButton({ playing = false; send() }, enabled = canSend && validCaption(draft.text)) { Text("Send") }
                }
            }
            if (playing && !busy) InlinePlayer(file.bytes, false, { playing = false })
        }
        return
    }
    if (file.visual && file.kind == null) {
        fun move(to: Int) {
            selected = media
            val reordered = items.toMutableList()
            reordered.add(to, reordered.removeAt(index))
            model.reviewAttachments(chat.id, draft, reordered)
        }
        fun cancel() { if (!busy) model.removeFile() }
        // Read the real bar sizes from the window: by here the screen has already consumed its insets.
        val view = androidx.compose.ui.platform.LocalView.current
        val density = androidx.compose.ui.platform.LocalDensity.current
        val bars = remember(view) {
            val raw = androidx.core.view.ViewCompat.getRootWindowInsets(view)
                ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            with(density) { PaddingValues(bottom = (raw?.bottom ?: 0).toDp() + 10.dp) }
        }
        // WhatsApp's media preview: full screen on black, thumbnails and caption at the bottom, a round send button.
        androidx.compose.ui.window.Dialog(::cancel, androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Box(Modifier.fillMaxSize().background(Color.Black).padding(bars).imePadding()) {
                val video = media.mime.startsWith("video/")
                Box(Modifier.fillMaxSize().padding(top = 56.dp, bottom = if (file.once) 96.dp else 168.dp), contentAlignment = Alignment.Center) {
                    if (video && playing && !busy) DraftVideo(media) { playing = false }
                    else {
                        val bitmap = preview
                        if (bitmap != null) Image(bitmap.asImageBitmap(), media.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        else if (!video) CircularProgressIndicator(color = Color.White)
                        if (video) Box(Modifier.size(64.dp).background(Color.Black.copy(alpha = .55f), CircleShape)
                            .clickable(enabled = !busy, onClickLabel = "Play video") { playing = true }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.PlayArrow, "Play", Modifier.size(36.dp), tint = Color.White)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Tool(R.drawable.ic_x, "Discard", !busy, 20, 44, Color.White) { cancel() }
                    Spacer(Modifier.weight(1f))
                    // N58: send this batch's photos in HD or Standard; starts from Settings › Storage and data.
                    if (!file.once && items.any { it.file.photo && it.file.kind == null }) {
                        val standard by model.photoHd.collectAsState()
                        val hd = draft.hd ?: standard
                        Text("HD", Modifier.padding(horizontal = 6.dp).clip(RoundedCornerShape(6.dp))
                            .border(1.5.dp, Color.White.copy(alpha = if (hd) 1f else .5f), RoundedCornerShape(6.dp))
                            .background(if (hd) Color.White else Color.Transparent)
                            .clickable(enabled = !busy, onClickLabel = if (hd) "Send in standard quality" else "Send in HD") {
                                model.setDraftHd(chat.id, !hd)
                            }.padding(horizontal = 8.dp, vertical = 3.dp),
                            color = if (hd) Color.Black else Color.White.copy(alpha = .8f), style = webText(12, 16, FontWeight.Bold))
                    }
                    if (!file.once && items.size > 1) {
                        Tool(R.drawable.ic_arrowleft, "Move attachment earlier", !busy && index > 0, 18, 44, Color.White) { move(index - 1) }
                        Tool(R.drawable.ic_arrowright, "Move attachment later", !busy && index < items.lastIndex, 18, 44, Color.White) { move(index + 1) }
                    }
                    Tool(R.drawable.ic_trash2, "Remove attachment", !busy, 20, 44, Color.White) {
                        if (items.size == 1) cancel() else {
                            val rest = items.filterIndexed { i, _ -> i != index }
                            selected = rest[index.coerceAtMost(rest.lastIndex)].file
                            model.reviewAttachments(chat.id, draft, rest)
                        }
                    }
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .6f)).padding(bottom = 8.dp)) {
                    val warning = when {
                        !notice.isNullOrBlank() -> notice
                        draft.unconfirmed != null -> "Delivery uncertain for ${draft.unconfirmed.name}. Remove it before continuing."
                        draft.sentCount > 0 -> "${draft.sentCount} sent · ${items.size} remaining"
                        file.once -> "This photo or video can only be opened once."
                        else -> null
                    }
                    if (warning != null) Text(warning, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = webType.bodySmall,
                        color = if (notice.isNullOrBlank() && draft.unconfirmed == null) Color.White.copy(alpha = .75f) else Color(0xfffca5a5))
                    if (!file.once) {
                        val strip = rememberScrollState()
                        Row(Modifier.fillMaxWidth().horizontalScroll(strip).padding(horizontal = 12.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            items.forEachIndexed { i, item ->
                                val shape = RoundedCornerShape(6.dp)
                                Box(Modifier.size(52.dp).clip(shape).border(if (index == i) 2.dp else 0.dp,
                                    if (!validCaption(item.caption)) MaterialTheme.colorScheme.error else if (index == i) Color(0xff25d366) else Color.Transparent, shape)
                                    .semantics { contentDescription = "Select attachment ${i + 1}: ${item.file.name}" }
                                    .clickable(enabled = !busy) { selected = item.file }) { DraftThumb(item.file) }
                            }
                            if (items.size < MAX_ATTACHMENTS) Box(Modifier.size(52.dp).clip(RoundedCornerShape(6.dp))
                                .border(1.dp, Color.White.copy(alpha = .4f), RoundedCornerShape(6.dp))
                                .clickable(enabled = !busy, onClickLabel = "Add photos or videos") { add.launch(arrayOf("image/*", "video/*")) },
                                contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_plus, size = 22, color = Color.White) }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f).heightIn(min = 48.dp).background(Color(0xff1f2c34), RoundedCornerShape(24.dp))
                            .padding(horizontal = 18.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                            if (file.once) Text("View once", color = Color.White.copy(alpha = .6f))
                            else key(media) {
                                androidx.compose.foundation.text.BasicTextField(current.caption, { model.editCaption(chat.id, media, it) },
                                    Modifier.fillMaxWidth(), enabled = !busy && draft.unconfirmed !== media, maxLines = 4,
                                    textStyle = webType.bodyLarge.copy(color = Color.White),
                                    cursorBrush = androidx.compose.ui.graphics.SolidColor(Color(0xff25d366)),
                                    decorationBox = { field ->
                                        if (current.caption.isEmpty()) Text("Add a caption…", color = Color.White.copy(alpha = .6f), style = webType.bodyLarge)
                                        field()
                                    })
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        val ok = !busy && canSend && draft.readyToUpload && (!file.once || draft.text.isBlank()) && validCaption(current.caption)
                        Box(Modifier.size(52.dp).clip(CircleShape).background(if (ok) Color(0xff00a884) else Color(0xff00a884).copy(alpha = .4f))
                            .clickable(enabled = ok, onClickLabel = if (items.size > 1) "Send ${items.size} attachments" else "Send") { playing = false; send() },
                            contentAlignment = Alignment.Center) {
                            if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                            else Glyph(R.drawable.ic_send, size = 22, color = Color.White)
                            if (items.size > 1 && !busy) Box(Modifier.align(Alignment.TopEnd).size(18.dp).background(Color.White, CircleShape),
                                contentAlignment = Alignment.Center) { Text("${items.size}", fontSize = 10.sp, color = Color.Black, fontWeight = FontWeight.Bold) }
                        }
                    }
                    Text("➤ " + chat.name, Modifier.padding(start = 16.dp, top = 2.dp).background(Color(0xff1f2c34), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 3.dp), style = webType.bodySmall, color = Color.White.copy(alpha = .85f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        return
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))
        .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        preview?.let {
            Image(it.asImageBitmap(), "Attachment preview", Modifier.size(54.dp).clip(RoundedCornerShape(10.dp)),
                contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f)) {
            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            val size = file.size?.let { android.text.format.Formatter.formatShortFileSize(context, it) }
            val kind = file.name.substringAfterLast('.', "").takeIf { it.length in 1..5 }?.uppercase() ?: file.mime.substringBefore('/').uppercase()
            Text(listOfNotNull(kind, size).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(model::removeFile, enabled = !busy) { Text("Remove") }
    }
}

@Composable
private fun DraftVideo(file: Document, close: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    var bytes by remember(file) { mutableStateOf(file.bytes) }
    var failed by remember(file) { mutableStateOf(false) }
    LaunchedEffect(file) {
        if (bytes == null) {
            bytes = withContext(Dispatchers.IO) {
                runCatching { resolver.openInputStream(checkNotNull(file.uri))?.use { readDocument(it, file.size) } }.getOrNull()
            }
            failed = bytes == null
        }
    }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val data = bytes
        if (data != null) InlinePlayer(data, true, close)
        else if (failed) TextButton(close) { Text("Cannot open video. Close preview") }
        else CircularProgressIndicator()
    }
}

@Composable
private fun DraftThumb(file: Document) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    file.mime.startsWith("image/") && file.bytes != null -> scaledPhoto(file.bytes, 160)
                    file.uri != null && android.os.Build.VERSION.SDK_INT >= 29 ->
                        context.contentResolver.loadThumbnail(file.uri, android.util.Size(160, 160), null)
                    else -> null
                }
            }.getOrNull()
        }
    }
    Box(Modifier.fillMaxSize().background(Color(0xff1f2c34)), contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Glyph(if (file.mime.startsWith("video/")) R.drawable.ic_video else R.drawable.ic_image, size = 18, color = Color.White)
        if (file.mime.startsWith("video/")) Box(Modifier.align(Alignment.BottomStart).padding(3.dp)) {
            Glyph(R.drawable.ic_video, size = 12, color = Color.White)
        }
    }
}
