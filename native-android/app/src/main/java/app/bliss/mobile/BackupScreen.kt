package app.bliss.mobile

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import java.time.LocalDate

private enum class Prompt { Export, Import, Unlock, Delete }

@Composable
internal fun BackupScreen(s: Screen, model: BlissModel) {
    val account = s.account ?: return
    val scope = "${s.server}|${account.id}"
    key(scope, s.backupChat?.id) { BackupContent(s, model, scope) }
}

@Composable
private fun BackupContent(s: Screen, model: BlissModel, scope: String) {
    val context = LocalContext.current
    val store = remember { ArchiveStore(context.noBackupFilesDir, scope) }
    val resolver = context.contentResolver
    val tasks = rememberCoroutineScope()
    val target = s.backupChat
    var includeMedia by rememberSaveable { mutableStateOf(false) }
    var existing by remember { mutableStateOf(store.exists()) }
    var book by remember { mutableStateOf<ArchiveBook?>(null) }
    var selected by remember { mutableStateOf<ArchivedChat?>(null) }
    var prompt by remember { mutableStateOf<Prompt?>(null) }
    var source by remember { mutableStateOf<Uri?>(null) }
    var notice by remember { mutableStateOf("") }
    var stage by remember { mutableStateOf("") }
    var operation by remember { mutableStateOf<Job?>(null) }
    val busy = operation != null
    fun back() {
        when {
            busy -> Unit
            selected != null -> { selected = null; notice = "" }
            book != null -> { book = null; notice = "" }
            target != null -> model.open(target)
            else -> model.navigate(Page.Chats)
        }
    }
    BackHandler { back() }

    fun <T> runTask(label: String, failure: String, work: ((String) -> Unit) -> T, done: (T) -> Unit) {
        if (operation != null) return
        notice = ""
        stage = label
        operation = tasks.launch {
            try {
                val value = withContext(Dispatchers.IO) {
                    val job = currentCoroutineContext().job
                    work { next -> job.ensureActive(); stage = next }
                }
                done(value)
            } catch (e: CancellationException) {
                notice = "Cancelled. Discard any incomplete output file."
                throw e
            } catch (e: MessagingError) { notice = e.detail }
            catch (_: Exception) { notice = failure }
            finally {
                operation = null
                existing = store.exists()
            }
        }
    }
    var pendingFile by rememberSaveable { mutableStateOf<String?>(null) }
    var destination by remember { mutableStateOf<Uri?>(null) }
    val createFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) pendingFile = null
        else if (pendingFile != null) {
            destination = uri
            if (book == null) {
                notice = "Unlock the archive again to finish saving."
                prompt = Prompt.Unlock
            }
        }
    }
    LaunchedEffect(book, destination) {
        val opened = book ?: return@LaunchedEffect
        val uri = destination ?: return@LaunchedEffect
        val reference = pendingFile ?: return@LaunchedEffect
        destination = null
        pendingFile = null
        runTask("Saving a copy…", "Could not save the attachment. Discard any partial file.", { progress ->
            require(uri.scheme == "content")
            val path = checkNotNull(opened.pathFor(reference))
            checkNotNull(resolver.openOutputStream(uri, "wt")).use { stream ->
                opened.saveAttachment(path, stream) { progress("Saving a copy…") }
            }
        }) { notice = "Saved a separate unencrypted copy." }
    }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) runTask("Preparing ZIP…", "Export failed. Discard any partial ZIP and check your connection and storage.", { progress ->
            require(uri.scheme == "content")
            checkNotNull(resolver.openOutputStream(uri, "wt")).use { model.exportTo(s, it, includeMedia, progress) }
        }) {
            notice = "Saved ${it.messages} messages and ${it.attachments} files. " +
                "${it.omitted} files omitted · ${it.unavailable} messages unavailable." +
                if (it.limited > 0) " Only the latest 50,000 messages were saved for ${it.limited} chats." else ""
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri?.scheme == "content") {
            source = uri
            prompt = Prompt.Import
        }
    }

    val opened = book
    if (opened != null) {
        PanelTitle(selected?.title ?: "Imported chats", ::back, !busy) {
            Tool(R.drawable.ic_lock, "Lock", !busy, 16) { book = null; selected = null; notice = "" }
        }
        BackupProgress(busy, stage, notice) { operation?.cancel() }
        Text("Private copy · Read only", Modifier.padding(horizontal = 16.dp), style = webType.bodySmall, color = subtle)
        val chat = selected
        if (chat == null) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
                items(opened.chats) { item ->
                    SettingsCard(inset = 0.dp) { SettingLink(R.drawable.ic_messagesquareplus, item.title, "${item.count} messages", !busy) { selected = item; notice = "" } }
                }
            }
        } else ArchiveReader(opened, chat, busy) { path ->
            pendingFile = opened.reference(path)
            createFile.launch(zipName(path.substringAfterLast('/')))
        }
    } else {
        PanelTitle(if (target == null) "Chat backup" else "Export chat", ::back, !busy)
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
            CardNote(if (target == null) "Downloads every chat into one ZIP, a folder per chat, each with chat.txt and chat.json. Includes up to 50,000 recent messages per chat that this phone can decrypt."
                else "Download your chat with ${target.name} as a ZIP with a readable text file and a JSON copy.")
            SettingsCard {
                SettingSwitch("Include media", "Photos, videos, voice messages and documents, up to 500 MiB in total. View once media is never exported.",
                    includeMedia, !busy, R.drawable.ic_image) { includeMedia = it }
            }
            val warning = if (night) Color(0xfffde68a) else Color(0xff78350f)
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp).background(if (night) Color(0x66451a03) else Color(0xfffff6dd),
                RoundedCornerShape(18.dp)).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Glyph(R.drawable.ic_shield, size = 18, color = warning)
                Text("Messages are decrypted on this device to make the export. The file isn’t encrypted. Anyone who gets it can read it.",
                    style = webText(13, 18), color = warning)
            }
            BackupProgress(busy, stage, notice) { operation?.cancel() }
            Box(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                ActionButton(if (target == null) "Download backup" else "Export", !busy) { prompt = Prompt.Export }
            }
            if (target == null) {
                SettingsCard("Imported chats") {
                    if (existing) {
                        SettingLink(R.drawable.ic_lock, "Unlock imported chats", "On this phone · " +
                            android.text.format.Formatter.formatFileSize(context, store.bytes()), !busy) { prompt = Prompt.Unlock }
                    }
                    SettingLink(R.drawable.ic_upload, if (existing) "Replace from ZIP" else "Import ZIP", "Opens as a read-only archive", !busy) {
                        pick.launch(arrayOf("application/zip", "application/x-zip-compressed"))
                    }
                    if (existing) SettingLink(R.drawable.ic_trash2, "Delete private archive", "", !busy, danger = true) { prompt = Prompt.Delete }
                }
                CardNote("One import per account. Messages stay separate from live chats. Keep your original ZIP and passphrase.")
            }
        }
    }
    prompt?.let { action ->
        BackupPrompt(action, existing, {
            prompt = null
            source = null
            destination = null
            pendingFile = null
        }) { password ->
            prompt = null
            when (action) {
                Prompt.Export -> create.launch("Bliss-${if (target == null) "backup" else "chat"}-${LocalDate.now()}.zip")
                Prompt.Delete -> runTask("Deleting…", "Could not delete the archive.", { store.remove() }) {
                    notice = "Private archive removed."
                }
                Prompt.Import, Prompt.Unlock -> {
                    val uri = source
                    source = null
                    val importing = action == Prompt.Import
                    val error = if (importing) "Import failed. Check the original Bliss ZIP and available space."
                        else "Could not unlock. Check the passphrase and archive."
                    runTask(if (importing) "Protecting archive…" else "Unlocking…", error, { progress ->
                        try {
                            if (importing) checkNotNull(resolver.openInputStream(checkNotNull(uri))).use {
                                store.save(it, password, progress)
                            } else store.unlock(password, progress)
                        } finally { password.fill(' ') }
                    }) {
                        book = it
                        if (importing) notice = "Imported ${it.chats.size} conversations on this phone."
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupProgress(busy: Boolean, stage: String, notice: String, cancel: () -> Unit) {
    if (busy) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stage, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            TextButton(cancel) { Text("Cancel") }
        }
    }
    if (notice.isNotEmpty()) Text(notice, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun BackupPrompt(action: Prompt, existing: Boolean, dismiss: () -> Unit, confirm: (CharArray) -> Unit) {
    var password by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    val importing = action == Prompt.Import
    val needsPassword = importing || action == Prompt.Unlock
    val label = when (action) {
        Prompt.Export -> "Choose destination"
        Prompt.Delete -> "Delete archive"
        Prompt.Unlock -> "Unlock"
        Prompt.Import -> if (existing) "Replace archive" else "Import archive"
    }
    AlertDialog(onDismissRequest = dismiss, title = { Text(label) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(when (action) {
                Prompt.Export -> "This creates an unencrypted copy. Messages may remain in this file after deletion or expiry. Choose a private location."
                Prompt.Delete -> "Remove this phone’s imported copy? Live messages and the original ZIP will stay unchanged."
                Prompt.Unlock -> "Enter the passphrase you chose when importing."
                Prompt.Import -> (if (existing) "The current archive will be replaced after validation. " else "") +
                    "Choose a new passphrase with at least 12 characters. If you forget it, you’ll need your original ZIP."
            })
            if (needsPassword) {
                SecretInput("Archive passphrase", password) { password = it }
                if (importing) SecretInput("Repeat passphrase", repeat) { repeat = it }
            }
        }
    }, confirmButton = {
        TextButton({ confirm(password.toCharArray()) }, enabled = !needsPassword ||
            (password.length >= 12 && password.isNotBlank() && (!importing || repeat == password))) { Text(label) }
    }, dismissButton = { TextButton(dismiss) { Text("Cancel") } })
}

@Composable
private fun SecretInput(label: String, value: String, update: (String) -> Unit) {
    OutlinedTextField(value, { if (it.length <= 512) update(it) }, label = { Text(label) },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        visualTransformation = PasswordVisualTransformation())
}

@Composable
private fun ArchiveReader(book: ArchiveBook, chat: ArchivedChat, busy: Boolean, save: (String) -> Unit) {
    var start by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf<List<ArchivedLine>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(start) {
        rows = null
        failed = false
        try {
            rows = withContext(Dispatchers.IO) {
                val job = currentCoroutineContext().job
                book.page(chat, start) { job.ensureActive() }
            }
            list.scrollToItem(0)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        TextButton({ start -= 200 }, enabled = !busy && start > 0) { Text("Previous") }
        Text(if (chat.count == 0) "No messages" else "${start+1}–${minOf(start+200,chat.count)} / ${chat.count}")
        TextButton({ start += 200 }, enabled = !busy && start + 200 < chat.count) { Text("Next") }
    }
    when {
        failed -> Text("Unable to read this archive. Lock it and try again.")
        rows == null -> SlowLoader()
        else -> LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(rows.orEmpty()) { row ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        if (row.sender.isNotBlank()) Text(row.sender, color = MaterialTheme.colorScheme.primary)
                        Text(row.time, style = MaterialTheme.typography.labelSmall)
                        if (row.body.isNotEmpty()) Text(row.body)
                        row.file?.let { path ->
                            val name = zipName(path.substringAfterLast('/'))
                            Text(name)
                            TextButton({ save(path) }, enabled = !busy) { Text("Save unencrypted copy") }
                        }
                    }
                }
            }
        }
    }
}
