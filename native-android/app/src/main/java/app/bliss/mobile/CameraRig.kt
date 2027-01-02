package app.bliss.mobile

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Rational
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.MirrorMode
import androidx.camera.core.Preview as CameraPreview
import androidx.camera.core.UseCase
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.lifecycle.LifecycleOwner
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** A photo or video on its way to a chat: just taken (a private file, deleted once used) or picked from the gallery. */
internal class Shot(val file: File?, val uri: Uri?, val video: Boolean, val seconds: Int = 0) {
    fun discard() { file?.delete() }
}

/** Photos and videos from a run that ended before a chat was picked: nothing can use them any more. */
internal fun clearOldShots(cache: File) {
    File(cache, "capture").listFiles { file -> file.name.startsWith("shot-") }?.forEach { it.delete() }
}

internal const val MAX_CLIP_MS = 60_000L
internal const val MIN_CLIP_MS = 700L
internal const val CLIP_BITRATE = 2_400_000
/** Under the 25 MiB sending limit, with room for the end of the file. */
private const val MAX_CLIP_BYTES = 24L * 1024 * 1024

/** What ended a recording still leaves a playable file, and it is long enough to be meant. */
internal fun keepClip(error: Int, millis: Long, bytes: Long) = bytes > 0 && millis >= MIN_CLIP_MS && error in setOf(
    VideoRecordEvent.Finalize.ERROR_NONE, VideoRecordEvent.Finalize.ERROR_FILE_SIZE_LIMIT_REACHED,
    VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED, VideoRecordEvent.Finalize.ERROR_SOURCE_INACTIVE)

/**
 * What the finger asks for while it holds the camera button, from how far it has moved (in dp) since it went down:
 * left cancels, right turns the light up the further it goes (with the back camera: the flash, and only far to the right), up switches to the back camera and down to the front again.
 * Only the capture screen, which has buttons for all that, uses [down]: past [LOCK_DOWN] the recording goes on without the finger.
 */
internal class HoldDrag {
    var cancelled = false
        private set
    /** 0 is off, 1 the brightest. Follows the finger both ways. */
    var light = 0f
        private set
    var back = false
        private set
    /** The furthest point in the current direction: a turn counts from there, wherever the finger is by then. */
    private var turn = 0f
    /** The back camera's flash, and how far right it takes: further still when the finger was already there on switching. */
    private var flash = false
    private var flashFrom = FLASH_FROM

    /** How far below where it began the finger is now. */
    var down = 0f
        private set

    fun move(x: Float, y: Float) {
        if (cancelled) return
        down = y
        if (x < -CANCEL && -x > kotlin.math.abs(y)) { cancelled = true; light = 0f; return }
        if (back) {
            turn = minOf(turn, y)
            if (y - turn > FLIP_DOWN) { back = false; turn = y }
        } else {
            turn = maxOf(turn, y)
            if (turn - y > FLIP_UP) { back = true; turn = y; flash = false; flashFrom = maxOf(FLASH_FROM, x + FLASH_MORE).coerceAtMost(LIGHT_FULL) }
        }
        if (back) {
            // On or off, and only for a clear move to the right: reaching up, a thumb drifts that way by itself.
            flash = x >= if (flash) flashFrom - FLASH_KEEP else flashFrom
            light = if (flash) 1f else 0f
        } else light = ((x - LIGHT_FROM) / (LIGHT_FULL - LIGHT_FROM)).coerceIn(0f, 1f)
    }

    companion object {
        const val CANCEL = 96f
        const val LIGHT_FROM = 36f
        /** Reachable on a narrow phone: the button sits in the middle, about 160 dp from the edge. */
        const val LIGHT_FULL = 140f
        const val FLASH_FROM = 110f
        const val FLASH_MORE = 50f
        /** A finger resting at the limit doesn't make it flicker. */
        const val FLASH_KEEP = 24f
        const val FLIP_UP = 90f
        const val FLIP_DOWN = 60f
        /** The shutter of the capture screen sits low, so not far. */
        const val LOCK_DOWN = 42f
    }
}

/** The camera behind the capture screen and the hold-to-record bubble. Everything runs on the main thread. */
internal class CameraRig(private val context: Context) {
    private var provider: ProcessCameraProvider? = null
    private var camera by mutableStateOf<Camera?>(null)
    private var image: ImageCapture? = null
    private var video: VideoCapture<Recorder>? = null
    private var active: Recording? = null
    /** Puts the hold-to-record camera back together on the other side, with the same recording running. */
    private var rebind: ((CameraSelector) -> Camera?)? = null
    var front by mutableStateOf(false)
        private set
    private var cancelled = false
    /** Why the last recording gave nothing, in words; null when it was cancelled on purpose. */
    var trouble: String? = null
        private set
    /** The last recording was let go of before there was enough of it. */
    var tooShort = false
        private set
    var recording by mutableStateOf(false)
        private set
    var millis by mutableLongStateOf(0L)
        private set
    val ready get() = camera != null
    private var millisAt = 0L
    /** Effects from after a camera switch: drawn into the video when it is finished. */
    private val marks = mutableListOf<HandMark>()
    /** The recording has ended and its last effects are being drawn in. */
    var finishing by mutableStateOf(false)
        private set
    /** Watches for hand shapes, when the camera was opened with that. */
    var hands by mutableStateOf<HandCamera?>(null)
        private set
    val canRecord get() = video != null
    val hasFlash get() = camera?.cameraInfo?.hasFlashUnit() == true

    /** With [handModel] it also looks for hand shapes and draws their effects; without it nothing about the camera changes.
     *  Opens the camera into [view]. [square] is the bubble: selfie video only, cropped to what the circle shows. */
    suspend fun bind(owner: LifecycleOwner, view: PreviewView, front: Boolean, square: Boolean, handModel: File? = null): Boolean {
        release()
        val cameras = start()?.also { provider = it } ?: return false
        while (view.width == 0 || view.display == null) withFrameNanos { }
        val wanted = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val selector = listOf(wanted, CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
            .firstOrNull { runCatching { cameras.hasCamera(it) }.getOrDefault(false) } ?: return false
        val rotation = view.display.rotation
        val preview = CameraPreview.Builder().setTargetRotation(rotation).build().also { it.surfaceProvider = view.surfaceProvider }
        val clip = clip(rotation)
        val still = ImageCapture.Builder().setTargetRotation(rotation).setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
        val frame = if (square) ViewPort.Builder(Rational(1, 1), rotation).build() else view.viewPort
        // Some phones can't run photo and video together: then the capture screen takes photos only.
        val sets: List<List<UseCase>> = if (square) listOf(listOf(preview, clip)) else listOf(listOf(preview, still, clip), listOf(preview, still))
        val eyes = handModel?.let { file -> runCatching { HandCamera(context, file) }.getOrNull() }
        // Should a phone refuse a set with effects, they go first: filming matters more.
        for ((cases, seeing) in sets.flatMap { if (eyes != null) listOf(it to eyes, it to null) else listOf(it to null) }) {
            val group = UseCaseGroup.Builder().apply { cases.forEach(::addUseCase); frame?.let(::setViewPort); seeing?.let { addEffect(it.overlay) } }.build()
            val bound = runCatching { cameras.unbindAll(); cameras.bindToLifecycle(owner, selector, group) }
                .onFailure { android.util.Log.w("BlissShot", "camera setup failed: ${it.message}") }.getOrNull() ?: continue
            image = still.takeIf { it in cases }
            video = clip.takeIf { it in cases }
            camera = bound
            hands = seeing
            if (seeing == null) eyes?.close()
            this.front = bound.cameraInfo.lensFacing == CameraSelector.LENS_FACING_FRONT
            if (square) rebind = { side ->
                // A running recording doesn't survive this with effects: CameraX stops writing at the switch. So the camera goes on
                // without them; the screen shows them from here and they are drawn into the finished video.
                val next = if (seeing == null) group else {
                    cameras.unbindAll()
                    seeing.detach { if (recording) marks += HandMark(it.effect, it.x, it.y, millis + android.os.SystemClock.elapsedRealtime() - millisAt) }
                    UseCaseGroup.Builder().apply { cases.forEach(::addUseCase); frame?.let(::setViewPort) }.build()
                }
                runCatching { cameras.unbindAll(); cameras.bindToLifecycle(owner, side, next) }
                    .onFailure { android.util.Log.w("BlissShot", "camera switch failed: ${it.message}") }.getOrNull()
            }
            return true
        }
        eyes?.close()
        return false
    }

    private fun clip(rotation: Int): VideoCapture<Recorder> {
        // About 20 MB a minute: a full-length clip still fits the sending limit.
        val recorder = Recorder.Builder().setTargetVideoEncodingBitRate(CLIP_BITRATE)
            .setQualitySelector(QualitySelector.from(Quality.HD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build()
        // A selfie video is saved the way you saw it, like in the preview.
        return VideoCapture.Builder(recorder).setTargetRotation(rotation).setMirrorMode(MirrorMode.MIRROR_MODE_ON_FRONT_ONLY).build()
    }

    /** The selfie camera for a video without a picture on screen ([FreeClip]). */
    suspend fun bindUnseen(owner: LifecycleOwner, rotation: Int): Boolean {
        release()
        val cameras = start() ?: return false
        val selector = listOf(CameraSelector.DEFAULT_FRONT_CAMERA, CameraSelector.DEFAULT_BACK_CAMERA)
            .firstOrNull { runCatching { cameras.hasCamera(it) }.getOrDefault(false) } ?: return false
        val clip = clip(rotation)
        camera = runCatching { cameras.unbindAll(); cameras.bindToLifecycle(owner, selector, clip) }
            .onFailure { android.util.Log.w("BlissShot", "camera setup failed: ${it.message}") }.getOrNull() ?: return false
        provider = cameras
        video = clip
        return true
    }

    val busy get() = active != null

    val bothSides get() = listOf(CameraSelector.DEFAULT_FRONT_CAMERA, CameraSelector.DEFAULT_BACK_CAMERA)
        .all { side -> runCatching { provider?.hasCamera(side) }.getOrNull() == true }

    /** Switches the hold-to-record camera; the clip goes on. False when this phone can't, and then the old side is back. */
    fun turn(toFront: Boolean): Boolean {
        val again = rebind ?: return false
        if (front == toFront) return true
        fun side(front: Boolean) = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        if (!runCatching { provider?.hasCamera(side(toFront)) }.getOrNull().let { it == true }) return false
        again(side(toFront))?.let { camera = it; front = toFront; return true }
        camera = again(side(front))
        // Neither side opens any more: keep what was filmed so far.
        if (camera == null) stop()
        return false
    }

    /** The phone's own light, next to the back camera. */
    fun torch(on: Boolean) { if (hasFlash) camera?.cameraControl?.enableTorch(on) }

    /** CameraX starts once for the whole app. Its own await cancels that shared start when one waiter goes away,
     *  which leaves the camera dead until Bliss restarts, so only the waiting is cancelled here. */
    private suspend fun start(): ProcessCameraProvider? = suspendCancellableCoroutine { waiting ->
        val starting = ProcessCameraProvider.getInstance(context)
        starting.addListener({ if (waiting.isActive) waiting.resume(runCatching { starting.get() }.getOrNull()) }, context.mainExecutor)
    }

    fun flash(on: Boolean) { image?.flashMode = if (on) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF }

    fun zoom(by: Float) {
        val now = camera?.cameraInfo?.zoomState?.value ?: return
        camera?.cameraControl?.setZoomRatio((now.zoomRatio * by).coerceIn(now.minZoomRatio, now.maxZoomRatio))
    }

    fun focus(view: PreviewView, x: Float, y: Float) {
        val point = view.meteringPointFactory.createPoint(x, y)
        camera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(point).setAutoCancelDuration(3, TimeUnit.SECONDS).build())
    }

    fun photo(selfie: Boolean, done: (Shot?) -> Unit) {
        val still = image ?: return done(null)
        val file = captureFile(".jpg")
        // An effect on screen belongs in the photo too, as it stood when the shutter was pressed.
        val moment = hands?.moment
        val seconds = moment?.seconds() ?: 0f
        val options = ImageCapture.OutputFileOptions.Builder(file)
            .setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = selfie }).build()
        still.takePicture(options, context.mainExecutor, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(saved: ImageCapture.OutputFileResults) {
                if (moment == null || seconds > EFFECT_SECONDS) return done(Shot(file, null, false))
                thread(name = "hand-photo") { stampPhoto(file, moment, seconds); context.mainExecutor.execute { done(Shot(file, null, false)) } }
            }
            override fun onError(error: ImageCaptureException) { file.delete(); done(null) }
        })
    }

    /** Records until [stop], [cancel] or the limit. [done] gets null when cancelled, too short or failed. */
    @SuppressLint("MissingPermission")
    @androidx.annotation.OptIn(androidx.camera.video.ExperimentalPersistentRecording::class)
    fun record(done: (Shot?) -> Unit): Boolean {
        val clip = video ?: return false
        if (active != null) return false
        val file = captureFile(".mp4")
        val options = FileOutputOptions.Builder(file).setFileSizeLimit(MAX_CLIP_BYTES).setDurationLimitMillis(MAX_CLIP_MS).build()
        cancelled = false
        millis = 0
        millisAt = android.os.SystemClock.elapsedRealtime()
        marks.clear()
        val sound = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (sound) VoicePlayer.hush()
        active = clip.output.prepareRecording(context, options).apply { if (sound) withAudioEnabled() }
            .let { if (rebind != null) it.asPersistentRecording() else it }.start(context.mainExecutor) { event ->
            val length = event.recordingStats.recordedDurationNanos / 1_000_000
            when (event) {
                is VideoRecordEvent.Start -> recording = true
                is VideoRecordEvent.Status -> { millis = length; millisAt = android.os.SystemClock.elapsedRealtime() }
                is VideoRecordEvent.Finalize -> {
                    active = null
                    recording = false
                    val keep = !cancelled && keepClip(event.error, length, file.length())
                    if (!keep) file.delete()
                    if (!keep && !cancelled) android.util.Log.w("BlissShot", "recording lost: error ${event.error} after $length ms, ${event.cause}")
                    tooShort = !keep && length < MIN_CLIP_MS
                    trouble = when { keep || cancelled -> null; length < MIN_CLIP_MS -> "Keep holding to record."; else -> "Could not record the video. Try again." }
                    val shot = if (keep) Shot(file, null, true, ((length + 500) / 1000).toInt()) else null
                    val drawn = marks.toList()
                    marks.clear()
                    if (shot == null || drawn.isEmpty()) done(shot)
                    else {
                        // The camera is done; the phone needs its strength for the drawing.
                        provider?.unbindAll()
                        hands?.close()
                        hands = null
                        finishing = true
                        thread(name = "hand-video") {
                            stampVideo(context, file, drawn)
                            context.mainExecutor.execute { finishing = false; done(shot) }
                        }
                    }
                }
            }
        }
        return true
    }

    /** Gets CameraX ready without turning the camera on, so it opens sooner. */
    fun warm() { runCatching { ProcessCameraProvider.getInstance(context) } }

    fun stop() { active?.stop() }

    fun cancel() { cancelled = true; active?.stop() }

    fun release() {
        active?.stop()
        provider?.unbindAll()
        // Once only: by the time an old screen closes, the camera may belong to another rig.
        provider = null
        hands?.close()
        hands = null
        rebind = null
        camera = null
        image = null
        video = null
    }

    private fun captureFile(end: String): File = File.createTempFile("shot-", end, File(context.cacheDir, "capture").apply { mkdirs() })
}
