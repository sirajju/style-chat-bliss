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

// One foreground call. WebRTC callbacks return to the UI thread before touching the session.
internal class CallMedia(private val context: Context, private val video: Boolean,
                         private val candidate: (JSONObject) -> Unit, private val connection: (Boolean) -> Unit,
                         private val fail: () -> Unit) : PeerConnection.Observer {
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
    var localView: SurfaceViewRenderer? = null
        private set
    var remoteView: SurfaceViewRenderer? = null
        private set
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
            // The call screen is its own (opaque) dialog window and a SurfaceView draws behind its window, so the
            // other person's video must sit above that window, and the self preview above both.
            remoteView = SurfaceViewRenderer(context).apply {
                init(root.eglBaseContext, null)
                setZOrderMediaOverlay(true)
                // Show the whole picture, never a cropped zoom: the call screen gives this view only the space the
                // video needs (wrap content), centred on black.
                setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                setEnableHardwareScaler(true)
            }
            localView = SurfaceViewRenderer(context).apply {
                init(root.eglBaseContext, null)
                setZOrderOnTop(true)
                setMirror(true)
                setScalingType(org.webrtc.RendererCommon.ScalingType.SCALE_ASPECT_FIT)
            }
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
        val input = f.createAudioSource(MediaConstraints()).also { mic = it }
        sound = f.createAudioTrack("mic", input).also { peer.addTrack(it, listOf("bliss")) }
        if (video) {
            val cameras = Camera2Enumerator(context)
            val name = cameras.deviceNames.firstOrNull { cameras.isFrontFacing(it) } ?: cameras.deviceNames.first()
            val capture = checkNotNull(cameras.createCapturer(name, cameraEvents)).also { camera = it }
            val texture = checkNotNull(SurfaceTextureHelper.create("BlissCamera", egl!!.eglBaseContext)).also { helper = it }
            val frames = f.createVideoSource(false).also { source = it }
            capture.initialize(texture, context, frames.capturerObserver)
            picture = f.createVideoTrack("camera", frames).also {
                it.addSink(localView!!)
                peer.addTrack(it, listOf("bliss"))
            }
            capture.startCapture(960, 540, 24)
            cameraOn = true
        }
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

    fun mute(value: Boolean) = sound?.setEnabled(!value) == true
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

    fun cameraVisible(visible: Boolean) {
        val capture = camera ?: return
        if (visible) {
            capture.startCapture(960, 540, 24)
            cameraOn = true
            picture?.setEnabled(true)
        } else {
            cameraOn = false
            cameraRetry?.let(handler::removeCallbacks)
            cameraRetry = null
            picture?.setEnabled(false)
            capture.stopCapture()
        }
    }

    fun flip() { camera?.switchCamera(null) }

    fun close() {
        if (closed) return
        closed = true
        cameraOn = false
        cameraRetry?.let(handler::removeCallbacks)
        runCatching { camera?.stopCapture() }
        runCatching { remoteView?.let { remote?.removeSink(it) } }
        runCatching { localView?.let { picture?.removeSink(it) } }
        pc?.dispose()
        pc = null
        camera?.dispose()
        helper?.dispose()
        picture?.dispose()
        source?.dispose()
        sound?.dispose()
        mic?.dispose()
        remoteView?.release()
        localView?.release()
        factory?.dispose()
        egl?.release()
        if (Build.VERSION.SDK_INT >= 31) audio.clearCommunicationDevice() else speaker(previousSpeaker)
        audio.mode = previousMode
        audio.abandonAudioFocusRequest(focus)
    }

    override fun onAddTrack(receiver: RtpReceiver, streams: Array<out MediaStream>) {
        val track = receiver.track() as? VideoTrack ?: return
        post {
            remoteView?.let { remote?.removeSink(it); track.addSink(it) }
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
    override fun onDataChannel(channel: DataChannel) = Unit
    override fun onRenegotiationNeeded() = Unit
}
