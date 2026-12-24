package app.bliss.mobile

import android.media.MediaPlayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

private val speeds = listOf(1f, 1.5f, 2f)

/** True for recorded voice notes (ours, the web's, or older Android ones), not for shared audio files. */
internal val MediaInfo.voiceNote get() = waveform != null || name.startsWith("voice-") || name == "Voice message.m4a"

/**
 * A voice note like WhatsApp: play or pause, a waveform that fills as it plays and can be dragged
 * to seek, the length (or position while playing), and the sender's photo with a mic badge that
 * turns into a 1× / 1.5× / 2× speed pill while it plays. Shared audio files get a headphones badge.
 */
@Composable
internal fun VoiceNote(file: MediaInfo, playback: ByteArray?, enabled: Boolean, accent: Color, muted: Color,
                       play: () -> Unit, trailing: (@Composable () -> Unit)? = null, avatar: (@Composable () -> Unit)? = null) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var loading by remember { mutableStateOf(false) }
    var pendingSeek by remember { mutableStateOf<Float?>(null) }
    var speed by remember { mutableFloatStateOf(1f) }
    // Player state lives for as long as these decrypted bytes do.
    val player = remember(playback) { playback?.let { MediaPlayer() } }
    var ready by remember(playback) { mutableStateOf(false) }
    var playing by remember(playback) { mutableStateOf(false) }
    var failed by remember(playback) { mutableStateOf(false) }
    var position by remember(playback) { mutableIntStateOf(0) }
    var length by remember(playback) { mutableIntStateOf(file.duration ?: 0) }
    var started by remember(playback) { mutableStateOf(false) }

    fun applySpeed(p: MediaPlayer) {
        // Setting params on a paused player starts it on some versions: only touch it while playing.
        runCatching { p.playbackParams = p.playbackParams.setSpeed(speed) }
    }
    fun resume(p: MediaPlayer) {
        if (position >= length - 50) { p.seekTo(0); position = 0 }
        p.start(); applySpeed(p)
        playing = true; started = true
    }
    fun pause(p: MediaPlayer) {
        runCatching { p.pause() }
        playing = false
    }
    if (player != null && playback != null) DisposableEffect(player) {
        loading = false
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE && playing) pause(player) }
        lifecycle.addObserver(observer)
        var released = false
        runCatching {
            player.setDataSource(MemorySource(playback))
            player.setOnPreparedListener {
                if (released) return@setOnPreparedListener
                length = it.duration.takeIf { d -> d > 0 } ?: length.coerceAtLeast(1)
                ready = true
                pendingSeek?.let { f -> position = (f * length).toInt(); it.seekTo(position) }
                pendingSeek = null
                if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) resume(it)
            }
            player.setOnCompletionListener { playing = false; position = 0 }
            player.setOnErrorListener { _, _, _ -> playing = false; failed = true; true }
            player.prepareAsync()
        }.onFailure { failed = true }
        onDispose {
            released = true
            lifecycle.removeObserver(observer)
            player.release()
        }
    }
    if (player != null) LaunchedEffect(player, playing) {
        while (playing) {
            position = runCatching { player.currentPosition }.getOrDefault(position).coerceIn(0, length.coerceAtLeast(1))
            delay(80)
        }
    }
    LaunchedEffect(loading) { if (loading) { delay(20_000); loading = false } }

    fun toggle() {
        val p = player
        when {
            p == null -> { loading = true; play() }
            !ready || failed -> Unit
            playing -> pause(p)
            else -> resume(p)
        }
    }
    fun seek(fraction: Float) {
        val f = fraction.coerceIn(0f, 1f)
        val p = player
        if (p == null || !ready) { pendingSeek = f; if (p == null && !loading) { loading = true; play() }; return }
        position = (f * length).toInt()
        p.seekTo(position)
    }

    val voice = file.voiceNote
    val bars = remember(file.waveform, file.name, file.size) {
        waveformBars(file.waveform).ifEmpty {
            // A stable pseudo-waveform for notes sent without one.
            val seed = (file.name.hashCode() * 31 + file.size).toLong()
            List(40) { i -> 0.25f + (((seed shr (i % 24)) xor (i * 2654435761L)) and 0xff).toFloat() / 255f * 0.75f }
        }
    }
    val progress = if (length > 0) (position.toFloat() / length).coerceIn(0f, 1f) else 0f
    val label = when {
        failed -> "Cannot play on this phone"
        started || position > 0 -> voiceClock(position.toLong())
        length > 0 -> voiceClock(length.toLong())
        else -> android.text.format.Formatter.formatShortFileSize(LocalContext.current, file.size.toLong())
    }
    Column(Modifier.widthIn(min = 240.dp, max = 290.dp)) {
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(enabled = enabled, onClickLabel = if (playing) "Pause" else "Play voice message") { toggle() },
            contentAlignment = Alignment.Center) {
            when {
                loading && player == null || player != null && !ready && !failed ->
                    CircularProgressIndicator(Modifier.size(22.dp), color = accent, strokeWidth = 2.dp)
                playing -> PauseGlyph(muted.copy(alpha = 1f))
                else -> Icon(Icons.Filled.PlayArrow, "Play voice message", tint = muted.copy(alpha = 1f), modifier = Modifier.size(34.dp))
            }
        }
        Column(Modifier.weight(1f).padding(start = 2.dp, end = 8.dp)) {
            Canvas(Modifier.fillMaxWidth().height(30.dp).semantics { contentDescription = "Seek voice message" }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { seek(it.x / size.width) }
                }
                .pointerInput(enabled, ready) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures { change, _ -> seek(change.position.x / size.width) }
                }) {
                val step = size.width / bars.size
                val bar = (step * .55f).coerceAtLeast(2f)
                bars.forEachIndexed { i, h ->
                    val height = (size.height * .8f * h).coerceAtLeast(bar)
                    val done = (i + .5f) / bars.size <= progress && started
                    drawRoundRect(if (done) accent else muted.copy(alpha = .55f), Offset(i * step + (step - bar) / 2, (size.height - height) / 2),
                        Size(bar, height), CornerRadius(bar / 2))
                }
                val dot = 6.dp.toPx()
                drawCircle(accent, dot, Offset((progress * size.width).coerceIn(dot, size.width - dot), size.height / 2))
            }
        }
        Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
            if (started && player != null) Box(Modifier.clip(RoundedCornerShape(12.dp)).background(muted.copy(alpha = .25f))
                .clickable(onClickLabel = "Playback speed") {
                    speed = speeds[(speeds.indexOf(speed) + 1) % speeds.size]
                    if (playing) applySpeed(player)
                }.padding(horizontal = 9.dp, vertical = 4.dp)) {
                Text(if (speed == 1f) "1×" else if (speed == 1.5f) "1.5×" else "2×", fontSize = 13.sp, color = muted.copy(alpha = 1f))
            } else {
                if (voice && avatar != null) avatar()
                else Box(Modifier.size(44.dp).clip(CircleShape).background(Color(0xfff96533)), contentAlignment = Alignment.Center) {
                    Glyph(if (voice) R.drawable.ic_mic else R.drawable.ic_headphones, size = 20, color = Color.White)
                }
                if (voice && avatar != null) Box(Modifier.align(Alignment.BottomStart).size(18.dp), contentAlignment = Alignment.Center) {
                    Glyph(R.drawable.ic_mic, size = 15, color = accent)
                }
            }
        }
    }
    Row(Modifier.fillMaxWidth().offset(y = (-4).dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(start = 42.dp), color = muted, style = webType.labelSmall)
        trailing?.invoke()
    }
    }
}

@Composable
private fun PauseGlyph(color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val w = size.width * .28f
        drawRoundRect(color, Offset(size.width * .14f, size.height * .1f), Size(w, size.height * .8f), CornerRadius(w / 3))
        drawRoundRect(color, Offset(size.width * .58f, size.height * .1f), Size(w, size.height * .8f), CornerRadius(w / 3))
    }
}

/**
 * A GIF that plays once, muted, each time its bubble comes on screen. The list only composes visible
 * rows, so scrolling away releases the player and scrolling back plays it again. When it ends it
 * rests on the last frame with a GIF badge; tapping the badge plays it once more. It pauses with the app.
 */
@Composable
internal fun GifLoop(bytes: ByteArray, modifier: Modifier = Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Our own copy: the shared cache may wipe its bytes when it evicts them.
    val data = remember(bytes) { bytes.copyOf() }
    val player = remember(data) { MediaPlayer() }
    var shown by remember(data) { mutableStateOf(false) }
    var released by remember(data) { mutableStateOf(false) }
    var finished by remember(data) { mutableStateOf(false) }
    DisposableEffect(player, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (released) return@LifecycleEventObserver
            if (event == Lifecycle.Event.ON_PAUSE) runCatching { if (player.isPlaying) player.pause() }
            if (event == Lifecycle.Event.ON_RESUME && shown && !finished) runCatching { player.start() }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            released = true
            player.release()
            data.fill(0)
        }
    }
    androidx.compose.ui.viewinterop.AndroidView({ context ->
        android.view.TextureView(context).apply {
            surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {
                    if (released) return
                    runCatching {
                        player.setDataSource(MemorySource(data))
                        player.setSurface(android.view.Surface(texture))
                        player.isLooping = false
                        player.setOnCompletionListener { finished = true }
                        player.setVolume(0f, 0f)
                        player.setOnInfoListener { _, what, _ ->
                            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) shown = true
                            false
                        }
                        player.setOnPreparedListener {
                            if (!released && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) it.start()
                        }
                        player.prepareAsync()
                    }
                }
                override fun onSurfaceTextureSizeChanged(texture: android.graphics.SurfaceTexture, width: Int, height: Int) = Unit
                override fun onSurfaceTextureDestroyed(texture: android.graphics.SurfaceTexture): Boolean {
                    if (!released) runCatching { player.setSurface(null) }
                    return true
                }
                override fun onSurfaceTextureUpdated(texture: android.graphics.SurfaceTexture) = Unit
            }
        }
    }, modifier.graphicsLayer { alpha = if (shown) 1f else 0f })
    if (finished) Box(modifier, contentAlignment = Alignment.Center) {
        Text("GIF", Modifier.clip(CircleShape).background(Color.Black.copy(alpha = .6f))
            .clickable(onClickLabel = "Play GIF") {
                if (!released) runCatching { player.seekTo(0); player.start(); finished = false }
            }.padding(horizontal = 14.dp, vertical = 9.dp), color = Color.White, fontSize = 15.sp)
    }
}
