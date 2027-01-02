package app.bliss.mobile

import android.app.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** A voice message or sound file being played. Without a [chat] it is one not sent yet: that stops with its page. */
internal class Tune(val id: String, val chat: String, val from: String, val what: String, val length: Int = 0)

private val speeds = listOf(1f, 1.5f, 2f)
internal fun speedLabel(speed: Float) = when (speed) { 1f -> "1×"; 1.5f -> "1.5×"; else -> "2×" }

/**
 * Plays one voice message at a time, for the whole app: it goes on when its bubble scrolls away, when you leave the chat
 * or Bliss, and with the screen off ([VoiceService] keeps the app running). Everything here is on the main thread.
 */
internal object VoicePlayer {
    var now by mutableStateOf<Tune?>(null)
        private set
    /** The message whose sound is on its way. */
    var loading by mutableStateOf<String?>(null)
    /** Where to begin, from 0 to 1, if the waveform was touched before the sound was there. */
    var wanted: Float? = null
    var ready by mutableStateOf(false)
        private set
    var on by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var position by mutableIntStateOf(0)
        private set
    var length by mutableIntStateOf(0)
        private set
    var speed by mutableFloatStateOf(1f)
        private set

    private var player: MediaPlayer? = null
    private var sound: ByteArray? = null
    private var app: Context? = null
    private var focus: AudioFocusRequest? = null
    /** Interrupted by something short, a call for example: goes on by itself afterwards. */
    private var interrupted = false

    /** Takes over [bytes]: they are wiped when this is over. */
    fun begin(context: Context, tune: Tune, bytes: ByteArray) {
        val at = wanted
        stop()
        val next = MediaPlayer()
        app = context.applicationContext
        player = next
        sound = bytes
        now = tune
        length = tune.length
        runCatching {
            next.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            // The processor stays awake while it plays, also with the screen off.
            next.setWakeMode(app, PowerManager.PARTIAL_WAKE_LOCK)
            next.setDataSource(MemorySource(bytes))
            next.setOnPreparedListener {
                if (player !== next) return@setOnPreparedListener
                length = next.duration.takeIf { d -> d > 0 } ?: length.coerceAtLeast(1)
                ready = true
                if (at != null) seek(at)
                play()
            }
            next.setOnCompletionListener { if (player === next) stop() }
            next.setOnErrorListener { _, _, _ -> if (player === next) { pause(); failed = true }; true }
            next.prepareAsync()
        }.onFailure { failed = true }
    }

    fun play() {
        val p = player ?: return
        val context = app ?: return
        if (!ready || failed || on || !listen(context)) return
        runCatching {
            p.start()
            // Only while playing: on some versions it starts a paused player.
            runCatching { p.playbackParams = p.playbackParams.setSpeed(speed) }
            on = true
            interrupted = false
            if (now?.chat?.isNotEmpty() == true) VoiceService.keep(context)
        }.onFailure { Log.w("BlissVoice", "can't play: ${it.message}"); failed = true }
    }

    /** Asks other apps to be quiet. Never during a call: the call would take it for its end. */
    private fun listen(context: Context): Boolean {
        if (OngoingCall.active || focus != null) return true
        val audio = context.getSystemService(AudioManager::class.java) ?: return true
        val ask = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_GAIN -> if (interrupted) play()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (on) { halt(); interrupted = true }
                    AudioManager.AUDIOFOCUS_LOSS -> pause()
                }
            }, Handler(Looper.getMainLooper())).build()
        if (audio.requestAudioFocus(ask) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        focus = ask
        return true
    }

    private fun halt() {
        tick()
        runCatching { player?.pause() }
        on = false
        VoiceService.update()
    }

    fun pause() {
        interrupted = false
        if (on) halt()
        release()
    }

    private fun release() {
        focus?.let { app?.getSystemService(AudioManager::class.java)?.abandonAudioFocusRequest(it) }
        focus = null
    }

    fun toggle() = if (on) pause() else play()

    /** Something else needs the ear or the microphone. From any thread. */
    fun hush() {
        if (!on) return
        if (Looper.myLooper() == Looper.getMainLooper()) pause() else Handler(Looper.getMainLooper()).post { pause() }
    }

    /** To [part] of the whole, from 0 to 1. */
    fun seek(part: Float) {
        val p = player ?: return
        if (!ready || failed) return
        position = (part.coerceIn(0f, 1f) * length).toInt()
        runCatching { p.seekTo(position) }
        VoiceService.update()
    }

    fun faster() {
        speed = speeds[(speeds.indexOf(speed) + 1) % speeds.size]
        if (on) runCatching { player?.let { it.playbackParams = it.playbackParams.setSpeed(speed) } }
        VoiceService.update()
    }

    fun tick() {
        if (on) position = runCatching { player?.currentPosition }.getOrNull()?.coerceIn(0, length.coerceAtLeast(1)) ?: position
    }

    fun stop() {
        release()
        interrupted = false
        player?.release()
        player = null
        sound?.fill(0)
        sound = null
        now = null
        loading = null
        wanted = null
        ready = false; on = false; failed = false
        position = 0; length = 0
        VoiceService.update()
    }

    /** For the pictures in the tests. */
    internal fun pose(tune: Tune?, at: Int = 0, playing: Boolean = true) {
        now = tune; length = tune?.length ?: 0; position = at; ready = tune != null; on = tune != null && playing
    }
}

/** Keeps the position up to date while something on screen shows it. */
@Composable
internal fun VoiceTicks() = LaunchedEffect(VoicePlayer.on) { while (VoicePlayer.on) { VoicePlayer.tick(); delay(80) } }

internal fun tuneLine(tune: Tune, position: Int, length: Int, failed: Boolean) =
    if (failed) "Cannot play on this phone" else "${tune.what} · ${voiceClock(position.toLong())} / ${voiceClock(length.toLong())}"

/** In a chat the bar stands in for a bubble that is out of sight, or in another chat. [inView] is null until the list is laid out. */
internal fun barInChat(tune: Tune?, chat: String, inView: Boolean?) = tune != null && tune.chat.isNotEmpty() && (tune.chat != chat || inView == false)

/** What is playing, above the chats: pause, speed and close, and a tap leads to the message. */
@Composable
internal fun NowPlaying(modifier: Modifier = Modifier, open: () -> Unit) {
    val tune = VoicePlayer.now?.takeIf { it.chat.isNotEmpty() } ?: return
    VoiceTicks()
    val lime = Look.lime2
    val shape = RoundedCornerShape(26.dp)
    Row(modifier.riseIn().fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).island(shape).clip(shape)
        .drawWithContent {
            drawContent()
            val part = if (VoicePlayer.length > 0) VoicePlayer.position.toFloat() / VoicePlayer.length else 0f
            val high = 2.5.dp.toPx()
            drawRect(lime, Offset(0f, size.height - high), Size(size.width * part.coerceIn(0f, 1f), high))
        }
        .clickable(onClickLabel = "Show the message", onClick = open).height(54.dp).padding(start = 7.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(Look.limeBrush).clickable(role = Role.Button) { VoicePlayer.toggle() }, contentAlignment = Alignment.Center) {
            Glyph(if (VoicePlayer.on) R.drawable.ic_pause else R.drawable.ic_play, if (VoicePlayer.on) "Pause" else "Play", 17, Look.limeInk)
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(tune.from, style = webType.bodyMedium.webLine(), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(tuneLine(tune, VoicePlayer.position, VoicePlayer.length, VoicePlayer.failed), style = webType.bodySmall.webLine(), color = subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        SpeedPill()
        Tool(R.drawable.ic_x, "Stop playing", true, 17, 42, MaterialTheme.colorScheme.onSurface) { VoicePlayer.stop() }
    }
}

@Composable
internal fun SpeedPill(modifier: Modifier = Modifier, color: androidx.compose.ui.graphics.Color = subtle) =
    Box(modifier.clip(CircleShape).background(color.copy(alpha = .2f)).clickable(onClickLabel = "Playback speed") { VoicePlayer.faster() }.padding(horizontal = 10.dp, vertical = 3.dp)) {
        Text(speedLabel(VoicePlayer.speed), style = webType.labelMedium.webLine(), color = color)
    }

/**
 * Keeps Bliss running while a voice message plays in the background, with pause and stop in the notification, on the lock
 * screen and on headphones. It names nobody: those places are open to anyone holding the phone.
 */
internal class VoiceService : Service() {
    companion object {
        private const val ID = 5
        /** A paused message doesn't hold on to the phone for ever. It can still be resumed in the app. */
        private const val PAUSED_MS = 5 * 60_000L
        private var running: VoiceService? = null

        fun keep(context: Context) {
            if (running != null) return update()
            // Refused when Bliss is not on screen: then it plays on for as long as Android lets it.
            runCatching { context.startForegroundService(Intent(context, VoiceService::class.java)) }
                .onFailure { Log.w("BlissVoice", "not kept running: ${it.message}") }
        }

        fun update() { running?.show() }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val givingUp = Runnable { finish() }
    private var session: MediaSession? = null
    /** Headphones pulled out: nobody else should hear it. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) VoicePlayer.pause() }
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        session = MediaSession(this, "bliss-voice").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = VoicePlayer.play()
                override fun onPause() = VoicePlayer.pause()
                override fun onStop() = VoicePlayer.stop()
                override fun onSeekTo(pos: Long) { if (VoicePlayer.length > 0) VoicePlayer.seek(pos.toFloat() / VoicePlayer.length) }
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) { "toggle" -> VoicePlayer.toggle(); "stop" -> VoicePlayer.stop() }
        // Always first: Android ends an app that was given this start and doesn't show itself.
        try { startForeground(ID, notification()) } catch (e: RuntimeException) {
            Log.w("BlissVoice", "no notification: ${e.message}")
            stopSelf()
            return START_NOT_STICKY
        }
        running = this
        show()
        return START_NOT_STICKY
    }

    private fun show() {
        handler.removeCallbacks(givingUp)
        if (VoicePlayer.now == null) return finish()
        if (!VoicePlayer.on) handler.postDelayed(givingUp, PAUSED_MS)
        session?.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Voice message").putString(MediaMetadata.METADATA_KEY_ARTIST, "Bliss")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, VoicePlayer.length.toLong()).build())
        VoicePlayer.tick()
        session?.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO)
            .setState(if (VoicePlayer.on) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, VoicePlayer.position.toLong(), VoicePlayer.speed).build())
        // Without permission to notify there is none to change; the message plays all the same.
        runCatching { getSystemService(NotificationManager::class.java)?.notify(ID, notification()) }
    }

    private fun notification(): Notification {
        val channel = "voice-playing"
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(NotificationChannel(channel, "Playing voice messages", NotificationManager.IMPORTANCE_LOW))
        fun button(icon: Int, label: String, action: String) = Notification.Action.Builder(Icon.createWithResource(this, icon), label,
            PendingIntent.getService(this, ID, Intent(this, VoiceService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)).build()
        val open = PendingIntent.getActivity(this, ID, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(this, channel).setSmallIcon(R.drawable.alert).setContentTitle("Voice message").setContentText("Bliss")
            .setContentIntent(open).setOngoing(VoicePlayer.on).setOnlyAlertOnce(true).setShowWhen(false).setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(if (VoicePlayer.on) button(R.drawable.ic_pause, "Pause", "toggle") else button(R.drawable.ic_play, "Play", "toggle"))
            .addAction(button(R.drawable.ic_x, "Stop", "stop"))
            .setStyle(Notification.MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0, 1))
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return builder.build()
    }

    private fun finish() {
        if (running === this) running = null
        handler.removeCallbacks(givingUp)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** Swiped away from the recent apps: that means quiet. */
    override fun onTaskRemoved(rootIntent: Intent?) = VoicePlayer.stop()

    override fun onDestroy() {
        if (running === this) running = null
        handler.removeCallbacks(givingUp)
        runCatching { unregisterReceiver(unplugged) }
        session?.release()
        session = null
        super.onDestroy()
    }
}
