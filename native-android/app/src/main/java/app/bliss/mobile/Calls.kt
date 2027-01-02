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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.zIndex
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.math.roundToInt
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
import androidx.compose.animation.core.animateFloat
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
        if (status == "Connected" && since == null) since = SystemClock.elapsedRealtime()
        call?.let { OngoingCall.updateConnection(context, it.id, link.reconnecting) }
    }

    /** Out of the way, while the rest of Bliss is used. */
    var small by mutableStateOf(false)
    /** Started from the home screen: Back leads there again. */
    var home = false
        private set
    /** Who is being called, before the server has said so. */
    var dialing = ""
        private set
    /** The first moment both sides were connected. */
    var since by mutableStateOf<Long?>(null)
        private set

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

    var cameraOff by mutableStateOf(false)
        private set
    /** Whether the other person is muted or has their camera off, as far as their app tells us. */
    var peer by mutableStateOf(CallPeer())
        private set

    fun turnCamera(off: Boolean) {
        val engine = media ?: return
        if (cameraOff == off) return
        runCatching { engine.cameraOff(off) }.onSuccess { cameraOff = off }.onFailure { finish("Camera interrupted.") }
    }

    var speaker by mutableStateOf(false)

    fun visibility(show: Boolean) {
        if (visible == show) return
        visible = show
        // Left while it still rings, or before it does: the call goes on, in its small window or the notification.
        if (!show && !busy && !OngoingCall.owns(call?.id)) {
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
        since?.let { from -> if (previous != null) CallLengths.add(context, previous.id, ((SystemClock.elapsedRealtime() - from) / 1000).toInt()) }
        since = null
        small = false
        home = false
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

    fun join(target: Chat?, incoming: CallInfo?, video: Boolean, fromHome: Boolean = false) {
        if (!visible || busy || owned || incoming != call || (target == null && incoming == null)) return
        val epoch = ++generation
        busy = true
        small = false
        home = fromHome
        dialing = target?.name ?: incoming?.callerName.orEmpty()
        scope.launch {
            try {
                val info = withContext(NonCancellable + Dispatchers.IO) {
                    if (incoming != null) api.signal(incoming, "accept") else api.dial(checkNotNull(target), video)
                }
                if (epoch != generation || !isActive) {
                    endRemote(info, "end")
                    return@launch
                }
                require(info.video == video && (if (incoming != null) info.callee == uid && incoming.id == info.id else info.caller == uid))
                call = info
                owned = true
                status = if (incoming == null) "Calling…" else "Connecting…"
                OngoingCall.start(context, info.id, dialing, video, ringing = incoming == null, mute = {
                    if (epoch == generation) setMicrophoneMuted(true)
                }) { if (epoch == generation) finish() }
            } catch (e: Exception) {
                if (epoch == generation) finish(if (e is ApiFailure && e.status == 409)
                    "Contact busy or call already answered." else "Could not start this call.", owned)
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
            }, { if (epoch == generation) finish("Call connection lost.") }, caller, { if (epoch == generation) peer = it })
            media = engine
            muted = false
            cameraOff = false
            peer = CallPeer()
            speaker = current.video
            engine.cameraVisible(visible)
            engine.start(servers)
            OngoingCall.answered(context, current.id)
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
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    var priming by remember { mutableStateOf<Array<String>?>(null) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val request = pending
        pending = null
        if (request != null && result.isNotEmpty() && result.values.all { it })
            request()
        else session.error = "Microphone access is needed for calls. Video also needs camera access."
    }
    fun join(video: Boolean) {
        val destination = if (incoming == null) target?.chat else null
        val home = incoming == null && target?.home == true
        model.callTarget.value = null
        val needs = listOfNotNull(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA.takeIf { video })
        if (needs.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED })
            session.join(destination, incoming, video, home)
        else {
            pending = { session.join(destination, incoming, video, home) }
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
            model.callFloats.value = null
            model.liveCall.value = null
            session.stop()
        }
    }
    val floating by model.floating.collectAsStateWithLifecycle()
    val small = call?.takeIf { session.owned && it.video && !locked }?.id
    SideEffect { model.callFloats.value = small?.let { it to session.muted } }
    SideEffect { model.liveCall.value = call?.takeIf { session.owned }?.let { LiveCall(it.id, if (it.caller == account.id) it.calleeName else it.callerName, it.video, session.status, session.since) } }
    // Asked for again: from the notification, or from the message in the chat.
    val returns by model.callReturns.collectAsStateWithLifecycle()
    LaunchedEffect(returns) { session.small = false }
    // A second call can't start beside this one, nor wait for it to end: back to the one there is.
    LaunchedEffect(target, session.owned) { if (target != null && session.owned) { model.callTarget.value = null; session.small = false } }
    if (locked) return
    val everyone by model.screen.collectAsStateWithLifecycle()
    // The caller's photo from the chat list. A call only carries a name, so two chats with the same name show initials.
    val face: @Composable (String, String, Int) -> Unit = { id, name, size ->
        val direct = everyone.chats.filter { !it.group && !it.self }
        val chat = direct.find { it.id == id } ?: direct.filter { it.name == name }.singleOrNull()
        Avatar(model, name, chat?.avatar.orEmpty(), size)
    }
    val chosen = target?.video
    // Voice or video already chosen (the header buttons): call straight away, like WhatsApp.
    if (target != null && call == null && !session.busy && chosen != null) LaunchedEffect(target) { join(chosen) }
    else if (target != null && call == null && !session.busy) {
        AlertDialog(onDismissRequest = { model.callTarget.value = null },
            title = { Text("Call ${target?.chat?.name}?") },
            text = { Text("The call goes on when you leave Bliss. The camera pauses then. Direct connections may reveal your network address to your contact.") },
            confirmButton = {
                val video = target?.video ?: true
                TextButton({ join(video) }) { Text(if (video) "Video" else "Voice") }
            },
            dismissButton = {
                if (target?.video == null) TextButton({ join(false) }) { Text("Voice") }
                else TextButton({ model.callTarget.value = null }) { Text("Cancel") }
            })
    }
    if (incoming != null && !session.busy && !floating) {
        DisposableEffect(incoming.id) {
            Alerts.ringing = true
            VoicePlayer.hush()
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
        CallLayout(incoming.callerName, if (incoming.video) "Incoming video call" else "Incoming voice call", incoming.video,
            { session.finish() }, ringing = true, photo = { face(incoming.caller, incoming.callerName, it) }) {
            CallButton(R.drawable.ic_phoneoff, "Decline", CallTone.End) { session.finish() }
            CallButton(if (incoming.video) R.drawable.ic_video else R.drawable.ic_phone, "Answer", CallTone.Answer) { join(incoming.video) }
        }
    }
    if (session.busy || session.owned) {
        val outgoing = call?.caller == account.id
        val name = if (call == null) session.dialing else if (outgoing) call.calleeName else call.callerName
        val media = session.media
        val video = call?.video == true
        // Your own hand effects, when they are switched on: also if that happens during the call.
        val wantsHands by model.handEffects.collectAsStateWithLifecycle()
        val handFile by model.handModel.state.collectAsStateWithLifecycle()
        LaunchedEffect(media, video, wantsHands) { if (video && media != null) model.prepareHands(anyNetwork = true) }
        LaunchedEffect(media, video, wantsHands, handFile) {
            if (video) media?.hands(model.handModelNow()) { if (model.handsChosen) android.widget.Toast.makeText(context, "Hand effects couldn't start on this phone.", android.widget.Toast.LENGTH_SHORT).show() }
        }
        val since = session.since
        val linked = session.status == "Connected"
        val time = callTime(since)
        val now = if (session.busy) "Starting…" else if (linked) time else session.status
        val live = video && media != null && since != null && session.peer.camera
        val photo: @Composable (Int) -> Unit = { face(if (outgoing) call?.callee.orEmpty() else call?.caller.orEmpty(), name, it) }
        // Out of the way, so the chats behind can be used meanwhile, or the home screen it was started from.
        // It never hangs up: that is what End is for.
        fun shrink() {
            val activity = context as? MainActivity
            if (session.home && activity != null) activity.leaveCall(video || model.callFloats.value != null) else session.small = true
        }
        if (floating) CallFloating(live, session.muted, photo, now) { media?.let { CallPicture(it, false, false) } }
        // A voice call has the notification to come back from, if there is one.
        else if (session.small) { if (video || !Alerts.allowed(context)) CallCorner(name, live, photo, { media?.let { CallPicture(it, false, false) } }, now) { session.small = false } }
        else CallLayout(name, now, video, { session.finish() }, ringing = since == null, live = live, photo = photo,
            remote = media?.takeIf { video }?.let { engine -> { whole -> CallPicture(engine, false, whole) } },
            local = media?.takeIf { video }?.let { engine -> { whole -> CallPicture(engine, true, whole) } },
            muted = session.muted, cameraOff = session.cameraOff, peer = if (since == null) CallPeer() else session.peer, flip = { media?.flip() },
            shrink = ::shrink) {
            if (media != null) {
                val muted = session.muted
                val speaker = session.speaker
                CallButton(if (muted) R.drawable.ic_micoff else R.drawable.ic_mic, if (muted) "Unmute" else "Mute",
                    if (muted) CallTone.On else CallTone.Plain) { session.setMicrophoneMuted(!muted) }
                if (android.os.Build.VERSION.SDK_INT >= 31) AudioRoutes(media)
                else CallButton(R.drawable.ic_volume2, "Speaker", if (speaker) CallTone.On else CallTone.Plain) {
                    session.speaker = !speaker
                    media.speaker(!speaker)
                }
                val hidden = session.cameraOff
                if (video) CallButton(if (hidden) R.drawable.ic_videooff else R.drawable.ic_video, if (hidden) "Start video" else "Stop video",
                    if (hidden) CallTone.On else CallTone.Plain) { session.turnCamera(!hidden) }
            }
            CallButton(R.drawable.ic_phoneoff, "End", CallTone.End) { session.finish() }
        }
    }
    if (!floating) session.error?.let { message ->
        AlertDialog(onDismissRequest = { session.error = null }, text = { Text(message) },
            confirmButton = { TextButton({ session.error = null }) { Text("OK") } })
    }
}

private val LocalCallButtonSize = compositionLocalOf { 56 }

/** Something opened from the call buttons (the audio menu) keeps them from hiding while it is open. */
private val LocalHoldControls = staticCompositionLocalOf<(Boolean) -> Unit> { {} }

/** How long the buttons of a connected video call stay after the last touch. */
private const val CONTROLS_STAY = 5_000L

/** The screen stays on for as long as this is showing. */
@Composable
internal fun KeepScreenOn() {
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

internal fun callButtonSize(width: Int) = ((width - 24) / 4).coerceIn(48, 64)

internal enum class CallTone { Plain, On, End, Answer }

/** The call you are in, for the message about it in the chat. */
internal data class LiveCall(val id: String, val name: String, val video: Boolean, val status: String, val since: Long?)

/** How long the calls of this phone lasted: the server only knows that they were answered. */
internal object CallLengths {
    private const val KEPT = 200
    val known = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Int>?>(null)
    private fun prefs(context: Context) = context.getSharedPreferences("call-lengths", 0)
    fun parse(text: String) = text.split(' ').mapNotNull { row -> row.split(':').takeIf { it.size == 2 }?.let { (id, length) -> length.toIntOrNull()?.let { id to it } } }.toMap()
    fun read(context: Context) = known.value ?: parse(prefs(context).getString("calls", null).orEmpty()).also { known.value = it }
    fun add(context: Context, id: String, seconds: Int) {
        val next = (read(context) + (id.take(16) to seconds.coerceAtLeast(0))).entries.toList().takeLast(KEPT).associate { it.key to it.value }
        known.value = next
        prefs(context).edit().putString("calls", next.entries.joinToString(" ") { "${it.key}:${it.value}" }).apply()
    }
}

/** Counting from [since]; "0:00" before that. */
@Composable
internal fun callTime(since: Long?): String = produceState("0:00", since) {
    val from = since ?: return@produceState
    while (true) { value = callClock((SystemClock.elapsedRealtime() - from) / 1000); delay(500) }
}.value

/** The message about the call you are in: how far it is, and the way back to it. */
@Composable
internal fun LiveCallNote(call: LiveCall, back: () -> Unit) {
    val time = callTime(call.since)
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(22.dp), color = webCard, border = androidx.compose.foundation.BorderStroke(1.dp, edge)) {
            Row(Modifier.padding(start = 8.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(42.dp).background(Look.limeBrush, CircleShape), contentAlignment = Alignment.Center) {
                    Glyph(if (call.video) R.drawable.ic_video else R.drawable.ic_phone, size = 19, color = Look.limeInk)
                }
                Column(Modifier.weight(1f, fill = false)) {
                    Text(if (call.since == null) "Calling ${call.name.trim().substringBefore(' ')}…" else if (call.video) "Video call" else "Voice call", style = webType.bodyMedium.webLine(),
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (call.since != null && call.status == "Connected") time else call.status, Modifier.padding(top = 1.dp), style = webType.bodySmall.webLine(), color = subtle)
                }
                TextButton(back, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Return", color = accentInk) }
            }
        }
    }
}

internal fun callClock(seconds: Long): String {
    val tail = (seconds % 60).toString().padStart(2, '0')
    return if (seconds < 3600) "${seconds / 60}:$tail" else "${seconds / 3600}:${(seconds / 60 % 60).toString().padStart(2, '0')}:$tail"
}

/** A round call control with its name under it. Switched-on ones are near-black, as everywhere else. */
@Composable
internal fun CallButton(icon: Int, label: String, tone: CallTone = CallTone.Plain, click: () -> Unit) {
    val size = LocalCallButtonSize.current
    val fill = when (tone) {
        CallTone.Plain -> SolidColor(MaterialTheme.colorScheme.surfaceContainerHigh)
        CallTone.On -> SolidColor(MaterialTheme.colorScheme.primary)
        CallTone.End -> SolidColor(Look.danger)
        CallTone.Answer -> Look.limeBrush
    }
    val ink = when (tone) {
        CallTone.Plain -> MaterialTheme.colorScheme.onSurface
        CallTone.Answer -> Look.limeInk
        CallTone.On -> MaterialTheme.colorScheme.onPrimary
        else -> Color.White
    }
    Column(Modifier.width((size + 14).dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Tool(icon, label, size = 24, box = size, color = ink, modifier = Modifier.clip(CircleShape).background(fill), click = click)
        Text(label, Modifier.padding(top = 6.dp), style = webType.labelMedium, color = subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * Every call: the other person large on the app's light canvas, controls in a white card at the bottom.
 * Once a video call connects ([live]) their picture fills the whole screen and the controls soon slide away, leaving a small
 * button that brings them back ([tucked] starts that way). A tap on the picture hides or shows them too and a
 * double tap shows all of a picture that doesn't fit; your own sits in a corner: drag it to another, tap it to swap the two.
 * [remote] and [local] draw a picture, whole or filling its space.
 */
@Composable
internal fun CallLayout(name: String, status: String, video: Boolean, close: () -> Unit, ringing: Boolean = false, live: Boolean = false,
                        photo: @Composable (Int) -> Unit, remote: (@Composable (Boolean) -> Unit)? = null, local: (@Composable (Boolean) -> Unit)? = null,
                        muted: Boolean = false, cameraOff: Boolean = false, peer: CallPeer = CallPeer(), flip: () -> Unit = {},
                        shrink: (() -> Unit)? = null, tucked: Boolean = false, controls: @Composable RowScope.() -> Unit) {
    val (top, bottom) = systemBarSpace()
    var swapped by remember { mutableStateOf(false) }
    var whole by remember { mutableStateOf(false) }
    var plain by remember { mutableStateOf(tucked) }
    var held by remember { mutableStateOf(false) }
    val hold = remember<(Boolean) -> Unit> { { held = it } }
    var touches by remember { mutableIntStateOf(0) }
    LaunchedEffect(live) { if (!live) { swapped = false; whole = false; plain = false } }
    val context = LocalContext.current
    val patience = androidx.compose.ui.platform.LocalAccessibilityManager.current
    LaunchedEffect(live, plain, held, touches, swapped) {
        if (!live || plain || held) return@LaunchedEffect
        // With a screen reader the buttons stay; others who asked Android for more time get it.
        if (context.getSystemService(android.view.accessibility.AccessibilityManager::class.java)?.isTouchExplorationEnabled == true) return@LaunchedEffect
        delay(patience?.calculateRecommendedTimeoutMillis(CONTROLS_STAY, containsIcons = true, containsText = true, containsControls = true) ?: CONTROLS_STAY)
        plain = true
    }
    val swap = swapped && live && local != null
    val shown by androidx.compose.animation.core.animateFloatAsState(if (plain && live) 0f else 1f, androidx.compose.animation.core.tween(180), label = "controls")
    val body = @Composable {
        // Here and not outside: the call has a window of its own, and only the one on top can keep the screen on.
        if (video) KeepScreenOn()
        Box(Modifier.fillMaxSize().background(if (live) Color.Black else MaterialTheme.colorScheme.background)) {
            if (live) Box(Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { whole = !whole }, onTap = { plain = !plain })
            }.semantics { contentDescription = "$name's video"; onClick("Show or hide the controls") { plain = !plain; true } }) {
                if (swap) { if (cameraOff) CameraOff() else local?.invoke(whole) } else remote?.invoke(whole)
            }
            if (live) Box(Modifier.fillMaxWidth().height(top + 130.dp).graphicsLayer { alpha = shown }
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .5f), Color.Transparent))))
            BoxWithConstraints(Modifier.fillMaxSize().padding(top = top, bottom = bottom).padding(12.dp)) {
                val compact = maxHeight < 430.dp
                val side = callButtonSize(maxWidth.value.toInt() - 72)
                var bar by remember { mutableIntStateOf(0) }
                Row(Modifier.align(Alignment.TopStart).padding(end = 132.dp).graphicsLayer { alpha = shown }, verticalAlignment = Alignment.CenterVertically) {
                    if (shrink != null && shown > 0f) Tool(R.drawable.ic_chevrondown, if (video) "Keep the call in a small window" else "Use Bliss during the call", size = 22, box = 44,
                        color = if (live) Color.White else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.clip(CircleShape).background(if (live) Color.Black.copy(alpha = .38f) else webCard), click = shrink)
                    if (live) Column(Modifier.padding(start = 12.dp)) {
                        Text(name, style = webType.titleMedium.webLine(), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(status, style = webType.bodyMedium.webLine(), color = Color.White.copy(alpha = .85f), maxLines = 1)
                    }
                }
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.weight(1f).fillMaxWidth().clipToBounds(), Arrangement.Center, Alignment.CenterHorizontally) {
                        if (!live) {
                            if (!compact) CallFace(ringing, photo)
                            Text(name, Modifier.padding(top = if (compact) 0.dp else 12.dp, start = 24.dp, end = 24.dp),
                                color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = if (compact) webType.titleMedium else webText(28, 36, androidx.compose.ui.text.font.FontWeight.SemiBold))
                            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Glyph(if (video) R.drawable.ic_video else R.drawable.ic_phone, size = 16)
                                Text(status, color = subtle, style = webType.bodyLarge.webLine(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Column(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                        CallNote(video && !peer.camera, R.drawable.ic_videooff, "$name turned the camera off")
                        CallNote(peer.muted, R.drawable.ic_micoff, "$name is muted")
                        CallNote(muted, R.drawable.ic_micoff, "You're muted", mine = true)
                    }
                    CompositionLocalProvider(LocalCallButtonSize provides side, LocalHoldControls provides hold) {
                        Box(Modifier.onSizeChanged { bar = it.height }.pointerInput(Unit) {
                            // Any touch on the buttons starts their time again.
                            awaitPointerEventScope { while (true) { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); touches++ } }
                        }.pointerInput(Unit) { detectTapGestures { } }, contentAlignment = Alignment.BottomCenter) {
                            val open = !(plain && live)
                            androidx.compose.animation.AnimatedVisibility(open,
                                enter = expandVertically(tween(240), clip = false) + slideInVertically(tween(240)) { it } + fadeIn(tween(200)),
                                exit = shrinkVertically(tween(240), clip = false) + slideOutVertically(tween(240)) { it } + fadeOut(tween(180))) {
                                Row(Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(webCard)
                                    .padding(horizontal = 8.dp, vertical = 16.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Top, content = controls)
                            }
                            androidx.compose.animation.AnimatedVisibility(!open, enter = fadeIn(tween(200, delayMillis = 120)), exit = fadeOut(tween(100))) {
                                Tool(R.drawable.ic_chevronup, "Show the call buttons", size = 24, box = 48, color = Color.White,
                                    modifier = Modifier.clip(CircleShape).background(Color.Black.copy(alpha = .45f))) { plain = false }
                            }
                        }
                    }
                }
                // Your own picture, or theirs once swapped. On the left it keeps clear of the name and the arrow.
                if (local != null) CornerTile(112.dp, if (compact) 128.dp else 166.dp, startInset = 58.dp,
                    bottomInset = with(androidx.compose.ui.platform.LocalDensity.current) { bar.toDp() } + 12.dp,
                    label = if (swap) "$name's video, small. Swap" else "Your video. Swap", tap = { if (live) swapped = !swapped }) {
                    if (swap) remote?.invoke(false)
                    else if (cameraOff) CameraOff()
                    else {
                        local(false)
                        Tool(R.drawable.ic_switchcamera, "Flip camera", size = 18, box = 40, color = Look.ink,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(CircleShape).background(Color.White), click = flip)
                    }
                }
            }
        }
    }
    if (LocalPagesInline.current) body()
    // Back keeps the call going out of the way instead of ending it.
    else Dialog(onDismissRequest = shrink ?: close, properties = DialogProperties(
        dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullScreenWindow(darkIcons = !live && !night)
        body()
    }
}

@Composable
private fun CameraOff() = Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh), Arrangement.Center, Alignment.CenterHorizontally) {
    Glyph(R.drawable.ic_videooff, size = 24, color = MaterialTheme.colorScheme.onSurface)
    Text("Camera off", Modifier.padding(top = 6.dp), style = webType.labelMedium, color = subtle)
}

/** Where a tile dragged to [at] settles: the nearest corner of [room], clear of the insets. */
internal fun cornerFor(right: Boolean, low: Boolean, room: IntSize, tile: IntSize, startInset: Int, bottomInset: Int) = Offset(
    if (right) (room.width - tile.width).toFloat().coerceAtLeast(0f) else 0f,
    if (low) (room.height - tile.height - bottomInset).toFloat().coerceAtLeast(0f) else if (right) 0f else startInset.toFloat())

/** A small rounded picture that follows the finger and settles in the nearest corner. */
@Composable
private fun BoxWithConstraintsScope.CornerTile(width: androidx.compose.ui.unit.Dp, height: androidx.compose.ui.unit.Dp, startInset: androidx.compose.ui.unit.Dp,
                                               bottomInset: androidx.compose.ui.unit.Dp, label: String, tap: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val room = IntSize(constraints.maxWidth, constraints.maxHeight)
    val tile = with(density) { IntSize(width.roundToPx(), height.roundToPx()) }
    var right by rememberSaveable { mutableStateOf(true) }
    var low by rememberSaveable { mutableStateOf(false) }
    val target = with(density) { cornerFor(right, low, room, tile, startInset.roundToPx(), bottomInset.roundToPx()) }
    val settled by rememberUpdatedState(target)
    val space by rememberUpdatedState(room)
    val onTap by rememberUpdatedState(tap)
    val spot = remember { androidx.compose.animation.core.Animatable(target, Offset.VectorConverter) }
    var dragging by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(target, dragging) { if (!dragging) spot.animateTo(settled, androidx.compose.animation.core.spring(dampingRatio = .8f, stiffness = 420f)) }
    Box(Modifier.offset { IntOffset(spot.value.x.roundToInt(), spot.value.y.roundToInt()) }.size(width, height)
        .shadow(10.dp, RoundedCornerShape(20.dp)).clip(RoundedCornerShape(20.dp)).background(Look.ink)
        .pointerInput(Unit) { detectTapGestures { onTap() } }
        .pointerInput(Unit) {
            fun drop() {
                right = spot.value.x + size.width / 2 > space.width / 2
                low = spot.value.y + size.height / 2 > space.height / 2
                dragging = false
            }
            detectDragGestures(onDragStart = { dragging = true }, onDragEnd = ::drop, onDragCancel = ::drop) { change, by ->
                change.consume()
                scope.launch { spot.snapTo(spot.value + by) }
            }
        }.semantics { contentDescription = label; onClick { onTap(); true } }
        .border(2.dp, Color.White, RoundedCornerShape(20.dp))) { content() }
}

/** A video call kept in a corner over the rest of Bliss. Drag it out of the way; a tap brings the call back. */
@Composable
internal fun CallCorner(name: String, live: Boolean, photo: @Composable (Int) -> Unit, picture: @Composable () -> Unit, status: String = "", open: () -> Unit) {
    KeepScreenOn()
    val (top, bottom) = systemBarSpace()
    BoxWithConstraints(Modifier.zIndex(1f).fillMaxSize().padding(top = top + 64.dp, bottom = bottom + 84.dp, start = 12.dp, end = 12.dp).imePadding()) {
        CornerTile(116.dp, 172.dp, 0.dp, 0.dp, "Call with $name. Open", open) {
            if (live) picture()
            else SmallCall(Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh), 56, photo, status)
        }
    }
}

/** Their photo and how far the call is, for the places without a picture. */
@Composable
private fun SmallCall(modifier: Modifier, size: Int, photo: @Composable (Int) -> Unit, status: String) =
    Column(modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
        photo(size)
        if (status.isNotEmpty()) Text(status, Modifier.padding(top = 10.dp, start = 6.dp, end = 6.dp), style = webType.labelMedium.webLine(),
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

/** All there is in the small window over other apps: them, or their photo while there is no picture. Android adds the buttons. */
@Composable
internal fun CallFloating(live: Boolean, muted: Boolean, photo: @Composable (Int) -> Unit, status: String = "", picture: @Composable () -> Unit) {
    KeepScreenOn()
    Box(Modifier.zIndex(3f).fillMaxSize().background(if (live) Color.Black else MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        if (live) picture() else SmallCall(Modifier, 72, photo, status)
        if (muted) Box(Modifier.align(Alignment.BottomStart).padding(8.dp).size(26.dp).background(Color.Black.copy(alpha = .5f), CircleShape), contentAlignment = Alignment.Center) {
            Glyph(R.drawable.ic_micoff, "You're muted", 14, Color.White)
        }
    }
}

/** A pill above the controls: white about the other person, near-black about you. */
@Composable
private fun ColumnScope.CallNote(show: Boolean, icon: Int, text: String, mine: Boolean = false) {
    androidx.compose.animation.AnimatedVisibility(show) {
        val ink = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
        Row(Modifier.clip(CircleShape).background(if (mine) teal else webCard).padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Glyph(icon, size = 16, color = ink)
            Text(text, style = webType.labelLarge.webLine(), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The other person's photo; while it rings, soft lime rings breathe around it. */
@Composable
private fun CallFace(ringing: Boolean, photo: @Composable (Int) -> Unit) {
    Box(Modifier.size(240.dp), contentAlignment = Alignment.Center) {
        if (ringing) {
            val pulse = androidx.compose.animation.core.rememberInfiniteTransition(label = "ring")
            val step by pulse.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(2200, easing = androidx.compose.animation.core.LinearEasing)), label = "ring")
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val from = 70.dp.toPx()
                for (i in 0..1) {
                    val at = (step + i * .5f) % 1f
                    drawCircle(Look.lime1, from + (size.minDimension / 2 - from) * at, alpha = .38f * (1 - at))
                }
            }
        }
        Box(Modifier.border(5.dp, webCard, CircleShape).padding(5.dp)) { photo(140) }
    }
}

@androidx.annotation.RequiresApi(31)
@Composable
private fun AudioRoutes(media: CallMedia) {
    var menu by remember { mutableStateOf(false) }
    var routes by remember { mutableStateOf(emptyList<Pair<Int, String>>()) }
    var selected by remember { mutableStateOf<Int?>(null) }
    var failed by remember { mutableStateOf(false) }
    val hold = LocalHoldControls.current
    DisposableEffect(menu || failed) {
        hold(menu || failed)
        onDispose { hold(false) }
    }
    Box {
        DisposableEffect(media) {
            val unsubscribe = media.observeRoutes {
                routes = media.routes()
                selected = media.currentRoute()
            }
            onDispose { unsubscribe() }
        }
        val route = routes.find { it.first == selected }?.second ?: "Audio"
        CallButton(R.drawable.ic_volume2, route, if (route.contains("speaker", true)) CallTone.On else CallTone.Plain) { menu = true }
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
