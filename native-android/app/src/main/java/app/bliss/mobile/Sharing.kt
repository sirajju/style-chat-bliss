package app.bliss.mobile

import android.Manifest
import androidx.compose.foundation.Image
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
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

@Composable
internal fun AttachmentDraft(file: Document, chat: Chat, draft: Draft, busy: Boolean, model: BlissModel) {
    val context = LocalContext.current
    var preview by remember(file.uri, file.bytes) { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(file.uri, file.bytes) {
        if (!file.visual) return@LaunchedEffect
        preview = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    file.mime.startsWith("image/") && file.bytes != null -> scaledPhoto(file.bytes, 180)
                    file.uri != null && android.os.Build.VERSION.SDK_INT >= 29 ->
                        context.contentResolver.loadThumbnail(file.uri, android.util.Size(180, 180), null)
                    else -> null
                }
            }.getOrNull()
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp)).padding(8.dp),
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
            if (!chat.group && !chat.self && file.visual && file.kind == null) {
                FilterChip(file.once, { model.once(!file.once) }, enabled = !busy && draft.text.isBlank(),
                    label = { Text(if (file.once) "✓ View once" else "View once") })
            }
        }
        TextButton(model::removeFile, enabled = !busy) { Text("Remove") }
    }
}
