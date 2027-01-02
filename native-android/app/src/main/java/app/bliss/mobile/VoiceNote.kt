package app.bliss.mobile

import android.media.MediaPlayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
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

/** True for recorded voice notes (ours, the web's, or older Android ones), not for shared audio files. */
internal val MediaInfo.voiceNote get() = waveform != null || name.startsWith("voice-") || name == "Voice message.m4a"

/**
 * A voice note: one round button, a waveform that fills as it plays and can be dragged to seek, and the length
 * (or the position while playing) on the line it shares with [trailing], the message's time. Once started, a small
 * 1× / 1.5× / 2× pill joins that line. Shared audio files look the same, with their name on top. The sound itself belongs to
 * [VoicePlayer], so it goes on when this leaves the screen; [play] fetches the sound of message [id] for it.
 */
@Composable
internal fun VoiceNote(file: MediaInfo, id: String, enabled: Boolean, accent: Color, muted: Color,
                       play: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    val started = VoicePlayer.now?.id == id
    if (started) VoiceTicks()
    val loading = VoicePlayer.loading == id || started && !VoicePlayer.ready && !VoicePlayer.failed
    val playing = started && VoicePlayer.on
    val failed = started && VoicePlayer.failed
    val length = if (started) VoicePlayer.length else file.duration ?: 0
    val position = if (started) VoicePlayer.position else 0

    fun toggle() { if (started) VoicePlayer.toggle() else if (!loading) { VoicePlayer.wanted = null; play() } }
    fun seek(fraction: Float) {
        if (started && VoicePlayer.ready) return VoicePlayer.seek(fraction)
        VoicePlayer.wanted = fraction.coerceIn(0f, 1f)
        if (!started && !loading) play()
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
        started -> voiceClock(position.toLong())
        length > 0 -> voiceClock(length.toLong())
        else -> android.text.format.Formatter.formatShortFileSize(LocalContext.current, file.size.toLong())
    }
    Row(Modifier.width(CARD_WIDTH), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CardRound(if (playing) "Pause" else if (voice) "Play voice message" else "Play audio", enabled, strong = true, { toggle() }) { ink ->
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), color = ink, strokeWidth = 2.dp)
            else Glyph(if (playing) R.drawable.ic_pause else R.drawable.ic_play, size = 18, color = ink)
        }
        Column(Modifier.weight(1f)) {
            if (!voice) Text(file.name, style = webType.bodyLarge.webLine(), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            // A shared song has no waveform of its own: its bar for seeking appears once it plays.
            if (voice || started) Canvas(Modifier.fillMaxWidth().height(30.dp).semantics { contentDescription = "Seek voice message" }
                .pointerInput(enabled, started) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { seek(it.x / size.width) }
                }
                .pointerInput(enabled, started) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures { change, _ -> seek(change.position.x / size.width) }
                }) {
                val step = size.width / bars.size
                val bar = (step * .6f).coerceAtLeast(2f)
                bars.forEachIndexed { i, h ->
                    val height = (size.height * .9f * h).coerceAtLeast(bar)
                    val done = (i + .5f) / bars.size <= progress && started
                    drawRoundRect(if (done) accent else muted.copy(alpha = .45f), Offset(i * step + (step - bar) / 2, (size.height - height) / 2),
                        Size(bar, height), CornerRadius(bar / 2))
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = muted, style = webType.bodySmall.webLine(), maxLines = 1)
                if (started) SpeedPill(Modifier.padding(start = 8.dp), muted)
                Spacer(Modifier.weight(1f))
                trailing?.invoke()
            }
        }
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
