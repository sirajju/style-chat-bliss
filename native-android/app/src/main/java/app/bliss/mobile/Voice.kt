package app.bliss.mobile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first

/** A finished recording: AAC bytes, length in ms and a 64-bar waveform the web client can draw too. */
class VoiceClip(val bytes: ByteArray, val duration: Int, val waveform: String?)

internal const val VOICE_LIMIT_MS = 15 * 60 * 1000
internal const val VOICE_MIN_MS = 700
private val recordGreen get() = Look.lime2
private val recordRed = Color(0xffef4444)

internal fun voiceClock(ms: Long): String {
    val seconds = (ms / 1000).coerceAtLeast(0)
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

internal class VoiceCapture private constructor(private val recorder: MediaRecorder, private val data: RandomAccessFile) {
    private var startedAt = SystemClock.elapsedRealtime()
    private var banked = 0L
    var paused = false
        private set
    val elapsed get() = banked + if (paused) 0 else SystemClock.elapsedRealtime() - startedAt

    /** Loudness since the last call, 0..1, on a curve that makes speech visible. */
    fun level(): Float = if (paused) 0f
        else sqrt((runCatching { recorder.maxAmplitude }.getOrDefault(0) / 32767f).coerceIn(0f, 1f))

    fun pause() {
        if (paused) return
        runCatching { recorder.pause() }.onSuccess {
            banked += SystemClock.elapsedRealtime() - startedAt
            paused = true
        }
    }

    fun resume() {
        if (!paused) return
        runCatching { recorder.resume() }.onSuccess {
            startedAt = SystemClock.elapsedRealtime()
            paused = false
        }
    }

    fun cancel() {
        runCatching { recorder.release() }
        runCatching { data.close() }
    }

    fun finish(): ByteArray = try {
        recorder.stop()
        val length = data.length()
        check(length in 1..MEDIA_LIMIT.toLong())
        data.seek(0)
        ByteArray(length.toInt()).also { data.readFully(it) }
    } finally { cancel() }

    companion object {
        @Suppress("DEPRECATION")
        fun start(context: Context): VoiceCapture {
            VoicePlayer.hush()
            val temp = File.createTempFile("voice-", ".m4a", context.cacheDir)
            val data = RandomAccessFile(temp, "rw")
            // Retain only a seekable descriptor. Even process death drops this recording.
            try {
                check(temp.delete())
                val recorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
                try {
                    recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
                    recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    recorder.setAudioChannels(1)
                    recorder.setAudioSamplingRate(44100)
                    recorder.setAudioEncodingBitRate(64000)
                    recorder.setOutputFile(data.fd)
                    recorder.prepare()
                    recorder.start()
                    return VoiceCapture(recorder, data)
                } catch (e: Exception) { recorder.release(); throw e }
            } catch (e: Exception) { data.close(); throw e }
        }
    }
}

/**
 * WhatsApp's voice composer. Hold the mic to record and release to send; slide left to cancel,
 * slide up to lock. Locked recordings can pause, resume, be discarded or sent.
 * [content] draws the normal composer row; it gets the mic button and whether a held
 * recording is under way (the row then shows only the mic, over the recording strip).
 */
@Composable
internal fun VoiceComposer(enabled: Boolean, onRecorded: (VoiceClip) -> Unit, onStart: () -> Unit = {},
                           onRecording: (Boolean) -> Unit = {},
                           /** Asked for from the home screen: record at once, hands free. */ begin: Boolean = false, begun: () -> Unit = {},
                           content: @Composable (mic: @Composable () -> Unit, holding: Boolean) -> Unit) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestRecorded by rememberUpdatedState(onRecorded)
    val latestEnabled by rememberUpdatedState(enabled)
    var capture by remember { mutableStateOf<VoiceCapture?>(null) }
    var locked by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var elapsed by remember { mutableLongStateOf(0L) }
    val levels = remember { mutableStateListOf<Float>() }
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    var hint by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val cancelPx = with(density) { 120.dp.toPx() }
    val lockPx = with(density) { 90.dp.toPx() }

    fun reset() {
        capture = null; locked = false; paused = false
        dragX = 0f; dragY = 0f
    }
    fun start(): Boolean {
        if (!latestEnabled || capture != null) return false
        if (MicRig.running) { context.say("Stop the other recording first."); return false }
        elapsed = 0L
        levels.clear()
        return try {
            onStart()
            capture = VoiceCapture.start(context)
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            true
        } catch (_: Exception) { error = "Microphone unavailable."; false }
    }
    fun cancel() {
        capture?.cancel()
        reset()
    }
    fun finish() {
        val active = capture ?: return
        val length = active.elapsed
        val bars = encodeWaveform(levels.toList())
        reset()
        if (length < VOICE_MIN_MS) {
            active.cancel()
            hint = true
            return
        }
        try { latestRecorded(VoiceClip(active.finish(), length.coerceAtMost(VOICE_LIMIT_MS.toLong()).toInt(), bars)) }
        catch (_: Exception) { error = "Could not finish recording. Try a longer message." }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it && begin) { if (start()) locked = true; begun() }
        else if (it) hint = true else error = "Allow microphone access to record a voice message."
    }
    LaunchedEffect(begin) {
        if (!begin) return@LaunchedEffect
        // The chat may still be opening. A message that was being written there stays as it is.
        val free = kotlinx.coroutines.withTimeoutOrNull(4_000) { snapshotFlow { latestEnabled }.filter { it }.first() }
        if (free == null) { error = "Send or clear what you were writing first."; begun() }
        else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) permission.launch(Manifest.permission.RECORD_AUDIO)
        else { if (start()) locked = true; begun() }
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) cancel() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); cancel() }
    }
    val active = capture
    if (active != null) {
        BackHandler { cancel() }
        LaunchedEffect(active) {
            while (capture === active) {
                elapsed = active.elapsed
                if (!active.paused) levels.add(active.level())
                if (elapsed >= VOICE_LIMIT_MS) { finish(); break }
                delay(100)
            }
        }
    }
    LaunchedEffect(hint) { if (hint) { delay(2500); hint = false } }
    val latestRecording by rememberUpdatedState(onRecording)
    LaunchedEffect(active != null) { latestRecording(active != null) }
    DisposableEffect(Unit) { onDispose { latestRecording(false) } }

    val holding = active != null && !locked
    val mic: @Composable () -> Unit = {
        val scale by animateFloatAsState(if (holding) 1.9f else 1f, spring(dampingRatio = .6f, stiffness = 500f), label = "mic")
        DisposableEffect(Unit) { onDispose { if (capture != null && !locked) cancel() } }
        // The mic sits where the system's back swipe starts on many phones; keep that gesture off it.
        // As tall as the message box, so the mic lines up with the emoji button inside it.
        Box(Modifier.size(52.dp).systemGestureExclusion().semantics {
            contentDescription = "Record voice message"
            role = Role.Button
            onClick("Record voice message") { hint = true; true }
        }.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                if (!latestEnabled) return@awaitEachGesture
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                    return@awaitEachGesture
                }
                if (!start()) return@awaitEachGesture
                var released = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        // Only a real lift sends. When a system gesture takes the pointer, Compose delivers a
                        // release that is already consumed: discard the recording instead.
                        released = !change.isConsumed
                        change.consume()
                        break
                    }
                    val moved = change.position - down.position
                    dragX = moved.x.coerceAtMost(0f)
                    dragY = moved.y.coerceAtMost(0f)
                    change.consume()
                    if (capture == null) return@awaitEachGesture
                    if (dragX < -cancelPx) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        cancel()
                        return@awaitEachGesture
                    }
                    if (dragY < -lockPx && dragY < dragX) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        locked = true
                        dragX = 0f; dragY = 0f
                        return@awaitEachGesture
                    }
                }
                if (capture != null && !locked) { if (released) finish() else cancel() }
            }
        }, contentAlignment = Alignment.Center) {
            if (holding) LockHint(dragY / lockPx, Modifier.align(Alignment.TopCenter)
                .offset { IntOffset(0, (dragY * .4f).roundToInt() - 120.dp.roundToPx()) })
            Box(Modifier.size(36.dp).graphicsLayer {
                scaleX = scale; scaleY = scale
                translationX = dragX; translationY = dragY.coerceAtLeast(-lockPx)
            }.clip(CircleShape).background(if (holding) recordGreen else Color.Transparent),
                contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ic_mic, size = if (holding) 11 else 18,
                    color = if (holding) Color.White else MaterialTheme.colorScheme.onSurface)
            }
        }
    }

    Box(Modifier.fillMaxWidth()) {
        if (active != null && locked) LockedRecording(elapsed, levels, paused, { cancel() }, {
            if (paused) active.resume() else active.pause()
            paused = active.paused
        }, { finish() })
        else {
            if (holding) HeldStrip(elapsed, (-dragX / cancelPx).coerceIn(0f, 1f), dragX,
                Modifier.matchParentSize().padding(start = 12.dp, end = 12.dp, bottom = 12.dp).island())
            content(mic, holding)
        }
        if (hint) Popup(Alignment.TopEnd, IntOffset(with(density) { -12.dp.roundToPx() }, with(density) { -44.dp.roundToPx() })) {
            Surface(shape = RoundedCornerShape(8.dp), color = webPopover, shadowElevation = 4.dp) {
                Text("Hold to record, release to send", Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    style = webType.bodyMedium)
            }
        }
    }
    error?.let { message ->
        AlertDialog(onDismissRequest = { error = null }, text = { Text(message) },
            confirmButton = { TextButton({ error = null }) { Text("OK") } })
    }
}

@Composable
private fun BlinkingMic() {
    val blink = rememberInfiniteTransition(label = "blink")
    val alpha by blink.animateFloat(1f, .15f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "alpha")
    Box(Modifier.graphicsLayer { this.alpha = alpha }) { Glyph(R.drawable.ic_mic, size = 20, color = recordRed) }
}

/** The strip under a held recording: blinking mic, timer and "Slide to cancel" that follows the finger. */
@Composable
internal fun HeldStrip(elapsed: Long, progress: Float, dragX: Float, modifier: Modifier) {
    Row(modifier.padding(start = 20.dp, end = 72.dp),
        verticalAlignment = Alignment.CenterVertically) {
        BlinkingMic()
        Text(voiceClock(elapsed), Modifier.padding(start = 12.dp).widthIn(min = 44.dp), style = webType.bodyLarge)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val nudge = rememberInfiniteTransition(label = "nudge")
            val shift by nudge.animateFloat(0f, -6f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "shift")
            Row(Modifier.graphicsLayer {
                translationX = dragX * .5f + shift * density
                alpha = 1f - progress
            }, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.graphicsLayer { rotationZ = 180f }) { Glyph(R.drawable.ic_chevronright, size = 16, color = subtle) }
                Text("Slide to cancel", color = subtle, style = webType.bodyMedium)
            }
        }
    }
}

@Composable
private fun LockHint(progress: Float, modifier: Modifier) {
    val reach = (-progress).coerceIn(0f, 1f)
    Surface(modifier.requiredSize(40.dp, 88.dp), shape = RoundedCornerShape(20.dp), color = webPopover, shadowElevation = 3.dp) {
        Column(Modifier.padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween) {
            Glyph(R.drawable.ic_lock, "Slide up to lock", 18, if (reach > .9f) recordGreen else subtle)
            Glyph(R.drawable.ic_chevronup, size = 18, color = subtle)
        }
    }
}

/** Hands-free recording after sliding up: live waveform, discard, pause or resume, send. */
@Composable
internal fun LockedRecording(elapsed: Long, levels: SnapshotStateList<Float>, paused: Boolean,
                            discard: () -> Unit, toggle: () -> Unit, send: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp).island().padding(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp).background(colors.surfaceContainerHigh, RoundedCornerShape(22.dp))
            .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(voiceClock(elapsed), Modifier.widthIn(min = 44.dp), style = webType.bodyLarge)
            LiveWave(levels, Modifier.weight(1f).height(26.dp).padding(start = 8.dp), if (paused) subtle else colors.onSurface)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Tool(R.drawable.ic_trash2, "Discard recording", size = 22, box = 48, color = subtle, click = discard)
            if (paused) Tool(R.drawable.ic_mic, "Resume recording", size = 24, box = 48, color = recordRed, click = toggle)
            else Tool(R.drawable.ic_pause, "Pause recording", size = 24, box = 48, color = recordRed, click = toggle)
            Box(Modifier.size(52.dp).clip(CircleShape).background(recordGreen), contentAlignment = Alignment.Center) {
                Tool(R.drawable.ic_send, "Send voice message", size = 22, box = 52, color = Color.White, click = send)
            }
        }
    }
}

/** The last few seconds of loudness, scrolling in from the right like WhatsApp's recorder. */
@Composable
internal fun LiveWave(levels: SnapshotStateList<Float>, modifier: Modifier, color: Color) {
    Canvas(modifier) {
        val bar = 3.dp.toPx()
        val gap = 2.dp.toPx()
        val count = (size.width / (bar + gap)).toInt().coerceAtLeast(1)
        val shown = levels.takeLast(count)
        val start = size.width - shown.size * (bar + gap)
        shown.forEachIndexed { i, level ->
            val h = (size.height * (.12f + .88f * level)).coerceAtLeast(bar)
            drawRoundRect(color, Offset(start + i * (bar + gap), (size.height - h) / 2), Size(bar, h), CornerRadius(bar / 2))
        }
    }
}
