package app.bliss.mobile

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager

internal fun callControl(action: String?, id: String?, owner: String?, running: String?, muted: Boolean): String? {
    if (id == null || id != owner || id != running) return null
    return action?.takeIf { it == "end" || (it == "mute" && !muted) }
}

// All ownership changes and service callbacks run on the main thread.
// Only a live, accepted call can own the service. Never redial on restart.
internal class OngoingCall : Service() {
    companion object {
        private var owner: String? = null
        internal val active get() = owner != null
        private var hangUp: (() -> Unit)? = null
        private var running: String? = null

        private var silence: (() -> Unit)? = null
        private var muted = false
        private var reconnecting = false
        private var started = 0L

        fun start(context: Context, id: String, mute: () -> Unit, end: () -> Unit) {
            check(owner == null)
            owner = id
            hangUp = end
            silence = mute
            muted = false
            reconnecting = false
            started = System.currentTimeMillis()
            try {
                context.startForegroundService(Intent(context, OngoingCall::class.java).putExtra("id", id))
            } catch (e: Exception) {
                owner = null
                hangUp = null
                silence = null
                throw e
            }
        }

        fun updateMute(context: Context, id: String, value: Boolean) {
            if (owner != id || muted == value) return
            muted = value
            refresh(context, id)
        }

        fun updateConnection(context: Context, id: String, lost: Boolean) {
            if (owner != id || reconnecting == lost) return
            reconnecting = lost
            refresh(context, id)
        }

        private fun refresh(context: Context, id: String) {
            if (!active(id) || (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)) return
            val manager = context.getSystemService(NotificationManager::class.java)
            runCatching { manager?.notify(3, notification(context, id)) }
        }

        private fun control(context: Context, id: String, action: String) = PendingIntent.getService(context, 3, Intent(context, OngoingCall::class.java)
            .setAction(action).setData(android.net.Uri.fromParts("bliss", id, null)).putExtra("id", id), PendingIntent.FLAG_IMMUTABLE)

        /** The buttons of the small call window: Mute while the microphone is on, and End. */
        fun floating(context: Context, id: String, muted: Boolean) = listOfNotNull(
            Triple(R.drawable.ic_mic, "Mute", "mute").takeIf { !muted }, Triple(R.drawable.ic_phoneoff, "End call", "end")).map { (icon, label, action) ->
            RemoteAction(android.graphics.drawable.Icon.createWithResource(context, icon), label, label, control(context, id, action))
        }

        private fun notification(context: Context, id: String): Notification {
            val channel = "active-audio"
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(channel, "Ongoing calls", NotificationManager.IMPORTANCE_LOW))
            val open = PendingIntent.getActivity(context, 3, Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
            fun control(action: String) = control(context, id, action)
            val builder = Notification.Builder(context, channel).setSmallIcon(R.drawable.alert)
                .setContentTitle(if (reconnecting) "Bliss call reconnecting…" else "Bliss call in progress").setOngoing(true).setContentIntent(open)
                .setContentText(if (muted) "Microphone muted · Open Bliss to unmute" else "Microphone on")
                .setWhen(started).setUsesChronometer(true).setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_CALL).setVisibility(Notification.VISIBILITY_PRIVATE)
            if (!muted) builder.addAction(Notification.Action.Builder(null, "Mute", control("mute")).build())
            builder.addAction(Notification.Action.Builder(null, "End call", control("end")).build())
            if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            return builder.build()
        }

        fun active(id: String?) = id != null && running == id && owner == id

        fun release(context: Context, id: String) {
            if (id != owner) return
            owner = null
            hangUp = null
            silence = null
            if (running == id) {
                running = null
                context.stopService(Intent(context, OngoingCall::class.java))
            }
        }
    }

    private var serving: String? = null
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("id")
        if (intent?.action != null) {
            when (callControl(intent.action, id, owner, running, muted)) {
                "end" -> hangUp?.invoke()
                "mute" -> silence?.invoke()
            }
            if (owner == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (id == null || owner != id) {
            if (owner == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        try {
            startForeground(3, notification(this, id))
            serving = id
            running = id
        } catch (_: RuntimeException) {
            hangUp?.invoke()
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (active(serving)) hangUp?.invoke()
        stopSelf()
    }

    override fun onDestroy() {
        if (active(serving)) hangUp?.invoke()
        super.onDestroy()
    }
}
