package app.bliss.mobile

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

// What Bliss does while it is closed: sends a reply typed in a notification, and reminds at the right minute.

// ---------- Opening a chat from outside

private const val CHAT = "app.bliss.mobile.CHAT."
private const val REMIND = "app.bliss.mobile.REMIND."

/** From the widget or a reminder. Like the message notifications it names nothing, only a digest the app recognises. */
internal data class Jump(val token: String, val reminder: Boolean, /** Call them as well. */ val video: Boolean = false, /** Film yourself. */ val selfie: Boolean = false,
                         /** Ask how to call them. */ val call: Boolean = false, /** Record a voice message. */ val voice: Boolean = false)
internal fun jumpTo(action: String?): Jump? {
    val kind = listOf(REMIND, CHAT, VIDEO, SELFIE, CALL, VOICE).find { action?.startsWith(it) == true } ?: return null
    val token = checkNotNull(action).removePrefix(kind)
    return Jump(token, kind == REMIND, kind == VIDEO, kind == SELFIE, kind == CALL, kind == VOICE).takeIf { token.matches(Regex("[A-Za-z0-9+/=_-]{20,100}")) }
}
internal fun reminderAction(token: String) = REMIND + token
/** Other apps can't start the camera with it: they don't know whose Bliss this is. */
internal fun selfieToken(owner: String) = "$owner|selfie".digest()
internal fun reminderTime(at: Long, now: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String = if (at <= now) "Waiting for you" else
    java.time.Instant.ofEpochSecond(at).atZone(zone).let { it.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM")) + ", " + it.format(java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)) }
internal fun chatToken(owner: String, chat: String) = "$owner|$chat".digest()
internal fun openAction(token: String) = CHAT + token

internal fun openBliss(context: Context, action: String): PendingIntent = PendingIntent.getActivity(context, 0,
    Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE)

// ---------- Reply from the notification

internal const val REPLY_TEXT = "reply"

/** Typed into a message notification. The sending is a job: it waits for a connection and may take longer than a broadcast. */
class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val route = alertRoute(intent.action)?.takeIf { it.reply } ?: return
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY_TEXT)?.toString()?.trim().orEmpty()
        val alerts = MessageAlerts(context)
        // Only once per notification, and only while it is this account's.
        val (tag, session) = alerts.claimReply(route, System.currentTimeMillis() / 1000) ?: return
        if (!validEdit(text)) { alerts.replied(tag, text, "Not sent: too long"); return }
        alerts.replied(tag, text, "Sending…")
        if (!BackgroundJob.reply(context, tag, session, text)) alerts.replied(tag, text, "Not sent")
    }
}

/** Sends one reply; the same [id] again finds out whether the first try arrived instead of sending twice. */
internal fun sendReply(context: Context, tag: String, session: String, text: String, id: String, again: Boolean) {
    val (api, server) = backgroundSession(context) ?: throw MessagingError("Sign in again.")
    if (api.sessionTag() != session) throw MessagingError("Another account is open.")
    val chat = api.alertChats().find { messageTag(session, it.id) == tag }?.takeIf { !it.group && !it.blocked && !it.official }
        ?: throw MessagingError("Chat unavailable")
    val owner = api.session().id
    val keys = DeviceKeys(context, server, owner)
    val me = keys.linked() ?: throw MessagingError("Link this phone first.")
    val directory = api.directory(owner, chat)
    val devices = keys.settle(directory, me)
    val envelope = directory.encrypt(me, devices.fingerprint, text)
    if (chat.encrypted && api.capability("outbox")) {
        val item = PendingText(id, chat.id, devices.fingerprint, envelope, null, if (again) "Sending" else "Queued")
        if (item.confirmOutcome(api, owner) == null) api.submit(owner, item, "POST")
    } else {
        // Without the outbox a lost answer can't be asked about: one try.
        if (again) throw MessagingError("Check the chat before sending again.")
        try { api.send(chat, envelope, null) }
        catch (e: ApiFailure) { throw e }
        catch (_: java.io.IOException) { throw MessagingError("Check the chat before sending again.") }
    }
    // Answered is read.
    if (chat.incoming > 0) runCatching { api.receipt(chat, chat.incoming.toString()) }
}

// ---------- Reminders

private const val REMINDERS = "reminders"
private const val REMINDER_NOTICE = 8

/**
 * A reminder as the phone keeps it. [next] is what was tapped in its notification and the server doesn't know yet:
 * a new time, or 0 for done.
 */
internal data class Alarm(val chat: String, val message: String, val due: Long, val told: Boolean = false, val next: Long? = null) {
    val token get() = "$chat|$message".digest()
    /** When to ring, or null when there is nothing left to say. */
    val rings get() = (next ?: due).takeIf { it > 0 && !told }
    val item get() = Reminder(chat, message, due)
}

/** The server's list, with what this phone already knows about the same reminders. */
internal fun List<Alarm>.updated(rows: List<Reminder>, now: Long): List<Alarm> = rows.map { row ->
    find { it.chat == row.chat && it.message == row.message && it.due == row.due }
        // First seen long after its time (made before this phone could ring): it only waits in Bliss.
        ?: Alarm(row.chat, row.message, row.due, told = row.due < now - 86400)
}

internal fun encodeAlarms(rows: List<Alarm>) = JSONArray(rows.map {
    JSONObject().put("c", it.chat).put("m", it.message).put("d", it.due).put("t", it.told).put("n", it.next)
}).toString()
internal fun decodeAlarms(raw: String) = JSONArray(raw).rows {
    Alarm(it.getString("c"), it.getString("m"), it.getLong("d"), it.optBoolean("t"), if (it.has("n")) it.getLong("n") else null)
}

/** Rings reminders by the phone's own clock, so they come without a connection and with Bliss closed. The list is encrypted. */
internal class Reminders(context: Context) {
    private val app = context.applicationContext
    private val store = SealedFile(app, "reminders", "bliss.reminders.v1", "")
    private val notices get() = checkNotNull(app.getSystemService(NotificationManager::class.java))

    companion object {
        private val monitor = Any()
        const val RING = "app.bliss.mobile.RING"
        const val DONE = "app.bliss.mobile.REMINDER_DONE."
        const val LATER = "app.bliss.mobile.REMINDER_LATER."
        fun channel() = NotificationChannel(REMINDERS, "Reminders", NotificationManager.IMPORTANCE_HIGH)
    }

    fun all(): List<Alarm> = synchronized(monitor) { store.read()?.let { runCatching { decodeAlarms(it) }.getOrNull() }.orEmpty() }
    private fun save(rows: List<Alarm>) { if (rows.isEmpty()) store.clear() else store.write(encodeAlarms(rows)); Widgets.refresh(app) }

    /** The reminders as the server (or the app on screen) has them now. */
    fun keep(rows: List<Reminder>) = synchronized(monitor) {
        val before = all()
        val after = before.updated(rows, System.currentTimeMillis() / 1000)
        if (after == before) return@synchronized
        save(after)
        before.filter { old -> after.none { it == old } }.forEach { notices.cancel(it.token, REMINDER_NOTICE) }
        arm(after)
    }

    fun clear() = synchronized(monitor) {
        all().forEach { notices.cancel(it.token, REMINDER_NOTICE) }
        store.clear()
        Widgets.refresh(app)
        arm(emptyList())
    }

    fun find(token: String) = all().find { it.token == token }

    private fun arm(rows: List<Alarm>) {
        val alarms = app.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(app, 0, Intent(app, ReminderReceiver::class.java).setAction(RING), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val at = rows.mapNotNull { it.rings }.minOrNull() ?: return alarms.cancel(intent)
        val exact = Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()
        try {
            if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, intent)
            else alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, intent)
        } catch (_: SecurityException) { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at * 1000, intent) }
    }

    /** Shows everything that is due and sets the clock for the next one. Also after a restart of the phone. */
    fun ring() = synchronized(monitor) {
        val now = System.currentTimeMillis() / 1000
        val rows = all()
        val due = rows.filter { alarm -> alarm.rings?.let { it <= now + 2 } == true }
        if (due.isNotEmpty() && Alerts.allowed(app)) {
            notices.createNotificationChannel(channel())
            val words = runCatching { words(due) }.getOrDefault(emptyMap())
            due.forEach { show(it, words[it]) }
        }
        val after = rows.map { if (it in due) it.copy(told = true) else it }
        if (after != rows) save(after)
        arm(after)
    }

    /** Whose message and what it says, from the copy on this phone. */
    private fun words(due: List<Alarm>): Map<Alarm, Pair<String, String?>> {
        val api = backgroundSession(app)?.first ?: return emptyMap()
        val tag = api.sessionTag()
        val offline = OfflineCache(app, slotSpace(AccountStore(app).active))
        try {
            val chats = offline.get(tag, "home", LocalHome::class.java)?.chats.orEmpty()
            return due.mapNotNull { alarm ->
                val chat = chats.find { it.id == alarm.chat } ?: return@mapNotNull null
                val rows = offline.messages(tag, chat.id, (alarm.message.toLong() + 1).toString())
                alarm to (chat.name to rows.find { it.id == alarm.message }?.takeIf { it.readable && !it.deleted }?.let(::alertText))
            }.toMap()
        } finally { offline.close() }
    }

    private fun show(alarm: Alarm, words: Pair<String, String?>?) {
        fun tap(what: String) = PendingIntent.getBroadcast(app, 0, Intent(app, ReminderReceiver::class.java).setAction(what + alarm.token), PendingIntent.FLAG_IMMUTABLE)
        val text = words?.second ?: "Tap to see the message."
        val open = Notification.Builder(app, REMINDERS).setSmallIcon(R.drawable.alert).setContentTitle("Bliss").setContentText("Reminder").build()
        notices.notify(alarm.token, REMINDER_NOTICE, Notification.Builder(app, REMINDERS).setSmallIcon(R.drawable.alert)
            .setContentTitle(if (words == null) "Reminder" else "Reminder · ${words.first}").setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setCategory(Notification.CATEGORY_REMINDER).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(open)
            .setAutoCancel(true).setContentIntent(openBliss(app, REMIND + alarm.token))
            .addAction(Notification.Action.Builder(null, "Done", tap(DONE)).build())
            .addAction(Notification.Action.Builder(null, "In 1 hour", tap(LATER)).build()).build())
    }

    /** Done ([next] 0) or a new time, from the notification: counts here at once, the server hears it when it can. */
    fun answer(token: String, next: Long) = synchronized(monitor) {
        notices.cancel(token, REMINDER_NOTICE)
        val rows = all()
        if (rows.none { it.token == token }) return@synchronized
        val after = rows.map { if (it.token == token) it.copy(next = next, told = next == 0L) else it }
        save(after)
        arm(after)
        BackgroundJob.reminders(app)
    }

    /** Tells the server what was answered, then takes its list. */
    fun sync(api: BlissApi): List<Reminder> {
        for (alarm in all()) {
            val next = alarm.next ?: continue
            try { api.remind(alarm.item, if (next == 0L) 0 else maxOf(next, System.currentTimeMillis() / 1000 + 60)) }
            catch (e: ApiFailure) { if (e.status == 401 || e.status >= 500) throw e } // otherwise it was changed elsewhere: that counts
            synchronized(monitor) {
                save(all().mapNotNull { now -> when {
                    now.token != alarm.token || now.next != next -> now
                    next == 0L -> null
                    else -> now.copy(due = next, next = null)
                } })
            }
        }
        return api.reminders().also(::keep)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val done = goAsync()
        Thread {
            try {
                val reminders = Reminders(context)
                when {
                    action.startsWith(Reminders.DONE) -> reminders.answer(action.removePrefix(Reminders.DONE), 0)
                    action.startsWith(Reminders.LATER) -> reminders.answer(action.removePrefix(Reminders.LATER), System.currentTimeMillis() / 1000 + 3600)
                    // Its own alarm, a restart of the phone, an update of Bliss.
                    else -> reminders.ring()
                }
            } catch (e: Exception) {
                android.util.Log.w("BlissRemind", "reminder: ${e.javaClass.simpleName}")
            } finally { done.finish() }
        }.start()
    }
}

// ---------- Send later

/**
 * Messages to send later are sealed for the devices of the moment. When somebody's devices changed since, they are
 * sealed again here, so they still go out. [early] also looks at those whose time hasn't come. Returns what is waiting.
 */
internal fun sealAgain(api: BlissApi, owner: String, keys: DeviceKeys, chats: List<Chat>, early: Boolean): List<Scheduled> {
    val me = keys.linked()
    val waiting = api.waiting()
    var changed = false
    for ((id, rows) in waiting.groupBy { it.chat }) {
        val wanted = rows.filter { it.envelope != null && (it.reason == "DEVICE_REVIEW" || early && it.state == "pending") }
        val chat = chats.find { it.id == id }
        if (me == null || wanted.isEmpty() || chat == null || chat.blocked) continue
        val directory = api.directory(owner, chat)
        for (item in wanted) runCatching {
            val envelope = checkNotNull(item.envelope)
            if (directory.covers(envelope)) return@runCatching
            val content = directory.decrypt(JSONObject().put("isOwn", true).put("e2ee", envelope), me, null)
            require(content.readable && content.card == null && content.media == null && content.once == null)
            val sealed = directory.encrypt(me, keys.settle(directory, me).fingerprint, content.text, fx = content.fx)
            api.schedule(chat, item.id, maxOf(item.due, System.currentTimeMillis() / 1000 + 45), item.revision, sealed)
            changed = true
        }
    }
    return if (changed) api.waiting() else waiting
}

// ---------- The job

/** Waits for a connection, then sends a reply or an answered reminder. */
class BackgroundJob : JobService() {
    companion object {
        private const val ANSWERED = 1321
        private const val REPLIES = 20_000
        /** Replies whose first try got no answer. */
        private val tried = java.util.Collections.synchronizedSet(mutableSetOf<String>())

        fun reply(context: Context, tag: String, session: String, text: String): Boolean {
            val id = UUID.randomUUID().toString()
            val job = JobInfo.Builder(REPLIES + (id.hashCode() and 0xffff), ComponentName(context, BackgroundJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setBackoffCriteria(15_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                // Kept in memory only, never written to the phone's storage.
                .setTransientExtras(Bundle().apply { putString("tag", tag); putString("session", session); putString("text", text); putString("id", id) })
            return start(context, job)
        }

        fun reminders(context: Context) {
            start(context, JobInfo.Builder(ANSWERED, ComponentName(context, BackgroundJob::class.java)).setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true).setExtras(PersistableBundle()))
        }

        private fun start(context: Context, job: JobInfo.Builder): Boolean {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return false
            if (Build.VERSION.SDK_INT >= 31 && runCatching { scheduler.schedule(job.setExpedited(true).build()) }.getOrNull() == JobScheduler.RESULT_SUCCESS) return true
            if (Build.VERSION.SDK_INT >= 31) job.setExpedited(false)
            return runCatching { scheduler.schedule(job.build()) }.getOrNull() == JobScheduler.RESULT_SUCCESS
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            var retry = false
            val reply = params.transientExtras.takeIf { params.jobId != ANSWERED }
            val id = reply?.getString("id")
            if (reply == null || id == null) {
                try { backgroundSession(applicationContext)?.first?.let { Reminders(applicationContext).sync(it) } }
                catch (e: Exception) { retry = e is java.io.IOException && (e as? ApiFailure)?.status != 401 }
            } else {
                val tag = reply.getString("tag").orEmpty()
                val text = reply.getString("text").orEmpty()
                val alerts = MessageAlerts(applicationContext)
                try {
                    sendReply(applicationContext, tag, reply.getString("session").orEmpty(), text, id, !tried.add(id))
                    tried.remove(id)
                    alerts.replied(tag, text, null)
                    HistorySyncJob.now(applicationContext)
                } catch (e: Exception) {
                    retry = e is java.io.IOException && e !is javax.net.ssl.SSLException && (e !is ApiFailure || e.status >= 500)
                    if (retry) alerts.replied(tag, text, "Waiting to send")
                    else { tried.remove(id); alerts.replied(tag, text, "Not sent: " + ((e as? MessagingError)?.detail ?: "open the chat and try again")) }
                }
            }
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
