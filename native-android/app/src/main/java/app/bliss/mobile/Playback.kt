package app.bliss.mobile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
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
                          once: Boolean = false, fullScreen: Boolean = false, held: Boolean = false) = key(bytes) {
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
    // Held with a finger: stands still, and goes on from there if it was playing.
    var resume by remember { mutableStateOf(false) }
    LaunchedEffect(held) {
        if (held && playing) { resume = true; pause() }
        else if (!held && resume) {
            resume = false
            if (!released && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) runCatching { player.start(); playing = true }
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
                // Drawn inside the page. A SurfaceView sits behind the window and kept its first, wide size when the
                // video turned out tall: squashed, with the chat showing through. View-once windows are secure themselves.
                TextureView(context).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        private var surface: Surface? = null
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            surface = Surface(texture)
                            if (!released) player.setSurface(surface)
                        }
                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                            if (!released) { pause(); player.setSurface(null) }
                            surface?.release()
                            surface = null
                            return true
                        }
                        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                    }
                }
            }, modifier = if (fullScreen) Modifier.aspectRatio(ratio)
                // A tall video is narrower, never squashed to the full width.
                else Modifier.heightIn(max = 280.dp).aspectRatio(ratio, matchHeightConstraintsFirst = ratio < 1f))
        }
        if (failed) Text("Cannot play this format on this phone.")
        else if (ready && !once) SeekBar(position, duration) {
            position = it
            player.seekTo(position)
        }
        else if (!ready) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp), color = Look.lime2,
            trackColor = LocalContentColor.current.copy(alpha = .22f))
        Row(Modifier.fillMaxWidth().padding(horizontal = if (fullScreen) 8.dp else 0.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ready && !failed && !once) {
                Tool(if (playing) R.drawable.ic_pause else R.drawable.ic_play, if (playing) "Pause" else "Play", size = 18, box = 44,
                    color = LocalContentColor.current) {
                    if (playing) pause() else {
                        if (position >= duration) player.seekTo(0)
                        player.start()
                        playing = true
                    }
                }
                Text("${clock(position / 1000)} / ${clock(duration / 1000)}", style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.weight(1f))
            if (!fullScreen) Tool(R.drawable.ic_x, "Close player", size = 18, box = 44, color = LocalContentColor.current, click = close)
        }
    }
}

/** A thin lime line with a round handle; readable on the dark viewer and on light bubbles alike. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SeekBar(position: Int, duration: Int, seek: (Int) -> Unit) {
    val rest = LocalContentColor.current.copy(alpha = .22f)
    val done = (position.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f)
    Slider(position.toFloat().coerceIn(0f, duration.toFloat()), { seek(it.toInt()) }, Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(36.dp),
        valueRange = 0f..duration.toFloat(),
        thumb = { Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(14.dp).background(Look.lime1, androidx.compose.foundation.shape.CircleShape)) } },
        track = {
            Box(Modifier.fillMaxWidth().height(4.dp).background(rest, androidx.compose.foundation.shape.CircleShape)) {
                Box(Modifier.fillMaxWidth(done).fillMaxHeight().background(Look.lime1, androidx.compose.foundation.shape.CircleShape))
            }
        })
}

private fun clock(seconds: Int) = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
