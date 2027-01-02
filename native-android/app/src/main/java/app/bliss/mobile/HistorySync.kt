package app.bliss.mobile

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import kotlinx.coroutines.*

/** Whose keys read the saved history, and how rows are saved: when either changes, each chat is fetched once more. */
internal fun savedAs(me: Identity?) = me?.reader?.id.orEmpty() + "|rows2"

/**
 * Brings one chat's history on this phone up to date, like WhatsApp keeping every chat on the phone:
 * - never synced (or new encryption keys): every page, newest to oldest;
 * - new messages since last time: the newest pages until they meet what's already saved, then, if the older history
 *   wasn't finished yet, it carries on from where it stopped (instead of starting over from the top);
 * - unfinished older history: carries on from where it stopped.
 * [commit] saves one page (and returns false when it must not, e.g. something else changed the chat meanwhile).
 * Returns false when a page was refused, so the caller tries again later.
 */
internal fun syncChatHistory(client: BlissApi, offline: OfflineCache, tag: String, userId: String, me: Identity?,
                             identity: String, chat: Chat, keepGoing: () -> Boolean,
                             commit: (batch: List<Entry>, before: String?, complete: Boolean, checkpoint: SyncCursor, revision: Long) -> Boolean,
                             saved: (Int) -> Unit = {}): Boolean {
    val directory = client.directory(userId, chat)
    if (chat.encrypted && !chat.group) offline.put(tag, "directory:${chat.id}", directory.snapshot)
    if (chat.group) {
        val members = client.members(chat).also(directory::checkMembers)
        offline.put(tag, "members:${chat.id}", LocalMembers(members))
    }
    val cursor = offline.get(tag, "cursor:${chat.id}", SyncCursor::class.java)?.takeIf { it.identity == identity }
    val head = if (cursor != null) offline.messages(tag, chat.id).lastOrNull()?.id?.toLongOrNull() else null
    // New messages arrived since this chat was saved: fetch from the newest down to what's already here.
    var catchingUp = cursor != null && cursor.timestamp != chat.timestamp && head != null &&
        (cursor.complete || cursor.before != null)
    var before = if (cursor != null && cursor.timestamp == chat.timestamp) cursor.before else null
    var count = 0
    while (keepGoing()) {
        val revision = offline.revision(chat.id)
        val batch = client.history(chat, before) { directory.decrypt(it, me, null) }
        val next = syncCursor(batch, before)
        val reached = catchingUp && (batch.firstOrNull()?.id?.toLongOrNull()?.let { it <= head!! } ?: true)
        val checkpoint = when {
            reached && cursor != null && !cursor.complete -> SyncCursor(cursor.before, false, identity, chat.timestamp)
            else -> next.copy(identity = identity, timestamp = chat.timestamp, complete = next.complete || reached)
        }
        if (!keepGoing()) return true
        if (!commit(batch, before, next.complete, checkpoint, revision)) return false
        count += batch.count { it.cacheable }
        saved(count)
        if (checkpoint.complete) return true
        if (reached) {
            catchingUp = false
            before = checkpoint.before
        } else before = next.before
    }
    return true
}

/**
 * What a message push is about, read on the phone: the newest messages of each chat with unread messages, decrypted
 * with this phone's keys and saved (so Bliss opens with them, even offline). Stops at [deadline] (elapsed realtime).
 */
internal fun fetchForAlert(context: Context, client: BlissApi, server: String, chats: List<Chat>, deadline: Long): Map<String, List<Entry>> {
    val out = mutableMapOf<String, List<Entry>>()
    val tag = client.sessionTag()
    val offline = OfflineCache(context, slotSpace(AccountStore(context).active))
    try {
        val owner = runCatching { offline.get(tag, "home", LocalHome::class.java)?.account?.id }.getOrNull() ?: client.session().id
        val me = DeviceKeys(context, server, owner).linked()
        for (chat in chats.filter { it.unread > 0 && !it.official }.sortedByDescending { it.timestamp }.take(4)) {
            if (android.os.SystemClock.elapsedRealtime() > deadline) break
            try {
                val directory = client.directory(owner, chat)
                val batch = client.history(chat) { directory.decrypt(it, me, null) }
                if (batch.isNotEmpty() && offline.enabled(tag)) runCatching { offline.update(tag, chat, batch, null, batch.size < 100) }
                out[chat.id] = batch.filter { !it.own && !it.system && !it.deleted }.takeLast(chat.unread.coerceIn(1, 6))
            } catch (e: ApiFailure) { if (e.status == 401) break }
        }
    } catch (_: Exception) {
        // Keys or storage unavailable: the alert still shows, without the text.
    } finally { offline.close() }
    return out
}

/** One line for a message in a notification: its text, or what kind of file it is. */
internal fun alertText(row: Entry): String {
    oncePreview(row)?.let { return it }
    val text = row.text.takeIf { row.readable && it.isNotBlank() && !it.startsWith("Encrypted message") }
    val media = row.media
    return text ?: when {
        media == null -> row.card?.title ?: "New message"
        media.kind == "sticker" -> "Sticker"
        media.kind == "gif" -> "GIF"
        media.image -> "📷 Photo"
        media.video -> "🎥 Video"
        media.playable -> "🎤 Voice message"
        else -> "📎 " + media.name
    }
}

/** A read-only copy of the signed-in session on screen (cookie rotation can't disturb a foreground login). */
internal fun backgroundSession(context: Context): Pair<BlissApi, String>? {
    val server = context.getSharedPreferences("connection", 0).getString("server", null) ?: return null
    val origin = runCatching { serverOrigin(server) }.getOrNull() ?: return null
    val saved = KeyStoreSession(context, origin, AccountStore(context).active).snapshot() ?: return null
    val api = BlissApi(origin, SessionJar(origin, object : SessionStore {
        override fun read() = saved
        override fun write(value: String) = Unit
        override fun clear() = Unit
    }), way = RouteMemory.way(context, origin))
    return if (api.hasSession()) api to server else null
}

/**
 * Keeps every chat on the phone while Bliss is closed: right after a message push (so a new message is already
 * on the phone when Bliss opens, even without internet by then), and every few hours on Wi-Fi with enough battery
 * to finish downloading older history. While Bliss is on screen it does nothing: the app syncs by itself then.
 */
class HistorySyncJob : JobService() {
    companion object {
        private const val NOW = 1311
        private const val PERIODIC = 1312
        private val serial = kotlinx.coroutines.sync.Mutex()

        /** A message push arrived: fetch the new messages now (expedited where Android allows it). */
        fun now(context: Context) {
            val builder = JobInfo.Builder(NOW, ComponentName(context, HistorySyncJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            if (Build.VERSION.SDK_INT >= 31) builder.setExpedited(true)
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            val scheduled = runCatching { scheduler.schedule(builder.build()) }.getOrNull()
            if (scheduled != JobScheduler.RESULT_SUCCESS && Build.VERSION.SDK_INT >= 31)
                runCatching { scheduler.schedule(builder.setExpedited(false).build()) } // out of expedited quota
        }

        /** Older history and anything missed, on unmetered networks with battery not low; kept across reboots. */
        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(PERIODIC) != null) return
            val job = JobInfo.Builder(PERIODIC, ComponentName(context, HistorySyncJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setRequiresBatteryNotLow(true)
                .setPeriodic(6 * 60 * 60 * 1000L, 60 * 60 * 1000L)
                .setPersisted(true).build()
            runCatching { scheduler.schedule(job) }
        }

        internal fun run(context: Context, keepGoing: () -> Boolean) {
            val (client, server) = backgroundSession(context) ?: return
            val tag = client.sessionTag()
            val offline = OfflineCache(context, slotSpace(AccountStore(context).active))
            try {
                if (!offline.enabled(tag)) return
                val user = client.session()
                val chats = client.chats()
                runCatching { client.deliver(chats) }
                offline.home(tag, LocalHome(user, chats))
                val keys = DeviceKeys(context, server, user.id)
                val me = keys.linked()
                runCatching { Reminders(context).sync(client) }
                runCatching { sealAgain(client, user.id, keys, chats, early = true) }
                val identity = savedAs(me)
                val pending = chats.filter {
                    val cursor = offline.get(tag, "cursor:${it.id}", SyncCursor::class.java)
                    cursor == null || !cursor.complete || cursor.identity != identity || cursor.timestamp != it.timestamp
                }.sortedByDescending { it.timestamp } // newest conversations first: what a push is about
                for (chat in pending) {
                    if (!keepGoing()) return
                    try {
                        syncChatHistory(client, offline, tag, user.id, me, identity, chat, keepGoing,
                            commit = { batch, before, complete, checkpoint, revision ->
                                if (offline.revision(chat.id) != revision) false
                                else { offline.update(tag, chat, batch, before, complete, checkpoint); true }
                            })
                    } catch (e: ApiFailure) {
                        if (e.status == 401) return
                        if (e.status in listOf(403, 404)) offline.forget(tag, setOf(chat.id))
                    }
                }
            } finally { offline.close() }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        if (AppUpdater.foreground) return false
        work = scope.launch {
            var retry = false
            try {
                serial.lock()
                try { run(applicationContext) { isActive && !AppUpdater.foreground } }
                finally { serial.unlock() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: java.io.IOException) {
                retry = params.jobId == NOW
            } catch (e: Exception) {
                android.util.Log.w("BlissSync", "background sync stopped: ${e.javaClass.simpleName}")
            }
            jobFinished(params, retry)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return params.jobId == NOW
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
