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

/** The server has a newer Bliss ([AppUpdater.told]). Like any push it only counts for the account this phone registered. */
internal fun updatePush(data: Map<String, String>, expected: String?, now: Long): Boolean =
    data["kind"] == "update" && validAlert(data + ("kind" to "message"), expected, now)

internal class Alerts(private val context: Context) {
    private val prefs = context.getSharedPreferences("alerts", 0)
    private val choice = context.getSharedPreferences("alerts-choice", 0)
    private val manager = context.getSystemService(NotificationManager::class.java)!!
    companion object {
        @Volatile var ringing = false
        fun configured(context: Context) = FirebaseApp.getApps(context).any { it.name == FirebaseApp.DEFAULT_APP_NAME }
        fun allowed(context: Context) = (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            context.getSystemService(NotificationManager::class.java)!!.areNotificationsEnabled()
    }

    /** N58: whether alerts are registered for the account [api] is signed in as. */
    fun boundTo(api: BlissApi) = prefs.getString("binding", null)?.let { matches(api, it) } == true

    fun matches(api: BlissApi, binding: String) = binding.isNotBlank() &&
        binding == prefs.getString("binding", null) && api.sessionTag() == prefs.getString("session", null)

    fun clear(signOut: Boolean = true) {
        MessageAlerts(context).clear(signOut)
        AlertRefreshJob.cancel(context)
        manager.cancel(1)
        manager.cancel(2)
        manager.cancel(4)
        manager.cancel(5)
        if (configured(context)) FirebaseMessaging.getInstance().isAutoInitEnabled = false
    }

    /** Alerts are on by default, like WhatsApp: once Firebase works and Android allows notifications, unless switched off. */
    fun autoEnable(api: BlissApi) {
        if (choice.getBoolean("off", false) || boundTo(api) || !configured(context) || !allowed(context)) return
        runCatching { toggle(api, true) }
    }

    /** The person's own choice from Settings, kept apart from the binding that sign-out clears. */
    fun choose(enabled: Boolean) { choice.edit().putBoolean("off", !enabled).apply() }

    fun toggle(api: BlissApi, enabled: Boolean) {
        if (!enabled) {
            clear(signOut = false)
            api.unregister()
            return
        }
        if (!configured(context) || !allowed(context)) throw MessagingError("Enable notifications in Android settings.")
        val messaging = FirebaseMessaging.getInstance()
        val token = try { Tasks.await(messaging.token, 25, TimeUnit.SECONDS) }
            catch (_: Exception) { throw MessagingError("Cannot register alerts. Check Google Play services.") }
        val binding = UUID.randomUUID().toString()
        api.register(token, binding, false)
        MessageAlerts(context).clear(signOut = false)
        check(prefs.edit().putString("binding", binding).putString("session", api.sessionTag()).commit())
        AlertRefreshJob.cancel(context)
        messaging.isAutoInitEnabled = true
    }

    // Use a read-only cookie snapshot so token rotation cannot replace a foreground login.
    /** The signed-in session alerts are bound to, for the ringing screen's call checks and Decline. */
    internal fun callApi(): BlissApi? = session()

    private fun session(): BlissApi? {
        if (!prefs.contains("binding")) return null
        val origin = serverOrigin(context.getSharedPreferences("connection", 0).getString("server", null) ?: return null)
        // N58: alerts belong to the account on screen (the active slot); another account's session never matches.
        val saved = KeyStoreSession(context, origin, AccountStore(context).active).snapshot() ?: return null
        val api = BlissApi(origin, SessionJar(origin, object : SessionStore {
            override fun read() = saved
            override fun write(value: String) = Unit
            override fun clear() = Unit
        }), way = RouteMemory.way(context, origin))
        return api.takeIf { it.hasSession() && it.sessionTag() == prefs.getString("session", null) }
    }

    fun refresh(ticket: String) {
        val binding = prefs.getString("binding", null) ?: return
        if (prefs.getString("refresh", null) != ticket) return
        val api = session() ?: throw java.io.IOException("Session unavailable")
        val token = Tasks.await(FirebaseMessaging.getInstance().token, 25, TimeUnit.SECONDS)
        if (prefs.getString("refresh", null) == ticket && matches(api, binding))
            api.register(token, binding, true)
    }

    fun channels() {
        manager.createNotificationChannels(listOf(
            NotificationChannel("messages", "Messages", NotificationManager.IMPORTANCE_DEFAULT),
            MessageAlerts.quietChannel(),
            ringChannel(),
            Reminders.channel(),
            NotificationChannel("active-audio", "Ongoing calls", NotificationManager.IMPORTANCE_LOW)
        ))
        // The old silent "calls" channel is replaced by the ringing one (a channel's sound can't change once made).
        runCatching { manager.deleteNotificationChannel("calls") }
    }

    fun preview(kind: String): Boolean {
        require(kind in setOf("calls", "messages", QUIET_CHANNEL))
        val channel = if (kind == "calls") RING_CHANNEL else kind
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        if (!allowed(context) || manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE)
            return false
        val label = manager.getNotificationChannel(channel)?.name ?: return false
        val sample = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.alert).setContentTitle("Bliss · $label")
            .setContentText("Local notification test").setTimeoutAfter(15_000L)
            .setVisibility(Notification.VISIBILITY_PRIVATE).build()
        manager.notify(if (kind == "calls") 5 else 4, sample)
        return true
    }

    fun show(data: Map<String, String>) {
        val now = System.currentTimeMillis() / 1000
        if (!validAlert(data, prefs.getString("binding", null), now)) {
            android.util.Log.i("BlissPush", "push ignored: binding or expiry doesn't match")
            return
        }
        val api = session() ?: run { android.util.Log.i("BlissPush", "push: no matching session"); return }
        val call = data["kind"] == "call"
        val id = if (call) 2 else 1
        val channel = if (call) RING_CHANNEL else "messages"
        if (!allowed(context)) return
        channels()
        if (call) {
            if (ringing) { android.util.Log.i("BlissPush", "call push: the call screen is already ringing"); return }
            val info = api.incomingAlert() ?: run { android.util.Log.i("BlissPush", "call push: no ringing call for this account"); return }
            android.util.Log.i("BlissPush", "call push: ringing")
            val expires = data["expires"]?.toLongOrNull() ?: return
            // Ring like a normal call: ringtone on loop, Answer/Decline, full screen on a locked phone.
            if (IncomingCallService.ringingId != info.id) runCatching {
                IncomingCallService.start(context, Ringing(info.id, info.caller, info.callee, info.callerName, info.video, expires))
                return
            }
        } else {
            // Like WhatsApp: the new messages come onto the phone now, not when Bliss is next opened.
            runCatching { HistorySyncJob.now(context) }
            val messages = MessageAlerts(context)
            try {
                val started = android.os.SystemClock.elapsedRealtime()
                val chats = api.alertChats()
                // The messages reached this phone: the sender's second tick, like WhatsApp.
                runCatching { api.deliver(chats) }
                // Who wrote and what, read here with this phone's keys (nothing readable is in the push itself).
                val server = context.getSharedPreferences("connection", 0).getString("server", null)
                val previews = if (server == null) emptyMap() else fetchForAlert(context, api, server, chats, started + 7_000)
                messages.post(api, data, chats, previews)
                return
            } catch (_: ApiFailure) { return }
            catch (_: java.io.IOException) {
                // Keep the original generic wake on a network outage only when no local filter could be bypassed.
                if (!messages.allowFallback() || !api.hasSession()) return
            }
        }
        if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) return
        val open = PendingIntent.getActivity(context, id,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.alert).setContentTitle("Bliss")
            .setContentText(if (call) "Incoming call" else "New message")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).setContentIntent(open)
        val remaining = data.getValue("expires").toLong() - System.currentTimeMillis() / 1000
        if (remaining <= 0) return
        if (call) notification.setCategory(Notification.CATEGORY_CALL).setOnlyAlertOnce(true)
        notification.setTimeoutAfter(remaining.coerceAtMost(if (call) 60 else 300) * 1000)
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if ((!call || !ringing) && validAlert(data, prefs.getString("binding", null), System.currentTimeMillis() / 1000))
            manager.notify(id, notification.build())
    }
}

class BlissMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) { AlertRefreshJob.enqueue(this) }
    override fun onMessageReceived(message: RemoteMessage) {
        android.util.Log.i("BlissPush", "push received: kind=${message.data["kind"]}, priority=${message.priority}/${message.originalPriority}")
        if (message.data["kind"] == "update") {
            if (updatePush(message.data, getSharedPreferences("alerts", 0).getString("binding", null), System.currentTimeMillis() / 1000))
                AppUpdater.told(this)
            return
        }
        runCatching { Alerts(this).show(message.data) }.onFailure { android.util.Log.w("BlissPush", "push not shown: $it") }
    }
}
