package app.bliss.mobile

import android.Manifest
import android.os.SystemClock
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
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
                             val callerName: String, val calleeName: String, val video: Boolean, val status: String,
                             /** The callee's device has the call: the caller shows "Ringing…", before that "Calling…". */
                             val rang: Boolean = false) {
    companion object {
        fun parse(row: JSONObject): CallInfo {
            val id = row.getString("id")
            require(id.matches(Regex("[0-9a-f]{64}")))
            require(row.getString("mode") in setOf("audio", "video"))
            return CallInfo(id, row.getString("caller"), row.getString("callee"),
                row.getString("callerName"), row.getString("calleeName"), row.getString("mode") == "video",
                row.getString("status"), row.optBoolean("rang"))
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
    private val wake = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    /** Look for the call now instead of at the next poll (opened from its notification). */
    fun poke() { wake.trySend(Unit) }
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

    fun finish(reason: String? = null, signal: Boolean = true, why: String = if (signal) "local" else "remote") {
        val previous = call
        if (previous != null) android.util.Log.i("BlissCall", "call screen closes: $why, owned=$owned, signal=$signal, reason=$reason")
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
                status = if (incoming == null) "Calling…" else "Connecting…"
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
            finish(signal = false, why = "server status ${current.status}")
            return
        }
        if (current.status == "ringing" && media == null) {
            if (owned && current.caller == uid) status = if (current.rang) "Ringing…" else "Calling…"
            return
        }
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
                        finish(if (e is ApiFailure && e.status == 404) null else "Call interrupted. Check the connection and device permissions.",
                            why = "poll failed: $e")
                }
                kotlinx.coroutines.withTimeoutOrNull(if (call == null) 4000L else 950L) { wake.receive() }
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
    var priming by remember { mutableStateOf<Array<String>?>(null) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val request = pending
        pending = null
        if (request != null && result.isNotEmpty() && result.values.all { it })
            session.join(request.first, request.second, request.third)
        else session.error = "Microphone access is needed for calls. Video also needs camera access."
    }
    fun join(video: Boolean) {
        val destination = if (incoming == null) target?.chat else null
        model.callTarget.value = null
        val needs = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { video })
        if (needs.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED })
            session.join(destination, incoming, video)
        else {
            pending = Triple(destination, incoming, video)
            priming = needs.toTypedArray()
        }
    }
    // Explain first, like WhatsApp, then Android's prompt.
    priming?.let { asked ->
        val camera = Manifest.permission.CAMERA in asked
        PermissionPrimer(if (camera) R.drawable.ic_video else R.drawable.ic_mic,
            if (camera) "Allow camera and microphone" else "Allow microphone",
            if (camera) "So you can see and hear each other on video calls." else "So the other person can hear you on calls.",
            onContinue = { priming = null; permissions.launch(asked) },
            onLater = { priming = null; pending = null; session.error = "Microphone access is needed for calls. Video also needs camera access." })
    }
    LaunchedEffect(session) { session.watch() }
    // Answered from the call notification: answer as soon as the call shows up here.
    val answer by model.answerCall.collectAsStateWithLifecycle()
    LaunchedEffect(answer) {
        if (answer == null) return@LaunchedEffect
        session.poke()
        delay(20_000)
        model.answerCall.compareAndSet(answer, null) // the caller had already hung up
    }
    LaunchedEffect(answer, incoming?.id, session.busy) {
        if (answer != null && incoming != null && incoming.id == answer && !session.busy) {
            model.answerCall.value = null
            join(incoming.video)
        }
    }
    SideEffect { model.callOnScreen.value = incoming != null || session.busy || session.owned }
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
            model.callOnScreen.value = false
            session.stop()
        }
    }
    if (locked) return
    val chosen = target?.video
    // Voice or video already chosen (the header buttons): call straight away, like WhatsApp.
    if (target != null && call == null && !session.busy && chosen != null) LaunchedEffect(target) { join(chosen) }
    else if (target != null && call == null && !session.busy) {
        AlertDialog(onDismissRequest = { model.callTarget.value = null },
            title = { Text("Call ${target?.chat?.name}?") },
            text = { Text("Once connected, audio continues in the background. The camera pauses. Direct connections may reveal your network address to your contact.") },
            confirmButton = {
                val video = target?.video ?: true
                TextButton({ join(video) }) { Text(if (video) "Video" else "Voice") }
            },
            dismissButton = {
                if (target?.video == null) TextButton({ join(false) }) { Text("Voice") }
                else TextButton({ model.callTarget.value = null }) { Text("Cancel") }
            })
    }
    if (incoming != null && !session.busy) {
        DisposableEffect(incoming.id) {
            Alerts.ringing = true
            // This screen rings now: silence the notification's ringtone.
            IncomingCallService.stop(context)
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
        CallLayout(incoming.callerName, if (incoming.video) "Incoming video call" else "Incoming voice call",
            { session.finish() }, false, {}) {
            CallButton(R.drawable.ic_phoneoff, "Decline", Color(0xffb91c1c)) { session.finish() }
            CallButton(R.drawable.ic_phone, "Answer", Color(0xff0f766e)) { join(incoming.video) }
        }
    }
    if (session.busy || session.owned) {
        val name = if (call?.caller == account.id) call.calleeName else call?.callerName.orEmpty()
        val media = session.media
        val fill = call?.video == true && media != null
        val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
        CallLayout(name, if (session.busy) "Starting…" else session.status, { session.finish() }, fill, {
            media?.remoteView?.let { remote ->
                // Wrap content (not fill): WebRTC then sizes the view to the video's own shape, so nothing is cut off.
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    AndroidView(factory = { _ -> remote }, modifier = Modifier.wrapContentSize())
                }
            }
            // Like WhatsApp: the other person fills the screen, your own camera is a small tile in the corner.
            // Your own camera: a small tile in the video's own shape (nothing cut off), at most 120 × 180 dp.
            media?.localView?.let { AndroidView(factory = { _ -> it },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = top + 12.dp, end = 12.dp)
                    .sizeIn(maxWidth = 120.dp, maxHeight = 180.dp).wrapContentSize()) }
        }) {
            if (media != null) {
                val muted = session.muted
                val speaker = session.speaker
                CallButton(if (muted) R.drawable.ic_micoff else R.drawable.ic_mic,
                    if (muted) "Unmute microphone" else "Mute microphone") { session.setMicrophoneMuted(!muted) }
                if (android.os.Build.VERSION.SDK_INT >= 31) AudioRoutes(media)
                else CallButton(R.drawable.ic_volume2, if (speaker) "Earpiece" else "Speaker") {
                    session.speaker = !speaker
                    media.speaker(!speaker)
                }
                if (call?.video == true) CallButton(R.drawable.ic_switchcamera, "Flip camera", click = media::flip)
            }
            CallButton(R.drawable.ic_phoneoff, "End call", Color(0xffb91c1c)) { session.finish() }
        }
    }
    session.error?.let { message ->
        AlertDialog(onDismissRequest = { session.error = null }, text = { Text(message) },
            confirmButton = { TextButton({ session.error = null }) { Text("OK") } })
    }
}

private val LocalCallButtonSize = compositionLocalOf { 56 }

internal fun callButtonSize(width: Int) = ((width - 24) / 4).coerceIn(48, 64)

@Composable
private fun CallButton(icon: Int, label: String, bg: Color = webCard, click: () -> Unit) {
    Tool(icon, label, size = 24, box = LocalCallButtonSize.current,
        color = if (bg == webCard) MaterialTheme.colorScheme.onSurface else Color.White,
        modifier = Modifier.clip(CircleShape).background(bg), click = click)
}

@Composable
private fun CallLayout(name: String, status: String, close: () -> Unit, fill: Boolean = false,
                       video: @Composable BoxScope.() -> Unit, controls: @Composable RowScope.() -> Unit) {
    // A dialog window may not receive system bar insets, which pushed the controls under the
    // navigation bar. Measure them in the activity window and apply them inside the dialog.
    val bars = WindowInsets.safeDrawing.asPaddingValues()
    Dialog(onDismissRequest = close, properties = DialogProperties(
        dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val gradient = Brush.verticalGradient(listOf(Color(0xff102d35), Color(0xff0f172a), Color(0xff030712)))
        Box(Modifier.fillMaxSize().background(if (fill) SolidColor(Color.Black) else gradient)) {
        if (fill) {
            // Edge to edge, under the status and navigation bars; name and buttons float over it.
            Box(Modifier.fillMaxSize(), content = video)
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(170.dp)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .65f), Color.Transparent))))
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(200.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .65f)))))
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(bars)
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 28.dp)) {
            val compact = maxHeight < 430.dp
            val side = callButtonSize(maxWidth.value.toInt() - 16)
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                // Measure controls first. Video and caller identity share only the remaining space.
                Column(Modifier.weight(1f).fillMaxWidth().clipToBounds().padding(end = if (fill) 112.dp else 0.dp),
                    horizontalAlignment = if (fill) Alignment.Start else Alignment.CenterHorizontally) {
                    if (!compact && !fill) Box(Modifier.padding(top = 16.dp).size(76.dp).background(Color(0xff134e4a), CircleShape)
                        .border(3.dp, Color.White.copy(alpha = .2f), CircleShape), contentAlignment = Alignment.Center) {
                        Text(initials(name), color = Color(0xffccfbf1), style = webType.headlineSmall)
                    }
                    Text(name, color = Color.White, style = if (compact) webType.titleMedium else webType.headlineSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(status, color = Color(0xff99f6e4), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!fill) Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp).clipToBounds(), content = video)
                }
                CompositionLocalProvider(LocalCallButtonSize provides side) {
                    Row(Modifier.background(Color.White.copy(alpha = .1f), RoundedCornerShape(40.dp))
                        .horizontalScroll(rememberScrollState()).padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                        content = controls)
                }
            }
        }
        }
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
        CallButton(R.drawable.ic_volume2, routes.find { it.first == selected }?.second ?: "Audio") { menu = true }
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
