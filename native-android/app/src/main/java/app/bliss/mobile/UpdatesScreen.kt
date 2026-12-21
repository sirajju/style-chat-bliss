package app.bliss.mobile

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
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
internal fun UpdatesScreen(s: Screen, model: BlissModel) {
    key(s.server, s.account?.id) { UpdatesContent(s, model) }
}

@Composable
private fun UpdatesContent(s: Screen, model: BlissModel) {
    val client = remember { runCatching { model.statusClient() }.getOrNull() }
    val scope = rememberCoroutineScope()
    val resolver = LocalContext.current.contentResolver
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var rows by remember { mutableStateOf<List<StatusRow>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var unavailable by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(nowSeconds()) }
    var opened by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf<StatusDraft?>(null) }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var choosing by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf("") }
    var operation by remember { mutableStateOf<Job?>(null) }
    var committing by remember { mutableStateOf(false) }
    val busy = operation != null
    val contacts = s.chats.filter { it.statusEligible }
    val audience = contacts.filter { it.id in chosen }
    val active = rows.orEmpty().filter { it.active(now) }
    val mine = active.any { it.own }

    fun back() {
        if (!busy) model.navigate(Page.Chats)
    }
    BackHandler { back() }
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
                    if (latest.none { it.key == opened }) opened = null
                    unavailable = false
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    rows = emptyList()
                    opened = null
                    unavailable = true
                }
                delay(30000)
            }
        }
    }
    LaunchedEffect(rows) {
        while (true) {
            now = nowSeconds()
            val next = rows.orEmpty().filter { it.active(now) }.minOfOrNull { it.created + 86400 } ?: break
            delay((next * 1000 - System.currentTimeMillis()).coerceAtLeast(1))
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) {
            stage = "Reading media…"
            notice = ""
            operation = scope.launch {
                try {
                    draft = withContext(Dispatchers.IO) {
                        val doc = model.document(uri)
                        if (doc.mime !in statusTypes) throw MessagingError("Choose a supported photo or video.")
                        val bytes = checkNotNull(resolver.openInputStream(uri)).use { readDocument(it, doc.size) }
                        if (doc.mime.startsWith("image/")) scaledPhoto(bytes, 256)
                        StatusDraft(doc.mime, bytes)
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: MessagingError) { notice = e.detail }
                catch (_: Exception) { notice = "Could not read this file. Choose another photo or video." }
                finally { operation = null }
            }
        }
    }

    fun submit(delete: Boolean) {
        if (busy) return
        notice = ""
        committing = delete
        stage = if (delete) "Deleting…" else "Preparing…"
        val file = draft
        val caption = text
        operation = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val job = currentCoroutineContext().job
                    if (delete) commitStatus { client.api.deleteStatus() }
                    else client.publish(caption, file, audience, beforeCommit = {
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
                }
                rows = rows?.filterNot { it.own }
                notice = if (delete) "Status deleted." else "Status shared for 24 hours."
            } catch (e: CancellationException) {
                notice = if (committing) "Check your status before trying again." else "Cancelled before sharing."
                throw e
            } catch (e: MessagingError) { notice = e.detail }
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

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(::back, enabled = !busy) { Text("Back") }
        Text("Status updates", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton({ refresh++ }, enabled = !busy) { Text("Refresh") }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("Share for 24 hours", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
            Text("Only the direct contacts you choose can open this encrypted update. Sharing replaces your previous status.",
                style = MaterialTheme.typography.bodyMedium)
        }
        item {
            OutlinedTextField(text, { if (validStatusText(it)) text = it }, Modifier.fillMaxWidth(), enabled = !busy,
                label = { Text(if (draft == null) "What’s new?" else "Caption (optional)") },
                supportingText = { Text("${text.length} / 500") }, maxLines = 5)
        }
        item {
            val file = draft
            if (file == null) {
                OutlinedButton({ pick.launch(statusTypes.toTypedArray()) }, enabled = !busy) { Text("Add photo or video") }
                Text("Up to 25 MiB", style = MaterialTheme.typography.bodySmall)
            } else {
                StatusPreview(file, { if (!busy) draft = null })
                TextButton({ draft = null }, enabled = !busy) { Text("Remove media") }
            }
        }
        item {
            OutlinedButton({ choosing = true }, enabled = !busy) { Text("Choose contacts · ${chosen.size}/10") }
            if (audience.isNotEmpty()) Text(audience.joinToString { it.name })
        }
        item {
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stage)
                if (!committing) TextButton({ if (!committing) operation?.cancel() }) { Text("Cancel") }
            } else Button({ confirming = "share" }, enabled = validAudience(audience) &&
                chosen.size == audience.size && (draft != null || text.isNotBlank())) { Text("Share status") }
            if (notice.isNotEmpty()) Text(notice)
        }
        item {
            HorizontalDivider()
            Text("Active updates", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium)
            when {
                unavailable -> Text("Updates unavailable. Refresh to retry.")
                rows == null -> LinearProgressIndicator()
                active.isEmpty() -> Text("No active updates.")
            }
        }
        items(active, key = { it.key }) { row ->
            ElevatedCard(onClick = { opened = row.key }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp)) {
                    Text(if (row.own) "My status" else row.name, style = MaterialTheme.typography.titleMedium)
                    val until = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date((row.created + 86400) * 1000))
                    Text((if (row.mediaId == null) "Text" else "Photo or video") + " · Expires $until")
                }
            }
        }
        if (mine) item {
            TextButton({ confirming = "delete" }, enabled = !busy) { Text("Delete my status", color = MaterialTheme.colorScheme.error) }
        }
    }

    if (choosing) AudiencePicker(contacts, chosen, { chosen = it }) { choosing = false }
    if (confirming.isNotEmpty()) {
        val delete = confirming == "delete"
        AlertDialog(onDismissRequest = { confirming = "" }, title = { Text(if (delete) "Delete current status?" else "Share status?") },
            text = { Text(if (delete) "This removes your active update for all contacts."
                else "Replace any current status and share for 24 hours with " + audience.joinToString { it.name },
                Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton({ confirming = ""; submit(delete) }) { Text(if (delete) "Delete" else "Share") } },
            dismissButton = { TextButton({ confirming = "" }) { Text("Cancel") } })
    }
    active.firstOrNull { it.key == opened }?.let { row ->
        key(row.key) { StatusViewer(row, contacts.find { it.id == row.chat }, client) { opened = null } }
    }
}

@Composable
private fun AudiencePicker(contacts: List<Chat>, selected: Set<String>, change: (Set<String>) -> Unit, close: () -> Unit) {
    var query by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = close, title = { Text("Share with · ${selected.size}/10") }, text = {
        Column {
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text("Find a contact") })
            if (contacts.isEmpty()) Text("Start a direct chat first.")
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(contacts.filter { it.name.contains(query.trim(), true) }, key = { it.id }) { chat ->
                    val checked = chat.id in selected
                    val enabled = checked || selected.size < 10
                    Row(Modifier.fillMaxWidth().toggleable(checked, enabled, Role.Checkbox) {
                        change(if (checked) selected - chat.id else selected + chat.id)
                    }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, null, enabled = enabled)
                        Text(chat.name, Modifier.padding(start = 12.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(close) { Text("Done") } })
}

@Composable
private fun StatusViewer(row: StatusRow, chat: Chat?, client: StatusClient, close: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var caption by remember { mutableStateOf("") }
    var file by remember { mutableStateOf<StatusDraft?>(null) }
    var progress by remember { mutableStateOf("Verifying…") }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        failed = false
        progress = "Verifying…"
        try {
            val content = withContext(Dispatchers.IO) { client.open(row, checkNotNull(chat)) }
            caption = content.text
            val media = content.file
            if (media != null) file = withContext(Dispatchers.IO) {
                val job = currentCoroutineContext().job
                val bytes = client.api.statusBytes(checkNotNull(row.mediaId), media) { label, percent ->
                    job.ensureActive()
                    check(row.active(nowSeconds()))
                    progress = "$label · $percent%"
                }
                StatusDraft(media.mime, bytes)
            }
            progress = ""
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    AlertDialog(onDismissRequest = close, title = { Text(if (row.own) "My status" else row.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (failed) {
                    Text("This device couldn’t open the update. Check access and connectivity.")
                    TextButton({ attempt++ }) { Text("Retry") }
                } else if (progress.isNotEmpty()) {
                    LinearProgressIndicator()
                    Text(progress)
                }
                file?.let { StatusPreview(it, close) }
                if (caption.isNotBlank()) Text(caption, style = MaterialTheme.typography.bodyLarge)
            }
        }, confirmButton = { TextButton(close) { Text("Close") } })
}

@Composable
private fun StatusPreview(file: StatusDraft, close: () -> Unit) = key(file) {
    if (file.mime.startsWith("video/")) InlinePlayer(file.bytes, true, close)
    else {
        val photo by produceState<Result<android.graphics.Bitmap>?>(null, file) {
            value = withContext(Dispatchers.IO) { runCatching { scaledPhoto(file.bytes, 1280) } }
        }
        if (photo == null) LinearProgressIndicator()
        else photo?.getOrNull()?.let { Image(it.asImageBitmap(), "Status photo", Modifier.fillMaxWidth().heightIn(max = 340.dp)) }
            ?: Text("Photo preview unavailable")
    }
}
