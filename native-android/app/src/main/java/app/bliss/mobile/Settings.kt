package app.bliss.mobile

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

data class Star(val chat: Chat, val entry: Entry)
data class LinkedDevice(val id: String, val label: String, val lastSeen: Long, val backup: Boolean)
data class Preferences(val presence: Boolean, val photo: Boolean, val info: Boolean, val receipts: Boolean,
                       val devices: List<LinkedDevice>, val current: String?, val pushAvailable: Boolean, val pushEnabled: Boolean)

internal fun Entry.matchesSearch(query: String): Boolean {
    val term = query.trim()
    return term.isEmpty() || readable && !deleted &&
        (text.contains(term, true) || media?.name?.contains(term, true) == true)
}

@Composable
private fun Title(title: String, s: Screen, model: BlissModel, refresh: () -> Unit) {
    BackHandler { model.navigate(Page.Chats) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton({ model.navigate(Page.Chats) }, enabled = !s.busy) { Text("Chats") }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton(refresh, enabled = !s.busy) { Text("Refresh") }
    }
}

@Composable
internal fun StarsScreen(s: Screen, model: BlissModel) {
    Title("Starred", s, model, model::stars)
    var query by remember { mutableStateOf("") }
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(s.stars) {
        while (true) {
            now = System.currentTimeMillis() / 1000
            val next = s.stars.map { it.entry.expires }.filter { it > now }.minOrNull() ?: break
            delay((next * 1000 - System.currentTimeMillis()).coerceAtLeast(1))
        }
    }
    val filtered = s.stars.filter {
        (it.entry.expires == 0L || it.entry.expires > now) &&
            (it.chat.name.contains(query.trim(), true) || it.entry.matchesSearch(query))
    }
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(12.dp),
        singleLine = true, placeholder = { Text("Find a chat, message or file") })
    if (filtered.isEmpty()) Text("No starred messages here.", Modifier.padding(20.dp))
    LazyColumn {
        items(filtered, key = { it.entry.id }) { (chat, entry) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable(enabled = !s.busy) { model.open(chat) }) {
                    Text(chat.name, color = MaterialTheme.colorScheme.primary)
                    entry.media?.let { Text(it.name) }
                    if (entry.text.isNotBlank()) Text(entry.text)
                    Text(DateFormat.getDateTimeInstance().format(Date(entry.timestamp * 1000)),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton({ model.toggleStar(chat, entry) }, enabled = !s.busy) { Text("Unstar") }
            }
            HorizontalDivider()
        }
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked, change, enabled = enabled)
    }
}

@Composable
internal fun SettingsScreen(s: Screen, model: BlissModel, lock: AppLock) {
    val p = checkNotNull(s.preferences)
    val context = LocalContext.current
    var denied by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<LinkedDevice?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) model.alerts(true)
    }
    Title("Privacy & devices", s, model, model::preferences)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp)) {
        Text("Privacy", style = MaterialTheme.typography.titleMedium)
        Toggle("Lock Bliss on this phone", lock.enabled, !s.busy, lock::authenticate)
        Text("Use your Android screen lock when you return. Active call audio continues.",
            style = MaterialTheme.typography.bodySmall)
        if (lock.error.isNotEmpty()) Text(lock.error, color = MaterialTheme.colorScheme.error)
        val typingPrefs = remember { context.getSharedPreferences("chat-activity", 0) }
        var typing by remember { mutableStateOf(typingPrefs.getBoolean("typing", true)) }
        Toggle("Share typing on this phone", typing, !s.busy) {
            typing = it
            typingPrefs.edit().putBoolean("typing", it).apply()
        }
        Toggle("Show online status", p.presence, !s.busy) { model.changePreference("showPresence", it) }
        Toggle("Show photo to chats", p.photo, !s.busy) { model.changePreference("photoVisibility", it) }
        Toggle("Show profile info to chats", p.info, !s.busy) { model.changePreference("infoVisibility", it) }
        Toggle("Share read receipts", p.receipts, !s.busy) { model.changePreference("enabled", it) }
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        var contact by remember { mutableStateOf<Chat?>(null) }
        contact?.let { ContactDialog(it, model, s.busy) { contact = null } }
        s.chats.filter { it.blocked && !it.group && !it.self }.forEach { chat ->
            TextButton({ contact = chat }, enabled = !s.busy) { Text("Unblock ${chat.name}") }
        }
        Toggle("Offline history", s.cacheEnabled, !s.busy, model::cacheEnabled)
        Text("Save up to 50 recent texts in each of 8 chats you open. Turning this off or signing out erases copies.",
            style = MaterialTheme.typography.bodySmall)
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        if (s.cacheEnabled) {
            var erase by remember { mutableStateOf<String?>(null) }
            Text("Offline storage · " + android.text.format.Formatter.formatFileSize(context, s.cacheBytes))
            Text("Saved downloads and server history stay intact. Opening a chat saves recent texts again.",
                style = MaterialTheme.typography.bodySmall)
            s.cached.forEach { chat ->
                TextButton({ erase = chat.id }, enabled = !s.busy) { Text("Remove ${chat.name} · ${chat.entries.size} texts") }
            }
            if (s.cached.isNotEmpty()) TextButton({ erase = "" }, enabled = !s.busy) { Text("Clear offline history") }
            erase?.let { id ->
                AlertDialog(onDismissRequest = { erase = null },
                    title = { Text(if (id.isEmpty()) "Clear all offline copies?" else "Remove this offline copy?") },
                    confirmButton = { TextButton({ model.forgetOffline(id.ifEmpty { null }); erase = null },
                        enabled = !s.busy) { Text("Remove") } },
                    dismissButton = { TextButton({ erase = null }) { Text("Cancel") } })
            }
        }
        val configured = Alerts.configured(context)
        Toggle("Background alerts", p.pushEnabled, !s.busy && (p.pushEnabled || configured && p.pushAvailable)) {
            if (it && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else model.alerts(it)
        }
        Text(when {
            !configured -> "This build has no Firebase configuration. Keep Bliss open for incoming calls."
            !p.pushAvailable -> "Background alerts are disabled on this server."
            denied || p.pushEnabled && !Alerts.allowed(context) -> "Allow notifications in Android settings."
            else -> "Message and call alerts hide names and message contents."
        }, style = MaterialTheme.typography.bodySmall)
        HorizontalDivider(Modifier.padding(vertical = 16.dp))
        Text("Linked encryption devices", style = MaterialTheme.typography.titleMedium)
        Text("Unlinking stops future encryption for a device. It does not sign it out or erase past messages.",
            style = MaterialTheme.typography.bodySmall)
        if (p.devices.isEmpty()) Text("No devices linked.", Modifier.padding(vertical = 12.dp))
        p.devices.forEach { device ->
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(when {
                        device.backup -> "Recovery key"
                        device.id == p.current -> "This phone"
                        else -> device.label.ifBlank { "Linked device" }
                    })
                    Text("…${device.id.takeLast(8)} · ${DateFormat.getDateInstance().format(Date(device.lastSeen * 1000))}",
                        style = MaterialTheme.typography.bodySmall)
                }
                if (!device.backup && device.id != p.current)
                    TextButton({ removing = device }, enabled = !s.busy) { Text("Unlink") }
            }
        }
    }
    removing?.let { device ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Unlink ${device.label}?") },
            text = { Text("Device ending in ${device.id.takeLast(8)} will lose access to new encrypted messages. Safety numbers will change.") },
            confirmButton = { TextButton({ removing = null; model.revoke(device) }) { Text("Unlink") } },
            dismissButton = { TextButton({ removing = null }) { Text("Cancel") } })
    }
}
