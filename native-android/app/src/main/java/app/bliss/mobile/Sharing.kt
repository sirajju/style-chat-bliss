package app.bliss.mobile

import android.Manifest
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

@Composable
internal fun AttachPicker(chat: Chat, model: BlissModel, open: Boolean, choose: () -> Unit, close: () -> Unit) {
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
    if (open) AlertDialog(onDismissRequest = close, title = { Text("Attach") }, text = {
        Column {
            TextButton({ close(); choose() }) { Text("Photos, videos and files") }
            TextButton({
                close()
                if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) take()
                else permission.launch(Manifest.permission.CAMERA)
            }) { Text("Take a photo") }
        }
    }, confirmButton = { TextButton(close) { Text("Cancel") } })
}
