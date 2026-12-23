package app.bliss.mobile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File
import java.io.RandomAccessFile
import kotlinx.coroutines.delay

// The player receives only fully authenticated bytes. No public path or external player.
internal class MemorySource(private val data: ByteArray) : MediaDataSource() {
    override fun getSize() = data.size.toLong()
    override fun close() = Unit
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (position < 0 || position >= data.size) return -1
        val start = position.toInt()
        val count = minOf(size, data.size - start)
        data.copyInto(buffer, offset, start, start + count)
        return count
    }
}

@Composable
internal fun InlinePlayer(bytes: ByteArray, video: Boolean, close: () -> Unit, modifier: Modifier = Modifier,
                          once: Boolean = false, fullScreen: Boolean = false) = key(bytes) {
    val player = remember { MediaPlayer() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var ready by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var duration by remember { mutableIntStateOf(0) }
    var position by remember { mutableIntStateOf(0) }
    var ratio by remember { mutableFloatStateOf(16f / 9) }
    var released by remember { mutableStateOf(false) }
    fun pause() {
        if (playing && !released) runCatching { player.pause() }
        playing = false
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) pause()
        }
        lifecycle.addObserver(observer)
        runCatching {
            player.setDataSource(MemorySource(bytes))
            player.setOnPreparedListener {
                if (!released) {
                    duration = it.duration.coerceAtLeast(1)
                    ready = true
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        it.start()
                        playing = true
                    }
                }
            }
            player.setOnVideoSizeChangedListener { _, w, h -> if (w > 0 && h > 0) ratio = w.toFloat() / h }
            player.setOnCompletionListener { playing = false; position = duration; if (once) close() }
            player.setOnErrorListener { _, _, _ -> playing = false; failed = true; true }
            player.prepareAsync()
        }.onFailure { failed = true }
        onDispose {
            released = true
            lifecycle.removeObserver(observer)
            player.release()
        }
    }
    LaunchedEffect(playing) {
        while (playing) {
            position = player.currentPosition.coerceIn(0, duration)
            delay(250)
        }
    }
    Column(if (fullScreen) Modifier.fillMaxSize() else Modifier.widthIn(max = 260.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (video && !failed) Box(if (fullScreen) modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center) {
            AndroidView(factory = { context ->
                SurfaceView(context).apply {
                    if (once) setSecure(true)
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            if (!released) player.setDisplay(holder)
                        }
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            if (!released) { pause(); player.setDisplay(null) }
                        }
                    })
                }
            }, modifier = if (fullScreen) Modifier.aspectRatio(ratio)
                else Modifier.fillMaxWidth().heightIn(max = 280.dp).aspectRatio(ratio))
        }
        if (failed) Text("Cannot play this format on this phone.")
        else if (ready && !once) Slider(position.toFloat(), {
            position = it.toInt()
            player.seekTo(position)
        }, valueRange = 0f..duration.toFloat())
        else if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (ready && !failed && !once) {
                TextButton({
                    if (playing) pause() else {
                        if (position >= duration) player.seekTo(0)
                        player.start()
                        playing = true
                    }
                }) { Text(if (playing) "Pause" else "Play") }
                Text("${clock(position / 1000)} / ${clock(duration / 1000)}", style = MaterialTheme.typography.labelSmall)
            }
            if (!fullScreen) TextButton(close) { Text("Close") }
        }
    }
}

private fun clock(seconds: Int) = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

private class VoiceCapture(private val recorder: MediaRecorder, private val data: RandomAccessFile) {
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

@Composable
internal fun VoiceComposer(enabled: Boolean, onDraft: (ByteArray) -> Unit,
                           content: @Composable (@Composable () -> Unit) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestDraft by rememberUpdatedState(onDraft)
    var capture by remember { mutableStateOf<VoiceCapture?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var seconds by remember { mutableIntStateOf(0) }
    fun start() {
        if (!enabled || capture != null) return
        seconds = 0
        try { capture = VoiceCapture.start(context) }
        catch (_: Exception) { error = "Microphone unavailable." }
    }
    fun cancel() {
        capture?.cancel()
        capture = null
    }
    fun finish() {
        val active = capture ?: return
        capture = null
        try { latestDraft(active.finish()) }
        catch (_: Exception) { error = "Could not finish recording. Try a longer message." }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) start() else error = "Allow microphone access to record a voice message."
    }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) cancel() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); cancel() }
    }
    val recording = capture
    if (recording == null) {
        content {
            Tool(R.drawable.ic_mic, "Record voice message", enabled, 16, 36, MaterialTheme.colorScheme.onSurface) {
                if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                    start() else permission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    } else {
        BackHandler { cancel() }
        LaunchedEffect(recording) {
            while (seconds < 60) { delay(1000); seconds++ }
            finish()
        }
        RecordingBar(seconds, ::finish, ::cancel)
    }
    error?.let { message ->
        AlertDialog(onDismissRequest = { error = null }, text = { Text(message) },
            confirmButton = { TextButton({ error = null }) { Text("OK") } })
    }
}

@Composable
internal fun RecordingBar(seconds: Int, stop: () -> Unit, discard: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tool(R.drawable.ic_paperclip, "Attach file", false, 16, 36) {}
            Text("Type a message...", Modifier.weight(1f).padding(start = 12.dp),
                color = subtle.copy(alpha = .55f), maxLines = 1)
            Glyph(R.drawable.ic_sparkles, size = 16)
            Glyph(R.drawable.ic_smile, size = 16)
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ic_mic, size = 16, color = Color(0xffef4444))
            }
        }
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .4f),
            RoundedCornerShape(12.dp)).border(1.dp, edge, RoundedCornerShape(12.dp)).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Recording · ${seconds}s / 60s", Modifier.weight(1f), style = webType.bodyMedium.webLine())
            OutlinedButton(stop, enabled = seconds > 0, shape = RoundedCornerShape(6.dp),
                border = BorderStroke(1.dp, edge), contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Stop") }
            OutlinedButton(discard, shape = RoundedCornerShape(6.dp), border = BorderStroke(1.dp, edge), contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Discard") }
        }
    }
}
