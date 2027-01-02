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
import androidx.compose.ui.draw.clip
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

/** One video or voice clip being played, for whatever controls a screen puts around it. */
internal class Playing(private val player: MediaPlayer, private val resumed: () -> Boolean) {
    var ready by mutableStateOf(false)
    var on by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var duration by mutableIntStateOf(0)
    var position by mutableIntStateOf(0)
    var ratio by mutableFloatStateOf(16f / 9)
    var released = false

    fun pause() {
        if (on && !released) runCatching { player.pause() }
        on = false
    }
    fun play() {
        if (released || !ready || !resumed()) return
        VoicePlayer.hush()
        runCatching {
            if (position >= duration) { player.seekTo(0); position = 0 }
            player.start()
            on = true
        }
    }
    fun toggle() = if (on) pause() else play()
    fun seek(to: Int) {
        if (released || !ready) return
        position = to.coerceIn(0, duration)
        runCatching { player.seekTo(position) }
    }
    fun show(surface: Surface?) { if (!released) { if (surface == null) pause(); player.setSurface(surface) } }
    fun clock() { if (!released) position = player.currentPosition.coerceIn(0, duration) }
}

/** Starts playing as soon as it can; stops with the page. */
@Composable
internal fun rememberPlaying(bytes: ByteArray, ended: () -> Unit = {}): Playing {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val player = remember(bytes) { MediaPlayer() }
    val playing = remember(bytes) { Playing(player) { lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) } }
    val onEnd by rememberUpdatedState(ended)
    DisposableEffect(lifecycle, bytes) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) playing.pause() }
        lifecycle.addObserver(observer)
        runCatching {
            player.setDataSource(MemorySource(bytes))
            player.setOnPreparedListener {
                if (!playing.released) {
                    playing.duration = it.duration.coerceAtLeast(1)
                    playing.ready = true
                    playing.play()
                }
            }
            player.setOnVideoSizeChangedListener { _, w, h -> if (w > 0 && h > 0) playing.ratio = w.toFloat() / h }
            player.setOnCompletionListener { playing.on = false; playing.position = playing.duration; onEnd() }
            player.setOnErrorListener { _, _, _ -> playing.on = false; playing.failed = true; true }
            player.prepareAsync()
        }.onFailure { playing.failed = true }
        onDispose {
            playing.released = true
            lifecycle.removeObserver(observer)
            player.release()
        }
    }
    LaunchedEffect(playing.on) { while (playing.on) { playing.clock(); delay(if (playing.duration < 20_000) 60 else 250) } }
    return playing
}

@Composable
internal fun Picture(playing: Playing, modifier: Modifier, /** With every new picture. */ seen: (TextureView) -> Unit = {}) = AndroidView(factory = { context ->
    // Drawn inside the page. A SurfaceView sits behind the window and kept its first, wide size when the
    // video turned out tall: squashed, with the chat showing through. View-once windows are secure themselves.
    TextureView(context).apply {
        val view = this
        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            private var surface: Surface? = null
            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                surface = Surface(texture)
                playing.show(surface)
            }
            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                playing.show(null)
                surface?.release()
                surface = null
                return true
            }
            override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
            override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = seen(view)
        }
    }
}, modifier = modifier)

@Composable
internal fun InlinePlayer(bytes: ByteArray, video: Boolean, close: () -> Unit, modifier: Modifier = Modifier,
                          once: Boolean = false, fullScreen: Boolean = false, held: Boolean = false) = key(bytes) {
    val playing = rememberPlaying(bytes) { if (once) close() }
    // Held with a finger: stands still, and goes on from there if it was playing.
    var resume by remember { mutableStateOf(false) }
    LaunchedEffect(held) {
        if (held && playing.on) { resume = true; playing.pause() }
        else if (!held && resume) { resume = false; playing.play() }
    }
    Column(if (fullScreen) Modifier.fillMaxSize() else Modifier.widthIn(max = 260.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        if (video && !playing.failed) Box(if (fullScreen) modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center) {
            Picture(playing, if (fullScreen) Modifier.aspectRatio(playing.ratio)
                // A tall video is narrower, never squashed to the full width.
                else Modifier.heightIn(max = 280.dp).aspectRatio(playing.ratio, matchHeightConstraintsFirst = playing.ratio < 1f))
        }
        if (playing.failed) Text("Cannot play this format on this phone.")
        else if (playing.ready && !once) SeekBar(playing.position, playing.duration, playing::seek)
        else if (!playing.ready) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp), color = Look.lime2,
            trackColor = LocalContentColor.current.copy(alpha = .22f))
        Row(Modifier.fillMaxWidth().padding(horizontal = if (fullScreen) 8.dp else 0.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (playing.ready && !playing.failed && !once) {
                Tool(if (playing.on) R.drawable.ic_pause else R.drawable.ic_play, if (playing.on) "Pause" else "Play", size = 18, box = 44,
                    color = LocalContentColor.current, click = playing::toggle)
                Text("${clock(playing.position / 1000)} / ${clock(playing.duration / 1000)}", style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.weight(1f))
            if (!fullScreen) Tool(R.drawable.ic_x, "Close player", size = 18, box = 44, color = LocalContentColor.current, click = close)
        }
    }
}

/** A video's controls as one floating piece: play, where it is, how long it is. */
@Composable
internal fun PlayerIsland(on: Boolean, position: Int, duration: Int, toggle: () -> Unit, seek: (Int) -> Unit, modifier: Modifier = Modifier) =
    Row(modifier.fillMaxWidth().island().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Look.limeBrush)
            .clickable(role = Role.Button, onClick = toggle), contentAlignment = Alignment.Center) {
            Glyph(if (on) R.drawable.ic_pause else R.drawable.ic_play, if (on) "Pause" else "Play", 20, Look.limeInk)
        }
        Text(clock(position / 1000), Modifier.padding(start = 12.dp), style = webType.labelLarge.webLine())
        Box(Modifier.weight(1f)) { CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) { SeekBar(position, duration, seek) } }
        Text(clock(duration / 1000), Modifier.padding(end = 10.dp), style = webType.labelLarge.webLine(), color = subtle)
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
