package app.bliss.mobile

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.PersistableBundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** GET /security: email state and whether the two ways back into the account are saved. */
internal data class AccountSecurity(val verified: Boolean, val mail: Boolean, val recoveryCode: Boolean, val recoveryKey: Boolean) {
    val needsRecovery get() = !recoveryCode || !recoveryKey
    val canVerify get() = !verified && mail
}
internal data class PasskeyInfo(val id: String, val label: String, val created: Long, val lastUsed: Long)

/** "Later" on the recovery reminder hides it for a week, per server and account. */
internal object RecoveryReminder {
    const val SNOOZE_MS = 7L * 24 * 60 * 60 * 1000
    fun key(server: String, account: String) = "later:" + "$server|$account".digest()
    fun visible(security: AccountSecurity?, hiddenUntil: Long, now: Long) =
        security != null && security.needsRecovery && now >= hiddenUntil
    fun hiddenUntil(prefs: SharedPreferences, server: String, account: String) = prefs.getLong(key(server, account), 0L)
    fun snoozedUntil(now: Long) = now + SNOOZE_MS
    fun later(prefs: SharedPreferences, server: String, account: String, now: Long) {
        prefs.edit().putLong(key(server, account), snoozedUntil(now)).apply()
    }
}

private val green = Color(0xff00a884)

/** Copies a secret without showing it in Android 13's clipboard preview. */
internal fun copySecret(context: Context, label: String, value: String) {
    val clip = ClipData.newPlainText(label, value)
    // ClipDescription.EXTRA_IS_SENSITIVE (API 33); older versions ignore it.
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}

private fun failure(e: Throwable, fallback: String): String {
    if (e is CancellationException) throw e
    return if (e is ApiFailure && e.status == 429) "Too many tries. Wait a few minutes and try again." else fallback
}

/** A code shown once: large, with Copy, and Done only after the person says they saved it. */
@Composable
private fun SecretShown(title: String, intro: String, secret: String, saved: String, done: () -> Unit) {
    val context = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    var kept by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = {}, properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
        title = { Text(title) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(intro, style = webType.bodyMedium)
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(secret, Modifier.fillMaxWidth().padding(14.dp), textAlign = TextAlign.Center,
                            fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, letterSpacing = 1.sp)
                    }
                }
                OutlinedButton({ copySecret(context, title, secret); copied = true }, Modifier.fillMaxWidth()) {
                    Glyph(if (copied) R.drawable.ic_check else R.drawable.ic_copy, size = 16, color = green)
                    Text(if (copied) "Copied" else "Copy", Modifier.padding(start = 8.dp))
                }
                Row(Modifier.fillMaxWidth().clickable { kept = !kept }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(kept, { kept = it }, colors = CheckboxDefaults.colors(checkedColor = green))
                    Text(saved, style = webType.bodyMedium)
                }
            }
        }, confirmButton = {
            Button(done, enabled = kept, colors = ButtonDefaults.buttonColors(containerColor = green)) { Text("Done") }
        })
}

/** Settings › Account › Recovery code: the password, then a new one-time code shown once. */
@Composable
internal fun RecoveryCodeDialog(model: BlissModel, close: (saved: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var code by remember { mutableStateOf<String?>(null) }
    code?.let {
        SecretShown("Your recovery code", "Use it to reset your password without email. It's shown only once and replaces any older code.",
            it, "I've saved it") { close(true) }
        return
    }
    AlertDialog(onDismissRequest = { if (!busy) close(false) }, title = { Text("Recovery code") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Save a one-time code offline so you can reset your password without email. A new code replaces any older one.",
                style = webType.bodyMedium)
            Field("Current password", password, !busy, KeyboardType.Password) { password = it; error = "" }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = webType.bodySmall)
        }
    }, confirmButton = {
        Button({
            busy = true; error = ""
            scope.launch {
                try {
                    code = withContext(Dispatchers.IO) { model.callApi().newRecoveryCode(password) }
                    password = ""
                    model.loadSecurity()
                } catch (e: Throwable) {
                    error = if (e is ApiFailure && e.status == 403) "Check your current password." else failure(e, "Couldn't make a code. Try again.")
                } finally { busy = false }
            }
        }, enabled = !busy && password.isNotEmpty(), colors = ButtonDefaults.buttonColors(containerColor = green)) {
            if (busy) ButtonSpinner()
            Text(if (busy) "Making…" else "Get code")
        }
    }, dismissButton = { TextButton({ close(false) }, enabled = !busy) { Text("Cancel") } })
}

/** Settings › Account: send a six-digit code to the account email, then check it. */
@Composable
internal fun VerifyEmailDialog(model: BlissModel, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var challenge by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    fun step() {
        busy = true; error = ""
        scope.launch {
            try {
                val next = withContext(Dispatchers.IO) { model.callApi().verifyEmail(challenge, code.trim()) }
                if (next != null) challenge = next
                else { done = true; model.loadSecurity() }
            } catch (e: Throwable) {
                error = when {
                    e is ApiFailure && e.reason == "MAIL_DISABLED" -> "Mail is turned off on this server."
                    e is ApiFailure && e.status == 429 -> "Please wait before requesting another code."
                    challenge.isNotEmpty() -> failure(e, "Couldn't verify. Check the code or try again.")
                    else -> failure(e, "Couldn't send the code. Try again.")
                }
            } finally { busy = false }
        }
    }
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text(if (done) "Email verified" else "Verify your email") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when {
                done -> Text("Your account email is verified.", style = webType.bodyMedium)
                challenge.isEmpty() -> Text("We'll email a six-digit code to the address you signed up with.", style = webType.bodyMedium)
                else -> {
                    Text("Enter the six-digit code from the email.", style = webType.bodyMedium)
                    OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6); error = "" }, Modifier.fillMaxWidth(), enabled = !busy,
                        label = { Text("Six-digit code") }, singleLine = true, shape = RoundedCornerShape(14.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                }
            }
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = webType.bodySmall)
        }
    }, confirmButton = {
        if (done) Button(close, colors = ButtonDefaults.buttonColors(containerColor = green)) { Text("Done") }
        else Button(::step, enabled = !busy && (challenge.isEmpty() || code.length == 6), colors = ButtonDefaults.buttonColors(containerColor = green)) {
            if (busy) ButtonSpinner()
            Text(if (challenge.isEmpty()) "Send code" else "Verify email")
        }
    }, dismissButton = {
        if (!done) Row {
            if (challenge.isNotEmpty()) TextButton({ challenge = ""; code = ""; error = "" }, enabled = !busy) { Text("Start over") }
            TextButton(close, enabled = !busy) { Text("Cancel") }
        }
    })
}

/**
 * The encryption recovery key, as on the web (Settings › Privacy): made on this phone, the private half sealed
 * with the code, which is shown once. [action] is "create", "replace" or "off".
 */
@Composable
internal fun RecoveryKeyDialog(model: BlissModel, action: String, close: (changed: Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var code by remember { mutableStateOf<String?>(null) }
    code?.let {
        SecretShown("Your recovery key", "Write it down or store it in a password manager. Bliss can't show it again or recover it for you.",
            it, "I've saved my recovery key") { close(true) }
        return
    }
    val question = when (action) {
        "replace" -> "Replace your recovery key? Messages sent before now can only be recovered with the old key, which stops working. Contacts will see that your security code changed."
        "off" -> "Turn off the recovery key? A newly linked phone or browser won't be able to read older messages. Contacts will see that your security code changed."
        else -> "Create a recovery key? Contacts will see that your security code changed."
    }
    AlertDialog(onDismissRequest = { if (!busy) close(false) },
        title = { Text(when (action) { "replace" -> "Replace recovery key"; "off" -> "Turn off recovery key"; else -> "Create recovery key" }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(question, style = webType.bodyMedium)
                if (action != "off") Text("The key is made on this phone and never sent to Bliss. Anyone with it and your password can read your messages.",
                    style = webType.bodySmall, color = subtle)
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error, style = webType.bodySmall)
            }
        }, confirmButton = {
            Button({
                busy = true; error = ""
                scope.launch {
                    try {
                        if (action == "off") {
                            withContext(Dispatchers.IO) { model.callApi().removeRecovery() }
                            model.loadSecurity()
                            close(true)
                        } else {
                            val owner = checkNotNull(model.screen.value.account).id
                            code = withContext(Dispatchers.Default) {
                                val made = Envelope.createRecovery(owner)
                                withContext(Dispatchers.IO) { model.callApi().saveRecovery(made) }
                                made.code
                            }
                            model.loadSecurity()
                        }
                    } catch (e: Throwable) {
                        error = when {
                            e is ApiFailure && e.reason == "TOO_MANY_DEVICES" -> "Unlink a device first (10 at most, including the recovery key)."
                            action == "off" -> failure(e, "Couldn't turn it off. Try again.")
                            else -> failure(e, "Recovery key not created. Please try again.")
                        }
                    } finally { busy = false }
                }
            }, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = if (action == "off") MaterialTheme.colorScheme.error else green)) {
                if (busy) ButtonSpinner()
                Text(when {
                    busy -> "Working…"
                    action == "off" -> "Turn off"
                    action == "replace" -> "Replace"
                    else -> "Create"
                })
            }
        }, dismissButton = { TextButton({ close(false) }, enabled = !busy) { Text("Cancel") } })
}

/** Settings › Privacy: the recovery key's state with Create, or Replace and Turn off. */
@Composable
internal fun RecoveryKeySetting(model: BlissModel, enabled: Boolean, changed: () -> Unit) {
    val scope = rememberCoroutineScope()
    // null while loading; 0 when off; otherwise when it was made.
    var created by remember { mutableStateOf<Long?>(null) }
    var failed by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf("") }
    fun load() {
        scope.launch {
            failed = false
            runCatching { withContext(Dispatchers.IO) { model.callApi().recoveryStatus() ?: 0L } }
                .onSuccess { created = it }.onFailure { if (it is CancellationException) throw it; failed = true }
        }
    }
    LaunchedEffect(Unit) { load() }
    if (action.isNotEmpty()) RecoveryKeyDialog(model, action) { didChange ->
        action = ""
        if (didChange) { load(); changed() }
    }
    val on = (created ?: 0L) > 0L
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Recovery key", style = webType.bodyLarge)
        Text(when {
            failed -> "Couldn't load the recovery key status."
            created == null -> "Loading…"
            on -> "On · made ${DateFormat.getDateInstance().format(Date(created!! * 1000))}. Messages sent since then can be read on a new phone or browser with your key."
            else -> "Off · without a recovery key, a newly linked phone or browser can't read older messages."
        }, style = webType.bodyMedium, color = subtle)
        if (created != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (on) {
                OutlinedButton({ action = "replace" }, enabled = enabled) { Text("Replace") }
                TextButton({ action = "off" }, enabled = enabled) { Text("Turn off", color = MaterialTheme.colorScheme.error) }
            } else Button({ action = "create" }, enabled = enabled, colors = ButtonDefaults.buttonColors(containerColor = green)) {
                Text("Create recovery key")
            }
        } else if (failed) TextButton(::load) { Text("Try again", color = green) }
    }
}

/** Settings › Account › Passkeys: the saved passkeys with Remove, and Add a passkey. */
@Composable
internal fun PasskeysPage(model: BlissModel, enabled: Boolean) {
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current as? android.app.Activity
    val note by model.passkeyNote.collectAsState()
    var rows by remember { mutableStateOf<List<PasskeyInfo>?>(null) }
    var error by remember { mutableStateOf("") }
    var removing by remember { mutableStateOf<PasskeyInfo?>(null) }
    var busy by remember { mutableStateOf(false) }
    fun load() {
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { model.callApi().passkeys() } }
                .onSuccess { rows = it; error = "" }
                .onFailure { if (it is CancellationException) throw it; error = "Couldn't load your passkeys." }
        }
    }
    LaunchedEffect(Unit) { load() }
    // A passkey saved from here shows up in the list.
    LaunchedEffect(note) { if (note?.startsWith("Passkey saved") == true) load() }
    Text("Sign in with your fingerprint or screen lock instead of a password.",
        Modifier.padding(horizontal = 20.dp, vertical = 12.dp), style = webType.bodyMedium, color = subtle)
    val list = rows
    when {
        list == null && error.isEmpty() -> Text("Loading…", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = subtle)
        list != null && list.isEmpty() -> Text("No passkeys yet.", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = subtle)
    }
    list?.forEach { key ->
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_keyround, size = 22, color = subtle)
            Column(Modifier.weight(1f).padding(start = 24.dp)) {
                Text(key.label.ifBlank { "Passkey" }, style = webType.bodyLarge)
                Text("Added ${DateFormat.getDateInstance().format(Date(key.created * 1000))}" +
                    if (key.lastUsed > 0) " · last used ${DateFormat.getDateInstance().format(Date(key.lastUsed * 1000))}" else "",
                    style = webType.bodySmall, color = subtle)
            }
            TextButton({ removing = key }, enabled = enabled && !busy) { Text("Remove", color = MaterialTheme.colorScheme.error) }
        }
    }
    if (error.isNotEmpty()) Text(error, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.error)
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled && activity != null) { activity?.let(model::createPasskey) }
        .padding(horizontal = 24.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(R.drawable.ic_plus, size = 22, color = green)
        Column(Modifier.padding(start = 24.dp)) {
            Text("Add a passkey", style = webType.bodyLarge, color = green)
            note?.let { Text(it, style = webType.bodySmall, color = subtle) }
        }
    }
    removing?.let { key ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Remove passkey?") },
            text = { Text("\"${key.label.ifBlank { "Passkey" }}\" will no longer sign you in. You can still use your password.") },
            confirmButton = { TextButton({
                removing = null; busy = true
                scope.launch {
                    runCatching { withContext(Dispatchers.IO) { model.callApi().removePasskey(key.id) } }
                        .onFailure { if (it is CancellationException) throw it; error = "Couldn't remove the passkey." }
                    busy = false
                    load()
                }
            }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ removing = null }) { Text("Cancel") } })
    }
}

/**
 * The "Set up" flow, drawn once at the top of the app so nothing underneath (a list item, a refreshed status)
 * can close it: the recovery code, then, after "I've saved it", the recovery key.
 */
@Composable
internal fun RecoverySetupHost(model: BlissModel) {
    val steps by model.recoverySteps.collectAsState()
    when (steps.firstOrNull()) {
        "loading" -> AlertDialog(onDismissRequest = {}, confirmButton = {}, text = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = green)
                Text("Checking your recovery options…", style = webType.bodyMedium)
            }
        })
        "code" -> RecoveryCodeDialog(model) { saved -> model.recoveryStepClosed(saved) }
        "key" -> RecoveryKeyDialog(model, "create") { changed -> model.recoveryStepClosed(changed) }
        "done" -> AlertDialog(onDismissRequest = { model.recoveryStepClosed(true) }, title = { Text("You're all set") },
            text = { Text("You've saved a recovery code and a recovery key. You can replace them in Settings › Account and Settings › Privacy.") },
            confirmButton = { TextButton({ model.recoveryStepClosed(true) }) { Text("OK") } })
    }
}

/** Top of the chat list while a recovery code or key is missing. "Later" hides it for a week. */
@Composable
internal fun RecoveryReminderCard(s: Screen, model: BlissModel) {
    val account = s.account ?: return
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("recovery-reminder", 0) }
    val security by model.accountSecurity.collectAsState()
    var hiddenUntil by remember(account.id, s.server) { mutableLongStateOf(RecoveryReminder.hiddenUntil(prefs, s.server, account.id)) }
    LaunchedEffect(account.id) { if (model.accountSecurity.value == null) model.loadSecurity() }
    if (!RecoveryReminder.visible(security, hiddenUntil, System.currentTimeMillis())) return
    Surface(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), shape = RoundedCornerShape(14.dp),
        color = webCard, border = BorderStroke(1.dp, edge)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Glyph(R.drawable.ic_keyround, size = 18, color = green)
                Text("Keep a way back in", style = webType.titleSmall, fontWeight = FontWeight.Bold)
            }
            Text("Keep a way back in: save a recovery code and a recovery key so you never lose access.",
                style = webType.bodyMedium, color = subtle)
            Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({
                    RecoveryReminder.later(prefs, s.server, account.id, System.currentTimeMillis())
                    hiddenUntil = RecoveryReminder.hiddenUntil(prefs, s.server, account.id)
                }) { Text("Later", color = subtle) }
                Button(model::startRecoverySetup, enabled = !s.busy, colors = ButtonDefaults.buttonColors(containerColor = green)) { Text("Set up") }
            }
        }
    }
}
