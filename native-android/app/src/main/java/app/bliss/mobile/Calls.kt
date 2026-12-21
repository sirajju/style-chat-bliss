package app.bliss.mobile

import android.Manifest
import android.os.SystemClock
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.*
import org.json.JSONObject

internal data class CallInfo(val id: String, val caller: String, val callee: String,
                             val callerName: String, val calleeName: String, val video: Boolean, val status: String) {
    companion object {
        fun parse(row: JSONObject): CallInfo {
            val id = row.getString("id")
            require(id.matches(Regex("[0-9a-f]{64}")))
            require(row.getString("mode") in setOf("audio", "video"))
            return CallInfo(id, row.getString("caller"), row.getString("callee"),
                row.getString("callerName"), row.getString("calleeName"), row.getString("mode") == "video",
                row.getString("status"))
        }
    }
}

private class CallSession(val api: BlissApi, val uid: String, val context: Context, val scope: CoroutineScope) {
    var call by mutableStateOf<CallInfo?>(null)
    var owned by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var media by mutableStateOf<CallMedia?>(null)
    var status by mutableStateOf("")
    var error by mutableStateOf<String?>(null)
    private var health: CallHealth? = null
    private var watchdog: Job? = null
    private fun refreshHealth() {
        val link = health ?: return
        status = link.label
        call?.let { OngoingCall.updateConnection(context, it.id, link.reconnecting) }
    }

    private var last = 0L
    private var generation = 0
    private var ignored: String? = null
    private var visible = false
    var muted by mutableStateOf(false)
        private set

    fun setMicrophoneMuted(value: Boolean) {
        val id = call?.id ?: return
        val engine = media ?: return
        if (muted == value) return
        if (!runCatching { engine.mute(value) }.getOrDefault(false)) {
            finish("Could not change microphone state. Call ended.")
            return
        }
        muted = value
        OngoingCall.updateMute(context, id, value)
    }

    var speaker by mutableStateOf(false)

    fun visibility(show: Boolean) {
        if (visible == show) return
        visible = show
        if (!show && !OngoingCall.active(call?.id)) {
            stop()
            return
        }
        runCatching { media?.cameraVisible(show) }.onFailure { finish("Camera interrupted.") }
        if (show) context.getSystemService(NotificationManager::class.java)?.apply {
            cancel(1)
            cancel(2)
        }
    }

    private fun endRemote(info: CallInfo, kind: String) {
        scope.launch(NonCancellable + Dispatchers.IO) { runCatching { api.signal(info, kind) } }
    }

    fun finish(reason: String? = null, signal: Boolean = true) {
        val previous = call
        val wasOwned = owned
        watchdog?.cancel()
        watchdog = null
        health = null
        generation++
        call = null
        owned = false
        busy = false
        if (previous != null) ignored = previous.id
        if (signal && previous != null) endRemote(previous, if (wasOwned) "end" else "decline")
        if (wasOwned && previous != null) OngoingCall.release(context, previous.id)
        media?.close()
        media = null
        last = 0
        error = reason
    }

    fun join(target: Chat?, incoming: CallInfo?, video: Boolean) {
        if (!visible || busy || owned || incoming != call || (target == null && incoming == null)) return
        val epoch = ++generation
        busy = true
        scope.launch {
            try {
                val info = withContext(NonCancellable + Dispatchers.IO) {
                    if (incoming != null) api.signal(incoming, "accept") else api.dial(checkNotNull(target), video)
                }
                if (epoch != generation || !visible || !isActive) {
                    endRemote(info, "end")
                    return@launch
                }
                require(info.video == video && (if (incoming != null) info.callee == uid && incoming.id == info.id else info.caller == uid))
                call = info
                owned = true
                status = if (incoming == null) "Ringing…" else "Connecting…"
            } catch (e: Exception) {
                if (epoch == generation) finish(if (e is ApiFailure && e.status == 409)
                    "Contact busy or call already answered." else "Could not start this call.", false)
            } finally { if (epoch == generation) busy = false }
        }
    }

    private suspend fun update(info: CallInfo) {
        val epoch = generation
        val response = try {
            withContext(Dispatchers.IO) { api.call(info) }
        } catch (e: java.io.IOException) {
            if (epoch != generation) return
            val link = health
            if (link == null || !retryCallPoll(e)) throw e
            link.poll(false, SystemClock.elapsedRealtime())
            refreshHealth()
            return
        }
        if (epoch != generation || busy) return
        val current = CallInfo.parse(response.getJSONObject("call"))
        if (current.status == "ended" || current.status == "accepted" && !owned) {
            finish(signal = false)
            return
        }
        if (current.status == "ringing" && media == null) return
        require(current.status == "accepted")
        health?.poll(true, SystemClock.elapsedRealtime())
        refreshHealth()
        require(current.id == info.id && current.video == info.video && current.caller == info.caller && current.callee == info.callee)
        call = current
        val caller = uid == current.caller
        if (media == null) {
            val servers = withContext(Dispatchers.IO) { api.iceServers() }
            if (epoch != generation) return
            status = "Connecting…"
            val link = CallHealth(SystemClock.elapsedRealtime())
            health = link
            val engine = CallMedia(context, current.video, { candidate ->
                scope.launch {
                    if (epoch != generation) return@launch
                    runCatching { withContext(Dispatchers.IO) { api.signal(current, "ice", candidate) } }
                }
            }, { connected ->
                if (epoch == generation) {
                    link.media(connected, SystemClock.elapsedRealtime())
                    refreshHealth()
                }
            }, { if (epoch == generation) finish("Call connection lost.") })
            media = engine
            muted = false
            speaker = current.video
            engine.start(servers)
            OngoingCall.start(context, current.id, mute = {
                if (epoch == generation) setMicrophoneMuted(true)
            }) { if (epoch == generation) finish() }
            watchdog = scope.launch {
                while (epoch == generation) {
                    delay(500)
                    if (epoch == generation && link.expired(SystemClock.elapsedRealtime())) {
                        finish("Call connection timed out.")
                        break
                    }
                }
            }
            if (caller) {
                val offer = engine.describe(true)
                if (epoch != generation) return
                withContext(Dispatchers.IO) { api.signal(current, "offer", offer) }
            }
        }
        val engine = media ?: return
        for (signal in response.getJSONArray("signals").rows { it }) {
            if (epoch != generation) return
            val seq = signal.getLong("seq")
            if (seq <= last) continue
            val kind = signal.getString("kind")
            require(kind == "ice" || kind == if (caller) "answer" else "offer")
            engine.receive(kind, signal.getJSONObject("data"))
            if (epoch != generation) return
            if (kind == "offer") {
                val answer = engine.describe(false)
                if (epoch != generation) return
                withContext(Dispatchers.IO) { api.signal(current, "answer", answer) }
            }
            if (epoch == generation) last = seq
        }
        if (epoch != generation) return
        val link = health ?: return
        if (link.reconnecting && link.takeRestart(caller, engine.stable(), SystemClock.elapsedRealtime())) {
            val offer = engine.describe(offer = true, restart = true)
            if (epoch != generation) return
            withContext(Dispatchers.IO) { api.signal(current, "offer", offer) }
        }
    }

    // Do not wait for an in-flight blocking HTTP request to release the local tracks.
    fun stop() {
        visible = false
        val pending = !owned && !busy
        finish(signal = owned)
        if (pending) ignored = null
    }

    suspend fun watch() {
        try {
            while (currentCoroutineContext().isActive) {
                if (!visible && !owned) {
                    delay(500)
                    continue
                }
                val epoch = generation
                try {
                    val info = call
                    if (!busy && info == null) {
                        val incoming = withContext(Dispatchers.IO) {
                            api.ringing().incomingFor(uid)
                        }
                        if (epoch == generation && incoming != null && incoming.id != ignored) call = incoming
                    } else if (!busy && info != null) update(info)
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    if (epoch == generation && call != null)
                        finish(if (e is ApiFailure && e.status == 404) null else "Call interrupted. Check the connection and device permissions.")
                }
                delay(if (call == null) 4000 else 950)
            }
        } finally { stop() }
    }
}

@Composable
internal fun CallHost(account: Account, model: BlissModel, lock: AppLock) {
    val locked = lock.locked
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val session = remember(account.id) {
        runCatching { CallSession(model.callApi(), account.id, context, scope) }.getOrNull()
    } ?: return
    val target by model.callTarget.collectAsStateWithLifecycle()
    val call = session.call
    val incoming = call?.takeIf { !session.owned }
    var pending by remember { mutableStateOf<Triple<Chat?, CallInfo?, Boolean>?>(null) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val request = pending
        pending = null
        if (request != null && result.isNotEmpty() && result.values.all { it })
            session.join(request.first, request.second, request.third)
        else session.error = "Microphone access is needed for calls. Video also needs camera access."
    }
    fun join(video: Boolean) {
        val destination = if (incoming == null) target else null
        model.callTarget.value = null
        val needs = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { video })
        if (needs.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED })
            session.join(destination, incoming, video)
        else {
            pending = Triple(destination, incoming, video)
            permissions.launch(needs.toTypedArray())
        }
    }
    LaunchedEffect(session) { session.watch() }
    SideEffect { session.visibility(!locked && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(session, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) session.visibility(false)
            if (event == Lifecycle.Event.ON_START && !lock.locked) session.visibility(true)
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            model.callTarget.value = null
            session.stop()
        }
    }
    if (locked) return
    if (target != null && call == null && !session.busy) {
        AlertDialog(onDismissRequest = { model.callTarget.value = null },
            title = { Text("Call ${target?.name}?") },
            text = { Text("Once connected, audio continues in the background. The camera pauses. Direct connections may reveal your network address to your contact.") },
            confirmButton = { TextButton({ join(true) }) { Text("Video") } },
            dismissButton = { TextButton({ join(false) }) { Text("Voice") } })
    }
    if (incoming != null && !session.busy) {
        DisposableEffect(incoming.id) {
            Alerts.ringing = true
            context.getSystemService(NotificationManager::class.java)?.cancel(2)
            val audio = context.getSystemService(android.media.AudioManager::class.java)
            val ringtone = runCatching {
                if (audio?.ringerMode == android.media.AudioManager.RINGER_MODE_NORMAL &&
                    audio.getStreamVolume(android.media.AudioManager.STREAM_RING) > 0)
                    android.media.RingtoneManager.getRingtone(context, android.provider.Settings.System.DEFAULT_RINGTONE_URI)
                else null
            }.getOrNull()
            runCatching { ringtone?.play() }
            onDispose { Alerts.ringing = false; runCatching { ringtone?.stop() } }
        }
        AlertDialog(onDismissRequest = { session.finish() },
            title = { Text(incoming.callerName) },
            text = { Text(if (incoming.video) "Incoming video call" else "Incoming voice call") },
            confirmButton = { Button({ join(incoming.video) }) { Text("Answer") } },
            dismissButton = { TextButton({ session.finish() }) { Text("Decline") } })
    }
    if (session.busy || session.owned) {
        Dialog(onDismissRequest = { session.finish() }, properties = DialogProperties(
            dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.safeDrawingPadding().padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (call?.caller == account.id) call.calleeName else call?.callerName.orEmpty(),
                        style = MaterialTheme.typography.headlineSmall)
                    Text(if (session.busy) "Starting…" else session.status)
                    val media = session.media
                    Box(Modifier.fillMaxWidth().weight(1f)) {
                        media?.remoteView?.let { AndroidView(factory = { _ -> it }, modifier = Modifier.fillMaxSize()) }
                        media?.localView?.let { AndroidView(factory = { _ -> it },
                            modifier = Modifier.align(Alignment.BottomEnd).size(100.dp, 140.dp)) }
                    }
                    if (media != null) {
                        val muted = session.muted
                        val speaker = session.speaker
                        Row {
                            TextButton({ session.setMicrophoneMuted(!muted) }) { Text(if (muted) "Unmute" else "Mute") }
                            if (android.os.Build.VERSION.SDK_INT >= 31) AudioRoutes(media)
                            else TextButton({ session.speaker = !speaker; media.speaker(!speaker) }) { Text(if (speaker) "Earpiece" else "Speaker") }
                            if (call?.video == true) TextButton(media::flip) { Text("Flip") }
                        }
                    }
                    Button({ session.finish() }, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                        Text("End call")
                    }
                }
            }
        }
    }
    session.error?.let { message ->
        AlertDialog(onDismissRequest = { session.error = null }, text = { Text(message) },
            confirmButton = { TextButton({ session.error = null }) { Text("OK") } })
    }
}

@androidx.annotation.RequiresApi(31)
@Composable
private fun AudioRoutes(media: CallMedia) {
    var menu by remember { mutableStateOf(false) }
    var routes by remember { mutableStateOf(emptyList<Pair<Int, String>>()) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var failed by remember { mutableStateOf(false) }
    Box {
        DisposableEffect(media) {
            val unsubscribe = media.observeRoutes {
                routes = media.routes()
                selected = media.currentRoute()
            }
            onDispose { unsubscribe() }
        }
        TextButton({ menu = true }) { Text(routes.find { it.first == selected }?.second ?: "Audio") }
        DropdownMenu(menu, { menu = false }) {
            routes.forEach { (id, label) ->
                DropdownMenuItem({ Text(if (id == selected) "✓ $label" else label) }, {
                    failed = !runCatching { media.route(id) }.getOrDefault(false)
                    menu = false
                })
            }
        }
    }
    if (failed) AlertDialog(onDismissRequest = { failed = false }, text = { Text("Audio device unavailable.") },
        confirmButton = { TextButton({ failed = false }) { Text("OK") } })
}
