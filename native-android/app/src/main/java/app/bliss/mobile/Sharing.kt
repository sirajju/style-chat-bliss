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
internal fun AttachPicker(camera: () -> Unit, viewOnce: (() -> Unit)?, card: (String) -> Unit, choose: (Array<String>) -> Unit, close: () -> Unit) {
    ActionMenu(close, 208, 16, above = true) {
        AttachmentChoice("Photos & Videos", R.drawable.ic_image, Color(0xffa855f7)) {
            close()
            choose(arrayOf("image/*", "video/*"))
        }
        AttachmentChoice("Document", R.drawable.ic_filetext, Color(0xff3b82f6)) { close(); choose(arrayOf("*/*")) }
        AttachmentChoice("Audio", R.drawable.ic_mic, Color(0xffef4444)) { close(); choose(arrayOf("audio/*")) }
        if (viewOnce != null) AttachmentChoice("View once", R.drawable.ic_eye, Color(0xff0d9488)) { close(); viewOnce() }
        AttachmentChoice("Location", R.drawable.ic_mappin, Color(0xffef4444)) { close(); card("location") }
        AttachmentChoice("Contact", R.drawable.ic_user, Color(0xff0284c7)) { close(); card("contact") }
        AttachmentChoice("Camera", R.drawable.ic_camera, Color(0xff0f766e)) { close(); camera() }
    }
}

@Composable
private fun AttachmentChoice(label: String, icon: Int, color: Color, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp))
        .clickable(onClick = choose).padding(8.dp, 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
            Glyph(icon, size = 16, color = Color.White)
        }
        Text(label, style = webType.bodyMedium.webLine())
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
        Column(Modifier.fillMaxWidth().padding(12.dp).border(1.dp, edge, RoundedCornerShape(12.dp)).padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Voice message ready", style = webType.bodyMedium)
            if (playing) InlinePlayer(file.bytes, false, { playing = false })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                if (!playing) TextButton({ playing = true }, enabled = !busy) { Text("Play") }
                Button({ playing = false; send() }, enabled = !busy && canSend && validCaption(draft.text),
                    shape = RoundedCornerShape(6.dp)) { Text("Send recording") }
                TextButton(model::removeFile, enabled = !busy) { Text("Discard") }
            }
        }
        return
    }
    if (file.visual && file.kind == null) {
        val sending by model.sendingMedia.collectAsStateWithLifecycle()
        fun move(to: Int) {
            selected = media
            val reordered = items.toMutableList()
            reordered.add(to, reordered.removeAt(index))
            model.reviewAttachments(chat.id, draft, reordered)
        }
        fun cancel() { if (!busy) model.removeFile() }
        PanelDialog(12, 16, ::cancel) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(17.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Column {
                    PanelHeading(if (file.once) "Preview view once media" else "Preview attachments", !busy, ::cancel)
                    Text("To: " + chat.name, style = webType.bodyMedium.webLine(), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(if (file.once) "This photo or video can only be opened once."
                        else "Review files and add captions before sending. Nothing uploads until you confirm.",
                        style = webType.bodyMedium.webLine(), color = subtle)
                }
                val video = media.mime.startsWith("video/")
                if (video && playing && !busy) {
                    DraftVideo(media) { playing = false }
                } else Box(Modifier.fillMaxWidth().height((androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * .34f)
                    .coerceIn(100f, 280f).dp).clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .7f)), contentAlignment = Alignment.Center) {
                    val bitmap = preview
                    if (bitmap != null) Image(bitmap.asImageBitmap(), media.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    else if (!video) Text("No preview available", style = webType.bodyMedium, color = subtle)
                    if (video) Button({ playing = true }, enabled = !busy) { Text("Play video") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(media.name, style = webType.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val size = media.size?.let { android.text.format.Formatter.formatShortFileSize(context, it) }
                        Text(listOfNotNull("${index + 1} of ${items.size}", size).joinToString(" · "), style = webType.bodySmall, color = subtle)
                    }
                    if (!file.once) {
                        Tool(R.drawable.ic_arrowleft, "Move attachment earlier", !busy && index > 0, 16, 40) { move(index - 1) }
                        Tool(R.drawable.ic_arrowright, "Move attachment later", !busy && index < items.lastIndex, 16, 40) { move(index + 1) }
                    }
                    Tool(R.drawable.ic_trash2, "Remove attachment", !busy, 16, 40) {
                        if (items.size == 1) cancel() else {
                            val rest = items.filterIndexed { i, _ -> i != index }
                            selected = rest[index.coerceAtMost(rest.lastIndex)].file
                            model.reviewAttachments(chat.id, draft, rest)
                        }
                    }
                }
                if (!file.once) {
                    val strip = rememberScrollState()
                    val density = androidx.compose.ui.platform.LocalDensity.current
                    LaunchedEffect(index) { strip.scrollTo(with(density) { (102 * index).dp.roundToPx() }) }
                    Row(Modifier.fillMaxWidth().horizontalScroll(strip), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items.forEachIndexed { i, item ->
                            val active = index == i
                            val shape = RoundedCornerShape(8.dp)
                            Row(Modifier.size(96.dp, 48.dp).clip(shape)
                                .background(if (active) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                                .border(if (active) 2.dp else 1.dp, when {
                                    !validCaption(item.caption) -> MaterialTheme.colorScheme.error
                                    active -> MaterialTheme.colorScheme.onSurface
                                    else -> edge
                                }, shape).semantics {
                                    contentDescription = "Select attachment ${i + 1}: ${item.file.name}"
                                }.clickable(enabled = !busy) { selected = item.file }.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Glyph(if (item.file.mime.startsWith("video/")) R.drawable.ic_video else R.drawable.ic_filetext, size = 16)
                                Text(item.file.name, style = webType.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Tool(R.drawable.ic_plus, "Add photos or videos", !busy && items.size < MAX_ATTACHMENTS, 20, 48,
                            modifier = Modifier.border(1.dp, edge, RoundedCornerShape(6.dp))) {
                            add.launch(arrayOf("image/*", "video/*"))
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Caption (optional)", style = webType.bodyMedium)
                        key(media) {
                            OutlinedTextField(current.caption, { value ->
                                model.editCaption(chat.id, media, value)
                            }, Modifier.fillMaxWidth().heightIn(min = 66.dp), enabled = !busy && draft.unconfirmed !== media,
                                maxLines = 4, placeholder = { Text("Add a caption…") },
                                shape = RoundedCornerShape(6.dp), isError = !validCaption(current.caption))
                        }
                        Text("${current.caption.trim().toByteArray().size} / 2048 bytes", style = webType.bodySmall, color = subtle)
                    }
                }
                if (draft.sentCount > 0 || sending) Text("${draft.sentCount} sent · ${items.size} remaining",
                    style = webType.bodySmall, color = subtle)
                if (draft.unconfirmed != null) Text("Delivery uncertain for ${draft.unconfirmed.name}. Remove it before continuing.",
                    style = webType.bodySmall, color = MaterialTheme.colorScheme.error)
                if (!notice.isNullOrBlank()) Text(notice, style = webType.bodySmall, color = MaterialTheme.colorScheme.error)
                HorizontalDivider(color = edge)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    OutlinedButton({ if (sending) model.stopSending() else cancel() }, enabled = !busy || sending, shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(1.dp, edge), contentPadding = PaddingValues(horizontal = 12.dp)) { Text(if (sending) "Stop sending" else "Cancel") }
                    if (!sending) Button({ playing = false; send() }, enabled = !busy && canSend && draft.readyToUpload && (!file.once || draft.text.isBlank()),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xff0f766e), contentColor = Color.White),
                        shape = RoundedCornerShape(6.dp), contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Glyph(R.drawable.ic_send, size = 16, color = LocalContentColor.current)
                        Text(if (file.once) "Send view once" else if (draft.sentCount > 0) "Send remaining" else if (items.size > 1) "Send ${items.size} attachments" else "Send attachment", Modifier.padding(start = 8.dp))
                    }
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
            Text(listOfNotNull(file.mime.substringBefore('/').uppercase(), size).joinToString(" · "),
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
