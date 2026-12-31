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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.*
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
    if (filtered.isEmpty()) EmptyState(R.drawable.ic_star, if (query.isBlank()) "No starred messages" else "No matches",
        if (query.isBlank()) "Open a message’s menu and choose Star to find it here later." else "", Modifier.padding(top = 48.dp))
    LazyColumn {
        items(filtered, key = { it.chat.id + ":" + it.entry.id }) { (chat, entry) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp).clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surface).border(1.dp, edge, RoundedCornerShape(18.dp)).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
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
                        shape = bubbleShape(entry.own, false),
                        color = if (entry.own) Color(palette.bg) else MaterialTheme.colorScheme.surfaceVariant,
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
internal fun SettingsScreen(s: Screen, model: BlissModel, lock: AppLock) {
    if (s.notificationsOnly) NotificationsPage(s, model)
    else PrivacyPage(s, model, lock.enabled, lock.error, lock::authenticate, remember { model.takePrivacyStart() })
}

@Composable
internal fun NotificationsPage(s: Screen, model: BlissModel) {
    val p = checkNotNull(s.preferences)
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.alerts(true)
    }
    Title("Notifications", s, model, model::notifications)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        val configured = Alerts.configured(context)
        SettingsCard { SettingSwitch("Background alerts", when {
            !configured -> "This build can't receive alerts while closed. Keep Bliss open for calls."
            !p.pushAvailable -> "Turned off on this server. Bliss alerts you while it's open."
            else -> "Get message and call alerts when Bliss is closed. Alerts hide names and message text."
        }, p.pushEnabled, !s.busy && (p.pushEnabled || configured && p.pushAvailable)) {
            if (it && Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else model.alerts(it)
        } }
        NotificationControls(p, model, s.busy)
    }
}

/** WhatsApp's privacy page: who can see what, then messaging, blocked contacts, app lock and devices. */
@Composable
internal fun PrivacyPage(s: Screen, model: BlissModel, locked: Boolean, lockError: String, toggleLock: (Boolean) -> Unit,
                         start: String = "") {
    val p = checkNotNull(s.preferences)
    val context = LocalContext.current
    var sub by rememberSaveable { mutableStateOf(start) }
    var removing by remember { mutableStateOf<LinkedDevice?>(null) }
    val blocked = s.chats.filter { it.blocked && !it.group && !it.self }
    val titles = mapOf("presence" to "Last seen and online", "photo" to "Profile photo", "info" to "About",
        "blocked" to "Blocked contacts", "devices" to "Linked devices", "storage" to "Storage on this phone")
    // Opened straight on a sub-page (Account → Linked devices): Back leaves Privacy, as in WhatsApp.
    fun up() { if (start.isNotEmpty() && sub == start) model.navigate(Page.Chats) else sub = "" }
    androidx.compose.animation.AnimatedContent(sub, Modifier.fillMaxSize(), label = "privacy", transitionSpec = {
        slideOver(if (initialState.isEmpty()) 0 else 1, if (targetState.isEmpty()) 0 else 1) }) { shown ->
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    if (shown.isNotEmpty()) {
        BackHandler { up() }
        PanelTitle(titles[shown].orEmpty(), ::up, !s.busy)
    } else Title("Privacy", s, model, model::preferences)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
        when (shown) {
            "presence", "photo", "info" -> {
                val (key, on) = when (shown) {
                    "presence" -> "showPresence" to p.presence
                    "photo" -> "photoVisibility" to p.photo
                    else -> "infoVisibility" to p.info
                }
                SettingsCard(when (shown) {
                    "presence" -> "Who can see when I'm online"
                    "photo" -> "Who can see my profile photo"
                    else -> "Who can see my about, phone and location"
                }) {
                    Choice("My chats", on, !s.busy) { if (!on) model.changePreference(key, true) }
                    Choice("Nobody", !on, !s.busy) { if (on) model.changePreference(key, false) }
                }
                CardNote(if (shown == "presence") "If you don't share when you're online, you won't see when others are online."
                    else "\"My chats\" means people you have a conversation with.")
            }
            "blocked" -> {
                var contact by remember { mutableStateOf<Chat?>(null) }
                contact?.let { ContactDialog(it, model, s.busy) { contact = null } }
                if (blocked.isEmpty()) EmptyState(R.drawable.ic_ban, "No blocked contacts", "Blocked contacts can't call you or send you messages.")
                else SettingsCard { blocked.forEach { chat ->
                    PersonRow(model, chat.name, chat.avatar, enabled = !s.busy, trailing = {
                        Text("Unblock", color = accentInk, style = webType.labelLarge)
                    }) { contact = chat }
                } }
                if (blocked.isNotEmpty()) CardNote("Blocked contacts can't call you or send you messages. Tap a contact to unblock.")
            }
            "devices" -> {
                CardNote("Phones and computers linked to your account can read new encrypted messages. Unlinking does not sign a device out or erase past messages.")
                if (p.devices.isEmpty()) CardNote("No devices linked.")
                // WhatsApp lists this phone first, then the rest by last use; recovery keys last.
                if (p.devices.isNotEmpty()) SettingsCard {
                p.devices.sortedWith(compareBy<LinkedDevice>({ it.backup }, { it.id != p.current }).thenByDescending { it.lastSeen }).forEach { device ->
                    val here = device.id == p.current
                    Row(Modifier.fillMaxWidth().rowLine(66.dp).heightIn(min = 60.dp).padding(start = 14.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        IconTile(if (device.backup) R.drawable.ic_lock else R.drawable.ic_shieldcheck)
                        RowText(when {
                                device.backup -> "Recovery key"
                                here -> "This phone"
                                else -> device.label.ifBlank { "Linked device" }
                            }, "Last active ${DateFormat.getDateInstance().format(Date(device.lastSeen * 1000))} · …${device.id.takeLast(8)}", Modifier.weight(1f))
                        if (here) Text("Active", Modifier.padding(end = 8.dp).background(selectedBg, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
                            style = webType.labelMedium, color = selectedInk)
                        else if (!device.backup)
                            TextButton({ removing = device }, enabled = !s.busy) { Text("Unlink", color = MaterialTheme.colorScheme.error) }
                    }
                }
                }
            }
            "storage" -> {
        val archive = remember(s.server, s.account?.id) {
            ArchiveStore(context.noBackupFilesDir, "${s.server}|${s.account?.id}").bytes()
        }
        if (archive > 0) SettingsCard {
            SettingLink(R.drawable.ic_filearchive, "Private archive", android.text.format.Formatter.formatFileSize(context, archive), !s.busy) { model.backup() }
        }
        CardNote("Chats, media and settings are kept encrypted on this phone, so everything you've seen opens without internet. Signing out erases them.")
        if (s.cacheEnabled) {
            var checked by remember(s.cached) { mutableStateOf(emptySet<String>()) }
            var erase by remember(s.cached) { mutableStateOf(emptySet<String>()) }
            SettingsCard("Offline storage · " + android.text.format.Formatter.formatFileSize(context, s.cacheBytes)) {
                s.cached.forEach { chat ->
                    PersonRow(model, chat.name, s.chats.find { it.id == chat.id }?.avatar.orEmpty(), "${chat.count} messages", !s.busy,
                        trailing = { PickMark(chat.id in checked) }) {
                        checked = if (chat.id in checked) checked - chat.id else checked + chat.id
                    }
                }
                if (s.cached.isEmpty()) Text("Nothing saved yet.", Modifier.padding(16.dp), style = webType.bodyMedium, color = subtle)
            }
            CardNote("Removed chats download again the next time they're opened. Manage exported files and ZIPs in Android Files.")
            if (s.cached.isNotEmpty()) SettingsCard { SettingLink(R.drawable.ic_trash2,
                if (checked.isEmpty()) "Clear offline history" else "Remove selected (${checked.size})", "", !s.busy, danger = true) {
                erase = checked.ifEmpty { s.cached.mapTo(mutableSetOf()) { it.id } }
            } }
            if (erase.isNotEmpty()) {
                val copies = s.cached.filter { it.id in erase }
                AlertDialog(onDismissRequest = { erase = emptySet() },
                    title = { Text(if (copies.size == s.cached.size) "Clear all offline copies?" else "Remove selected copies?") },
                    text = { Text("Remove ${copies.sumOf { it.count }} saved texts from this phone? Server messages, private archives and exported files stay intact.") },
                    confirmButton = { TextButton({ model.forgetOffline(erase); erase = emptySet() },
                        enabled = !s.busy) { Text("Remove") } },
                    dismissButton = { TextButton({ erase = emptySet() }) { Text("Cancel") } })
            }
        }
            }
            else -> {
                SettingsCard("Who can see my personal info") {
                    fun who(on: Boolean) = if (on) "My chats" else "Nobody"
                    SettingLink(R.drawable.ic_clock, "Last seen and online", who(p.presence), !s.busy) { sub = "presence" }
                    SettingLink(R.drawable.ic_image, "Profile photo", who(p.photo), !s.busy) { sub = "photo" }
                    SettingLink(R.drawable.ic_info, "About", who(p.info), !s.busy) { sub = "info" }
                }
                val typingPrefs = remember { context.getSharedPreferences("chat-activity", 0) }
                var typing by remember { mutableStateOf(typingPrefs.getBoolean("typing", true)) }
                SettingsCard("Messaging") {
                    SettingSwitch("Read receipts", "If turned off, you won't send or receive read receipts.", p.receipts, !s.busy, R.drawable.ic_checkcheck) {
                        model.changePreference("enabled", it)
                    }
                    SettingSwitch("Typing indicator", "Show contacts when you're typing.", typing, !s.busy, R.drawable.ic_pencil) {
                        typing = it
                        typingPrefs.edit().putBoolean("typing", it).apply()
                    }
                    SettingLink(R.drawable.ic_ban, "Blocked contacts", if (blocked.isEmpty()) "None" else blocked.size.toString(), !s.busy) { sub = "blocked" }
                }
                SettingsCard("Security") {
                    SettingSwitch("App lock", "Unlock Bliss with your Android screen lock. Calls keep playing.", locked, !s.busy, R.drawable.ic_lock, toggleLock)
                    SettingLink(R.drawable.ic_shieldcheck, "Linked devices", "${p.devices.size} linked", !s.busy) { sub = "devices" }
                    // As on the web: lets a newly linked phone or browser read older messages. The list of devices changes with it.
                    RecoveryKeySetting(model, !s.busy && s.account != null) { model.preferences() }
                    SettingLink(R.drawable.ic_harddrive, "Storage on this phone", "Chats and media saved on this phone", !s.busy) { sub = "storage" }
                }
                if (lockError.isNotEmpty()) CardNote(lockError, MaterialTheme.colorScheme.error)
            }
        }
    }
    }
    }
    removing?.let { device ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Unlink ${device.label.ifBlank { "this device" }}?") },
            text = { Text("Device ending in ${device.id.takeLast(8)} will lose access to new encrypted messages. Safety numbers will change.") },
            confirmButton = { TextButton({ removing = null; model.revoke(device) }) { Text("Unlink") } },
            dismissButton = { TextButton({ removing = null }) { Text("Cancel") } })
    }
}

@Composable
private fun NotificationControls(p: Preferences, model: BlissModel, busy: Boolean) {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("alerts", 0) }
    val manager = remember(context) { runCatching { context.getSystemService(NotificationManager::class.java) }.getOrNull() }
    var allowed by remember { mutableStateOf(runCatching { Alerts.allowed(context) }.getOrDefault(true)) }
    var refresh by remember { mutableStateOf<String?>(null) }
    var sample by remember { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = Alerts.allowed(context)
    }
    var blocked by remember { mutableStateOf(emptySet<String>()) }
    val channels = listOf("messages" to "New messages", QUIET_CHANNEL to "Quiet messages", "calls" to "Incoming calls", "active-audio" to "Ongoing calls")
    LifecycleResumeEffect(context) {
        runCatching { Alerts(context).channels() }
        allowed = runCatching { Alerts.allowed(context) }.getOrDefault(true)
        blocked = channels.map { it.first }.filter {
            manager?.getNotificationChannel(it)?.importance == NotificationManager.IMPORTANCE_NONE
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
    if (!allowed) {
        CardNote("Notifications are off for Bliss. Allow them to see messages, calls and ongoing call controls.",
            MaterialTheme.colorScheme.error)
        Row(Modifier.padding(horizontal = 12.dp)) {
            if (Build.VERSION.SDK_INT >= 33)
                TextButton({ permission.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow notifications", color = accentInk) }
            TextButton({ open() }) { Text("Open Android settings", color = accentInk) }
        }
    } else {
        val details = mapOf("messages" to "Tone, vibration and pop-up for new messages",
            QUIET_CHANNEL to "Messages from muted chats, without sound",
            "calls" to "Ringtone and full-screen alerts for incoming calls",
            "active-audio" to "Controls shown while you're in a call")
        @Composable fun Channel(icon: Int, id: String, label: String) = Row(Modifier.fillMaxWidth().rowLine(66.dp).clickable { open(id) }
            .padding(start = 14.dp, end = 6.dp, top = 11.dp, bottom = 11.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            IconTile(icon, danger = id in blocked)
            Column(Modifier.weight(1f)) {
                Text(label, style = webType.bodyLarge.webLine())
                Text(if (id in blocked) "Off · tap to turn on in Android settings" else details[id].orEmpty(),
                    style = webText(13, 18), color = if (id in blocked) MaterialTheme.colorScheme.error else subtle)
            }
            if (id != "active-audio" && id !in blocked) TextButton({
                sample = if (runCatching { Alerts(context).preview(id) }.getOrDefault(false))
                    "Check the notification shade for the $label test. It clears after 15 seconds."
                else "Test unavailable. Check Android notification settings."
            }) { Text("Test", color = accentInk) }
        }
        val icons = listOf(R.drawable.ic_bell, R.drawable.ic_belloff, R.drawable.ic_phone, R.drawable.ic_volume2)
        listOf("Messages" to 0..1, "Calls" to 2..3).forEach { (title, range) ->
            SettingsCard(title) { range.forEach { Channel(icons[it], channels[it].first, channels[it].second) } }
        }
    }
    sample?.let { result ->
        CardNote(result)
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
