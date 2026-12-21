package app.bliss.mobile

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import java.util.UUID
import java.util.concurrent.TimeUnit

internal fun validAlert(data: Map<String, String>, expected: String?, now: Long): Boolean =
    !expected.isNullOrBlank() && data["binding"] == expected && data["kind"] in setOf("message", "call") &&
        (data["expires"]?.toLongOrNull() ?: 0L) > now

internal class Alerts(private val context: Context) {
    private val prefs = context.getSharedPreferences("alerts", 0)
    private val manager = context.getSystemService(NotificationManager::class.java)!!
    companion object {
        fun configured(context: Context) = FirebaseApp.getApps(context).any { it.name == FirebaseApp.DEFAULT_APP_NAME }
        fun allowed(context: Context) = (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            context.getSystemService(NotificationManager::class.java)!!.areNotificationsEnabled()
    }

    fun matches(api: BlissApi, binding: String) = binding.isNotBlank() &&
        binding == prefs.getString("binding", null) && api.sessionTag() == prefs.getString("session", null)

    fun clear() {
        prefs.edit().clear().apply()
        manager.cancel(1)
        manager.cancel(2)
        if (configured(context)) FirebaseMessaging.getInstance().isAutoInitEnabled = false
    }

    fun toggle(api: BlissApi, enabled: Boolean) {
        if (!enabled) {
            clear()
            api.unregister()
            return
        }
        if (!configured(context) || !allowed(context)) throw MessagingError("Enable notifications in Android settings.")
        val messaging = FirebaseMessaging.getInstance()
        val token = try { Tasks.await(messaging.token, 25, TimeUnit.SECONDS) }
            catch (_: Exception) { throw MessagingError("Cannot register alerts. Check Google Play services.") }
        val binding = UUID.randomUUID().toString()
        api.register(token, binding, false)
        check(prefs.edit().putString("binding", binding).putString("session", api.sessionTag()).commit())
        messaging.isAutoInitEnabled = true
    }

    // Use a read-only cookie snapshot so token rotation cannot replace a foreground login.
    private fun session(): BlissApi? {
        if (!prefs.contains("binding")) return null
        val origin = serverOrigin(context.getSharedPreferences("connection", 0).getString("server", null) ?: return null)
        val saved = KeyStoreSession(context, origin).snapshot() ?: return null
        val api = BlissApi(origin, SessionJar(origin, object : SessionStore {
            override fun read() = saved
            override fun write(value: String) = Unit
            override fun clear() = Unit
        }))
        return api.takeIf { it.hasSession() && it.sessionTag() == prefs.getString("session", null) }
    }

    fun refresh(token: String) {
        val binding = prefs.getString("binding", null) ?: return
        session()?.register(token, binding, true)
    }

    fun show(data: Map<String, String>) {
        val now = System.currentTimeMillis() / 1000
        if (!validAlert(data, prefs.getString("binding", null), now) || session() == null) return
        val call = data["kind"] == "call"
        val id = if (call) 2 else 1
        val channel = if (call) "calls" else "messages"
        manager.createNotificationChannel(NotificationChannel(channel, if (call) "Incoming calls" else "Messages",
            if (call) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(context, id,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.alert).setContentTitle("Bliss")
            .setContentText(if (call) "Incoming call" else "New message")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(open)
        if (call) notification.setCategory(Notification.CATEGORY_CALL)
            .setTimeoutAfter((data.getValue("expires").toLong() - now).coerceAtMost(60) * 1000)
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if (validAlert(data, prefs.getString("binding", null), System.currentTimeMillis() / 1000))
            manager.notify(id, notification.build())
    }
}

class BlissMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) { runCatching { Alerts(this).refresh(token) } }
    override fun onMessageReceived(message: RemoteMessage) { runCatching { Alerts(this).show(message.data) } }
}
