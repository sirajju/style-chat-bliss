package app.bliss.mobile

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.*

internal fun Chat.muted(now: Long) = mutedUntil == -1L || mutedUntil > now

@Composable
internal fun ChatControls(chat: Chat, model: BlissModel, inList: Boolean, muteOnly: Boolean = false, close: () -> Unit) {
    val context = LocalContext.current
    val alerts = remember(context) { MessageAlerts(context) }
    val tag = remember(chat.id) { model.notificationTag(chat) }
    var mode by remember(tag) { mutableStateOf(tag?.let(alerts::mode)) }
    var durations by remember(chat.id, muteOnly) { mutableStateOf(muteOnly) }
    val muted = chat.muted(System.currentTimeMillis() / 1000)
    fun apply(key: String, value: Any) {
        model.chatPreference(chat, key, value)
        close()
    }
    AlertDialog(onDismissRequest = close, title = { Text(if (durations) "Mute notifications" else chat.name, maxLines = 2) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (durations) {
                    listOf(28800L to "8 hours", 604800L to "1 week", -1L to "Always").forEach { (seconds, label) ->
                        Choice(label, false, side = 0.dp) { apply("mute", seconds) }
                    }
                } else {
                    if (chat.archived) Text("Archived chats stay archived when new messages arrive.")
                    else if (muted && chat.mutedUntil > 0) Text("Muted until " + localTime(chat.mutedUntil))
                    SettingsCard(inset = 0.dp) {
                        SettingLink(R.drawable.ic_pin, when { chat.pinned -> "Unpin chat"; chat.archived -> "Unarchive and pin"; else -> "Pin chat" }, "", true,
                            trailing = {}) { apply("pinned", !chat.pinned) }
                        SettingLink(R.drawable.ic_archive, when { chat.archived -> "Unarchive"; chat.pinned -> "Unpin and archive"; else -> "Archive" }, "", true,
                            trailing = {}) { apply("archived", !chat.archived) }
                        SettingLink(if (muted) R.drawable.ic_bell else R.drawable.ic_belloff, if (muted) "Unmute notifications" else "Mute notifications", "", true,
                            trailing = {}) { if (muted) apply("mute", 0L) else durations = true }
                        if (inList && (chat.marked || chat.unread == 0)) SettingLink(R.drawable.ic_mailopen,
                            if (chat.marked) "Clear unread mark" else "Mark as unread", "", true, trailing = {}) { apply("unread", !chat.marked) }
                    }
                    if (!chat.self && tag != null) {
                        Text("Message alerts on this phone", Modifier.padding(top = 12.dp, bottom = 8.dp), style = webType.titleSmall)
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AlertMode.entries.forEach { choice ->
                                Pill(choice.label, mode == choice) {
                                    alerts.change(tag, choice)
                                    mode = choice
                                }
                            }
                        }
                        Text("Quiet uses the Quiet messages channel. These settings never override mute, archive, blocking or Android permissions.",
                            Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }, confirmButton = { TextButton(close) { Text("Close") } })
}

internal fun typingActive(lastEdit: Long, now: Long) = lastEdit > 0 && now - lastEdit in 0L until 3000L

// Only actual composer edits signal activity. Restoring a draft must stay silent.
internal class ChatActivity {
    var online by mutableStateOf(false)
    /** The other person's activity: "", "typing" or "recording". */
    var peer by mutableStateOf("")
    val typing get() = peer.isNotEmpty()
    /** True while this phone records a voice note: the other side sees "recording audio…". */
    @Volatile var recording = false
    private var lastEdit = 0L
    fun edited(nonblank: Boolean) { lastEdit = if (nonblank) SystemClock.elapsedRealtime() else 0L }

    suspend fun watch(chat: Chat, client: BlissApi, share: Boolean) = coroutineScope {
        launch {
            while (isActive) {
                // Offline: nothing to ask (saves battery); resume when the server answers again.
                peer = if (Reach.down) "" else withContext(Dispatchers.IO) { runCatching { client.typing(chat) }.getOrDefault("") }
                delay(if (Reach.down) 5000 else 2000)
            }
        }
        launch {
            while (isActive) {
                online = !Reach.down && withContext(Dispatchers.IO) { runCatching { client.connected(chat) }.getOrNull() == true }
                delay(10000)
            }
        }
        if (share) launch {
            var announced = false
            var announcedRecording = false
            var lastSent = 0L
            try {
                while (isActive) {
                    val now = SystemClock.elapsedRealtime()
                    val voice = recording
                    val active = voice || typingActive(lastEdit, now)
                    if (!Reach.down && (active != announced || voice != announcedRecording || active && now - lastSent >= 2000)) {
                        announced = active
                        announcedRecording = voice
                        lastSent = now
                        withContext(Dispatchers.IO) { runCatching { client.setTyping(chat, active, voice) } }
                    }
                    delay(250)
                }
            } finally {
                if (announced) withContext(NonCancellable + Dispatchers.IO) {
                    runCatching { client.setTyping(chat, false) }
                }
            }
        }
    }

    fun clear() {
        peer = ""
        online = false
        lastEdit = 0L
    }
}

@Composable
internal fun rememberChatActivity(chat: Chat, model: BlissModel, enabled: Boolean): ChatActivity {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val context = LocalContext.current
    val activity = remember(chat.id, enabled, chat.blocked) { ChatActivity() }
    LaunchedEffect(activity, lifecycle) {
        if (!enabled || chat.self || chat.group || chat.blocked) return@LaunchedEffect
        val share = context.getSharedPreferences("chat-activity", 0).getBoolean("typing", true)
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val api = runCatching { model.callApi() }.getOrNull() ?: return@repeatOnLifecycle
            try { activity.watch(chat, api, share) }
            finally { activity.clear() }
        }
    }
    return activity
}
