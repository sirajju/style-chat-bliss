package app.bliss.mobile

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.provider.Settings
import androidx.lifecycle.compose.LifecycleResumeEffect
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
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
        (text.contains(term, true) || card?.title?.contains(term, true) == true ||
            card?.details?.contains(term, true) == true || media?.name?.contains(term, true) == true)
}

@Composable
private fun Title(title: String, s: Screen, model: BlissModel, refresh: () -> Unit) {
    BackHandler { model.navigate(Page.Chats) }
    PanelTitle(title, { model.navigate(Page.Chats) }, !s.busy) {
        Tool(R.drawable.ic_refreshcw, "Refresh", !s.busy, 16, click = refresh)
    }
}

@Composable
internal fun StarsScreen(s: Screen, model: BlissModel) {
    Title("Starred messages", s, model, model::stars)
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
    if (s.stars.isNotEmpty()) WebInput(query, "Find a chat, message or file", Modifier.fillMaxWidth().padding(12.dp),
        icon = R.drawable.ic_search) { query = it }
    if (filtered.isEmpty()) Column(Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        val amber = androidx.compose.ui.graphics.Color(0xfff59e0b)
        Box(Modifier.size(56.dp).background(amber.copy(alpha = .12f), androidx.compose.foundation.shape.CircleShape),
            contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_star, size = 24, color = amber) }
        Text(if (query.isBlank()) "No starred messages" else "No matches", style = webType.titleMedium)
        if (query.isBlank()) Text("Open a message’s menu and choose Star to find it here later.",
            style = webType.bodyMedium, color = subtle, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
    LazyColumn {
        items(filtered, key = { it.chat.id + ":" + it.entry.id }) { (chat, entry) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f).clickable(enabled = !s.busy) { model.open(chat) }.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val who = when {
                        entry.own -> "You"
                        chat.group -> entry.author.ifBlank { "Someone" }
                        else -> chat.name
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (chat.group) Glyph(R.drawable.ic_users, size = 12)
                        Text(if (entry.own || chat.group) "$who · ${chat.name}" else who, Modifier.weight(1f),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = webType.labelMedium)
                        Text(messageDay(entry.timestamp), style = webType.bodySmall, color = subtle)
                    }
                    val palette = bubble(0)
                    Surface(Modifier.align(if (entry.own) Alignment.End else Alignment.Start),
                        shape = RoundedCornerShape(8.dp), shadowElevation = 1.dp,
                        color = if (entry.own) Color(palette.bg) else webCard,
                        contentColor = if (entry.own) Color(palette.fg) else LocalContentColor.current) {
                        Text(entry.text.ifBlank { entry.media?.name ?: entry.card?.title ?: "Attachment" },
                            Modifier.padding(12.dp, 8.dp), style = webType.bodyMedium,
                            maxLines = 4, overflow = TextOverflow.Ellipsis)
                    }
                }
                Tool(R.drawable.ic_staroff, "Unstar", !s.busy, 16, 32) { model.toggleStar(chat, entry) }
            }
        }
    }
}

@Composable
private fun Toggle(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = webType.titleMedium)
        Switch(checked, change, enabled = enabled)
    }
    HorizontalDivider(color = edge)
}

@Composable
internal fun SettingsScreen(s: Screen, model: BlissModel, lock: AppLock) {
    val p = checkNotNull(s.preferences)
    val context = LocalContext.current

    var removing by remember { mutableStateOf<LinkedDevice?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.alerts(true)
    }
    if (s.notificationsOnly) Title("Notifications", s, model, model::notifications)
    else Title("Privacy", s, model, model::preferences)
    Column(Modifier.verticalScroll(rememberScrollState()).padding(18.dp)) {
        if (s.notificationsOnly) {
            val configured = Alerts.configured(context)
            Toggle("Background alerts", p.pushEnabled, !s.busy && (p.pushEnabled || configured && p.pushAvailable)) {
                if (it && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else model.alerts(it)
            }
            Text(when {
                !configured -> "This build has no Firebase configuration. Keep Bliss open for incoming calls."
                !p.pushAvailable -> "Background alerts are disabled on this server."
                else -> "Message and call alerts hide names and message contents."
            }, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            NotificationControls(p, model, s.busy)
            return@Column
        }
        Text("Privacy", style = webType.titleSmall, color = subtle)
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
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        Text("Storage on this phone", style = webType.titleSmall, color = subtle)
        val archive = remember(s.server, s.account?.id) {
            ArchiveStore(context.noBackupFilesDir, "${s.server}|${s.account?.id}").bytes()
        }
        if (archive > 0) TextButton({ model.backup() }, enabled = !s.busy) {
            Text("Manage private archive · " + android.text.format.Formatter.formatFileSize(context, archive))
        }
        Text("Manage exported files and ZIPs separately in Android Files.",
            style = MaterialTheme.typography.bodySmall)
        Toggle("Offline history", s.cacheEnabled, !s.busy, model::cacheEnabled)
        Text("Save up to 500 recent messages per chat across 32 chats, including groups. Encrypted downloads use up to 256 MiB. Turning this off or signing out erases copies.",
            style = MaterialTheme.typography.bodySmall)
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        if (s.cacheEnabled) {
            var checked by remember(s.cached) { mutableStateOf(emptySet<String>()) }
            var erase by remember(s.cached) { mutableStateOf(emptySet<String>()) }
            Text("Offline storage · " + android.text.format.Formatter.formatFileSize(context, s.cacheBytes))
            Text("Opening a chat saves its recent messages again while offline history is enabled.",
                style = MaterialTheme.typography.bodySmall)
            s.cached.forEach { chat ->
                Row(Modifier.fillMaxWidth().clickable(enabled = !s.busy) {
                    checked = if (chat.id in checked) checked - chat.id else checked + chat.id
                }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(chat.id in checked, null, enabled = !s.busy)
                    Text("${chat.name} · ${chat.entries.size} messages", Modifier.padding(start = 12.dp))
                }
            }
            if (s.cached.isNotEmpty()) TextButton({
                erase = checked.ifEmpty { s.cached.mapTo(mutableSetOf()) { it.id } }
            }, enabled = !s.busy) {
                Text(if (checked.isEmpty()) "Clear offline history" else "Remove selected (${checked.size})")
            }
            if (erase.isNotEmpty()) {
                val copies = s.cached.filter { it.id in erase }
                AlertDialog(onDismissRequest = { erase = emptySet() },
                    title = { Text(if (copies.size == s.cached.size) "Clear all offline copies?" else "Remove selected copies?") },
                    text = { Text("Remove ${copies.sumOf { it.entries.size }} saved texts from this phone? Server messages, private archives and exported files stay intact.") },
                    confirmButton = { TextButton({ model.forgetOffline(erase); erase = emptySet() },
                        enabled = !s.busy) { Text("Remove") } },
                    dismissButton = { TextButton({ erase = emptySet() }) { Text("Cancel") } })
            }
        }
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

@Composable
private fun NotificationControls(p: Preferences, model: BlissModel, busy: Boolean) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("alerts", 0) }
    val manager = remember(context) { context.getSystemService(NotificationManager::class.java)!! }
    var allowed by remember { mutableStateOf(Alerts.allowed(context)) }
    var refresh by remember { mutableStateOf<String?>(null) }
    var sample by remember { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = Alerts.allowed(context)
    }
    var blocked by remember { mutableStateOf(emptySet<String>()) }
    val channels = listOf("messages" to "Messages", QUIET_CHANNEL to "Quiet messages", "calls" to "Incoming calls", "active-audio" to "Ongoing calls")
    LifecycleResumeEffect(context) {
        Alerts(context).channels()
        allowed = Alerts.allowed(context)
        blocked = channels.map { it.first }.filter {
            manager.getNotificationChannel(it)?.importance == NotificationManager.IMPORTANCE_NONE
        }.toSet()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            refresh = prefs.getString("refresh", null)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        refresh = prefs.getString("refresh", null)
        onPauseOrDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun open(channel: String? = null) {
        val app = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        val intent = if (channel == null) app else Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, channel)
        runCatching { context.startActivity(intent) }.onFailure {
            runCatching { context.startActivity(app) }
        }
    }
    Text("Android notifications", style = MaterialTheme.typography.titleMedium)
    if (!allowed) {
        Text("Notifications are off. Allow them to see alerts and ongoing call controls.",
            style = MaterialTheme.typography.bodySmall)
        if (Build.VERSION.SDK_INT >= 33) {
            TextButton({ permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow notifications") }
        }
        TextButton({ open() }) { Text("Open notification settings") }
    } else {
        Text("Tap a channel to change its settings. Tests run on this phone only and may play a sound.",
            style = MaterialTheme.typography.bodySmall)
        channels.forEach { (id, label) ->
            Row(Modifier.fillMaxWidth().clickable { open(id) }.padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f))
                if (id != "active-audio" && id !in blocked) TextButton({
                    sample = if (runCatching { Alerts(context).preview(id) }.getOrDefault(false))
                        "Check the notification shade for the $label test. It clears after 15 seconds."
                    else "Test unavailable. Check Android notification settings."
                }) { Text("Test") }
                Text(if (id in blocked) "Off" else "Allowed", color = if (id in blocked)
                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        }
    }
    sample?.let { result ->
        Text(result, style = MaterialTheme.typography.bodySmall)
        LaunchedEffect(result) { delay(15_000); sample = null }
    }
    if (p.pushEnabled && refresh != null) {
        Text(if (refresh == "failed") "Could not refresh alert registration. Register again to restore alerts."
            else "Alert registration update pending. Android will retry with a network connection.",
            style = MaterialTheme.typography.bodySmall)
        if (allowed && p.pushAvailable && Alerts.configured(context))
            TextButton({ model.alerts(true) }, enabled = !busy) { Text("Register again") }
    }
}
