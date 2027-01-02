package app.bliss.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** The ringing channel: the phone's ringtone on loop with vibration, like a normal call. */
internal const val RING_CHANNEL = "calls-ring"

internal fun ringChannel(): NotificationChannel =
    NotificationChannel(RING_CHANNEL, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
        description = "Rings for incoming Bliss calls"
        setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) ?: Settings.System.DEFAULT_RINGTONE_URI,
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        enableVibration(true)
        vibrationPattern = longArrayOf(0, 1000, 1000)
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        setBypassDnd(false)
    }

/** What the ringing screen needs; built from the server's call row, never from the push itself. */
internal data class Ringing(val id: String, val caller: String, val callee: String, val name: String,
                            val video: Boolean, val expires: Long) {
    fun info() = CallInfo(id, caller, callee, name, "", video, "ringing")
    fun put(intent: Intent): Intent = intent.putExtra("id", id).putExtra("caller", caller).putExtra("callee", callee)
        .putExtra("name", name).putExtra("video", video).putExtra("expires", expires)

    companion object {
        fun from(intent: Intent?): Ringing? {
            val id = intent?.getStringExtra("id")?.takeIf { it.matches(Regex("[0-9a-f]{64}")) } ?: return null
            return Ringing(id, intent.getStringExtra("caller").orEmpty(), intent.getStringExtra("callee").orEmpty(),
                intent.getStringExtra("name").orEmpty().ifBlank { "Bliss" }, intent.getBooleanExtra("video", false),
                intent.getLongExtra("expires", 0))
        }
    }
}

/**
 * Rings for an incoming call while Bliss is closed, like WhatsApp: a call notification with Answer and Decline
 * that plays the ringtone on loop and, on a locked or sleeping phone, opens the incoming call screen full-screen.
 * It watches the call and stops ringing as soon as the caller hangs up, someone answers, or it is declined.
 * Started from the high-priority push, which is what allows a foreground service from the background.
 */
class IncomingCallService : Service() {
    companion object {
        const val NOTIFICATION_ID = 2
        const val ACTION_DECLINE = "app.bliss.mobile.call.DECLINE"
        /** Activity actions: open the incoming call screen / answer straight away. */
        const val ACTION_SHOW = "app.bliss.mobile.call.SHOW"
        const val ACTION_ANSWER = "app.bliss.mobile.call.ANSWER"
        @Volatile var ringingId: String? = null
            private set

        internal fun start(context: Context, call: Ringing) {
            context.startForegroundService(call.put(Intent(context, IncomingCallService::class.java)))
        }

        /** Stop ringing (the call screen took over, or the call is over). */
        fun stop(context: Context) {
            if (ringingId == null) return
            runCatching { context.stopService(Intent(context, IncomingCallService::class.java)) }
        }

        internal fun notification(context: Context, call: Ringing): Notification {
            fun activity(action: String, code: Int) = PendingIntent.getActivity(context, code,
                call.put(Intent(context, MainActivity::class.java).setAction(action)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val show = activity(ACTION_SHOW, 20)
            val answer = activity(ACTION_ANSWER, 21)
            val decline = PendingIntent.getService(context, 22,
                call.put(Intent(context, IncomingCallService::class.java).setAction(ACTION_DECLINE)),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val kind = if (call.video) "Incoming video call" else "Incoming voice call"
            val builder = Notification.Builder(context, RING_CHANNEL)
                .setSmallIcon(R.drawable.alert)
                .setContentTitle(call.name)
                .setContentText(kind)
                .setCategory(Notification.CATEGORY_CALL)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setAutoCancel(false)
                .setContentIntent(show)
                .setFullScreenIntent(show, true)
            val remaining = call.expires * 1000 - System.currentTimeMillis()
            if (remaining > 0) builder.setTimeoutAfter(remaining.coerceAtMost(90_000))
            if (Build.VERSION.SDK_INT >= 31) {
                val person = Person.Builder().setName(call.name).setImportant(true)
                    .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher)).build()
                builder.setStyle(Notification.CallStyle.forIncomingCall(person, decline, answer).setIsVideo(call.video))
            } else {
                builder.addAction(Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_phoneoff), "Decline", decline).build())
                builder.addAction(Notification.Action.Builder(Icon.createWithResource(context, R.drawable.ic_phone), "Answer", answer).build())
            }
            return builder.build().apply { flags = flags or Notification.FLAG_INSISTENT } // ring until answered
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var watch: Job? = null
    private var call: Ringing? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        VoicePlayer.hush()
        if (intent?.action == ACTION_DECLINE) {
            val declined = Ringing.from(intent) ?: call
            // Silence at once; tell the server in the background.
            stopRinging()
            if (declined != null) scope.launch {
                runCatching { Alerts(applicationContext).callApi()?.signal(declined.info(), "decline") }
                stopSelf()
            } else stopSelf()
            return START_NOT_STICKY
        }
        val next = Ringing.from(intent)
        if (next == null || next.expires * 1000 <= System.currentTimeMillis()) {
            if (call == null) stopSelf()
            return START_NOT_STICKY
        }
        Alerts(this).channels()
        call = next
        ringingId = next.id
        val notification = notification(this, next)
        try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
            else startForeground(NOTIFICATION_ID, notification)
        } catch (_: Exception) {
            // Not allowed to start in the foreground (no recent push): ring with a plain notification instead.
            runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification) }
        }
        watch?.cancel()
        watch = scope.launch { watch(next) }
        return START_NOT_STICKY
    }

    /** Ring until the call stops ringing on the server, or the ring times out. */
    private suspend fun watch(ringing: Ringing) {
        val api = Alerts(applicationContext).callApi()
        while (scope.isActive && System.currentTimeMillis() < ringing.expires * 1000) {
            delay(2000)
            val status = try { api?.call(ringing.info())?.optString("status") }
            catch (e: ApiFailure) { if (e.status == 404) "gone" else null }
            catch (_: Exception) { null } // offline for a moment: keep ringing until it times out
            if (status != null && status != "ringing") break
        }
        stopRinging()
        stopSelf()
    }

    private fun stopRinging() {
        ringingId = null
        call = null
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching { getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
    }

    override fun onTimeout(startId: Int) { stopRinging(); stopSelf() }

    override fun onDestroy() {
        stopRinging()
        scope.cancel()
        super.onDestroy()
    }
}
