package app.bliss.mobile

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build

// All ownership changes and service callbacks run on the main thread.
// Only a live, accepted call can own the service. Never redial on restart.
internal class OngoingCall : Service() {
    companion object {
        private var owner: String? = null
        private var hangUp: (() -> Unit)? = null
        private var running: String? = null

        fun start(context: Context, id: String, end: () -> Unit) {
            check(owner == null)
            owner = id
            hangUp = end
            try {
                context.startForegroundService(Intent(context, OngoingCall::class.java).putExtra("id", id))
            } catch (e: Exception) {
                owner = null
                hangUp = null
                throw e
            }
        }

        fun active(id: String?) = id != null && running == id && owner == id

        fun release(context: Context, id: String) {
            if (id != owner) return
            owner = null
            hangUp = null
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
        if (intent?.action == "end") {
            if (active(id)) hangUp?.invoke()
            if (owner == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (id == null || owner != id) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        val channel = "active-audio"
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(channel, "Ongoing calls", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_IMMUTABLE)
        val end = PendingIntent.getService(this, 3, Intent(this, OngoingCall::class.java)
            .setAction("end").setData(android.net.Uri.fromParts("bliss", id, null)).putExtra("id", id),
            PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(this, channel).setSmallIcon(R.drawable.alert)
            .setContentTitle("Bliss call in progress").setOngoing(true).setContentIntent(open)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, "End call", end).build())
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        try {
            startForeground(3, builder.build())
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
