package app.bliss.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import java.util.UUID

internal enum class AlertMode(val label: String) {
    Normal("Default"), Quiet("Quiet"), Off("Off")
}

internal const val QUIET_CHANNEL = "quiet-messages"
private const val MESSAGE_GROUP = "bliss.messages"
private const val MESSAGE_PREFIX = "bliss.message."
private const val SUMMARY = 6
private const val CHILD = 7
private const val MAX_NOTICES = 8
private const val TTL = 300L
private const val OPEN = "app.bliss.mobile.OPEN."
private const val REPLY = "app.bliss.mobile.REPLY."

internal data class AlertRoute(val ticket: String, val reply: Boolean)
internal fun alertRoute(action: String?): AlertRoute? {
    if (action == null) return null
    val token = when {
        action.startsWith(OPEN) -> action.removePrefix(OPEN)
        action.startsWith(REPLY) -> action.removePrefix(REPLY)
        else -> return null
    }
    return if (token.matches(Regex("[0-9a-f-]{36}"))) AlertRoute(token, action.startsWith(REPLY)) else null
}

internal fun messageTag(session: String, chat: String) = MESSAGE_PREFIX + "$session|$chat".digest()
internal fun Chat.alertVersion() = "$id|$incoming".digest()
internal fun Chat.alertEligible(now: Long) = unread > 0 && !self && !archived && !blocked && !muted(now) &&
    incoming > 0 && timestamp > now - TTL

internal fun alertCandidates(chats: List<Chat>, now: Long, visible: String?, mode: (Chat) -> AlertMode) =
    chats.filter { it.id != visible && it.alertEligible(now) && mode(it) != AlertMode.Off }
        .sortedByDescending { it.incoming }.distinctBy { it.id }.take(MAX_NOTICES)

// No sender, message text or raw chat ID is placed in a notification, intent or preferences.
internal class MessageTicket(val token: String, val version: String, val expires: Long) {
    fun encode() = "$token|$version|$expires"
    fun targets(route: AlertRoute, chat: Chat, now: Long) =
        route.ticket == token && now < expires && chat.alertEligible(now) &&
            chat.alertVersion() == version && (!route.reply || !chat.group)

    companion object {
        fun read(value: String?): MessageTicket? {
            val parts = value?.split('|') ?: return null
            if (parts.size != 3) return null
            return MessageTicket(parts[0], parts[1], parts[2].toLongOrNull() ?: return null)
        }
    }
}

internal class MessageAlerts(context: Context) {
    private val app = context.applicationContext
    private val manager = checkNotNull(app.getSystemService(NotificationManager::class.java))
    private val prefs = app.getSharedPreferences("alerts", 0)
    private val modes = app.getSharedPreferences("message-modes", 0)

    companion object {
        private val monitor = Any()
        private var visible: String? = null
        fun quietChannel() = NotificationChannel(QUIET_CHANNEL, "Quiet messages", NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null)
            enableVibration(false)
        }
    }

    fun mode(tag: String) = when (modes.getString(tag, null)) {
        AlertMode.Quiet.name -> AlertMode.Quiet
        AlertMode.Off.name -> AlertMode.Off
        else -> AlertMode.Normal
    }

    fun change(tag: String, mode: AlertMode) = synchronized(monitor) {
        val edit = modes.edit()
        if (mode == AlertMode.Normal) edit.remove(tag) else edit.putString(tag, mode.name)
        edit.apply()
        dismiss(tag)
    }

    fun preferenceChanged(tag: String, chat: Chat) = synchronized(monitor) {
        if (chat.archived || chat.muted(System.currentTimeMillis() / 1000)) dismiss(tag)
    }

    fun foreground(tag: String?) = synchronized(monitor) {
        visible = tag
        if (tag != null) dismiss(tag)
    }

    private fun active() = try {
        manager.activeNotifications.filter { it.id == CHILD && it.tag?.startsWith(MESSAGE_PREFIX) == true }
    } catch (_: SecurityException) {
        emptyList()
    }
    private fun dismiss(tag: String) {
        manager.cancel(tag, CHILD)
        // Android also removes remaining children when their summary is cancelled.
        if (active().none { it.tag != tag }) manager.cancel(SUMMARY)
    }

    fun clear(signOut: Boolean) = synchronized(monitor) {
        prefs.edit().clear().apply()
        active().forEach { manager.cancel(it.tag, CHILD) }
        manager.cancel(SUMMARY)
        if (signOut) {
            visible = null
            modes.edit().clear().apply()
        }
    }

    /** N58: remove the shown message notifications (after a reset), keeping the alert registration. */
    fun dismissAll() = synchronized(monitor) {
        active().forEach { manager.cancel(it.tag, CHILD) }
        manager.cancel(SUMMARY)
    }

    fun allowFallback() = synchronized(monitor) { visible == null && modes.all.isEmpty() }

    private fun ticket(tag: String) = MessageTicket.read(prefs.getString(tag, null))

    fun known(route: AlertRoute, now: Long) = prefs.all.any { (key, value) ->
        key.startsWith(MESSAGE_PREFIX) && MessageTicket.read(value as? String)?.let {
            it.token == route.ticket && it.expires > now
        } == true
    }

    fun resolve(api: BlissApi, route: AlertRoute, chats: List<Chat>, now: Long): Chat? = synchronized(monitor) {
        val session = api.sessionTag()
        if (prefs.getString("session", null) != session || !prefs.contains("binding")) return null
        val chat = chats.singleOrNull {
            val tag = messageTag(session, it.id)
            mode(tag) != AlertMode.Off && ticket(tag)?.targets(route, it, now) == true
        } ?: return null
        val tag = messageTag(session, chat.id)
        val old = checkNotNull(ticket(tag))
        // Invalidate both actions together but retain the version to suppress duplicate wakes.
        prefs.edit().putString(tag, MessageTicket("", old.version, old.expires).encode()).apply()
        dismiss(tag)
        chat
    }

    /** A reply typed in the notification uses up its ticket. Gives the chat's tag and the session it belongs to. */
    fun claimReply(route: AlertRoute, now: Long): Pair<String, String>? = synchronized(monitor) {
        val session = prefs.getString("session", null) ?: return null
        val tag = prefs.all.keys.find { it.startsWith(MESSAGE_PREFIX) && ticket(it)?.let { t -> t.token == route.ticket && now < t.expires } == true } ?: return null
        val old = checkNotNull(ticket(tag))
        prefs.edit().putString(tag, MessageTicket("", old.version, old.expires).encode()).apply()
        tag to session
    }

    /** The notification shows the reply and how it went; [state] null means sent, then it leaves by itself. */
    fun replied(tag: String, text: String, state: String?) = synchronized(monitor) {
        val shown = active().find { it.tag == tag }?.notification
        if (shown == null && state?.startsWith("Not sent") != true) return@synchronized
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) return@synchronized
        val builder = if (shown != null) Notification.Builder.recoverBuilder(app, shown) else notice("messages", TTL).setContentText("New message")
        builder.setRemoteInputHistory(arrayOf<CharSequence>(text)).setSubText(state ?: "Sent").setOnlyAlertOnce(true).setActions()
            .setContentIntent(launch(Intent.ACTION_MAIN)).setTimeoutAfter(if (state == null) 2_500L else 86_400_000L)
        manager.notify(tag, CHILD, builder.build())
    }

    private fun launch(action: String) = openBliss(app, action)

    /** Typed in place. With the app lock on it opens Bliss instead, which asks for the lock first. */
    private fun replyAction(token: String): Notification.Action {
        val locked = app.getSharedPreferences("app-lock", 0).getBoolean("enabled", false)
        val reply = if (locked) Notification.Action.Builder(null, "Reply", launch(REPLY + token))
            else Notification.Action.Builder(null, "Reply", PendingIntent.getBroadcast(app, 0, Intent(app, ReplyReceiver::class.java).setAction(REPLY + token),
                if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0))
                .addRemoteInput(android.app.RemoteInput.Builder(REPLY_TEXT).setLabel("Message").build())
        if (Build.VERSION.SDK_INT >= 28) reply.setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY)
        if (Build.VERSION.SDK_INT >= 31) reply.setAuthenticationRequired(true)
        return reply.build()
    }

    private fun notice(channel: String, lifetime: Long) = Notification.Builder(app, channel)
        .setSmallIcon(R.drawable.alert).setContentTitle("Bliss")
        .setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PRIVATE)
        .setTimeoutAfter(lifetime * 1000).setAutoCancel(true).setGroup(MESSAGE_GROUP)
        .setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)

    // Each FCM wake may represent several conversations. Reconcile locally against server unread state.
    fun post(api: BlissApi, data: Map<String, String>, chats: List<Chat>, previews: Map<String, List<Entry>> = emptyMap()) = synchronized(monitor) {
        val now = System.currentTimeMillis() / 1000
        val session = api.sessionTag()
        if (session != prefs.getString("session", null) || !validAlert(data, prefs.getString("binding", null), now)) return
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) return
        val expires = minOf(now + TTL, data.getValue("expires").toLong())
        fun tag(chat: Chat) = messageTag(session, chat.id)
        val candidates = alertCandidates(chats, now, chats.firstOrNull { tag(it) == visible }?.id) { mode(tag(it)) }
        val allowed = candidates.mapTo(mutableSetOf(), ::tag)
        val edit = prefs.edit()
        prefs.all.keys.filter { it.startsWith(MESSAGE_PREFIX) && (ticket(it)?.expires ?: 0) <= now }.forEach { edit.remove(it) }
        edit.apply()
        val displayed = active().mapTo(mutableSetOf()) { it.tag }
        for (old in displayed - allowed) manager.cancel(old, CHILD)
        displayed.retainAll(allowed)
        manager.cancel(1)
        for (chat in candidates) {
            val key = tag(chat)
            if (ticket(key)?.version == chat.alertVersion()) continue
            val channel = if (mode(key) == AlertMode.Quiet) QUIET_CHANNEL else "messages"
            if (manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE) continue
            val ticket = MessageTicket(UUID.randomUUID().toString(), chat.alertVersion(), expires)
            val content = if (chat.unread == 1) "New message" else "${chat.unread} unread messages"
            val builder = notice(channel, expires - now).setContentText(content).setNumber(chat.unread)
                .setContentIntent(launch(OPEN + ticket.token))
            // Like WhatsApp: who wrote and the messages themselves (hidden on the lock screen: private visibility).
            val rows = previews[chat.id].orEmpty()
            if (rows.isNotEmpty()) {
                val style = Notification.MessagingStyle(android.app.Person.Builder().setName("You").build())
                if (chat.group) style.setConversationTitle(chat.name).setGroupConversation(true)
                for (row in rows) style.addMessage(alertText(row), row.timestamp * 1000,
                    android.app.Person.Builder().setName(if (chat.group) row.author.ifBlank { chat.name } else chat.name).build())
                builder.setStyle(style).setContentTitle(chat.name).setContentText(alertText(rows.last()))
            }
            if (!chat.group && !chat.official) builder.addAction(replyAction(ticket.token))
            prefs.edit().putString(key, ticket.encode()).apply()
            manager.notify(key, CHILD, builder.build())
            displayed.add(key)
        }
        if (displayed.isNotEmpty()) {
            val channel = if (displayed.all { mode(it) == AlertMode.Quiet }) QUIET_CHANNEL else "messages"
            val summary = notice(channel, expires - now).setGroupSummary(true)
                .setContentText("Unread messages").setOnlyAlertOnce(true)
                .setContentIntent(launch(Intent.ACTION_MAIN)).build()
            manager.notify(SUMMARY, summary)
        } else manager.cancel(SUMMARY)
    }
}

internal fun notificationReply(chat: Chat, entries: List<Entry>, draft: Draft?, now: Long): String? {
    if (chat.group || !chat.alertEligible(now) || draft != null && draft != Draft()) return null
    return entries.singleOrNull {
        it.id == chat.incoming.toString() && !it.own && !it.deleted && !it.system && it.readable &&
            !it.viewOnce && it.once == null && (it.expires == 0L || it.expires > now)
    }?.id
}
