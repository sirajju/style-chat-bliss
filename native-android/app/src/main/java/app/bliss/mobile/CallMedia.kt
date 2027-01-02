package app.bliss.mobile

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioDeviceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.webrtc.*

private val headsetTypes = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET)

private object RtcRuntime {
    private var initialized = false
    @Synchronized fun initialize(context: Context) {
        if (!initialized) {
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions
                .builder(context.applicationContext).setEnableInternalTracer(false).createInitializationOptions())
            initialized = true
        }
    }
}

private class DescriptionResult : SdpObserver {
    val result = CompletableDeferred<SessionDescription?>()
    override fun onCreateSuccess(sdp: SessionDescription) { result.complete(sdp) }
    override fun onSetSuccess() { result.complete(null) }
    override fun onCreateFailure(error: String) { result.completeExceptionally(IllegalStateException("SDP creation failed")) }
    override fun onSetFailure(error: String) { result.completeExceptionally(IllegalStateException("SDP application failed")) }
    suspend fun await() = withTimeout(12000) { result.await() }
}

/** What one side of a call shows and lets the other hear. */
internal data class CallPeer(val muted: Boolean = false, val camera: Boolean = true) {
    fun json(): String = JSONObject().put("muted", muted).put("camera", camera).toString()
    companion object {
        /** Null for anything that isn't a small, well-formed note: the other phone's words never break a call. */
        fun parse(text: String): CallPeer? = if (text.length > 200) null else runCatching {
            JSONObject(text).let { CallPeer(it.getBoolean("muted"), it.getBoolean("camera")) }
        }.getOrNull()
    }
}

// One foreground call. WebRTC callbacks return to the UI thread before touching the session.
internal class CallMedia(private val context: Context, private val video: Boolean,
                         private val candidate: (JSONObject) -> Unit, private val connection: (Boolean) -> Unit,
                         private val fail: () -> Unit, private val caller: Boolean = false,
                         private val peer: (CallPeer) -> Unit = {}) : PeerConnection.Observer {
    private val handler = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)!!
    private val previousMode = audio.mode
    @Suppress("DEPRECATION")
    private val previousSpeaker = Build.VERSION.SDK_INT < 31 && audio.isSpeakerphoneOn
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build())
        .setOnAudioFocusChangeListener { if (it < 0) post(fail) }.build()
    private var egl: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var pc: PeerConnection? = null
    private var mic: AudioSource? = null
    private var sound: AudioTrack? = null
    private var camera: CameraVideoCapturer? = null
    private var helper: SurfaceTextureHelper? = null
    private var source: VideoSource? = null
    private var picture: VideoTrack? = null
    private var remote: VideoTrack? = null
    /** The videos on screen right now, and whether each shows your own camera. */
    private val views = mutableMapOf<CallVideo, Boolean>()
    private var front = true
    // "Muted" and "camera off" travel inside the call itself, encrypted like the sound. The caller opens the channel;
    // an app that doesn't know it ignores it, and the call works as before.
    private var notes: DataChannel? = null
    private var mine = CallPeer(camera = video)
    private var heard = false
    private var blackout = false
    private var closed = false
    private var remoteSet = false
    private val pending = mutableListOf<IceCandidate>()
    private fun post(block: () -> Unit) { handler.post { if (!closed) block() } }

    fun start(servers: JSONArray) {
        RtcRuntime.initialize(context)
        check(audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        audio.mode = AudioManager.MODE_IN_COMMUNICATION
        if (Build.VERSION.SDK_INT < 31 || audio.communicationDevice?.type !in headsetTypes) speaker(video)
        val builder = PeerConnectionFactory.builder()
        if (video) {
            val root = EglBase.create().also { egl = it }
            builder.setVideoEncoderFactory(DefaultVideoEncoderFactory(root.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(root.eglBaseContext))
        }
        val f = builder.createPeerConnectionFactory().also { factory = it }
        val relay = servers.rows { server ->
            val urls = server.optJSONArray("urls") ?: org.json.JSONArray().put(server.optString("urls"))
            PeerConnection.IceServer.builder(List(urls.length()) { urls.getString(it) })
                .setUsername(server.optString("username")).setPassword(server.optString("credential"))
                .createIceServer()
        }.let { list ->
            // Always some STUN: without it a call only connects when both phones share a network.
            if (list.any { server -> server.urls.any { it.startsWith("stun:") } }) list
            else list + PeerConnection.IceServer.builder(listOf("stun:stun.cloudflare.com:3478", "stun:stun.l.google.com:19302")).createIceServer()
        }
        val config = PeerConnection.RTCConfiguration(relay).apply { sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN }
        val peer = checkNotNull(f.createPeerConnection(config, this)).also { pc = it }
        if (caller) peer.createDataChannel("bliss-state", DataChannel.Init())?.let(::listen)
        val input = f.createAudioSource(MediaConstraints()).also { mic = it }
        sound = f.createAudioTrack("mic", input).also { peer.addTrack(it, listOf("bliss")) }
        if (video) {
            val cameras = Camera2Enumerator(context)
            val name = cameras.deviceNames.firstOrNull { cameras.isFrontFacing(it) } ?: cameras.deviceNames.first()
            val capture = checkNotNull(cameras.createCapturer(name, cameraEvents)).also { camera = it }
            val texture = checkNotNull(SurfaceTextureHelper.create("BlissCamera", egl!!.eglBaseContext)).also { helper = it }
            val frames = f.createVideoSource(false).also { source = it }
            capture.initialize(texture, context, frames.capturerObserver)
            picture = f.createVideoTrack("camera", frames).also { track ->
                views.forEach { (view, mine) -> if (mine) track.addSink(view) }
                peer.addTrack(track, listOf("bliss"))
            }
            applyHands()
            // Answered while Bliss is out of sight: Android lends the camera only to what is on screen, so it starts on return.
            if (onScreen) capture.startCapture(960, 540, 24) else picture?.setEnabled(false)
            cameraOn = onScreen
        }
    }

    /** A new view of your own camera or of their video. The call screen makes one wherever it shows a picture. */
    fun show(context: Context, mine: Boolean) = CallVideo(context).also { view ->
        val root = egl?.takeUnless { closed } ?: return@also
        view.open(root.eglBaseContext, mirror = mine && front)
        views[view] = mine
        (if (mine) picture else remote)?.addSink(view)
    }

    fun hide(view: CallVideo) {
        val mine = views.remove(view) ?: return
        runCatching { (if (mine) picture else remote)?.removeSink(view) }
        view.close()
    }

    // The camera may be blocked (Android's camera privacy switch) or taken by another app when the call starts.
    // WebRTC gives up after a few tries; keep trying every 2 s so video starts as soon as it is unblocked.
    private var cameraOn = false
    private var cameraRetry: Runnable? = null
    private val cameraEvents = object : CameraVideoCapturer.CameraEventsHandler {
        override fun onCameraError(error: String?) = post { retryCamera() }
        override fun onCameraDisconnected() = post { retryCamera() }
        override fun onCameraFreezed(error: String?) = Unit
        override fun onCameraOpening(name: String?) = Unit
        override fun onFirstFrameAvailable() = Unit
        override fun onCameraClosed() = Unit
    }

    private fun retryCamera() {
        if (!cameraOn || cameraRetry != null) return
        val retry = Runnable {
            cameraRetry = null
            if (!closed && cameraOn) runCatching { camera?.stopCapture(); camera?.startCapture(960, 540, 24) }
        }
        cameraRetry = retry
        handler.postDelayed(retry, 2000)
    }

    fun stable() = pc?.signalingState() == PeerConnection.SignalingState.STABLE

    suspend fun describe(offer: Boolean, restart: Boolean = false): JSONObject {
        if (restart) {
            require(offer && stable())
            checkNotNull(pc).restartIce()
        }
        val create = DescriptionResult()
        if (offer) checkNotNull(pc).createOffer(create, MediaConstraints())
        else checkNotNull(pc).createAnswer(create, MediaConstraints())
        val sdp = checkNotNull(create.await())
        val applied = DescriptionResult()
        checkNotNull(pc).setLocalDescription(applied, sdp)
        applied.await()
        return JSONObject().put("type", sdp.type.canonicalForm()).put("sdp", sdp.description)
    }

    suspend fun receive(kind: String, data: JSONObject) {
        if (kind == "ice") {
            val ice = IceCandidate(data.optString("sdpMid"), data.optInt("sdpMLineIndex"), data.getString("candidate"))
            if (remoteSet) pc?.addIceCandidate(ice) else pending.add(ice)
            return
        }
        require(kind in listOf("offer", "answer") && data.getString("type") == kind)
        val applied = DescriptionResult()
        checkNotNull(pc).setRemoteDescription(applied,
            SessionDescription(SessionDescription.Type.fromCanonicalForm(kind), data.getString("sdp")))
        applied.await()
        remoteSet = true
        pending.forEach { pc?.addIceCandidate(it) }
        pending.clear()
    }

    fun mute(value: Boolean): Boolean {
        if (sound?.setEnabled(!value) != true) return false
        mine = mine.copy(muted = value)
        tell()
        return true
    }

    private fun tell() {
        val channel = notes ?: return
        if (channel.state() != DataChannel.State.OPEN) return
        runCatching { channel.send(DataChannel.Buffer(java.nio.ByteBuffer.wrap(mine.json().toByteArray()), false)) }
    }

    private fun listen(channel: DataChannel) {
        notes = channel
        channel.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previous: Long) = Unit
            override fun onStateChange() = post { tell() }
            override fun onMessage(buffer: DataChannel.Buffer) {
                if (buffer.binary || buffer.data.remaining() > 200) return
                val text = ByteArray(buffer.data.remaining()).also(buffer.data::get).decodeToString()
                post { CallPeer.parse(text)?.let { heard = true; peer(it) } }
            }
        })
        tell()
    }

    // The web app can't say its camera is off: it sends pure black pictures instead. Look at one about every second.
    private var looked = 0L
    private val blackSink = VideoSink { frame ->
        val now = android.os.SystemClock.elapsedRealtime()
        if (!heard && now - looked >= 900) {
            looked = now
            val black = runCatching {
                val i420 = frame.buffer.toI420() ?: return@runCatching false
                try { pureBlack(i420.dataY, i420.strideY, i420.width, i420.height) } finally { i420.release() }
            }.getOrDefault(false)
            post { if (!heard && black != blackout) { blackout = black; peer(CallPeer(camera = !black)) } }
        }
    }
    @Suppress("DEPRECATION")
    fun speaker(value: Boolean) {
        if (Build.VERSION.SDK_INT >= 31) {
            val type = if (value) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
            val device = audio.availableCommunicationDevices.firstOrNull { it.type == type }
            if (device != null) audio.setCommunicationDevice(device) else audio.clearCommunicationDevice()
        } else audio.isSpeakerphoneOn = value
    }
    @androidx.annotation.RequiresApi(31)
    fun observeRoutes(changed: () -> Unit): () -> Unit {
        val devices = object : android.media.AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = post(changed)
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = post(changed)
        }
        val selected = AudioManager.OnCommunicationDeviceChangedListener { post(changed) }
        audio.registerAudioDeviceCallback(devices, handler)
        audio.addOnCommunicationDeviceChangedListener(context.mainExecutor, selected)
        changed()
        return {
            audio.unregisterAudioDeviceCallback(devices)
            audio.removeOnCommunicationDeviceChangedListener(selected)
        }
    }

    @androidx.annotation.RequiresApi(31)
    fun routes() = audio.availableCommunicationDevices.map { device ->
        device.id to when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> "Bluetooth"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Speaker"
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Earpiece"
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired headset"
            AudioDeviceInfo.TYPE_USB_HEADSET -> "USB headset"
            else -> "Audio device ${device.id}"
        }
    }

    @androidx.annotation.RequiresApi(31)
    fun currentRoute() = audio.communicationDevice?.id

    @androidx.annotation.RequiresApi(31)
    fun route(id: Int): Boolean {
        val device = audio.availableCommunicationDevices.find { it.id == id } ?: return false
        return audio.setCommunicationDevice(device)
    }

    // The camera runs only while the call is on screen and you haven't turned it off.
    private var onScreen = true
    private var wanted = true
    private var stopping: Runnable? = null

    fun cameraVisible(visible: Boolean) { onScreen = visible; applyCamera(now = true) }

    fun cameraOff(off: Boolean) { wanted = !off; applyCamera(now = false) }

    private fun applyCamera(now: Boolean) {
        val capture = camera ?: return
        val on = onScreen && wanted
        if (on != cameraOn) {
            if (on) {
                val pause = stopping
                stopping = null
                if (pause != null) handler.removeCallbacks(pause) else capture.startCapture(960, 540, 24)
                cameraOn = true
                picture?.setEnabled(true)
            } else {
                cameraOn = false
                cameraRetry?.let(handler::removeCallbacks)
                cameraRetry = null
                picture?.setEnabled(false)
                // Let one black picture through first, so the other side isn't left with a frozen face.
                val stop = Runnable { stopping = null; runCatching { capture.stopCapture() } }
                stopping = stop
                handler.postDelayed(stop, 250)
            }
        }
        if (now && !on) stopping?.let { handler.removeCallbacks(it); it.run() }
        if (mine.camera != on) { mine = mine.copy(camera = on); tell() }
    }

    private var hands: CallHands? = null
    private var handFile: java.io.File? = null
    private var handsFailed: () -> Unit = {}

    /** Hand effects in your own picture, seen by both of you. Without [model] the camera's pictures go out as they are. */
    fun hands(model: java.io.File?, failed: () -> Unit) {
        if (closed || model == handFile) return
        handFile = model
        handsFailed = failed
        applyHands()
    }

    // Also when the camera starts: the wish may come before it.
    private fun applyHands() {
        val frames = source ?: return
        val before = hands
        hands = handFile?.let { CallHands(context, it) { post(handsFailed) } }
        frames.setVideoProcessor(hands)
        before?.close()
    }

    /** Only the front camera shows you as a mirror does. */
    fun flip() {
        camera?.switchCamera(object : CameraVideoCapturer.CameraSwitchHandler {
            override fun onCameraSwitchDone(isFront: Boolean) = post {
                front = isFront
                views.forEach { (view, mine) -> if (mine) view.mirror(isFront) }
            }
            override fun onCameraSwitchError(error: String?) = Unit
        })
    }

    fun close() {
        if (closed) return
        closed = true
        cameraOn = false
        cameraRetry?.let(handler::removeCallbacks)
        stopping?.let(handler::removeCallbacks)
        runCatching { camera?.stopCapture() }
        runCatching { remote?.removeSink(blackSink) }
        runCatching { notes?.unregisterObserver(); notes?.close(); notes?.dispose() }
        notes = null
        views.keys.toList().forEach(::hide)
        pc?.dispose()
        pc = null
        camera?.dispose()
        helper?.dispose()
        picture?.dispose()
        runCatching { source?.setVideoProcessor(null) }
        hands?.close()
        hands = null
        source?.dispose()
        sound?.dispose()
        mic?.dispose()
        factory?.dispose()
        egl?.release()
        if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice() else speaker(previousSpeaker)
        audio.mode = previousMode
        audio.abandonAudioFocusRequest(focus)
    }

    override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
        val track = receiver.track() as? VideoTrack ?: return
        post {
            for ((view, mine) in views) if (!mine) { remote?.removeSink(view); track.addSink(view) }
            remote?.removeSink(blackSink)
            track.addSink(blackSink)
            remote = track
        }
    }
    override fun onIceCandidate(ice: IceCandidate) = post {
        candidate(JSONObject().put("candidate", ice.sdp).put("sdpMid", ice.sdpMid).put("sdpMLineIndex", ice.sdpMLineIndex))
    }
    override fun onIceConnectionChange(state: PeerConnection.IceConnectionState) = post {
        when (state) {
            PeerConnection.IceConnectionState.CONNECTED, PeerConnection.IceConnectionState.COMPLETED -> connection(true)
            PeerConnection.IceConnectionState.DISCONNECTED, PeerConnection.IceConnectionState.FAILED -> connection(false)
            else -> Unit
        }
    }
    override fun onSignalingChange(state: PeerConnection.SignalingState) = Unit
    override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
    override fun onIceGatheringChange(state: PeerConnection.IceGatheringState) = Unit
    override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>) = Unit
    override fun onAddStream(stream: MediaStream) = Unit
    override fun onRemoveStream(stream: MediaStream) = Unit
    override fun onDataChannel(channel: DataChannel) = post { if (notes == null && channel.label() == "bliss-state") listen(channel) }
    override fun onRenegotiationNeeded() = Unit
}

/** Every sampled point at video black: what a switched-off camera sends. A dark room still has some noise. */
internal fun pureBlack(luma: java.nio.ByteBuffer, stride: Int, width: Int, height: Int): Boolean {
    if (width < 16 || height < 16) return false
    for (row in 0 until 12) for (column in 0 until 12) {
        val at = (height * row / 12) * stride + width * column / 12
        if ((luma.get(luma.position() + at).toInt() and 0xff) > 18) return false
    }
    return true
}
