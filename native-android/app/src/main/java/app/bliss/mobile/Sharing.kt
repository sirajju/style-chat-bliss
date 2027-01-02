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
            WebInput(query, "Find a chat", Modifier.fillMaxWidth().padding(vertical = 8.dp), icon = R.drawable.ic_search) { query = it }
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(s.chats.filter { !it.blocked && it.name.contains(query.trim(), true) }, key = { it.id }) { chat ->
                    val draft = drafts[chat.id]
                    val occupied = draft != null && draft != Draft()
                    PersonRow(model, chat.name, chat.avatar, if (occupied) "Existing draft" else "", !s.busy && !occupied, 40, line = false) {
                        model.importShare(chat, item)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(::cancel, enabled = !s.busy) { Text("Cancel") } })
}

@OptIn(ExperimentalMaterial3Api::class)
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
    @Composable fun Sheet(content: @Composable () -> Unit) = if (LocalPagesInline.current) content() else androidx.compose.ui.window.Popup(position,
        onDismissRequest = close, properties = androidx.compose.ui.window.PopupProperties(focusable = true), content = content)
    Sheet {
        val still = stillMotion
        val enter = remember { androidx.compose.animation.core.Animatable(if (still) 1f else 0f) }
        LaunchedEffect(Unit) { enter.animateTo(1f, androidx.compose.animation.core.tween(180)) }
        Surface(Modifier.fillMaxWidth().padding(horizontal = 8.dp).graphicsLayer {
            alpha = enter.value; translationY = (1 - enter.value) * 40f
            scaleX = .92f + .08f * enter.value; scaleY = .92f + .08f * enter.value
            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 1f)
        }, shape = RoundedCornerShape(26.dp), color = webPopover, shadowElevation = 8.dp, border = BorderStroke(1.dp, edge)) {
            Column(Modifier.padding(vertical = 18.dp)) {
                choices.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        repeat(3) { i ->
                            val choice = row.getOrNull(i)
                            if (choice == null) Spacer(Modifier.weight(1f)) else {
                                val (info, act) = choice
                                Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable { close(); act() }.padding(vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.size(56.dp).background(if (info.first == "Camera") Look.lime1 else MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                                        Glyph(info.second, size = 24, color = if (info.first == "Camera") Look.ink else MaterialTheme.colorScheme.onSurface)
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
    val media = file
    var playing by remember(media) { mutableStateOf(false) }
    var preview by remember(media) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(media.uri, media.bytes) {
        // Photos and videos have a page of their own that loads them.
        if (!media.visual || media.kind == null) return@LaunchedEffect
        preview = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    media.mime.startsWith("image/") && media.bytes != null -> scaledPhoto(media.bytes, 720)
                    media.mime.startsWith("video/") && media.bytes != null -> clipFrame(media.bytes, 720)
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
                    if (!playing) Tool(R.drawable.ic_play, "Play", size = 18, box = 40, color = LocalContentColor.current) { playing = true }
                    Tool(R.drawable.ic_trash2, "Discard", size = 18, box = 40, click = model::removeFile)
                    LimeSend("Send", canSend && validCaption(draft.text), size = 40) { playing = false; send() }
                }
            }
            if (playing && !busy) InlinePlayer(file.bytes, false, { playing = false })
        }
        return
    }
    if (file.visual && file.kind == null) {
        fun cancel() { if (!busy) model.removeFile() }
        // Read the real bar sizes from the window: by here the screen has already consumed its insets.
        val view = androidx.compose.ui.platform.LocalView.current
        val density = androidx.compose.ui.platform.LocalDensity.current
        val bars = remember(view) {
            val raw = androidx.core.view.ViewCompat.getRootWindowInsets(view)
                ?.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            with(density) { (raw?.top ?: 0).toDp() to (raw?.bottom ?: 0).toDp() }
        }
        androidx.compose.ui.window.Dialog(::cancel, androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            FullScreenWindow()
            val keyboard = with(density) { WindowInsets.ime.getBottom(this).toDp() }
            val context = LocalContext.current
            val theme = remember(chat.id) { model.screen.value.let { chatTheme(context, it.server, it.account?.id, chat) } }
            ChatMediaSend(chat, draft, busy, model, notice, canSend, bars.first, maxOf(bars.second, keyboard), ::cancel, send, theme)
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
        } ?: IconTile(R.drawable.ic_filetext)
        Column(Modifier.weight(1f)) {
            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            val size = file.size?.let { android.text.format.Formatter.formatShortFileSize(context, it) }
            val kind = file.name.substringAfterLast('.', "").takeIf { it.length in 1..5 }?.uppercase() ?: file.mime.substringBefore('/').uppercase()
            Text(listOfNotNull(kind, size).joinToString(" · "),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Tool(R.drawable.ic_x, "Remove", !busy, 18, 44, click = model::removeFile)
    }
}

@Composable
internal fun DraftThumb(file: Document) {
    val context = LocalContext.current
    val bitmap by produceState<android.graphics.Bitmap?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    file.mime.startsWith("image/") && file.bytes != null -> scaledPhoto(file.bytes, 160)
                    file.mime.startsWith("video/") && file.bytes != null -> clipFrame(file.bytes, 160, file.cut?.start ?: 0)
                    file.uri != null && android.os.Build.VERSION.SDK_INT >= 29 ->
                        context.contentResolver.loadThumbnail(file.uri, android.util.Size(160, 160), null)
                    else -> null
                }
            }.getOrNull()
        }
    }
    Box(Modifier.fillMaxSize().background(viewerField), contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Glyph(if (file.mime.startsWith("video/")) R.drawable.ic_video else R.drawable.ic_image, size = 18, color = Color.White)
        if (file.mime.startsWith("video/")) Box(Modifier.align(Alignment.BottomStart).padding(3.dp)) {
            Glyph(R.drawable.ic_video, size = 12, color = Color.White)
        }
    }
}
