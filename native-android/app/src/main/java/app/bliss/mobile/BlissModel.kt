package app.bliss.mobile

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import javax.net.ssl.SSLException

enum class Page { Server, Login, Register, Verify, Forgot, Reset, Chats, History, Updates, Backup, Profile, Settings, Stars, Calls, Offline }

class Document(val uri: Uri?, val name: String, val mime: String, val size: Long?, val bytes: ByteArray? = null,
                    val once: Boolean = false, val kind: String? = null, val recording: Boolean = false,
                    val duration: Int? = null, val waveform: String? = null,
                    /** Picked from the gallery or the camera: re-encoded at the photo quality before sending (N58). */
                    val photo: Boolean = false,
                    /** Trimmed or silenced in the send page; done to the video when it is sent. */
                    val cut: Cut? = null,
                    /** Chosen in the send page; goes along with the message. */
                    internal val backdrop: Backdrop = Backdrop.Glow) {
    val visual get() = mime in setOf("image/jpeg", "image/png", "image/webp", "video/mp4", "video/webm", "video/quicktime")
}
/** The same file with other choices from the send page. */
internal fun Document.edited(cut: Cut?, once: Boolean, backdrop: Backdrop = this.backdrop) = Document(uri, name, mime, size, bytes, once, kind, recording, duration, waveform, photo,
    cut?.takeIf { it.changes && mime.startsWith("video/") }, if (once) Backdrop.Glow else backdrop)
internal fun Document.forViewOnce(chat: Chat, text: String): Document {
    if (chat.group || chat.self || !visual || kind != null || text.isNotBlank())
        throw MessagingError("Choose a supported photo or video without a caption in a direct chat.")
    return Document(uri, name, mime, size, bytes, true, kind, photo = photo)
}

data class Draft(val text: String = "", val reply: String? = null, val file: Document? = null, val card: MessageCard? = null, val fx: MessageFx? = null,
                 val remaining: List<PendingAttachment> = emptyList(), val unconfirmed: Document? = null,
                 val sentCount: Int = 0,
                 /** The send preview's HD toggle; null follows Settings › Storage and data › Photo upload quality. */
                 val hd: Boolean? = null)
/** A full-screen media preview. With no bitmap, playback or error it is still loading (see [BlissModel.openMedia]). */
class Preview(val id: String, val bitmap: Bitmap? = null, val playback: ByteArray? = null, val error: String? = null)

data class Screen(
    val page: Page = Page.Server,
    val server: String = "",
    val account: Account? = null,
    val backupChat: Chat? = null,
    val focusMessage: String? = null,
    val focusAlert: Boolean = false,
    val reports: List<Report>? = null,
    val scheduled: List<Scheduled>? = null,
    val members: List<Member> = emptyList(),
    val chats: List<Chat> = emptyList(),
    val preferences: Preferences? = null,
    val notificationsOnly: Boolean = false,
    val calls: List<RecentCall> = emptyList(),
    val cacheEnabled: Boolean = false,
    val cacheBytes: Long = 0,
    val cached: List<CachedChat> = emptyList(),
    val stars: List<Star> = emptyList(),
    val profile: Profile? = null,
    val originalProfile: Profile? = null,
    val selected: Chat? = null,
    val entries: List<Entry> = emptyList(),
    val bubbleKeys: Map<String, String> = emptyMap(),
    val busy: Boolean = false,
    val openingId: Long = 0,
    val older: Boolean = false,
    val preview: Preview? = null,
    val security: Security? = null,
    val notice: String? = null,
    /** Opening the app: still finding out whether a session is saved, so show the logo, not the sign-in form. */
    val starting: Boolean = false
) {
    val opening get() = openingId != 0L
}

class BlissModel(app: Application) : AndroidViewModel(app) {
    internal data class CallRequest(val chat: Chat, val video: Boolean? = null, /** Asked for on the home screen. */ val home: Boolean = false)
    internal val callTarget = MutableStateFlow<CallRequest?>(null)
    /** A call answered from its notification: the call screen answers it as soon as the call shows up. */
    internal val answerCall = MutableStateFlow<String?>(null)
    /** A call is on screen (ringing or connected), so showing over the lock screen ends with it. */
    internal val callOnScreen = MutableStateFlow(false)
    /** Taken with the camera button and waiting for a chat. */
    internal val captured = MutableStateFlow<Shot?>(null)
    /** Recorded with the main button and waiting for its chats. */
    internal val voiceTaken = MutableStateFlow<VoiceClip?>(null)
    /** Taken for My status and waiting for the Updates screen to open it. */
    internal val statusShot = MutableStateFlow<Shot?>(null)
    /** Filming without holding the button; it goes on from screen to screen. */
    /** The voice recorder behind the main button. Like the quick video it belongs to the whole app. */
    internal val mic = MicRig(app, app::say) { voiceTaken.value = it }
    internal val freeClip = FreeClip(app) { shot, status -> if (status) statusShot.value = shot else captured.value = shot }
    internal fun requestCall(chat: Chat, video: Boolean? = null, home: Boolean = false) {
        callTarget.value = CallRequest(chat, video, home)
    }
    /** The call you are in. */
    internal val liveCall = MutableStateFlow<LiveCall?>(null)
    /** Goes up when the call is asked for again. */
    internal val callReturns = MutableStateFlow(0)
    // N58: several accounts. Each slot has its own session, offline library, outbox and sticker cache.
    private val accountStore = AccountStore(app)
    @Volatile private var slot = accountStore.active
    internal val accounts = MutableStateFlow(accountStore.list())
    internal val activeSlot get() = slot
    /** Where "Cancel" on the sign-in page returns after Add account. */
    @Volatile private var returnSlot: Int? = null
    internal val canCancelAdd get() = returnSlot != null
    private val offline = OfflineCache(app, slotSpace(slot))
    private val openSequence = java.util.concurrent.atomic.AtomicLong()
    // Saved messages of the chats most likely to be opened, already read from the phone's store: opening is instant.
    private val recentRows = android.util.LruCache<String, List<Entry>>(48)
    private val recentThumbnails = android.util.LruCache<String, ChatThumbnails>(3)
    internal fun thumbnails(id: String): ChatThumbnails =
        recentThumbnails.get(id) ?: ChatThumbnails().also { recentThumbnails.put(id, it) }

    // The last checked encryption state of each chat: its composer works at once. Sending always checks again.
    private val knownSecurity = java.util.concurrent.ConcurrentHashMap<String, Security>()

    /** A chat's newest rows from the phone alone: the saved copy, plus what only memory may hold. Keeps the warm copy current. */
    private fun localRows(tag: String, chat: String): List<Entry> {
        val rows = mergeLocal(recentRows.get(chat).orEmpty(), offline.messages(tag, chat), nowSeconds()).takeLast(100)
        if (rows.isNotEmpty()) recentRows.put(chat, rows)
        return rows
    }

    private fun forgetChat(id: String) {
        previews.remove(id)
        deviceLists.remove(id)
        knownSecurity.remove(id)
        recentRows.remove(id)
        recentThumbnails.remove(id)?.evictAll()
        pendingTexts.update { list -> list.filterNot { it.chat == id } }
    }


    private val queue = DeliveryQueue(app).also { it.use(slotSpace(slot)) }
    internal val outbox = queue.items
    internal val deliveryWaits = MutableStateFlow<Map<String, Int>>(emptyMap())
    internal val deliveryOffline = MutableStateFlow(false)
    internal val reminders = MutableStateFlow<List<Reminder>>(emptyList())
    internal val outboxEnabled = MutableStateFlow(true) // queue texts while offline, like WhatsApp
    internal val scheduledEnabled = MutableStateFlow(false)
    /** What is still to be sent later, in every chat. */
    internal val waiting = MutableStateFlow<List<Scheduled>>(emptyList())
    /** Two lists read at once must not land in the wrong order. */
    private fun readWaiting(service: BlissApi, early: Boolean) = synchronized(waiting) {
        val account = state.value.account ?: return@synchronized
        val rows = sealAgain(service, account.id, deviceKeys(), state.value.chats, early)
        if (state.value.account == account) waiting.value = rows
    }
    private fun keepReminders() { runCatching { Reminders(getApplication<Application>()).keep(reminders.value) } }

    /** [design] as the chat theme page knows it, or null to stop sharing. */
    internal fun shareStyle(chat: Chat, design: Int?) = runRequest {
        val s = state.value
        val rev = checkNotNull(api).shareStyle(chat, design?.plus(1) ?: 0, design?.let(::themeName))
        fun Chat.updated() = if (id == chat.id) copy(sharedStyle = design?.plus(1) ?: 0, sharedStyleRev = rev) else this
        s.copy(selected = s.selected?.updated(), chats = s.chats.map { it.updated() },
            notice = if (design == null) "Everyone has their own style again." else "Everyone here sees this style now.")
    }
    /** By chat: what it counts down to, once its message has been read. */
    internal val countdowns = MutableStateFlow<Map<String, Countdown>>(emptyMap())

    /** Finds the name and date in the message: on screen, saved on this phone, or asked for once. */
    internal suspend fun readCountdown(chat: Chat) = withContext(Dispatchers.IO) {
        val service = api ?: return@withContext
        val place = "countdown:${chat.id}"
        val id = chat.countdown ?: return@withContext
        val tag = runCatching { service.sessionTag() }.getOrNull() ?: return@withContext
        if (id == "0") {
            countdowns.update { it - chat.id }
            runCatching { offline.remove(tag, place) }
            return@withContext
        }
        val before = (id.toLongOrNull() ?: return@withContext).plus(1).toString()
        fun List<Entry>.named() = find { it.id == id }?.countdown(chat.countdownWho)
        val known = state.value.entries.named()
            ?: runCatching { offline.get(tag, place, Countdown::class.java) }.getOrNull()?.takeIf { it.message == id }?.copy(who = chat.countdownWho)
            ?: runCatching { offline.messages(tag, chat.id, before) }.getOrNull()?.named()
            ?: runCatching {
                val keys = deviceKeys()
                val directory = service.directory(owner(), chat)
                val identity = keys.linked()
                val reader = recovery
                service.history(chat, before) { directory.decrypt(it, identity, reader) }.named()
            }.getOrNull() ?: return@withContext
        if (api !== service) return@withContext
        countdowns.update { it + (chat.id to known) }
        runCatching { offline.put(tag, place, known) }
    }

    /** Null takes it away. A new name or date is a new message; another character isn't. */
    internal fun setCountdown(chat: Chat, next: Countdown?) {
        viewModelScope.launch {
            val old = countdowns.value[chat.id]?.takeIf { it.message == chat.countdown }
            val result = runCatching {
                val service = api ?: throw MessagingError("Sign in again.")
                val message = when {
                    next == null -> "0"
                    old != null && old.name == next.name && old.day() == next.day() -> old.message
                    else -> postCard(chat.id, MessageCard.Event(next.name, next.start, allDay = true))
                }
                withContext(Dispatchers.IO) { service.countdown(chat, message, next?.who ?: 0) }
                if (api !== service) return@launch
                message
            }
            val message = result.getOrNull()
            if (message == null) {
                val error = result.exceptionOrNull()
                if (error is CancellationException) throw error
                state.update { it.copy(notice = (error as? MessagingError)?.detail ?: "The countdown was not changed. Check your connection.") }
                return@launch
            }
            countdowns.update { if (next == null) it - chat.id else it + (chat.id to next.copy(message = message)) }
            fun Chat.updated() = if (id == chat.id) copy(countdown = message, countdownWho = next?.who ?: 0) else this
            state.update { s -> s.copy(selected = s.selected?.updated(), chats = s.chats.map { it.updated() }) }
            state.first { !it.busy }
            state.value.selected?.takeIf { it.id == chat.id }?.let { open -> runRequest { load(open) } }
        }
    }
    @Volatile private var recentDirectory: Directory? = null
    /** Each chat's device list as the server last gave it, so a message needs one trip instead of two. */
    private val deviceLists = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun freshDevices(service: BlissApi, chat: Chat) =
        service.directory(owner(), chat).also { if (api === service) deviceLists[chat.id] = it.snapshot }

    private fun keptDevices(service: BlissApi, chat: Chat): Directory? = runCatching {
        val saved = deviceLists[chat.id] ?: if (chat.group) null else offline.get(service.sessionTag(), "directory:${chat.id}", String::class.java)
        saved?.let { Directory(owner(), chat, org.json.JSONObject(it)) }
    }.getOrNull()

    /** The kept list, if a message can go out with it: the server checks it, and it is the one this phone settled on. */
    private fun sendingDevices(service: BlissApi, chat: Chat, me: Identity, members: List<Member>): Directory? =
        keptDevices(service, chat)?.takeIf { kept ->
            kept.checked && kept.security(me, deviceKeys().approved(chat.id)).let { it.linked && it.approved && it.warning == null } &&
                (!chat.group || runCatching { kept.checkMembers(members) }.isSuccess)
        }

    /** Sends with the [kept] device list. When that turns out to be an old one, nothing was sent, and it goes again with the new one. */
    private fun sendKept(service: BlissApi, chat: Chat, me: Identity, kept: Directory, members: List<Member>, send: (Directory, Security, Boolean) -> String): String {
        val keys = deviceKeys()
        try { return send(kept, kept.security(me, keys.approved(chat.id)), true) }
        catch (e: ApiFailure) { if (!e.staleDevices) throw e }
        val fresh = freshDevices(service, chat)
        if (chat.group) fresh.checkMembers(members)
        val now = keys.settle(fresh, me)
        state.update { if (it.selected?.id == chat.id && it.security != null) it.copy(security = now) else it }
        return send(fresh, now, false)
    }

    fun chatPreference(chat: Chat, key: String, value: Any) = runRequest {
        val s = state.value
        val service = checkNotNull(api)
        val current = s.chats.firstOrNull { it.id == chat.id } ?: throw MessagingError("Refresh your chats.")
        val updated = service.chatPreference(current, key, value)
        notificationTag(updated)?.let { tag ->
            MessageAlerts(getApplication<Application>()).preferenceChanged(tag, updated)
        }
        val rows = s.chats.map { if (it.id == updated.id) updated else it }
        val sorted = if (key == "pinned" || key == "archived") {
            try { service.chats() }
            catch (e: Exception) {
                if (e is ApiFailure && e.status == 401) throw e
                rows.sortedByDescending { it.pinned }
            }
        } else rows
        s.copy(chats = sorted, selected = s.selected?.let { open ->
            if (open.id == updated.id) sorted.find { it.id == updated.id } ?: updated else open
        })
    }

    fun timer(seconds: Long) = runRequest {
        val s = state.value
        val chat = checkNotNull(s.selected)
        checkNotNull(api).timer(chat, seconds)
        val updated = chat.copy(timer = seconds)
        s.copy(selected = updated, chats = s.chats.map { if (it.id == chat.id) updated else it })
    }

    fun groupPhoto(chat: Chat, uri: Uri?) = runRequest {
        val s = state.value
        require(s.selected?.id == chat.id && s.members.any { it.self && it.admin })
        val bytes = if (uri == null) byteArrayOf() else {
            require(uri.scheme == "content")
            resolver.openInputStream(uri)?.use { profileJpeg(readDocument(it, null)) }
                ?: throw MessagingError("Unable to open the image.")
        }
        val updated = chat.copy(avatar = checkNotNull(api).groupPhoto(chat, bytes))
        s.copy(selected = updated, chats = s.chats.map { if (it.id == chat.id) updated else it })
    }

    fun reports() = runRequest {
        val s = state.value
        require(s.members.singleOrNull { it.self }?.admin == true)
        s.copy(reports = checkNotNull(api).reports(checkNotNull(s.selected)))
    }

    fun moderate(item: Report, remove: Boolean) = runRequest {
        val s = state.value
        val chat = checkNotNull(s.selected)
        val service = checkNotNull(api)
        require(s.members.singleOrNull { it.self }?.admin == true && item in s.reports.orEmpty())
        service.moderate(chat, item.id, remove)
        val next = s.copy(reports = s.reports.orEmpty() - item)
        if (!remove) next else try { load(chat, next) }
        catch (e: Exception) {
            if (e is ApiFailure && e.status == 401) throw e
            next.copy(entries = emptyList(), preview = null, reports = null, notice = "Removed. Refresh the group.")
        }
    }

    fun closePanel() {
        state.update { if (it.busy) it else it.copy(reports = null, scheduled = null) }
    }

    fun openReminder(chat: Chat, item: Reminder) = runRequest {
        require(chat.id == item.chat && !chat.group)
        load(chat, state.value.copy(selected = null), focus = item.message)
    }

    fun clearFocus() = state.update { it.copy(focusMessage = null) }

    private fun remindOnline(item: Reminder, due: Long) = runRequest {
        checkNotNull(api).remind(item, due)
        reminders.update { rows ->
            (rows.filterNot { it.message == item.message } +
                listOfNotNull(item.copy(due = due).takeIf { due != 0L })).sortedBy { it.due }
        }
        keepReminders()
        state.value.copy(notice = if (due == 0L) "Reminder removed." else "Reminder saved.")
    }

    fun scheduled() = runRequest {
        val s = state.value
        val chat = checkNotNull(s.selected)
        val service = checkNotNull(api)
        val dir = service.directory(owner(), chat)
        val identity = deviceKeys().linked()
        val rows = service.scheduled(chat).map { item ->
            val preview = item.envelope?.let {
                runCatching { dir.decrypt(org.json.JSONObject().put("isOwn", true).put("e2ee", it), identity, recovery).text }.getOrNull()
            }
            Scheduled(item.id, item.due, item.revision, item.state, item.envelope, preview, chat.id, item.reason)
        }
        s.copy(scheduled = rows)
    }

    fun changeSchedule(item: Scheduled, due: Long) = runRequest {
        val s = state.value
        val chat = checkNotNull(s.selected)
        val service = checkNotNull(api)
        require(item in s.scheduled.orEmpty())
        val envelope = if (due == 0L) null else {
            val keys = deviceKeys()
            val dir = service.directory(owner(), chat)
            val me = keys.linked() ?: throw MessagingError("Link this phone first.")
            val row = org.json.JSONObject().put("isOwn", true).put("e2ee", checkNotNull(item.envelope))
            val content = dir.decrypt(row, me, recovery)
            require(content.readable && content.card == null && content.media == null && content.once == null)
            dir.encrypt(me, keys.settle(dir, me).fingerprint, content.text, fx = content.fx)
        }
        service.schedule(chat, item.id, due, item.revision, envelope)
        runCatching { readWaiting(service, early = false) }
        s.copy(scheduled = null, notice = if (due == 0L) "Schedule cancelled." else "Message rescheduled.")
    }

    fun deferText(due: Long) = runRequest {
        val s = state.value
        val chat = checkNotNull(s.selected)
        val draft = checkNotNull(drafts.value[chat.id])
        val text = draft.text.trim()
        require(!chat.group && !chat.self && !chat.blocked && draft.file == null && draft.card == null && validEdit(text))
        val service = checkNotNull(api)
        val keys = deviceKeys()
        val me = keys.linked() ?: throw MessagingError("Link this phone first.")
        val directory = if (due == 0L) recentDirectory?.takeIf { it.chat.id == chat.id && it.owner == owner() }
            ?: throw MessagingError("Refresh the chat first.") else service.directory(owner(), chat)
        val approved = keys.settle(directory, me).fingerprint
        val envelope = directory.encrypt(me, approved, text, fx = draft.fx)
        if (envelope.toString().toByteArray().size > 65000) throw MessagingError("Message too large.")
        val id = java.util.UUID.randomUUID().toString()
        if (due == 0L) {
            require(chat.encrypted && outboxEnabled.value)
            queue.restore(service.sessionTag())
            val item = PendingText(id, chat.id, approved, envelope, draft.reply)
            queue.replace(item, item)
        } else {
            require(draft.reply == null && scheduledEnabled.value)
            try { service.schedule(chat, id, due, 0, envelope) }
            catch (e: ApiFailure) { throw e }
            catch (_: java.io.IOException) {
                throw MessagingError("Schedule unconfirmed. Check Scheduled messages before trying again.")
            }
            runCatching { readWaiting(service, early = false) }
        }
        drafts.update { it - chat.id }
        s.copy(notice = if (due == 0L) "Queued for delivery while Bliss is open." else "It goes out ${soonTime(due)}.")
    }

    internal fun updateQueue(item: PendingText, cancel: Boolean) = runRequest {
        val pending = outbox.value.find { it.id == item.id }
        if (pending == null) return@runRequest state.value.copy(notice = "Delivery already completed. Check the conversation.")
        if (cancel || pending.status == "Needs review")
            queue.replace(pending, pending.marked(if (cancel) "Cancelling" else "Retry"))
        state.value
    }

    // The foreground session owns retries. No work is started from a locked screen.
    suspend fun deliveryLoop(account: Account) = withContext(Dispatchers.IO) {
        val service = api ?: return@withContext
        var refreshAt = 0L
        var rounds = 0
        val retries = DeliveryRetries()
        val network = getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java)
        var previousNetwork = network?.activeNetwork
        var refresh: kotlinx.coroutines.Job? = null
        var probeAt = 0L
        var probeWait = 8000L
        var nearAt = 0L
        while (isActive && state.value.account == account && api === service) {
            val now = android.os.SystemClock.elapsedRealtime()
            // A LAN server can be reachable without validated public internet.
            val active = network?.activeNetwork
            val changed = active != previousNetwork
            previousNetwork = active
            if (changed) { Reach.answered(); probeWait = 8000L } // a new network: try the server again
            if (changed) { service.near.way.resume(); nearAt = 0L } // and the way there is a different one
            // The server isn't answering: work from the phone and check back, less and less often (battery).
            if (Reach.down && network != null && active != null && now >= probeAt) {
                probeAt = now + probeWait
                probeWait = (probeWait * 2).coerceAtMost(60_000L)
                runCatching { service.health() }
            }
            if (!Reach.down) probeWait = 8000L
            val wasOffline = deliveryOffline.value
            deliveryOffline.value = (network != null && active == null) || Reach.down
            if (deliveryOffline.value) {
                delay(1500)
                continue
            }
            // Which way to the server is faster from here? Now and then, as networks change their minds.
            if (now >= nearAt) {
                nearAt = now + 15 * 60_000L
                launch { runCatching { service.findNearest() } }
            }
            // Messages the chat list shows as not yet delivered to this phone: confirm them once (the sender's
            // second tick), like WhatsApp does as soon as messages reach the phone.
            val undelivered = state.value.chats.filter { c -> c.pendingDelivery != null && deliveredSent[c.id] != c.pendingDelivery }
            if (undelivered.isNotEmpty()) runCatching { service.deliver(undelivered) }
                .onSuccess { undelivered.forEach { c -> deliveredSent[c.id] = c.pendingDelivery!! } }
            if (wasOffline && service.near.using == null) service.near.way.resume()
            if (wasOffline) replayOps(force = true)
            else if (offlineOps.value.any { it.failure == null }) replayOps()
            if (wasOffline) backOnline()
            if (changed || wasOffline) {
                refreshAt = 0L
                syncRequests.trySend(Unit)
            }
            if (now >= refreshAt && !state.value.busy && refresh?.isActive != true) {
                refreshAt = now + 60000
                val client = runCatching { service.snapshot() }.getOrNull()
                if (client != null) refresh = launch {
                    val job = kotlinx.coroutines.currentCoroutineContext()
                    fun current() = job.isActive && api === service && state.value.account == account
                    val previous = reminders.value
                    // What was answered in a notification goes first, so it doesn't come back.
                    runCatching { Reminders(getApplication<Application>()).sync(client) }.onSuccess {
                        if (current()) reminders.compareAndSet(previous, it)
                    }
                    job.ensureActive()
                    runCatching { client.capability("outbox") }.onSuccess { if (current()) {
                        outboxEnabled.value = it
                        runCatching { offline.put(client.sessionTag(), "outbox", it) }
                    } }
                    job.ensureActive()
                    runCatching { client.capability("scheduled") }.onSuccess { if (current()) scheduledEnabled.value = it }
                    job.ensureActive()
                    // Before its time only now and then: somebody's new phone is rare.
                    if (scheduledEnabled.value) runCatching { readWaiting(client, early = rounds++ % 10 == 0) }
                }
            }
            val waiting = retries.waits(outbox.value, now, changed)
            deliveryWaits.value = waiting
            if (!state.value.busy && outbox.value.isNotEmpty()) {
                access.withLock {
                    if (api !== service || state.value.account != account || state.value.busy) return@withLock
                    val item = outbox.value.nextDelivery { it.id !in waiting }
                        ?: return@withLock
                    try {
                        val outcome = queue.deliver(service, account.id, deviceKeys(), item)
                        queue.replace(item, null)
                        pendingTexts.update { list -> list.filterNot { it.id == item.id } }
                        if (item.status == "Cancelling") state.update {
                            it.copy(notice = if (outcome == "sent") "Message was already sent." else "Queued message cancelled.")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (e is ApiFailure && e.status == 401) {
                            state.value = expired(state.value)
                            return@withLock
                        }
                        if (item.status != "Cancelling" && (e is MessagingError ||
                                e is ApiFailure && e.status in listOf(400, 403, 404, 409))) {
                            runCatching { queue.replace(item, item.marked("Needs review")) }
                                .onFailure { retries.failed(item, android.os.SystemClock.elapsedRealtime()) }
                        } else {
                            retries.failed(item, android.os.SystemClock.elapsedRealtime())
                        }
                    }
                }
            }
            delay(if (outbox.value.isEmpty()) 2500 else 1000)
        }
    }

    fun cacheEnabled(enabled: Boolean) = runRequest {
        if (enabled) {
            val tag = checkNotNull(api).sessionTag()
            offline.enable(tag)
            offline.home(tag, LocalHome(checkNotNull(state.value.account), state.value.chats))
        } else {
            offline.disable()
            previews.clear()
            recentRows.evictAll()
            recentThumbnails.evictAll()
        }
        state.value.copy(cacheEnabled = enabled, cached = emptyList(), cacheBytes = 0)
    }

    fun forgetOffline(ids: Set<String>) = runRequest {
        val tag = checkNotNull(api).sessionTag()
        offline.forget(tag, ids)
        ids.forEach { recentRows.remove(it); recentThumbnails.remove(it)?.evictAll() }
        state.value.copy(cached = offline.read(tag, summary = true), cacheBytes = offline.bytes())
    }

    fun offlineHistory() = runRequest {
        val service = checkNotNull(api)
        if (!service.hasSession()) return@runRequest expired(state.value)
        state.value.copy(page = Page.Offline, cached = offline.read(service.sessionTag()))
    }

    /** The saved call history, read from the on-device cache without any network — for instant display. */
    fun cachedCalls(): List<RecentCall> {
        val service = api ?: return emptyList()
        return runCatching { offline.get(service.sessionTag(), "calls", Array<RecentCall>::class.java)?.toList() }.getOrNull() ?: emptyList()
    }

    fun calls() {
        // Show the saved call history at once, then refresh in the BACKGROUND without the busy flag —
        // so opening or switching tabs is never blocked while calls load.
        val service = api ?: return
        val saved = runCatching { offline.get(service.sessionTag(), "calls", Array<RecentCall>::class.java)?.toList() }.getOrNull()
        state.update { it.copy(page = Page.Calls, calls = saved ?: it.calls) }
        viewModelScope.launch(Dispatchers.IO) {
            val rows = try {
                if (deliveryOffline.value) return@launch
                service.calls().also { runCatching { offline.put(service.sessionTag(), "calls", it.toTypedArray()) } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { return@launch }
            state.update { it.copy(calls = rows) }
        }
    }

    /** Stickers and GIFs being sent: each shows in the chat at once, like a message, with its own X. Sent in order. */
    internal data class PendingSticker(val key: Long, val chat: String, val kind: String, val id: String, val emoji: Boolean,
                                       val preview: Bitmap? = null,
                                       /** The sticker itself when it is sent on from a chat; [id] is then empty unless it is a saved one. */
                                       val data: ByteArray? = null) {
        val gif get() = kind == "gif"
        val bubbleKey get() = "sticker-sending-$key"
    }
    internal val pendingStickers = MutableStateFlow<List<PendingSticker>>(emptyList())
    private val stickerKeys = java.util.concurrent.atomic.AtomicLong()
    private val stickerWorker = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var activeSticker = 0L
    internal val stickerUsage = StickerUsage(app.getSharedPreferences("sticker-usage", 0))
    /** Ask before sending a sticker or GIF (Settings › Chats); on unless turned off. */
    internal val confirmStickers = MutableStateFlow(app.getSharedPreferences("connection", 0).getBoolean("confirm-stickers", true))
    internal fun setConfirmStickers(on: Boolean) {
        confirmStickers.value = on
        getApplication<Application>().getSharedPreferences("connection", 0).edit().putBoolean("confirm-stickers", on).apply()
    }

    /** Saved sticker ids, remembered per account so the sticker tab opens filled; refreshed in the background. */
    internal val savedStickers = MutableStateFlow<List<String>?>(null)
    private val stickerLibrary = app.getSharedPreferences("sticker-library", 0)
    private val stickerMemory = object : android.util.LruCache<String, ByteArray>(6 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
    }
    private val stickerDir get() = java.io.File(getApplication<Application>().noBackupFilesDir, "stickers" + slotSpace(slot))

    internal fun cachedStickerIds(account: String): List<String>? {
        if (savedStickers.value == null) savedStickers.value = stickerLibrary.getString(account, null)
            ?.split(',')?.filter { it.matches(Regex("[a-f0-9]{32}")) }
        return savedStickers.value
    }
    internal fun rememberStickerIds(account: String, ids: List<String>) {
        savedStickers.value = ids
        stickerLibrary.edit().putString(account, ids.joinToString(",")).apply()
    }

    /** A saved sticker's bytes: memory, then this phone's private storage, then the server. Wiped on sign-out. */
    internal fun stickerBytes(id: String): ByteArray {
        require(id.matches(Regex("[a-f0-9]{32}")))
        stickerMemory.get(id)?.let { return it }
        val file = java.io.File(stickerDir, id)
        val bytes = runCatching { file.takeIf { it.length() in 1..(1L shl 20) }?.readBytes() }.getOrNull()
            ?: checkNotNull(api).libraryFile(id, false).also { data ->
                runCatching { stickerDir.mkdirs(); java.io.File(stickerDir, "$id.part").apply { writeBytes(data); renameTo(file) } }
            }
        stickerMemory.put(id, bytes)
        return bytes
    }

    internal fun forgetSticker(id: String) {
        stickerMemory.remove(id)
        runCatching { java.io.File(stickerDir, id).delete() }
        savedStickers.value?.let { ids -> savedStickers.value = ids - id }
    }

    /** Which saved sticker this picture is, as far as this phone knows; null when it isn't one. */
    internal fun savedSticker(plain: ByteArray): String? = savedStickers.value.orEmpty().firstOrNull { id ->
        stickerMemory.get(id)?.contentEquals(plain) ?: java.io.File(stickerDir, id).let { it.length() == plain.size.toLong() && runCatching { it.readBytes().contentEquals(plain) }.getOrDefault(false) }
    }

    /** Keeps a sticker from a chat. New ones go first; one you already have keeps its place. */
    internal fun saveSticker(plain: ByteArray): String {
        val service = checkNotNull(api)
        val id = try { service.addSticker(plain) }
        catch (e: ApiFailure) { service.addSticker(if (e.status == 400) stickerPng(plain) ?: throw e else throw e) }
        stickerMemory.put(id, plain.copyOf())
        runCatching { stickerDir.mkdirs(); java.io.File(stickerDir, "$id.part").apply { writeBytes(plain); renameTo(java.io.File(stickerDir, id)) } }
        orderStickers { ids -> if (id in ids) ids else listOf(id) + ids }
        return id
    }

    internal fun stickerToTop(id: String) {
        checkNotNull(api).stickerToTop(id)
        orderStickers { ids -> listOf(id) + (ids - id) }
    }

    internal fun dropSticker(id: String) {
        checkNotNull(api).removeSticker(id)
        stickerUsage.forget(id)
        forgetSticker(id)
        orderStickers { it - id }
    }

    private fun orderStickers(change: (List<String>) -> List<String>) {
        val account = state.value.account?.id ?: return
        rememberStickerIds(account, change(cachedStickerIds(account).orEmpty()))
    }

    /** This account's sticker cache only; other signed-in accounts keep theirs. */
    private fun clearStickerCache() {
        stickerMemory.evictAll()
        savedStickers.value = null
        state.value.account?.id?.let { stickerLibrary.edit().remove(it).apply() }
        runCatching { stickerDir.deleteRecursively() }
    }

    fun attachLibrary(chat: Chat, kind: String, id: String, emoji: Boolean = false, preview: Bitmap? = null, data: ByteArray? = null) {
        if (kind !in setOf("sticker", "gif")) return
        // The bubble appears before anything is downloaded; tapping again queues another, like sending messages quickly.
        pendingStickers.update { it + PendingSticker(stickerKeys.incrementAndGet(), chat.id, kind, id, emoji, preview, data) }
        drainStickers()
    }

    /** Stop one sticker: the one being sent is cancelled, a waiting one is simply dropped. */
    internal fun cancelSticker(key: Long) {
        if (key == activeSticker && sendingMedia.value) stopSending()
        else pendingStickers.update { list -> list.filterNot { it.key == key } }
    }

    private fun drainStickers() {
        if (!stickerWorker.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                while (true) {
                    val next = pendingStickers.value.firstOrNull() ?: break
                    // Offline: the bubble stays with its spinner and goes out when the connection is back.
                    deliveryOffline.first { !it }
                    state.first { !it.busy }
                    if (pendingStickers.value.none { it.key == next.key }) continue // cancelled while waiting
                    val chat = state.value.selected?.takeIf { it.id == next.chat } ?: state.value.chats.find { it.id == next.chat }
                    if (chat == null) { pendingStickers.update { l -> l.filterNot { it.key == next.key } }; continue }
                    val done = kotlinx.coroutines.CompletableDeferred<Unit>()
                    stopBatch = false
                    activeSticker = next.key
                    sendingMedia.value = true
                    var again = false
                    val accepted = tryRequest({ done.complete(Unit) }) {
                        try { sendLibrary(chat, next) }
                        catch (e: java.io.IOException) {
                            if ((e is ApiFailure && !Reach.down) || e is SSLException || stopBatch) throw e
                            again = true // connection dropped: keep it queued and try again
                            state.value
                        }
                        finally {
                            sendingMedia.value = false
                            activeSticker = 0
                            if (!again) pendingStickers.update { l -> l.filterNot { it.key == next.key } }
                        }
                    }
                    if (accepted) done.await() else sendingMedia.value = false
                    if (again) delay(3000)
                }
            } finally { stickerWorker.set(false) }
            if (pendingStickers.value.isNotEmpty()) drainStickers()
        }
    }

    private fun sendLibrary(chat: Chat, item: PendingSticker): Screen {
        val gif = item.gif
        if (drafts.value[chat.id]?.file != null) throw MessagingError("Finish your existing attachment first.")
        if (chat.blocked) throw MessagingError("Unblock this contact first.")
        val data = item.data?.copyOf() ?: if (item.emoji) emojiSticker(item.id) else if (gif) checkNotNull(api).libraryFile(item.id, true) else stickerBytes(item.id)
        if (stopBatch) throw TransferStopped()
        if (!gif && item.preview == null) {
            val still = runCatching { scaledPhoto(data, 240) }.getOrNull()
            pendingStickers.update { l -> l.map { if (it.key == item.key) it.copy(preview = still) else it } }
        }
        val webp = !gif && isWebp(data) // animated stickers stay WebP
        val doc = Document(null, if (gif) "gif.mp4" else if (webp) "sticker.webp" else "sticker.png",
            if (gif) "video/mp4" else if (webp) "image/webp" else "image/png", data.size.toLong(), data, kind = item.kind)
        // Typed text stays in the box.
        val typed = drafts.value[chat.id]
        sendOne(chat, Draft(reply = typed?.reply, file = doc), bubbleKey = item.bubbleKey)?.let { return it }
        // It is a message now. Everything below only tidies up, and may take seconds.
        pendingStickers.update { l -> l.filterNot { it.key == item.key } }
        if (!gif && item.id.isNotEmpty()) state.value.account?.let { stickerUsage.load(it.id); stickerUsage.record(if (item.emoji) "e:${item.id}" else item.id) }
        drafts.update { if (typed == null || typed.text.isBlank()) it - chat.id else it + (chat.id to typed.copy(reply = null)) }
        val service = checkNotNull(api)
        return try {
            val refreshed = service.chats()
            // Only reload the chat if it is still the one on screen; never pull the person back into it.
            val now = state.value
            if (now.selected?.id == chat.id && now.page == Page.History) load(refreshed.find { it.id == chat.id } ?: chat, now.copy(chats = refreshed))
            else now.copy(chats = refreshed)
        } catch (e: Exception) {
            if (e is ApiFailure && e.status == 401) throw e
            state.value.copy(notice = "Sent. Refresh to see the latest messages.")
        }
    }

    private val sentRows = SentRows()
    internal val sentThumbs = java.util.concurrent.ConcurrentHashMap<String, Bitmap>()
    /** How long the videos seen since the app started are, in milliseconds, for the label on them. */
    internal val clipLengths = java.util.concurrent.ConcurrentHashMap<String, Long>()
    /** Decrypted GIFs that are playing or were just on screen; small, and cleared on sign-out. */
    internal val gifCache = object : android.util.LruCache<String, ByteArray>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ByteArray) = value.size
        override fun entryRemoved(evicted: Boolean, key: String, old: ByteArray, new: ByteArray?) { if (old !== new) old.fill(0) }
    }
    /** Sticker messages known to be still pictures, so they aren't fetched again to look for an animation. */
    internal val stillStickers: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val prefs = app.getSharedPreferences("connection", 0)
    private val state = MutableStateFlow(Screen())
    internal val pendingAlert = MutableStateFlow<AlertRoute?>(null)
    val screen = state.asStateFlow()
    /** Screenshot tests only: show a prepared screen without a server. */
    @androidx.annotation.VisibleForTesting internal fun preview(screen: Screen) { state.value = screen }
    private val progress = MutableStateFlow("" to 0)
    val transfer = progress.asStateFlow()
    internal val transfers = TransferControl()
    internal val retry = MutableStateFlow<TransferRetry?>(null)

    /** What a restart would lose: a call, something being sent, words or photos not sent yet, a half-finished sign-up. */
    private val holding: () -> Boolean = {
        state.value.busy || callOnScreen.value || VoicePlayer.on || sendingMedia.value || uploads.value.isNotEmpty() || transfers.active.value != null || pendingStickers.value.isNotEmpty() ||
            pendingTexts.value.isNotEmpty() || freeClip.on || mic.recording || captured.value != null || statusShot.value != null || voiceTaken.value != null || pending != null || challenge.isNotEmpty() ||
            drafts.value.values.any { it.text.isNotBlank() || it.file != null || it.card != null }
    }

    override fun onCleared() {
        if (AppUpdater.busy === holding) AppUpdater.busy = null
        transfers.active.value?.cancel()
        uploads.value.forEach { it.job.cancel() }
        offline.close()
        super.onCleared()
    }

    internal fun retryTransfer(request: TransferRetry) {
        val current = state.value
        if (current.busy || current.selected?.id != request.chat || current.page != Page.History ||
            !retry.compareAndSet(request, null)) return
        if (request.message != null) {
            if (request.destination != null) fetchMedia(request.chat, request.message, request.destination)
            else openMedia(request.chat, request.message)
        }
        else if (request.draft != null && drafts.value[request.chat] === request.draft) send()
        else state.update { it.copy(notice = "Draft changed. Review the attachment before sending.") }
    }

    private fun <T> retryable(request: TransferRetry, work: () -> T): T {
        try {
            return work()
        } catch (e: java.io.IOException) {
            if (!e.canRetryTransfer()) throw e
            retry.value = request
            val action = if (request.draft != null) "Upload" else "Download"
            throw MessagingError(if (e is TransferStopped) "$action cancelled." else "$action interrupted.")
        }
    }
    private var api: BlissApi? = null
    private var challenge = ""
    private var recovery: ReaderKey? = null
    /** GET /security, for the recovery reminder and Settings › Account. Null until read. */
    internal val accountSecurity = MutableStateFlow<AccountSecurity?>(null)
    private val access = Mutex()
    private val drafts = MutableStateFlow<Map<String, Draft>>(emptyMap())
    val draftState = drafts.asStateFlow()
    // Keep the registration form only in memory while the email code is pending.
    private var pending: Form? = null
    val challengeEmail get() = pending?.email.orEmpty()
    val challengeName get() = pending?.name.orEmpty()

    /** Bumped whenever messages are saved on the phone, so readable previews of encrypted chats refresh. */
    internal val savedEpoch = MutableStateFlow(0)
    private val deliveredSent = java.util.concurrent.ConcurrentHashMap<String, String>()

    init {
        AppUpdater.busy = holding
        viewModelScope.launch(Dispatchers.IO) { if (captured.value == null && statusShot.value == null) clearOldShots(app.cacheDir) }
        ChatText.load(app)
        val saved = prefs.getString("server", null)
        if (saved != null) {
            state.value = Screen(server = saved, starting = true)
            connect(saved, restoring = true)
        } else if (BuildConfig.DEFAULT_SERVER.isNotBlank()) {
            state.value = Screen(starting = true)
            connect(BuildConfig.DEFAULT_SERVER)  // straight to sign-in
        }
    }

    // Only one operation can own the session. A late response cannot populate
    // another server's UI or write its cookies after a switch.
    private fun runRequest(work: () -> Screen) { tryRequest(null, work) }

    /** Like runRequest, but says whether it started and calls [onFinish] once the result is applied. */
    private fun tryRequest(onFinish: (() -> Unit)?, work: () -> Screen): Boolean {
        val start = state.value
        if (start.busy) return false
        val mark = sentRows.mark()
        retry.value = null
        state.value = start.copy(busy = true, notice = null)
        viewModelScope.launch(Dispatchers.IO) {
            val result = try {
                access.withLock {
                    val next = work().copy(busy = false)
                    if (next.cacheEnabled && next.account != null && (next.account != start.account || next.chats != start.chats))
                        runCatching { offline.home(checkNotNull(api).sessionTag(), LocalHome(next.account, next.chats)) }
                    next
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: TransferStopped) {
                start.copy(notice = "Transfer cancelled.")
            } catch (e: MessagingError) {
                start.copy(notice = e.detail)
            } catch (e: ApiFailure) {
                when {
                    e.status == 401 && start.page != Page.Login ->
                        expired(start.copy(server = api?.origin?.toString().orEmpty()))
                    e.status == 401 -> start.copy(notice = "Check your email and password.")
                    // A full page explains these (GatePage); no extra notice.
                    e.reason == "ACCOUNT_PENDING" || e.reason == "ACCOUNT_BANNED" || e.reason == "MAINTENANCE" -> start.copy(notice = null)
                    e.reason == "READ_ONLY_CHAT" -> start.copy(notice = "Only Bliss can send messages.")
                    e.status == 413 -> start.copy(notice = "File exceeds the server size limit.")
                    e.status == 429 -> start.copy(notice = "Too many attempts. Please wait before retrying.")
                    e.reason == "INVALID_CODE" -> start.copy(notice = "Invalid or expired code.")
                    e.reason == "WEAK_PASSWORD" -> start.copy(notice = "That password is too easy to guess. Pick a longer or less common one.")
                    e.reason == "DEVICE_REVOKED" -> start.copy(notice = "This phone was unlinked. Check Linked Devices.")
                    e.reason == "TOO_MANY_DEVICES" -> start.copy(notice = "Remove an old device before linking another.")
                    e.reason == "NO_RECOVERY_KEY" -> start.copy(notice = "No encryption recovery key is registered.")
                    e.reason == "INVALID_ENVELOPE" -> start.copy(notice = "The device list may have changed. Refresh before retrying.")
                    e.reason == "PIN_LIMIT" -> start.copy(notice = "You can pin up to three chats. Unpin one first.")
                    e.reason == "LAST_ADMIN" -> start.copy(notice = "Promote another member before leaving.")
                    e.reason == "CHECK_MEMBERS" -> start.copy(notice = "Check the email addresses. Use registered accounts outside the group and stay within 100 members.")
                    e.reason == "ADMIN_REQUIRED" -> start.copy(notice = "Only a group admin can do that.")
                    e.reason == "REPORT_NOT_FOUND" -> start.copy(reports = null, notice = "Report already resolved. Refresh reports.")
                    e.reason == "GROUP_NOT_FOUND" -> start.copy(notice = "Group unavailable. Refresh your chats.")
                    e.status == 404 -> start.copy(notice = "Conversation or contact unavailable.")
                    e.reason == "SELECTION_CHANGED" -> start.copy(notice = "Selection changed or deletion time expired. Refresh this chat.")
                    e.reason == "INVALID_PROFILE" -> start.copy(notice = "Check your profile details.")
                    e.reason == "INVALID_PHOTO" -> start.copy(notice = "Please choose another photo.")
                    e.reason == "REMINDER_CHANGED" -> start.copy(notice = "Reminder changed on another device. Refresh and try again.")
                    e.reason == "SCHEDULE_CHANGED" -> start.copy(scheduled = null, notice = "Schedule changed. Open Scheduled messages again.")
                    e.reason == "DEVICE_REVIEW" -> start.copy(notice = "Review the current device list before sending.")
                    e.reason in setOf("INVALID_SCHEDULE_TIME", "INVALID_REMINDER_TIME") ->
                        start.copy(notice = "Pick a time between one minute and one year from now.")
                    e.status == 409 -> start.copy(notice = if (start.account == null) "Could not register. Try signing in." else "Conflict. Refresh and try again.")
                    else -> start.copy(notice = "Request failed (${e.status}). Check your details and server.")
                }
            } catch (_: SSLException) {
                start.copy(notice = "Cannot verify this server’s TLS certificate. Check its HTTPS address.")
            } catch (_: Exception) {
                start.copy(notice = "Could not complete the request. Check your connection and try again.")
            }
            state.update { current ->
                if (!start.acceptsResult(current, result)) current
                else if (!start.opening && current.entries.size > start.entries.size && result.entries === start.entries &&
                    result.page == Page.History && result.selected?.id == current.selected?.id)
                    result.copy(openingId = 0, entries = current.entries, bubbleKeys = current.bubbleKeys)
                else {
                    // Files go out beside a request: what was sent meanwhile stays, in the bubble it has.
                    val chat = result.selected?.id
                    if (chat == null || chat != current.selected?.id) result.copy(openingId = 0)
                    else result.copy(openingId = 0, entries = sentRows.over(result.entries, mark, chat),
                        bubbleKeys = result.bubbleKeys + current.bubbleKeys)
                }
            }
            onFinish?.invoke()
        }
        return true
    }

    fun connect(address: String, restoring: Boolean = false) = runRequest { open(address, restoring) }

    private fun open(address: String, restoring: Boolean): Screen {
        val origin = runCatching { serverOrigin(address) }.getOrNull()
            ?: return Screen(notice = "Enter an HTTPS address without a path, query or credentials.")
        val store = KeyStoreSession(getApplication<Application>(), origin, slot)
        val service = BlissApi(origin, SessionJar(origin, store), way = RouteMemory.way(getApplication<Application>(), origin))
        service.control = transfers
        service.progress = { label, percent -> progress.value = label to percent }
        api = service
        if (!restoring) service.health()
        check(prefs.edit().putString("server", origin.toString()).commit())
        if (service.hasSession()) {
            val tag = service.sessionTag()
            val saved = if (restoring) runCatching { offline.get(tag, "home", LocalHome::class.java) }.getOrNull() else null
            return if (saved == null) try { signedIn(service) } catch (e: java.io.IOException) {
                // No network yet and nothing saved to show: keep the logo and try again, instead of getting stuck.
                if (!restoring || (e is ApiFailure && !Reach.down) || e is SSLException) throw e
                retryStart(origin.toString())
                Screen(server = origin.toString(), starting = true)
            } else {
                queue.restore(tag)
                restoreOps(tag)
                outboxEnabled.value = runCatching { offline.get(tag, "outbox", Boolean::class.javaObjectType) }.getOrNull() != false
                homeProfile = runCatching { offline.get(tag, "profile", Profile::class.java) }.getOrNull()
                autoLink(service, saved.account)
                rememberSlot(saved.account)
                rebindAlerts(service)
                Screen(Page.Chats, origin.toString(), saved.account, chats = saved.chats, cacheEnabled = true)
            }
        }
        offline.clear()
        return Screen(Page.Login, origin.toString())
    }

    /** The server answers again: refresh an open chat that was shown from the phone, so its composer unlocks. */
    private fun backOnline() {
        viewModelScope.launch {
            api?.let { service -> withContext(Dispatchers.IO) { flushPendingReads(service) } }
            val s = state.value
            val chat = s.selected
            opsJob?.join() // let queued messages and actions reach the server before reloading the chat
            val now = state.value
            val open = now.selected
            if (now.page == Page.History && open != null && open.id == chat?.id && (now.security == null || now.security.offline) && !now.busy) open(open)
        }
    }

    private var startRetry: kotlinx.coroutines.Job? = null
    /** Opening without network and without a saved snapshot: retry every few seconds until the server answers. */
    private fun retryStart(address: String) {
        if (startRetry?.isActive == true) return
        startRetry = viewModelScope.launch {
            delay(4_000)
            if (state.value.starting && !state.value.busy) connect(address, restoring = true)
        }
    }

    private val previews = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, String>>()

    /** The last readable preview found for this chat, without disk access (avoids flicker). */
    internal fun cachedPreview(chat: Chat): String? =
        if (chat.preview != "Encrypted message") null else previews[chat.id]?.takeIf { it.first >= chat.timestamp }?.second

    /** Newest readable message saved for a chat, if it is the chat's latest message. */
    internal fun readablePreview(chat: Chat): String? = findPreview(chat)?.also { previews[chat.id] = chat.timestamp to it }
        ?: cachedPreview(chat)

    /** Is this saved message the chat's latest? What you just sent carries this phone's clock, a little off the server's. */
    private fun Chat.endsWith(row: Entry) = row.timestamp + (if (row.own && lastOwn != false) 30 else 0) >= timestamp

    private fun findPreview(chat: Chat): String? {
        val service = api ?: return null
        // The warm copy can predate messages saved in the background (a push): then read the store again.
        val rows = recentRows.get(chat.id)?.takeIf { it.isNotEmpty() && chat.endsWith(it.last()) }
            ?: runCatching { localRows(service.sessionTag(), chat.id) }.getOrNull().orEmpty()
        val last = rows.lastOrNull { !it.system && !it.deleted } ?: return null
        if (!chat.endsWith(last)) return null
        oncePreview(last)?.let { return if (last.own) "You: $it" else it }
        if (!last.readable) return null
        (last.card as? MessageCard.Rsvp)?.let { return rsvpPreview(if (last.own) "You" else last.author.ifBlank { chat.name }, it) }
        val text = last.text.takeIf { it.isNotBlank() && !it.startsWith("Encrypted message") }
            ?: (last.card as? MessageCard.Status)?.let { if (it.emoji.isNotEmpty()) "Reacted ${it.emoji} to status" else null }
            ?: last.media?.let { if (it.kind == "sticker") "Sticker" else if (it.kind == "gif") "GIF" else if (it.image) "📷 Photo" else if (it.video) "🎥 Video" else if (it.playable) "🎤 Voice message" else "📎 " + it.name }
            ?: last.card?.title ?: return null
        return if (last.own) "You: $text" else text
    }

    // Which Privacy sub-page to open first, for shortcuts such as Account → Linked devices.
    private var privacyStart = ""
    internal fun openPrivacy(start: String) { privacyStart = start; preferences() }
    internal fun takePrivacyStart() = privacyStart.also { privacyStart = "" }

    private val linkAttempts = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /**
     * Link this phone for end-to-end encryption as soon as an account is signed in, like the web client and
     * WhatsApp, instead of waiting for "Link phone" in a chat's security details. It runs once per account per
     * launch, in the background; if it fails the manual button stays as the fallback.
     */
    private fun autoLink(service: BlissApi, user: Account) {
        if (android.os.Build.VERSION.SDK_INT < 31) return
        val server = service.origin.toString()
        if (!linkAttempts.add(server + "|" + user.id)) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val keys = DeviceKeys(getApplication<Application>(), server, user.id)
            if (keys.linked() != null) return@launch
            val linked = runCatching { keys.link(service) }.isSuccess
            if (linked && api === service && state.value.account?.id == user.id) syncEpoch.update { it + 1 }
        }
    }

    private fun signedIn(service: BlissApi): Screen {
        try {
            val user = service.session()
            queue.restore(service.sessionTag())
            restoreOps(service.sessionTag())
            val chats = service.chats()
            val tag = service.sessionTag()
            runCatching {
                offline.prepare(tag)
                offline.home(tag, LocalHome(user, chats))
            }
            autoLink(service, user)
            rememberSlot(user)
            rebindAlerts(service)
            return Screen(Page.Chats, service.origin.toString(), user, chats = chats, cacheEnabled = offline.enabled(tag))
        } catch (e: java.io.IOException) {
            if ((e is ApiFailure && !Reach.down) || e is SSLException || !service.hasSession()) throw e
            val copies = offline.read(service.sessionTag())
            if (copies.isEmpty()) throw e
            return Screen(Page.Offline, service.origin.toString(), cached = copies)
        }
    }

    fun navigate(page: Page) {
        val current = state.value
        if (current.busy && !(current.opening && page == Page.Chats)) return
        challenge = ""
        pending = null
        retry.value = null
        state.value = current.copy(page = page, busy = false, openingId = 0, focusAlert = false, backupChat = null, reports = null, scheduled = null, members = emptyList(), profile = null, originalProfile = null, stars = emptyList(), cached = emptyList(), calls = emptyList(), preferences = null, selected = null, entries = emptyList(), preview = null, older = false, security = null, notice = null)
    }

    fun submit(form: Form) = runRequest {
        val current = state.value
        val service = checkNotNull(api)
        val credentials = if (current.page == Page.Verify) checkNotNull(pending).copy(code = form.code) else form
        val next = service.authenticate(current.page, credentials, challenge)
        when {
            next != null -> {
                pending = if (current.page == Page.Forgot) form.copy(password = "") else form
                challenge = next
                current.copy(page = if (current.page == Page.Forgot) Page.Reset else Page.Verify,
                    notice = "Enter the code sent to your email.")
            }
            current.page == Page.Reset -> {
                pending = null
                challenge = ""
                Screen(Page.Login, current.server, notice = "Password updated. Sign in again.")
            }
            else -> {
                challenge = ""
                pending = null
                val connected = Screen(Page.Chats, current.server)
                try {
                    signedIn(service)
                } catch (e: Exception) {
                    if (e is ApiFailure && e.status == 401) throw e
                    connected.copy(notice = "Signed in. Refresh to load conversations.")
                }
            }
        }
    }

    /** Sign in with a passkey saved on this phone or in its password manager. */
    fun passkeySignIn(activity: android.app.Activity) {
        val current = state.value
        val service = api ?: return
        if (current.busy) return
        state.value = current.copy(busy = true, notice = null)
        viewModelScope.launch {
            state.value = try {
                val (id, options) = withContext(Dispatchers.IO) { service.passkeyOptions(login = true) }
                val answer = Passkeys.signIn(activity, options)
                withContext(Dispatchers.IO) {
                    service.passkeySignIn(id, answer)
                    try { signedIn(service) } catch (e: Exception) {
                        if (e is ApiFailure && e.status == 401) throw e
                        Screen(Page.Chats, current.server, notice = "Signed in. Refresh to load conversations.")
                    }
                }
            } catch (_: PasskeyCancelled) { state.value.copy(busy = false) }
            catch (_: NoPasskey) { state.value.copy(busy = false, notice = "No Bliss passkey on this phone yet. Sign in with your password, then add one in Settings → Account.") }
            catch (e: ApiFailure) { state.value.copy(busy = false, notice = if (e.reason == "PASSKEY_NOT_CONFIGURED") "Passkeys aren't set up on this server." else "That passkey didn't work. Sign in with your password.") }
            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; state.value.copy(busy = false, notice = "Couldn't use a passkey: ${e.message ?: "try again"}") }
        }
    }

    /** Save a passkey for this account; the answer is shown in Settings → Account. */
    val passkeyNote = MutableStateFlow<String?>(null)
    fun createPasskey(activity: android.app.Activity) {
        val service = api ?: return
        passkeyNote.value = "Opening your password manager…"
        viewModelScope.launch {
            passkeyNote.value = try {
                val (id, options) = withContext(Dispatchers.IO) { service.passkeyOptions(login = false) }
                val answer = Passkeys.create(activity, options)
                withContext(Dispatchers.IO) { service.passkeySave(id, answer) }
                "Passkey saved. Next time, tap \"Sign in with a passkey\"."
            } catch (_: PasskeyCancelled) { null }
            catch (e: ApiFailure) { if (e.reason == "PASSKEY_LIMIT_REACHED") "You already have the most passkeys allowed. Remove one above, then add this one." else "Couldn't save the passkey." }
            catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; "Couldn't save the passkey: ${e.message ?: "try again"}" }
        }
    }

    /**
     * "Set up" from the reminder or the Bliss chat: the steps still missing ("code", then "key"; "done" if none),
     * decided once when tapped so saving the code can't swap the dialog underneath. Shown by RecoverySetupHost.
     */
    internal val recoverySteps = MutableStateFlow<List<String>>(emptyList())
    internal fun startRecoverySetup() {
        val service = api ?: return
        if (recoverySteps.value.isNotEmpty()) return
        recoverySteps.value = listOf("loading")
        viewModelScope.launch(Dispatchers.IO) {
            val read = runCatching { service.security() }.getOrNull() ?: accountSecurity.value
            if (read != null && api === service) accountSecurity.value = read
            recoverySteps.value = buildList {
                if (read?.recoveryCode != true) add("code")
                if (read?.recoveryKey != true) add("key")
            }.ifEmpty { listOf("done") }
        }
    }
    /** [finished]: the step was completed, go on; otherwise the person cancelled, stop. */
    internal fun recoveryStepClosed(finished: Boolean) {
        recoverySteps.update { if (finished) it.drop(1) else emptyList() }
    }

    internal fun loadSecurity() {
        val service = api ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val tag = runCatching { service.sessionTag() }.getOrNull() ?: return@launch
            // The saved copy shows at once (and offline); the server's answer replaces it.
            if (accountSecurity.value == null) runCatching { offline.get(tag, "security", AccountSecurity::class.java) }.getOrNull()
                ?.let { if (api === service && accountSecurity.value == null) accountSecurity.value = it }
            val read = runCatching { service.security() }.getOrNull() ?: return@launch
            if (api === service) accountSecurity.value = read
            runCatching { offline.put(tag, "security", read) }
        }
    }

    /** What the main button shows when Bliss opens (Settings › Main button). */
    internal val mainButton = MutableStateFlow(HomeButton.named(prefs.getString("main-button", null)))
    /** What it shows now: a swipe changes it until Bliss is closed. */
    internal val buttonNow = MutableStateFlow(mainButton.value)
    internal fun setMainButton(choice: HomeButton) {
        mainButton.value = choice
        buttonNow.value = choice
        prefs.edit().putString("main-button", choice.name).apply()
    }

    /** The app's colour theme; [Look] hands it to every screen. */
    internal fun setPaint(choice: AppPaint) {
        Look.paint = choice
        prefs.edit().putString("paint", choice.name).apply()
        ChatsWidget.refresh(getApplication<Application>())
        Widgets.showcase(getApplication<Application>())
    }

    /** A style brings its colour theme, which can be changed afterwards. Classic gives back the one from before. */
    internal fun setStyle(style: AppStyle) {
        if (style == Look.style) return
        if (Look.style == AppStyle.Classic) prefs.edit().putString("paint-classic", Look.paint.name).apply()
        val paint = if (style == AppStyle.Classic) prefs.getString("paint-classic", null) else style.paint
        Look.style = style
        prefs.edit().putString("style", style.name).apply()
        setPaint(paints.find { it.name == paint } ?: paints.first())
    }
    internal fun setScenery(on: Boolean) { Look.scenery = on; prefs.edit().putBoolean("style-scenery", on).apply() }
    internal fun setMoving(on: Boolean) { Look.moving = on; prefs.edit().putBoolean("style-moving", on).apply() }
    internal fun setWall(wall: StyleWall) { Look.wall = wall; prefs.edit().putString("style-wall", wall.name).apply() }

    internal fun setPureBlack(on: Boolean) {
        Look.pureBlack = on
        prefs.edit().putBoolean("pure-black", on).apply()
    }

    /** Hand effects in the main button's camera and video calls: on until switched off, in Settings or in the camera itself. */
    internal val handModel = HandModelStore(app.noBackupFilesDir)
    internal val handEffects = MutableStateFlow(prefs.getBoolean("hand-effects", true))
    /** The recogniser's file when the effects are on and it is here; null means a plain camera. */
    internal fun handModelNow() = handModel.file.takeIf { handsAble && handEffects.value && handModel.state.value == HandModel.Ready }
    /** Switched by the person, not just on by default: only then does it say when this phone can't do it. */
    internal val handsChosen get() = prefs.contains("hand-effects")
    /** Gets the recogniser if it is wanted and not here yet. With [anyNetwork] also on mobile data: when a camera is opened. */
    internal fun prepareHands(anyNetwork: Boolean) {
        if (!handsAble || !handEffects.value || handModel.state.value == HandModel.Ready) return
        val metered = runCatching { getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered }.getOrNull() ?: true
        if (metered && !anyNetwork) return
        viewModelScope.launch(Dispatchers.IO) { handModel.fetch() }
    }
    internal fun setHandEffects(on: Boolean) {
        handEffects.value = on
        prefs.edit().putBoolean("hand-effects", on).apply()
        prepareHands(anyNetwork = true)
    }

    init {
        prepareHands(anyNetwork = false)
        Look.paint = paints.find { it.name == prefs.getString("paint", null) } ?: paints.first()
        Look.pureBlack = prefs.getBoolean("pure-black", false)
        Look.style = AppStyle.named(prefs.getString("style", null))
        Look.scenery = prefs.getBoolean("style-scenery", true)
        Look.moving = prefs.getBoolean("style-moving", true)
        Look.wall = StyleWall.entries.find { it.name == prefs.getString("style-wall", null) } ?: StyleWall.Pattern
    }

    private val themeChoice = MutableStateFlow(ThemeMode.entries.find {
        it.name == prefs.getString("theme", null)
    } ?: ThemeMode.System)
    val theme = themeChoice.asStateFlow()

    fun setTheme(choice: ThemeMode) {
        themeChoice.value = choice
        prefs.edit().putString("theme", choice.name).apply()
        ChatsWidget.refresh(getApplication<Application>())
        Widgets.showcase(getApplication<Application>())
    }

    fun profile() {
        val service = api
        val warm = homeProfile
        if (service == null || warm == null || state.value.busy) {
            runRequest {
                val client = checkNotNull(api)
                val profile = cachedRequest(client, "profile", Profile::class.java) { client.profile() }
                homeProfile = profile
                state.value.copy(page = Page.Profile, profile = profile)
            }
            return
        }
        // Open from the saved copy at once, then refresh quietly.
        state.update { if (it.busy) it else it.copy(page = Page.Profile, profile = warm, notice = null) }
        if (deliveryOffline.value) return
        viewModelScope.launch(Dispatchers.IO) {
            val fresh = runCatching { service.profile() }.getOrNull() ?: return@launch
            runCatching { offline.put(service.sessionTag(), "profile", fresh) }
            if (api === service) homeProfile = fresh
            state.update { if (it.page == Page.Profile && !it.busy && it.profile === warm) it.copy(profile = fresh) else it }
        }
    }

    fun profileEditing(edit: Boolean) {
        state.update { s ->
            if (s.busy || s.page != Page.Profile) s
            else if (edit) s.copy(originalProfile = s.profile, notice = null)
            else s.copy(profile = s.originalProfile ?: s.profile, originalProfile = null, notice = null)
        }
    }

    fun editProfile(profile: Profile) {
        state.update { if (it.busy || it.page != Page.Profile) it else it.copy(profile = profile, notice = null) }
    }

    fun pickPhoto(uri: Uri) = runRequest {
        val s = state.value
        val profile = checkNotNull(s.profile)
        val photo = try {
            require(uri.scheme == "content")
            resolver.openInputStream(uri)?.use { profileJpeg(readDocument(it, null)) }
                ?: throw MessagingError("Unable to open the image.")
        } catch (e: MessagingError) { throw e }
        catch (_: Exception) { throw MessagingError("Choose a supported photo up to 25 MiB.") }
        s.copy(profile = profile.copy(photo = photo))
    }

    private val avatars = android.util.LruCache<String, Bitmap>(48)
    internal fun cachedAvatar(path: String) = avatars.get(path)
    @Volatile internal var homeProfile: Profile? = null
        private set
    internal fun loadHomeProfile(): Profile? {
        val service = api ?: return null
        val profile = cachedRequest(service, "profile", Profile::class.java) { service.snapshot().profile() }
        if (api === service && state.value.account != null) {
            homeProfile = profile
            noteProfile(profile)
        }
        return homeProfile
    }

    suspend fun avatar(path: String): Bitmap? {
        cachedAvatar(path)?.let { return it }
        val service = api ?: return null
        return withContext(Dispatchers.IO) {
            runCatching {
                val bytes = avatarBytes(service, path)
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                require(opts.outWidth == 256 && opts.outHeight == 256)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also {
                    if (api === service && state.value.account != null) avatars.put(path, it)
                }
            }.getOrNull()
        }
    }

    /** WhatsApp-style: one field or the photo changes and is saved straight away. */
    fun updateProfile(changed: Profile) = runRequest {
        val s = state.value
        val saved = checkNotNull(api).profile(changed)
        homeProfile = saved
        noteProfile(saved)
        runCatching { offline.put(checkNotNull(api).sessionTag(), "profile", saved.copy(photo = null)) }
        avatars.remove(saved.avatar)
        s.copy(profile = saved, originalProfile = null, account = s.account?.copy(name = saved.name))
    }

    /** Saves a picked or captured photo; [temp] (a camera capture) is deleted once it has been read. */
    fun savePhoto(uri: Uri, temp: java.io.File? = null) = runRequest {
        val s = state.value
        val profile = checkNotNull(s.profile)
        val photo = try {
            require(uri.scheme == "content")
            resolver.openInputStream(uri)?.use { profileJpeg(readDocument(it, null)) }
                ?: throw MessagingError("Unable to open the image.")
        } catch (e: MessagingError) { throw e }
        catch (_: Exception) { throw MessagingError("Choose a supported photo up to 25 MiB.") }
        finally { temp?.delete() }
        val saved = checkNotNull(api).profile(profile.copy(photo = photo))
        homeProfile = saved
        avatars.remove(profile.avatar)
        s.copy(profile = saved, originalProfile = null)
    }

    fun saveProfile() = runRequest {
        val s = state.value
        val saved = checkNotNull(api).profile(checkNotNull(s.profile))
        homeProfile = saved
        runCatching { offline.put(checkNotNull(api).sessionTag(), "profile", saved.copy(photo = null)) }
        avatars.remove(saved.avatar)
        s.copy(profile = saved, originalProfile = null, account = s.account?.copy(name = saved.name), notice = "Profile saved.")
    }

    /** Voice notes go one after another among themselves, but never wait for a photo or video that is uploading. */
    private val voiceOrder = Mutex()
    private val voiceTickets = java.util.concurrent.ConcurrentHashMap<String, TransferTicket>()

    /** Like WhatsApp: a released voice note goes straight out, whatever else is being sent or typed. */
    fun sendVoice(chatId: String, clip: VoiceClip) {
        val screen = state.value
        val chat = screen.selected?.takeIf { it.id == chatId } ?: return
        sendVoice(chat, clip, drafts.value[chatId])
    }

    /** Recorded with the main button: the same voice note to each chat, leaving what is written there alone. */
    internal fun sendVoiceTo(chats: List<String>, clip: VoiceClip) =
        chats.forEach { id -> state.value.chats.find { it.id == id }?.let { sendVoice(it, clip, null) } }

    private fun sendVoice(chat: Chat, clip: VoiceClip, written: Draft?) {
        val screen = state.value
        val chatId = chat.id
        if (chat.blocked || chat.official) return
        val name = "voice-" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date()) + ".m4a"
        val voice = Document(null, name, "audio/mp4", clip.bytes.size.toLong(), clip.bytes, recording = true,
            duration = clip.duration, waveform = clip.waveform)
        // It takes the reply it was recorded for; anything else in the composer stays there.
        val draft = Draft(file = voice, reply = written?.reply, fx = written?.fx.takeIf { written?.text.isNullOrBlank() })
        if (written != null) drafts.update { map ->
            val left = written.copy(reply = null, fx = if (written.text.isBlank()) null else written.fx)
            if (left == Draft()) map - chatId else map + (chatId to left)
        }
        // No connection, or earlier messages to this chat still waiting: it joins the outbox, in order.
        if (workingOffline() || offlineOps.value.any { it.chat == chatId && it.message && it.failure == null }) {
            queueDraft(chat, draft, composer = false)
            return
        }
        val service = api ?: return
        val account = screen.account ?: return
        val item = LocalText(java.util.UUID.randomUUID().toString(), chatId, draft, nowSeconds())
        val ticket = TransferTicket()
        voiceTickets[item.id] = ticket
        pendingTexts.update { it + item }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                voiceOrder.withLock {
                    if (service !== api || account.id != state.value.account?.id || ticket.cancelled) return@withLock
                    sendOne(chat, draft, bubbleKey = item.id, ticket = ticket)?.let { stop ->
                        // The security code needs a review: it waits in the outbox and goes out after that.
                        queueDraft(chat, draft, composer = false)
                        state.update { if (it.selected?.id == chatId) it.copy(security = stop.security, notice = stop.notice)
                            else it.copy(notice = "Your voice message to ${chat.namedFor(account).name} is waiting. Open the chat and check its encryption.") }
                        return@withLock
                    }
                    state.update { current -> current.copy(chats = current.chats.map { row ->
                        if (row.id == chatId) row.copy(timestamp = maxOf(row.timestamp, item.time), preview = "Encrypted message") else row
                    }) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (ticket.cancelled || service !== api) return@launch
                if (e is ApiFailure && e.status == 401) { state.update { expired(it) }; return@launch }
                // Never lose a recording: a dropped connection sends it later, anything else hands it back.
                val dropped = e is java.io.IOException && e !is SSLException && (e !is ApiFailure || e.status >= 500 || Reach.down)
                if (dropped) queueDraft(chat, draft, composer = false)
                else {
                    val free = (drafts.value[chatId] ?: Draft()) == Draft()
                    if (free) restoreUnsent(chatId, draft) else queueDraft(chat, draft, composer = false)
                    state.update { sendFailure(it, e) }
                }
            } finally {
                voiceTickets.remove(item.id)
                pendingTexts.update { list -> list.filterNot { it.id == item.id } }
            }
        }
    }

    /** The X on a voice note that is on its way. Does nothing once the message itself has gone out. */
    internal fun cancelVoice(id: String) {
        val ticket = voiceTickets[id] ?: return
        ticket.cancel()
        if (ticket.cancelled) pendingTexts.update { list -> list.filterNot { it.id == id } }
    }

    private fun deleteOnline(ids: List<String>, scope: String) = runRequest {
        val s = state.value
        val chat = checkNotNull(s.selected)
        val service = checkNotNull(api)
        service.delete(chat, ids, scope)
        recentRows.remove(chat.id)
        recentThumbnails.remove(chat.id)?.evictAll()
        if (scope == "clear") offline.forget(service.sessionTag(), setOf(chat.id))
        else offline.removeRows(service.sessionTag(), chat.id, ids)
        drafts.update { map ->
            val draft = map[chat.id]
            if (draft != null && (scope == "clear" || draft.reply in ids))
                map + (chat.id to draft.copy(reply = null)) else map
        }
        val cleared = s.copy(entries = if (scope == "clear") emptyList() else s.entries.filterNot { it.id in ids }, preview = null, older = scope != "clear" && s.older)
        try { load(chat, cleared.copy(chats = service.chats())) }
        catch (e: Exception) {
            if (e is ApiFailure && e.status == 401) throw e
            cleared.copy(notice = "Deleted. Refresh to load the remaining messages.")
        }
    }

    private val forwarding = MutableStateFlow("")
    val forwardStatus = forwarding.asStateFlow()

    fun forward(original: List<Entry>, destination: Chat, reviewed: List<Member>) =
        forwardAll(original, listOf(destination), reviewed)

    /** Forwards to several chats in one go, like WhatsApp's multi-select "Forward to" page. */
    private fun forwardAllOnline(original: List<Entry>, destinations: List<Chat>, reviewed: List<Member>) = runRequest {
        val s = state.value
        val source = checkNotNull(s.selected)
        require(destinations.size in 1..5)
        val rows = forwardRows(s.entries, original.map { it.id }.toSet())
        if (!sameSelection(original, rows)) throw MessagingError("Selection changed. Select messages again.")
        val targets = destinations.map { destination ->
            s.chats.singleOrNull {
                it.id == destination.id && it.name == destination.name && it.group == destination.group &&
                    it.canReceiveForward(source)
            } ?: throw MessagingError("Destination changed. Choose a chat again.")
        }
        val keys = deviceKeys()
        val me = keys.linked() ?: throw MessagingError("Link this phone first.")
        try {
            for (target in targets) forwardBatch(checkNotNull(api), owner(), me, acceptDevices(checkNotNull(api), target, me), source, target, rows,
                if (target.group) reviewed else emptyList()) {
                forwarding.value = "Forwarding $it of ${rows.size} to ${target.name}"
            }
        } finally { forwarding.value = "" }
        // WhatsApp says nothing after a forward; new messages arrive through the live event stream.
        state.value
    }

    fun jumpTo(id: String) = runRequest {
        val s = state.value
        val chat = checkNotNull(s.selected)
        require(id.toLong() > 0)
        val current = if (s.entries.any { it.id == id }) s else load(chat, s, focus = id)
        val row = current.entries.find { it.id == id }
        if (row == null || row.deleted || row.expires in 1..(System.currentTimeMillis() / 1000))
            s.copy(notice = "Original message unavailable in the loaded history. Try loading earlier messages.")
        else current.copy(focusMessage = id)
    }

    fun block(chat: Chat) = runRequest {
        val s = state.value
        val current = s.chats.firstOrNull { it.id == chat.id } ?: s.selected?.takeIf { it.id == chat.id }
        if (current?.blocked != chat.blocked) throw MessagingError("Contact changed. Refresh and try again.")
        checkNotNull(api).block(chat, !chat.blocked)
        s.copy(chats = s.chats.map { if (it.id == chat.id) it.copy(blocked = !chat.blocked) else it },
            selected = s.selected?.let { if (it.id == chat.id) it.copy(blocked = !chat.blocked) else it })
    }

    private fun changeMessageOnline(chat: Chat, original: Entry, operation: String, value: String) = runRequest {
        val s = state.value
        val row = s.entries.firstOrNull { it.id == original.id }
        if (s.selected?.id != chat.id || row == null || row.deleted || row.text != original.text ||
            row.pinned != original.pinned || row.expires in 1..(System.currentTimeMillis() / 1000))
            throw MessagingError("Message changed. Select it again.")
        val service = checkNotNull(api)
        val updated = when (operation) {
            "report" -> {
                require(row.reportable)
                service.report(chat, row.id, value, original.text)
                return@runRequest s.copy(notice = "Report sent.")
            }
            "edit" -> {
                val text = value.trim()
                require(row.editable && !s.selected.blocked && validEdit(text))
                val keys = deviceKeys()
                val me = keys.linked() ?: throw MessagingError("Link this phone first.")
                val directory = service.directory(owner(), chat)
                service.edit(chat, row.id, directory.encrypt(me, keys.settle(directory, me).fingerprint, text))
                recentRows.remove(chat.id)
                row.copy(text = text, edited = true)
            }
            else -> error("Unknown action")
        }
        val rows = s.entries.map { if (it.id == updated.id) updated else it }
        rememberRows(service.sessionTag(), chat, rows, !s.older)
        s.copy(entries = rows)
    }

    fun stars() = runRequest {
        val s = state.value
        val service = checkNotNull(api)
        val identity = deviceKeys().linked()
        val directories = mutableMapOf<String, Directory>()
        val list = try { if (deliveryOffline.value) throw java.io.IOException(); service.stars() } catch (e: java.io.IOException) {
            if (e is ApiFailure && e.status == 401) throw e
            // Offline: the starred messages saved on this phone.
            val tag = service.sessionTag()
            val saved = s.chats.flatMap { chat -> runCatching { offline.messages(tag, chat.id) }.getOrDefault(emptyList())
                .filter { it.starred }.map { Star(chat, it) } }.sortedByDescending { it.entry.timestamp }
            return@runRequest s.copy(page = Page.Stars, stars = saved)
        }
        val rows = list.rows { item ->
            val chat = s.chats.find { it.id == item.getString("chatId") } ?: return@rows null
            val entry = historyFrom(org.json.JSONArray().put(item.getJSONObject("message")).toString()) { row ->
                directories.getOrPut(chat.id) { service.directory(owner(), chat) }.decrypt(row, identity, recovery)
            }.single()
            Star(chat, entry)
        }.filterNotNull()
        s.copy(page = Page.Stars, stars = rows)
    }

    private fun readPreferences(service: BlissApi): Preferences {
        val p = service.privacy()
        // Older servers have no push endpoint: treat alerts as unavailable instead of failing the whole page.
        val push = try { service.push() } catch (e: ApiFailure) {
            if (e.status == 404) org.json.JSONObject().put("available", false) else throw e
        }
        val alerts = Alerts(getApplication<Application>())
        return Preferences(p.getBoolean("showPresence"), p.getString("photoVisibility") == "chats",
            p.getString("infoVisibility") == "chats", service.receipts(), service.devices(),
            deviceKeys().linked()?.reader?.id, push.getBoolean("available"),
            push.optBoolean("enabled") && alerts.matches(service, push.optString("binding")))
    }

    private fun settings(): Screen {
        val service = checkNotNull(api)
        val config = cachedRequest(service, "preferences", Preferences::class.java) { readPreferences(service) }
        return state.value.copy(page = Page.Settings, preferences = config, cacheEnabled = offline.enabled(service.sessionTag()),
            cached = offline.read(service.sessionTag(), summary = true), cacheBytes = offline.bytes())
    }

    fun preferences() = openSettings(false)
    fun notifications() = openSettings(true)

    /** The last settings read this session, so the page opens at once. Also saved in the offline cache. */
    @Volatile private var warmPreferences: Preferences? = null
    /** The last status list read this session, so Updates opens without a loader. */
    internal val statusFeed = MutableStateFlow<List<StatusRow>?>(null)
    internal var statusRows: List<StatusRow>?
        get() = statusFeed.value
        set(value) {
            statusFeed.value = value
            // Keep the list on the phone too, so Updates opens without a connection.
            val service = api
            if (value != null && service != null) syncWatched(service, value)
            if (value != null && service != null) viewModelScope.launch(Dispatchers.IO) {
                runCatching { offline.put(service.sessionTag(), "statuses", value.map(SavedStatus::of).toTypedArray()) }
            }
        }

    /** Updates already watched on this phone, by account: their photos lose the ring. */
    internal val watchedStatuses = MutableStateFlow<Set<String>>(emptySet())
    private var watchedOwner = ""
    private val reportingViews = kotlinx.coroutines.sync.Mutex()

    /** Reads what this account has watched, forgets updates that ended, and sends views that couldn't be sent yet. */
    private fun syncWatched(service: BlissApi, rows: List<StatusRow>) {
        val user = state.value.account?.id ?: return
        val now = System.currentTimeMillis() / 1000
        if (watchedOwner != user) {
            watchedOwner = user
            watchedStatuses.value = prefs.getStringSet("watched.$user", null)?.toSet().orEmpty()
        }
        val kept = keepWatched(watchedStatuses.value, rows, now)
        if (kept != watchedStatuses.value) {
            watchedStatuses.value = kept
            prefs.edit().putStringSet("watched.$user", kept).apply()
        }
        viewModelScope.launch(Dispatchers.IO) {
            reportingViews.withLock {
                val sent = prefs.getStringSet("watched.sent.$user", null)?.toSet().orEmpty()
                val told = rows.filter { it.watchKey in kept && it.watchKey !in sent && it.active(now) }.filter { row ->
                    // Gone or not shared any more counts as told; no connection, or an older server, tries again later.
                    try { service.viewedStatus(row.author, row.created); true }
                    catch (e: ApiFailure) { e.reason.contains("STATUS_NOT_FOUND") }
                    catch (_: Exception) { false }
                }.map { it.watchKey }
                val next = (sent + told).filterTo(mutableSetOf()) { it in kept }
                if (next != sent) prefs.edit().putStringSet("watched.sent.$user", next).apply()
            }
        }
    }

    internal fun watched(row: StatusRow) {
        val service = api ?: return
        val user = state.value.account?.id ?: return
        if (row.own || row.watchKey in watchedStatuses.value) return
        watchedStatuses.update { it + row.watchKey }
        prefs.edit().putStringSet("watched.$user", watchedStatuses.value).apply()
        syncWatched(service, statusFeed.value.orEmpty().ifEmpty { listOf(row) })
    }

    /** The short tour of Bliss: once on this phone (only what is new after an older one), and again from Settings. */
    internal val tour = MutableStateFlow(prefs.getInt("tour", 0) < 2)
    internal var tourSteps = tourRoute(prefs.getInt("tour", 0)).ifEmpty { tourWhole }
    internal fun tourDone() {
        tour.value = false
        tourSteps = tourWhole
        prefs.edit().putInt("tour", 2).apply()
    }

    private data class SavedStatus(val author: String, val name: String, val chat: String, val created: Long,
                                   val own: Boolean, val envelope: String, val mediaId: String?, val id: String?) {
        fun row() = StatusRow(author, name, chat, created, own, org.json.JSONObject(envelope), mediaId, id)
        companion object {
            fun of(r: StatusRow) = SavedStatus(r.author, r.name, r.chat, r.created, r.own, r.envelope.toString(), r.mediaId, r.id)
        }
    }

    private fun savedStatuses(tag: String): List<StatusRow>? {
        val now = System.currentTimeMillis() / 1000
        return runCatching { offline.get(tag, "statuses", Array<SavedStatus>::class.java) }.getOrNull()
            ?.mapNotNull { runCatching { it.row() }.getOrNull() }?.filter { it.active(now) }
    }

    /**
     * Opens Settings from the saved copy straight away and refreshes it quietly.
     * Only a first-ever open, with nothing saved yet, waits for the server.
     */
    private fun openSettings(only: Boolean) {
        val service = api
        if (service == null || state.value.busy) { runRequest { settings().copy(notificationsOnly = only) }; return }
        viewModelScope.launch(Dispatchers.IO) {
            val tag = service.sessionTag()
            val saved = warmPreferences ?: runCatching { offline.get(tag, "preferences", Preferences::class.java) }.getOrNull()
            if (saved == null) { runRequest { settings().copy(notificationsOnly = only) }; return@launch }
            val enabled = offline.enabled(tag)
            val cached = runCatching { offline.read(tag, summary = true) }.getOrNull()
            val bytes = runCatching { offline.bytes() }.getOrDefault(0L)
            var shown = false
            state.update {
                if (it.busy || api !== service) it
                else { shown = true; it.copy(page = Page.Settings, preferences = saved, notificationsOnly = only, notice = null,
                    cacheEnabled = enabled, cached = cached ?: it.cached, cacheBytes = bytes) }
            }
            if (!shown || deliveryOffline.value) return@launch
            val fresh = runCatching { readPreferences(service) }.getOrNull() ?: return@launch
            warmPreferences = fresh
            runCatching { offline.put(tag, "preferences", fresh) }
            state.update { if (it.page == Page.Settings && !it.busy && api === service && it.preferences == saved) it.copy(preferences = fresh) else it }
        }
    }

    /** Look again after a waiting-for-approval or maintenance page. Any request that is still refused puts the page back. */
    fun gateRetry() {
        PlatformGate.state.value = null
        if (state.value.account != null) refresh()
    }

    /** Leave a banned or waiting account: forget what this phone holds for it and return to sign-in. */
    fun gateLeave() {
        PlatformGate.state.value = null
        val current = state.value
        if (current.account != null || current.page !in setOf(Page.Server, Page.Login, Page.Register, Page.Verify, Page.Forgot, Page.Reset))
            state.value = expired(current.copy(server = api?.origin?.toString() ?: current.server)).copy(notice = null)
        else state.value = current.copy(page = Page.Login, busy = false, notice = null)
    }

    /** The owner approves or declines an account request shown in the Bliss chat. The server then updates the message. */
    fun decideRequest(user: String, approve: Boolean) {
        val service = api ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val ok = runCatching { service.decideRequest(user, approve) }.isSuccess
            if (!ok) state.update { it.copy(notice = "Couldn’t save that decision. Check your connection and try again.") }
        }
    }

    private var preloaded: String? = null
    /**
     * Once the chat list is up and nothing heavy is running, reads what the other pages need
     * (settings, profile, status updates) so they open without a loader.
     */
    /** Reads the saved messages of the most recent chats into memory, so any of them opens without waiting. */
    private fun warmChats(service: BlissApi, tag: String) {
        for (chat in state.value.chats.sortedByDescending { it.timestamp }.take(40)) {
            if (api !== service) return
            if (recentRows.get(chat.id) != null) continue
            runCatching { localRows(tag, chat.id) }.getOrNull() ?: return
        }
    }

    internal fun preload() {
        val service = api ?: return
        val tag = runCatching { service.sessionTag() }.getOrNull() ?: return
        if (preloaded == tag) return
        preloaded = tag
        viewModelScope.launch(Dispatchers.IO) {
            if (statusRows == null) savedStatuses(tag)?.let { rows -> if (api === service && statusRows == null) statusRows = rows }
            warmChats(service, tag)
            delay(1200)
            repeat(20) { if (state.value.busy || sendingMedia.value || uploads.value.isNotEmpty()) delay(500) }
            if (api !== service || state.value.account == null || deliveryOffline.value) { preloaded = null; return@launch }
            runCatching { readPreferences(service) }.getOrNull()?.let {
                warmPreferences = it
                runCatching { offline.put(tag, "preferences", it) }
            }
            runCatching { homeProfile ?: loadHomeProfile() }
            runCatching { service.statuses() }.getOrNull()?.let { if (api === service) statusRows = it }
        }
    }
    fun changePreference(key: String, value: Boolean) = runRequest {
        checkNotNull(api).preference(key, value)
        settings()
    }
    fun revoke(device: LinkedDevice) = runRequest {
        val prefs = checkNotNull(state.value.preferences)
        require(device in prefs.devices && !device.backup && device.id != prefs.current)
        checkNotNull(api).revoke(device.id)
        settings()
    }

    /** Android just allowed notifications: switch push on now, unless the person turned alerts off. */
    fun alertsAllowed() {
        val service = api ?: return
        viewModelScope.launch(Dispatchers.IO) { runCatching { Alerts(getApplication<Application>()).autoEnable(service.snapshot()) } }
    }

    fun alerts(enabled: Boolean) = runRequest {
        Alerts(getApplication<Application>()).apply { choose(enabled) }.toggle(checkNotNull(api), enabled)
        settings()
    }

    fun backup(chat: Chat? = null) {
        if (state.value.busy || state.value.account == null) return
        navigate(Page.Backup)
        state.update { it.copy(backupChat = chat) }
    }

    internal fun exportTo(screen: Screen, output: java.io.OutputStream, media: Boolean,
                          report: (String) -> Unit): ExportReport {
        val account = checkNotNull(screen.account)
        val service = callApi()
        val keys = deviceKeys()
        val reader = recovery
        val identity = keys.linked()
        fun progress(label: String) {
            val current = state.value
            if (current.server != screen.server || current.account?.id != account.id || current.page != Page.Backup)
                throw CancellationException()
            report(label)
        }
        progress("Checking chats…")
        service.progress = { stage, percent ->
            if (stage.isNotEmpty()) progress("$stage · $percent%")
        }
        val chats = service.chats().filter { screen.backupChat == null || it.id == screen.backupChat.id }
        if (chats.isEmpty()) throw MessagingError("No chats available to export.")
        var directory: Directory? = null
        val exporter = ChatExporter(account.name, { chat, before ->
            val current = directory?.takeIf { it.chat.id == chat.id } ?: service.directory(account.id, chat)
            directory = current
            service.history(chat, before) { current.decrypt(it, identity, reader) }
        }, service::backupBytes, ::progress)
        return exporter.write(output, chats, screen.backupChat == null, media)
    }

    internal fun statusClient(): StatusClient {
        val keys = deviceKeys()
        val service = callApi()
        return StatusClient(service, owner(), keys::linked, { id ->
            // The devices as they are now: an update for someone whose phone is new shouldn't wait for a visit to their chat.
            state.value.chats.find { it.id == id }?.let { keys.settle(service.directory(owner(), it), keys.linked()) }
                ?.takeIf { it.approved }?.fingerprint ?: keys.approved(id)
        }, recovery) { id, bytes ->
            val tag = service.sessionTag()
            if (bytes == null) offline.get(tag, "status-media:$id", ByteArray::class.java)
            else { offline.put(tag, "status-media:$id", bytes); rememberStatusMedia(tag, id); null }
        }
    }

    /** Status files last a day on the server; keep the newest 60 on the phone and drop older ones. */
    private fun rememberStatusMedia(tag: String, id: String) {
        val list = (runCatching { offline.get(tag, "status-media", Array<String>::class.java) }.getOrNull()?.toList().orEmpty() - id) + id
        val drop = list.dropLast(60)
        drop.forEach { runCatching { offline.remove(tag, "status-media:$it") } }
        offline.put(tag, "status-media", list.takeLast(60).toTypedArray())
    }

    internal fun callApi() = checkNotNull(api).snapshot()

    fun refresh() = runRequest { signedIn(checkNotNull(api)) }

    private fun owner() = checkNotNull(state.value.account).id
    private fun deviceKeys() = DeviceKeys(getApplication<Application>(), state.value.server, owner())

    private fun load(chat: Chat, current: Screen = state.value, extend: Boolean = false, focus: String? = null): Screen {
        val service = checkNotNull(api)
        val keys = deviceKeys()
        val me = keys.linked()
        val directory = freshDevices(service, chat)
        if (chat.encrypted && !chat.group)
            runCatching { offline.put(service.sessionTag(), "directory:${chat.id}", directory.snapshot) }
        val members = if (chat.group) service.members(chat).also(directory::checkMembers) else emptyList()
        // New devices are taken as they come; the chat mentions it once. What waited for that goes out now.
        val security = keys.settle(directory, me)
        if (chat.id in heldChats && security.approved && security.warning == null) retryFailed(chat.id)
        // Re-read the visible history window so older deletions and edits propagate.
        val same = current.selected?.id == chat.id
        val pages = if (same) maxOf(1, (current.entries.size + 99) / 100) else 1
        val batches = mutableListOf<List<Entry>>()
        val mark = sentRows.mark()
        var cursor: String? = null
        for (page in 1..(if (focus != null) 10 else pages + if (extend) 1 else 0)) {
            val batch = service.history(chat, cursor) { row ->
                directory.decrypt(row, me, recovery)
            }
            batches.add(batch)
            if (batch.size < 100 || focus != null && batch.first().id.toLong() <= focus.toLong()) break
            val next = batch.first().id
            require(cursor == null || next.toLong() < cursor.toLong())
            cursor = next
        }
        val entries = reconcileRows(if (same) current.entries else emptyList(),
            sentRows.over(batches.asReversed().flatten(), mark, chat.id))
        if (entries !== current.entries || current.security == null || current.older != (batches.last().size == 100))
            rememberRows(service.sessionTag(), chat.namedFor(current.account), entries, batches.last().size < 100)
        if (chat.group) runCatching { offline.put(service.sessionTag(), "members:${chat.id}", LocalMembers(members)) }
        if (knownSecurity.put(chat.id, security) != security)
            runCatching { offline.put(service.sessionTag(), "security:${chat.id}", security) }
        val preview = current.preview?.takeIf { shown -> same && entries.any { it.id == shown.id && it.media != null } }
        recentDirectory = directory
        return current.copy(page = Page.History,
            focusMessage = focus ?: current.focusMessage?.takeIf { same },
            notice = if (focus != null && entries.none { it.id == focus }) "Message outside the latest 1,000 messages or unavailable." else current.notice,
            reports = current.reports?.takeIf { same && members.any { it.self && it.admin } },
            scheduled = current.scheduled?.takeIf { same }, selected = chat, members = members, entries = entries, security = security,
            older = batches.last().size == 100, preview = preview)
    }

    private fun rememberRows(tag: String, chat: Chat, rows: List<Entry>, complete: Boolean) {
        runCatching { offline.update(tag, chat, rows, complete = complete) }
        // Memory keeps every row, also the few that are never saved (disappearing, view once).
        recentRows.put(chat.id, rows.takeLast(100))
    }

    fun older() = runRequest {
        val s = state.value
        val chat = checkNotNull(s.selected)
        val older = offline.messages(checkNotNull(api).sessionTag(), chat.id, s.entries.firstOrNull()?.id)
        if (older.isNotEmpty() || s.security == null || deliveryOffline.value)
            s.copy(entries = older + s.entries, older = older.size == 100 || (s.security != null && !deliveryOffline.value))
        else load(chat, extend = true)
    }

    suspend fun visible(chat: Chat, id: String) = withContext(Dispatchers.IO) {
        val service = api ?: return@withContext
        access.withLock {
            val s = state.value
            if (s.busy || service !== api || s.selected?.id != chat.id || s.preview != null) return@withLock
            if (s.entries.none { it.id == id && !it.own && !it.deleted }) return@withLock
            try {
                service.receipt(chat, id)
                pendingReads.remove(chat.id)
            } catch (_: java.io.IOException) {
                // Offline: the badge still goes now, like WhatsApp, and the receipt is sent once back online.
                pendingReads[chat.id] = chat to id
            }
            markReadLocally(service, chat.id)
        }
    }

    /** Read receipts that couldn't be sent (no network), by chat: the newest read message. */
    private val pendingReads = java.util.concurrent.ConcurrentHashMap<String, Pair<Chat, String>>()

    /** The unread badge goes as soon as the chat is read, not when the chat list next reloads (which a quick Back could skip). */
    private fun markReadLocally(service: BlissApi, chatId: String) {
        val read: (Chat) -> Chat = { if (it.id == chatId) it.copy(unread = 0, marked = false) else it }
        state.update { s -> s.copy(chats = s.chats.map(read), selected = s.selected?.let(read)) }
        val now = state.value
        val account = now.account ?: return
        if (now.cacheEnabled) runCatching { offline.home(service.sessionTag(), LocalHome(account, now.chats)) }
    }

    private suspend fun flushPendingReads(service: BlissApi) {
        for ((chatId, read) in pendingReads.entries.toList()) {
            try { service.receipt(read.first, read.second); pendingReads.remove(chatId, read) }
            catch (_: java.io.IOException) { return }
            catch (_: Exception) { pendingReads.remove(chatId, read) } // gone or no longer valid: nothing to retry
        }
    }

    private val resolver get() = getApplication<Application>().contentResolver

    internal fun attachMedia(chat: String, uris: List<Uri>, append: Boolean) = runRequest {
        val screen = state.value
        if (screen.selected?.id != chat || uris.isEmpty()) return@runRequest screen
        val draft = drafts.value[chat] ?: Draft()
        if (append != (draft.file != null)) throw MessagingError("The draft changed. Select the files again.")
        if (draft.attachments.size + uris.size > MAX_ATTACHMENTS) throw MessagingError("Choose up to 30 attachments.")
        val next = draft.appendMedia(uris.map { document(it).asPhoto() })
        drafts.update { it + (chat to next) }
        screen
    }

    internal fun editCaption(chat: String, file: Document, value: String) {
        if (state.value.busy || state.value.selected?.id != chat) return
        retry.value = null
        drafts.update { map ->
            val draft = map[chat] ?: return@update map
            map + (chat to draft.withCaption(file, value))
        }
    }

    /** Trim, sound or view once changed for one staged file. View once goes without a caption, so [caption] can be given with it. */
    internal fun changeFile(chat: String, file: Document, next: Document, caption: String? = null) {
        if (state.value.busy || state.value.selected?.id != chat) return
        retry.value = null
        drafts.update { map ->
            val draft = map[chat] ?: return@update map
            if (draft.unconfirmed === file || draft.attachments.none { it.file === file } || next.once && draft.attachments.size > 1) return@update map
            map + (chat to draft.withAttachments(draft.attachments.map {
                if (it.file === file) PendingAttachment(next, if (next.once) "" else caption ?: it.caption) else it
            }))
        }
    }

    internal fun reviewAttachments(chat: String, draft: Draft, items: List<PendingAttachment>) {
        if (state.value.busy || state.value.selected?.id != chat || drafts.value[chat] !== draft) return
        retry.value = null
        drafts.update { it + (chat to draft.withAttachments(items)) }
    }

    fun attach(chat: String, uri: Uri, viewOnce: Boolean = false) = runRequest {
        val s = state.value
        if (s.selected?.id != chat || uri.scheme != "content") return@runRequest s
        if (drafts.value[chat]?.file != null) throw MessagingError("Finish your existing attachment first.")
        val file = document(uri)
        drafts.update { current ->
            val draft = current[chat] ?: Draft()
            // A view-once request must never silently fall back to a regular attachment.
            val attachment = if (viewOnce) file.forViewOnce(s.selected, draft.text) else file
            current + (chat to draft.copy(file = attachment))
        }
        s
    }

    internal fun document(uri: Uri): Document {
        require(uri.scheme == "content")
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val file = resolver.query(uri, columns, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            val size = if (c.isNull(1)) null else c.getLong(1)
            if (size != null && size > MEDIA_LIMIT) throw MessagingError("Choose a file up to 25 MiB.")
            Document(uri, safeName(c.getString(0) ?: "attachment"),
                resolver.getType(uri) ?: "application/octet-stream", size)
        } ?: throw MessagingError("Could not open this file.")
        return file
    }

    internal val incomingShare = MutableStateFlow<Share?>(null)

    internal fun importShare(chat: Chat, share: Share) = runRequest {
        val s = state.value
        require(s.chats.contains(chat) && !chat.blocked && incomingShare.value === share)
        val previous = drafts.value[chat.id]
        if (previous != null && previous != Draft())
            throw MessagingError("Finish your existing draft first.")
        val file = share.uri?.let(::document)
        val limit = if (file == null) 16000 else 2048
        if (share.text.toByteArray().size > limit || '\u0000' in share.text)
            throw MessagingError("Shared text exceeds the $limit byte limit or contains invalid characters.")
        val loaded = load(chat, s)
        drafts.update { it + (chat.id to Draft(share.text, file = file)) }
        incomingShare.compareAndSet(share, null)
        loaded
    }

    /** Puts a fresh photo or video into [chat]'s draft and opens the chat, where the preview adds a caption and sends. */
    internal fun stageShot(chat: Chat, shot: Shot, direct: Boolean = false, failed: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    val taken = shot.file ?: return@withContext document(checkNotNull(shot.uri)).asPhoto()
                    val data = taken.inputStream().use { readDocument(it, taken.length()) }
                    Document(null, "Camera-${System.currentTimeMillis()}" + if (shot.video) ".mp4" else ".jpg",
                        if (shot.video) "video/mp4" else "image/jpeg", data.size.toLong(), data, photo = !shot.video)
                }
                if (!file.visual) throw MessagingError("Bliss can't send this kind of photo or video here.")
                // A refresh may be finishing: opening a chat waits its turn.
                kotlinx.coroutines.withTimeoutOrNull(8_000) { state.first { !it.busy } } ?: throw MessagingError("Bliss is busy. Try again.")
                if (!direct && captured.value !== shot) return@launch
                if (drafts.value[chat.id]?.let { it.file != null || it.card != null } == true) throw MessagingError("Finish your existing attachment first.")
                open(chat)
                if (state.value.selected?.id != chat.id) throw MessagingError("Could not open this chat. Try again.")
                drafts.update { it + (chat.id to (it[chat.id] ?: Draft()).copy(file = file)) }
                captured.compareAndSet(shot, null)
                shot.discard()
            } catch (e: CancellationException) { throw e }
            catch (e: MessagingError) { if (direct) shot.discard(); failed(e.detail) }
            catch (_: Exception) { if (direct) shot.discard(); failed("Could not open this photo or video.") }
        }
    }

    internal fun saveMessageText(chat: String, id: String, uri: Uri) = runRequest {
        val current = state.value
        val row = current.entries.singleOrNull { it.id == id }
        if (current.selected?.id != chat || row?.canExportText != true || uri.scheme != "content")
            throw MessagingError("Message is no longer available to save.")
        checkNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(row.text.toByteArray()) }
        current.copy(notice = "Saved an unencrypted text copy.")
    }

    fun removeFile() {
        val chat = state.value.selected ?: return
        if (!state.value.busy) {
            retry.update { it?.takeIf { request -> request.draft == null } }
            drafts.update { it + (chat.id to (it[chat.id] ?: Draft()).copy(file = null, remaining = emptyList(), unconfirmed = null, sentCount = 0)) }
        }
    }

    /** One in-flight full-screen view load at a time, keyed by media id, so it can be cancelled on close/navigation. */
    private val mediaOpenControls = java.util.concurrent.ConcurrentHashMap<String, TransferControl>()

    fun closePreview() {
        mediaOpenControls.values.forEach { it.active.value?.cancel() }
        mediaOpenControls.clear()
        state.update { it.copy(preview = null) }
    }

    /**
     * Open a photo or video in the full-screen viewer (or an audio clip inline).
     *
     * Unlike [fetchMedia] — which saves to a file and runs through the modal [Screen.busy] flag, so a
     * tap is dropped while the app is busy refreshing — this opens the viewer instantly in a loading
     * state and downloads off the main lock with its own transfer slot. The tap is therefore never
     * lost to latency, and a spinner (then a Retry on failure) is shown while the bytes arrive.
     */
    fun openMedia(chatId: String, id: String) {
        val s = state.value
        val saved = if (s.page == Page.Offline) s.cached.firstOrNull { it.id == chatId } else null
        val chat = if (saved != null) Chat(saved.id, saved.name, "", 0, 0, false, false, false) else s.selected ?: return
        if (chat.id != chatId) return
        val row = (saved?.entries ?: s.entries).firstOrNull { it.id == id } ?: return
        val file = row.media ?: return
        if (!file.image && !file.playable) return
        if (!row.readable || row.deleted || row.viewOnce || row.once != null || file.once ||
            row.expires in 1..(System.currentTimeMillis() / 1000)) { state.update { it.copy(notice = "Attachment unavailable.") }; return }
        if (file.playable && !file.video) return hear(chat, row, file, saved != null)
        // Open at once in a loading state and cancel any earlier in-flight view load.
        mediaOpenControls.values.forEach { it.active.value?.cancel() }
        mediaOpenControls.clear()
        val control = TransferControl()
        mediaOpenControls[id] = control
        state.update { it.copy(preview = Preview(id)) }
        viewModelScope.launch(Dispatchers.IO) {
            val next = try {
                val plain = previewSlots.withPermit { mediaBytes(callApi().also { it.control = control }, chat, row, saved != null) }
                try {
                    if (row.expires != 0L && row.expires <= System.currentTimeMillis() / 1000) throw MessagingError("This message expired.")
                    if (file.playable) Preview(id, playback = plain)
                    else {
                        require(file.image)
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
                        BitmapFactory.decodeByteArray(plain, 0, plain.size, opts)
                        require(opts.outWidth > 0 && opts.outHeight > 0)
                        while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 1600) opts.inSampleSize *= 2
                        opts.inJustDecodeBounds = false
                        val bitmap = BitmapFactory.decodeByteArray(plain, 0, plain.size, opts) ?: throw MessagingError("Unable to preview this image.")
                        Preview(id, bitmap)
                    }
                } finally { if (!file.playable) plain.fill(0) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ApiFailure && e.status == 401) { state.update { if (it.preview?.id == id) expired(it) else it }; mediaOpenControls.remove(id, control); return@launch }
                Preview(id, error = openFailure(e))
            }
            mediaOpenControls.remove(id, control)
            // Only apply if the viewer still shows this item and hasn't already loaded it.
            state.update { if (it.preview?.id == id && it.preview?.bitmap == null && it.preview?.playback == null) it.copy(preview = next) else it }
        }
    }

    /** Fetches a voice message or sound file for [VoicePlayer], which plays on wherever you go from here. */
    private fun hear(chat: Chat, row: Entry, file: MediaInfo, localOnly: Boolean) {
        if (VoicePlayer.now?.id == row.id) return VoicePlayer.toggle()
        val service = api
        VoicePlayer.loading = row.id
        viewModelScope.launch {
            val plain = try {
                withContext(Dispatchers.IO) { previewSlots.withPermit { mediaBytes(callApi(), chat, row, localOnly) } }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (VoicePlayer.loading != row.id || api !== service) return@launch
                VoicePlayer.loading = null
                if (e is ApiFailure && e.status == 401) state.update { expired(it) } else state.update { it.copy(notice = openFailure(e)) }
                return@launch
            }
            // Another one was started meanwhile, or this account has been left.
            if (VoicePlayer.loading != row.id || api !== service) { plain.fill(0); return@launch }
            VoicePlayer.begin(getApplication(), Tune(row.id, chat.id, if (row.own) "You" else row.author.ifBlank { chat.name },
                if (file.voiceNote) "Voice message" else file.name, file.duration ?: 0), plain)
        }
    }

    private fun openFailure(e: Throwable): String = when (e) {
        is TransferStopped -> "Loading cancelled."
        is MessagingError -> e.detail
        is SSLException -> "Cannot verify this server’s TLS certificate."
        is ApiFailure -> if (e.status == 404) "This media is no longer available." else "Couldn’t load this media."
        else -> "Couldn’t load this media. Check your connection."
    }

    internal fun mediaBytes(client: BlissApi, chat: Chat, row: Entry, localOnly: Boolean = false): ByteArray {
        val media = checkNotNull(row.media)
        require(row.category != null)
        val tag = client.sessionTag()
        if (row.cacheable) {
            val cached = runCatching { offline.encrypted(tag, chat.id, row)?.let(media::open) }.getOrNull()
            if (cached != null) return cached
        }
        if (localOnly) throw MessagingError("This file is not saved on this phone. Download it while connected.")
        return client.download(chat, row.id, media) { bytes ->
            runCatching { offline.save(tag, chat.id, row, bytes) }
        }
    }

    fun fetchMedia(chatId: String, id: String, destination: Uri? = null) = runRequest {
        val s = state.value
        val saved = if (s.page == Page.Offline) s.cached.single { it.id == chatId } else null
        val chat = if (saved != null) Chat(saved.id, saved.name, "", 0, 0, false, false, false)
            else checkNotNull(s.selected)
        require(chat.id == chatId)
        val row = (saved?.entries ?: s.entries).single { it.id == id }
        val file = checkNotNull(row.media)
        if (!row.readable || row.deleted || row.viewOnce || row.once != null || file.once ||
            row.expires in 1..(System.currentTimeMillis() / 1000)) throw MessagingError("Attachment unavailable.")
        val plain = retryable(TransferRetry(chatId, id, destination)) {
            mediaBytes(checkNotNull(api), chat, row, saved != null)
        }
        try {
            if (row.expires != 0L && row.expires <= System.currentTimeMillis() / 1000)
                throw MessagingError("This message expired.")
            if (destination != null) {
                require(destination.scheme == "content")
                resolver.openOutputStream(destination, "wt")?.use { it.write(plain) }
                    ?: throw MessagingError("Unable to save the attachment.")
                s.copy(notice = "Attachment saved.")
            } else if (file.playable) {
                s.copy(preview = Preview(id, playback = plain))
            } else {
                require(file.image)
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
                BitmapFactory.decodeByteArray(plain, 0, plain.size, opts)
                require(opts.outWidth > 0 && opts.outHeight > 0)
                while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 1600)
                    opts.inSampleSize *= 2
                opts.inJustDecodeBounds = false
                val image = BitmapFactory.decodeByteArray(plain, 0, plain.size, opts)
                    ?: throw MessagingError("Unable to preview this image.")
                s.copy(preview = Preview(id, image))
            }
        } finally { if (destination != null || !file.playable) plain.fill(0) }
    }

    internal fun notificationTag(chat: Chat): String? = runCatching {
        messageTag(checkNotNull(api).sessionTag(), chat.id)
    }.getOrNull()

    /** A chat or reminder opened from outside Bliss: a widget, a reminder's notification. */
    internal val pendingJump = MutableStateFlow<Jump?>(null)
    /** The character on the tab bar, which stays itself while a chat is open. */
    internal val buddy = Buddy()
    /** The main button is filming right now: true while it is held, false hands-free, null when it isn't. */
    internal val filming = MutableStateFlow<Boolean?>(null)

    /** The selfie button on the home screen was tapped: the main button starts filming as soon as it is there. */
    internal val selfie = MutableStateFlow(false)

    internal fun openJump(jump: Jump) {
        if (state.value.busy || !pendingJump.compareAndSet(jump, null)) return
        viewModelScope.launch {
            val owner = state.value.account?.id ?: return@launch
            if (jump.selfie) {
                if (jump.token != selfieToken(owner)) return@launch
                if (state.value.page != Page.Chats) navigate(Page.Chats)
                selfie.value = true
                return@launch
            }
            if (!jump.reminder) {
                runCatching { withContext(Dispatchers.IO) { savedChats() } }
                state.value.chats.find { chatToken(owner, it.id) == jump.token }?.let { chat ->
                    if (jump.voice && !chat.blocked && !chat.official) chatIntent.value = ChatIntent(chat.id, "voice")
                    open(chat)
                    // Asks before it calls.
                    if ((jump.video || jump.call) && !chat.group && !chat.self && !chat.blocked && !chat.official) requestCall(chat, if (jump.video) true else null, home = true)
                }
                return@launch
            }
            val item = withContext(Dispatchers.IO) { runCatching { Reminders(getApplication<Application>()).find(jump.token)?.item }.getOrNull() }
                ?: reminders.value.find { Alarm(it.chat, it.message, it.due).token == jump.token }
            val chat = item?.let { row -> state.value.chats.find { it.id == row.chat } }
            if (item == null || chat == null || chat.group) state.update { it.copy(notice = "This reminder is no longer there.") }
            else openReminder(chat, item)
        }
    }

    internal fun receiveAlert(action: String?) {
        jumpTo(action)?.let { pendingJump.value = it; return }
        val route = alertRoute(action) ?: return
        if (MessageAlerts(getApplication<Application>()).known(route, System.currentTimeMillis() / 1000))
            pendingAlert.value = route
    }

    internal fun openAlert(route: AlertRoute) {
        if (state.value.busy || !pendingAlert.compareAndSet(route, null)) return
        viewModelScope.launch {
            val known = if (route.reply) null else withContext(Dispatchers.IO) { runCatching {
                savedChats()
                MessageAlerts(getApplication<Application>()).resolve(checkNotNull(api), route, state.value.chats, nowSeconds())
            }.getOrNull() }
            if (known == null) openAlertOnline(route)
            else { // the message is already on the phone: open like any other chat, no waiting for the server
                state.first { !it.busy }
                open(known)
            }
        }
    }

    private fun openAlertOnline(route: AlertRoute) {
        runRequest {
            val service = checkNotNull(api)
            val messages = MessageAlerts(getApplication<Application>())
            val chats = service.chats()
            val chat = messages.resolve(service, route, chats, System.currentTimeMillis() / 1000)
                ?: throw MessagingError("This notification is no longer current.")
            val next = load(chat, Screen(page = Page.History, server = state.value.server,
                account = state.value.account, chats = chats, cacheEnabled = state.value.cacheEnabled))
            if (!route.reply) return@runRequest next
            val draft = drafts.value[chat.id]
            val reply = notificationReply(chat, next.entries, draft, System.currentTimeMillis() / 1000)
                ?: return@runRequest next.copy(notice = if (draft != null && draft != Draft())
                    "Your existing draft was kept." else "The message is no longer available for reply.")
            if (next.security?.approved != true || next.security.warning != null || !next.security.linked)
                return@runRequest next.copy(notice = "Review encryption before replying.")
            drafts.update { it + (chat.id to Draft(reply = reply)) }
            next.copy(focusAlert = true)
        }
    }

    internal fun alertFocused() = state.update { it.copy(focusAlert = false) }

    internal suspend fun searchPage(scan: SearchScan, ticket: TransferTicket): SearchScan {
        val current = state.value
        val cursor = scan.pending.first()
        val chat = current.chats.singleOrNull { it.id == cursor.chat && scan.query.includes(it) }
            ?: return scan.advance(null)
        check(current.page == Page.Chats && current.account != null)
        val service = checkNotNull(api).snapshot(ticket)
        val keys = DeviceKeys(getApplication<Application>(), current.server, current.account.id)
        val reader = recovery
        return withContext(Dispatchers.IO) {
            val identity = keys.linked()
            val directory = service.directory(current.account.id, chat)
            ensureActive()
            val rows = service.history(chat, cursor.before) { row ->
                if (isActive) directory.decrypt(row, identity, reader) else Content("", readable = false)
            }
            ensureActive()
            val now = System.currentTimeMillis() / 1000
            scan.advance(chat, rows, now)
        }
    }

    internal fun openMatch(hit: MessageHit, query: MessageQuery) = runRequest {
        val s = state.value
        val chat = s.chats.singleOrNull { it.id == hit.chat && query.includes(it) }
            ?: throw MessagingError("Conversation unavailable.")
        val next = load(chat, s, focus = hit.id)
        val row = next.entries.singleOrNull { it.id == hit.id }
        if (row == null || query.match(chat, row, System.currentTimeMillis() / 1000) == null)
            throw MessagingError("This message changed or is no longer available. Search again.")
        next
    }

    /** The app is on screen again: take over what a push saved meanwhile, before any network. */
    internal fun resumed() {
        val service = api ?: return
        savedEpoch.value++
        viewModelScope.launch(Dispatchers.IO) {
            val tag = runCatching { service.sessionTag() }.getOrNull() ?: return@launch
            runCatching { savedChats() }
            for (id in recentRows.snapshot().keys) {
                if (api !== service) return@launch
                val old = recentRows.get(id)
                val rows = runCatching { localRows(tag, id) }.getOrNull() ?: continue
                state.update { if (it.selected?.id == id && it.entries === old) it.copy(entries = rows) else it }
            }
            savedEpoch.value++
        }
    }

    /** Chats a background sync saved that are newer than the list on screen. */
    private fun savedChats() {
        val saved = offline.get(checkNotNull(api).sessionTag(), "home", LocalHome::class.java) ?: return
        state.update { now ->
            if (now.account?.id != saved.account.id || now.busy) return@update now
            val fresh = saved.chats.associateBy { it.id }
            val chats = now.chats.map { chat -> fresh[chat.id]?.takeIf { it.timestamp > chat.timestamp } ?: chat }
            if (chats == now.chats) now else now.copy(chats = chats)
        }
    }

    /**
     * Opens a chat from the phone, like WhatsApp: its messages and composer show at once and nothing waits for the
     * server. The refresh runs behind it and only touches what actually changed.
     */
    /** Something to show once a chat opens, asked for from its contact page in the chat list. */
    internal class ChatIntent(val chat: String, val what: String, val value: String = "")
    internal val chatIntent = MutableStateFlow<ChatIntent?>(null)

    internal fun openAt(chat: Chat, what: String, value: String = "") {
        if (state.value.busy || api == null) return
        chatIntent.value = ChatIntent(chat.id, what, value)
        open(chat)
    }

    /** The messages this phone has for a chat, read without opening it (so nothing is marked as read). */
    internal suspend fun savedRows(chat: Chat): List<Entry> = withContext(Dispatchers.IO) {
        runCatching { localRows(checkNotNull(api).sessionTag(), chat.id) }.getOrDefault(emptyList())
    }

    private fun savedMembers(client: BlissApi, chat: String): List<Member> =
        runCatching { offline.get(client.sessionTag(), "members:$chat", LocalMembers::class.java) }.getOrNull()?.members.orEmpty()

    /** A group's members without opening it: the saved list first, then the server's. False when neither could be read. */
    internal suspend fun peekMembers(chat: Chat, show: (List<Member>) -> Unit): Boolean {
        val client = runCatching { callApi() }.getOrNull() ?: return false
        val saved = withContext(Dispatchers.IO) { savedMembers(client, chat.id) }
        if (saved.isNotEmpty()) show(saved)
        val fresh = try { withContext(Dispatchers.IO) { client.members(chat) } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { return saved.isNotEmpty() }
        show(fresh)
        withContext(Dispatchers.IO) { runCatching { offline.put(client.sessionTag(), "members:${chat.id}", LocalMembers(fresh)) } }
        return true
    }

    fun open(chat: Chat) {
        val previous = state.value
        val service = api ?: return
        if (previous.busy) return
        if (previous.page == Page.History && previous.selected?.id == chat.id) {
            if (!previous.opening) viewModelScope.launch(Dispatchers.IO) { refreshOpen(service, chat.id, 0L) }
            return
        }
        val requestId = openSequence.incrementAndGet()
        val warm = recentRows.get(chat.id).orEmpty()
        val closed = chat.blocked || chat.official
        state.value = previous.copy(page = Page.History, selected = chat.namedFor(previous.account), openingId = requestId,
            entries = warm, bubbleKeys = emptyMap(), preview = null, members = emptyList(), older = warm.size >= 100,
            security = if (deliveryOffline.value && !closed) OfflineSecurity else knownSecurity[chat.id],
            focusMessage = null, notice = null, reports = null, scheduled = null)
        viewModelScope.launch(Dispatchers.IO) {
            val tag = service.sessionTag()
            val rows = runCatching { localRows(tag, chat.id) }.getOrDefault(warm)
            val members = runCatching { offline.get(tag, "members:${chat.id}", LocalMembers::class.java) }.getOrNull()?.members.orEmpty()
            val security = knownSecurity[chat.id] ?: runCatching {
                offline.get(tag, "security:${chat.id}", Security::class.java)?.takeIf { it.fingerprint == deviceKeys().approved(chat.id) }
            }.getOrNull()
            state.update {
                if (it.openingId != requestId) it
                else it.copy(entries = if (it.entries === warm) rows else it.entries, older = it.older || rows.size >= 100,
                    members = it.members.ifEmpty { members }, security = it.security ?: security)
            }
            refreshOpen(service, chat.id, requestId)
        }
    }

    /** Brings the open chat up to date without the busy flag, so it stays fully usable meanwhile. */
    private suspend fun refreshOpen(service: BlissApi, chatId: String, requestId: Long) {
        fun Screen.mine() = api === service && page == Page.History && selected?.id == chatId && (requestId == 0L || openingId == requestId)
        // On Main and only between requests: a running request ends by putting back the screen it started from.
        suspend fun settle(change: (Screen) -> Screen?): Boolean = withContext(Dispatchers.Main.immediate) {
            while (true) {
                val now = state.first { !it.busy || !it.mine() }
                if (!now.mine()) return@withContext true
                val next = change(now) ?: return@withContext false
                if (state.compareAndSet(now, next.copy(openingId = 0))) return@withContext true
            }
            @Suppress("UNREACHABLE_CODE") true
        }
        try {
            repeat(5) {
                val before = state.first { !it.busy || !it.mine() }
                if (!before.mine()) return
                val fresh = access.withLock {
                    if (deliveryOffline.value) throw java.io.IOException()
                    load(checkNotNull(before.selected), before)
                }
                // Something was sent, starred or paged in meanwhile: read again rather than undo it.
                if (settle { now ->
                        if (now.entries !== before.entries) null
                        else now.copy(entries = fresh.entries, members = fresh.members, security = fresh.security, older = fresh.older)
                    }) return
            }
            settle { it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            when {
                e is ApiFailure && e.status == 401 -> settle { expired(it) }
                e is ApiFailure && e.status in listOf(403, 404) -> {
                    forgetChat(chatId)
                    offline.forget(service.sessionTag(), setOf(chatId))
                    settle { it.copy(page = Page.Chats, selected = null, entries = emptyList(), members = emptyList(), security = null,
                        preview = null, notice = "Conversation unavailable.") }
                }
                e is MessagingError -> settle { it.copy(notice = e.detail) }
                e is SSLException -> settle { it.copy(notice = "Cannot verify this server’s TLS certificate. Check its HTTPS address.") }
                // Reachable but refused for now: what is on the phone stays; sending checks the devices itself.
                e is ApiFailure && !Reach.down && state.value.security != null -> settle { it }
                // No connection: messages and actions go to the outbox and are checked when they're sent.
                else -> settle { it.copy(security = if (it.selected?.blocked == true || it.selected?.official == true) null else OfflineSecurity) }
            }
        }
    }

    fun group(chat: Chat?, action: String, name: String = "", emails: List<String> = emptyList(),
              target: String = "") = runRequest {
        val s = state.value
        val service = checkNotNull(api)
        // Leaving also works from the chat list, where the group isn't open: its members are read first.
        val peek = chat != null && s.selected == null && action == "leave"
        require(peek || s.selected?.id == chat?.id)
        if (chat != null) {
            val allowed = when (action) {
                "leave" -> canLeaveGroup(if (peek) service.members(chat) else s.members)
                "rename", "add" -> s.members.singleOrNull { it.self }?.admin == true
                else -> canManage(s.members, s.members.singleOrNull { it.id == target }, action)
            }
            if (!allowed) throw MessagingError("Group details changed. Review the group again.")
        }
        val id = service.group(chat, action, name, emails, target)
        if (action == "leave") {
            forgetChat(id)
            offline.forget(service.sessionTag(), setOf(id))
            drafts.update { it - id }
        }
        val fallback = s.copy(page = Page.Chats, selected = null, entries = emptyList(), members = emptyList(), reports = null,
            preview = null, security = null, chats = s.chats.filterNot { action == "leave" && it.id == id })
        try {
            val chats = service.chats()
            val updated = chats.singleOrNull { it.group && it.id == id }
            if (action == "leave" || updated == null) fallback.copy(chats = chats)
            else load(updated, s.copy(chats = chats))
        } catch (e: Exception) {
            if (e is ApiFailure && e.status == 401) throw e
            fallback.copy(notice = "Group updated. Refresh your chats.")
        }
    }

    fun startChat(email: String?) = runRequest {
        val service = checkNotNull(api)
        val chat = service.startChat(email)
        load(chat, state.value.copy(chats = service.chats()))
    }

    fun link() = runRequest {
        deviceKeys().link(checkNotNull(api))
        syncEpoch.update { it + 1 }
        load(checkNotNull(state.value.selected))
    }

    fun recover(code: String) = runRequest {
        val result = checkNotNull(api).recovery()
        recovery = try {
            Envelope.recover(owner(), result.getString("deviceId"), code, result.getJSONObject("sealed"))
        } catch (_: Exception) { throw MessagingError("Unable to unlock history. Check the 24-character recovery key.") }
        load(checkNotNull(state.value.selected)).copy(notice = "History unlocked for this session where the key matches.")
    }

    /** The mention of changed devices was read, or the chat left. */
    internal fun devicesSeen(chat: String) {
        if (state.value.account == null) return
        deviceKeys().seen(chat)
        knownSecurity.computeIfPresent(chat) { _, known -> known.copy(changed = false) }
        state.update { if (it.selected?.id == chat && it.security?.changed == true) it.copy(security = it.security.copy(changed = false)) else it }
    }

    /** Messages that waited for the other side to have a device again go out by themselves. */
    private fun retryFailed(chat: String) {
        val held = heldChats.remove(chat)
        if (!held && offlineOps.value.none { it.chat == chat && it.failure != null }) return
        offlineOps.update { list -> list.map { if (it.chat == chat && it.failure != null) it.copy(failure = null) else it } }
        persistOps()
        viewModelScope.launch { delay(300); replayOps(force = true) }
    }

    fun styleDraft(chatId: String, value: MessageFx?) {
        if (state.value.busy || state.value.selected?.id != chatId) return
        drafts.update { map ->
            val draft = map[chatId] ?: Draft()
            map + (chatId to draft.copy(fx = value))
        }
    }

    fun editDraft(text: String, reply: String?) {
        // Never blocked by a running request: what's typed must never be dropped.
        val chat = state.value.selected ?: return
        retry.update { it?.takeIf { request -> request.draft == null } }
        drafts.update { it + (chat.id to (it[chat.id] ?: Draft()).copy(text = text, reply = reply)) }
    }

    /** Changes the newest text, not the last one drawn: two quick taps in the emoji panel both count. */
    internal fun changeDraft(change: (String) -> String) {
        val draft = state.value.selected?.let { drafts.value[it.id] } ?: Draft()
        editDraft(change(draft.text), draft.reply)
    }

    fun stageCard(chatId: String, card: MessageCard?) {
        if (state.value.busy || state.value.selected?.id != chatId) return
        drafts.update { map ->
            val draft = map[chatId] ?: Draft()
            if (draft.file != null) map else map + (chatId to draft.copy(card = card))
        }
    }

    /** A sticker or GIF is going out. Attachments have their own [uploads]. */
    internal val sendingMedia = MutableStateFlow(false)
    @Volatile private var stopBatch = false

    internal fun stopSending() {
        if (!sendingMedia.value) return
        stopBatch = true
        transfers.active.value?.cancel()
    }


    private val pendingTexts = MutableStateFlow<List<LocalText>>(emptyList())
    internal val offlineOps = MutableStateFlow<List<OfflineOp>>(emptyList())
    /** Chats whose security code changed since the messages were written: they wait for a review. */
    private val heldChats: MutableSet<String> = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap())
    /** Messages on their way: being sent now, or waiting in the offline outbox (with a clock). */
    internal val localTexts = kotlinx.coroutines.flow.combine(pendingTexts, offlineOps) { sending, queued ->
        // One bubble per message: a send handed to the outbox is in both lists for an instant, never in neither.
        val ids = sending.mapTo(HashSet()) { it.id }
        sending + queued.filter { it.message && it.id !in ids }.map { op ->
            LocalText(op.id, op.chat, Draft(text = op.text.orEmpty(), reply = op.reply, fx = op.fx,
                file = op.file?.document(null), card = op.card?.let { MessageCard.parseOrNull(org.json.JSONObject(it)) }),
                op.time, failure = op.failure, queued = true)
        }
    }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())
    private val sendOrder = Mutex()

    internal fun editFailed(item: LocalText, discard: Boolean) {
        if (state.value.busy || item.failure == null || state.value.selected?.id != item.chat) return
        offlineOps.value.firstOrNull { it.id == item.id }?.let { op ->
            // A failed message from the outbox: Dismiss drops it; Edit puts a text back in the composer.
            if (!discard) {
                if (op.kind != "text") { cancelOp(op.id); return }
                if (drafts.value[item.chat]?.let { it != Draft() } == true) {
                    state.update { it.copy(notice = "Finish your current draft first.") }
                    return
                }
                drafts.update { it + (item.chat to item.draft) }
            }
            cancelOp(op.id)
            return
        }
        if (item !in pendingTexts.value) return
        if (!discard) {
            if (drafts.value[item.chat]?.let { it != Draft() } == true) {
                state.update { it.copy(notice = "Finish your current draft first.") }
                return
            }
            drafts.update { it + (item.chat to item.draft) }
        }
        pendingTexts.update { it - item }
    }


    // ---- Message actions: straight to the server when connected, otherwise done on the phone and queued ----

    private fun nowSeconds() = System.currentTimeMillis() / 1000
    private fun String.serverId() = toLongOrNull()?.let { it > 0 } == true

    // Stars, reactions and pins show at once and go to the server behind the scenes, online or not.
    fun toggleStar(chat: Chat, entry: Entry) {
        if (!entry.id.serverId()) return
        enqueue(OfflineOp(newOpId(), "star", chat.id, nowSeconds(), target = entry.id, flag = !entry.starred))
        if (state.value.page == Page.Stars) state.update { s -> s.copy(stars = s.stars.filterNot { it.entry.id == entry.id }) }
        else applyLocally(chat) { rows -> rows.map { if (it.id == entry.id) it.copy(starred = !entry.starred) else it } }
    }

    fun react(id: String, emoji: String) {
        val chat = state.value.selected ?: return
        if (!id.serverId()) return
        enqueue(OfflineOp(newOpId(), "react", chat.id, nowSeconds(), target = id, value = emoji))
        applyLocally(chat) { rows -> rows.map { if (it.id == id) it.copy(reactions = it.reactions.withMine(emoji)) else it } }
    }

    fun changeMessage(chat: Chat, original: Entry, operation: String, value: String) {
        if (!workingOffline() && operation != "pin") return changeMessageOnline(chat, original, operation, value).let { }
        val row = state.value.entries.firstOrNull { it.id == original.id } ?: return
        if (!row.id.serverId() || row.deleted) return
        when (operation) {
            "edit" -> {
                val text = value.trim()
                if (!row.editable || chat.blocked || !validEdit(text)) return
                enqueue(OfflineOp(newOpId(), "edit", chat.id, nowSeconds(), target = row.id, text = text))
                applyLocally(chat) { rows -> rows.map { if (it.id == row.id) it.copy(text = text, edited = true) else it } }
            }
            "pin" -> {
                enqueue(OfflineOp(newOpId(), "pin", chat.id, nowSeconds(), target = row.id, flag = !row.pinned))
                applyLocally(chat) { rows -> rows.map { if (it.id == row.id) it.copy(pinned = !row.pinned) else it } }
            }
            else -> state.update { it.copy(notice = "Reports are sent when you're back online. Try again then.") }
        }
    }

    fun delete(ids: List<String>, scope: String) {
        if (!workingOffline()) return deleteOnline(ids, scope).let { }
        val chat = state.value.selected ?: return
        val service = api ?: return
        val serverIds = ids.filter { it.serverId() }
        // Queued messages that never left the phone are simply dropped.
        ids.filterNot { it.serverId() }.forEach(::cancelOp)
        if (scope != "clear" && serverIds.isEmpty()) return
        enqueue(OfflineOp(newOpId(), "delete", chat.id, nowSeconds(), ids = serverIds, value = scope))
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                if (scope == "clear") offline.forget(service.sessionTag(), setOf(chat.id))
                else offline.removeRows(service.sessionTag(), chat.id, serverIds)
            }
        }
        recentRows.remove(chat.id)
        drafts.update { map ->
            val draft = map[chat.id]
            if (draft != null && (scope == "clear" || draft.reply in ids)) map + (chat.id to draft.copy(reply = null)) else map
        }
        state.update { s -> s.copy(entries = if (scope == "clear") emptyList() else s.entries.filterNot { it.id in ids }) }
    }

    fun remind(item: Reminder, due: Long) {
        if (!workingOffline()) return remindOnline(item, due).let { }
        if (!item.message.serverId()) return
        enqueue(OfflineOp(newOpId(), "remind", item.chat, nowSeconds(), target = item.message, due = due))
        reminders.update { rows ->
            (rows.filterNot { it.message == item.message } + listOfNotNull(item.copy(due = due).takeIf { due != 0L })).sortedBy { it.due }
        }
        keepReminders()
        state.update { it.copy(notice = if (due == 0L) "Reminder removed." else "Reminder saved.") }
    }

    fun forwardAll(original: List<Entry>, destinations: List<Chat>, reviewed: List<Member> = emptyList()) {
        if (!workingOffline()) return forwardAllOnline(original, destinations, reviewed).let { }
        val source = state.value.selected ?: return
        if (destinations.any { it.group }) {
            state.update { it.copy(notice = "Forwarding to groups needs a connection.") }
            return
        }
        val ids = original.map { it.id }.filter { it.serverId() }
        if (ids.isEmpty() || destinations.isEmpty()) return
        enqueue(OfflineOp(newOpId(), "forward", source.id, nowSeconds(), ids = ids, destinations = destinations.map { it.id }))
        state.update { it.copy(notice = "Forwarded. It goes out when you're back online.") }
    }

    private fun Entry.after(op: OfflineOp) = when (op.kind) {
        "star" -> copy(starred = op.flag)
        "pin" -> copy(pinned = op.flag)
        "react" -> copy(reactions = reactions.withMine(op.value.orEmpty()))
        else -> this
    }

    private fun List<Reaction>.withMine(emoji: String): List<Reaction> {
        val without = mapNotNull { r -> if (!r.mine) r else if (r.count > 1) r.copy(count = r.count - 1, mine = false) else null }
        if (emoji.isEmpty()) return without
        return if (without.any { it.emoji == emoji }) without.map { if (it.emoji == emoji) it.copy(count = it.count + 1, mine = true) else it }
        else without + Reaction(emoji, 1, true)
    }

    // ---- Offline outbox: everything done without a connection, replayed in order when the server answers ----

    private val opsSave = Mutex()
    private var opsJob: kotlinx.coroutines.Job? = null
    private val queuedPreviews = android.util.LruCache<String, Bitmap>(24)

    /** True when an action should go to the outbox instead of the server. */
    private fun workingOffline() = deliveryOffline.value || state.value.security.offline

    private fun restoreOps(tag: String) {
        offlineOps.value = runCatching { offline.get(tag, "ops", Array<OfflineOp>::class.java)?.toList() }.getOrNull().orEmpty()
            // 1.0.13 marked messages behind a changed security code as failed; now they simply wait for the review.
            .map { if (it.failure?.startsWith("Security code changed") == true) it.copy(failure = null) else it }
    }

    private fun persistOps() {
        val service = api ?: return
        viewModelScope.launch(Dispatchers.IO) {
            opsSave.withLock { runCatching { offline.put(service.sessionTag(), "ops", offlineOps.value.toTypedArray()) } }
        }
    }

    private fun enqueue(op: OfflineOp) {
        offlineOps.update { it + op }
        persistOps()
        if (!deliveryOffline.value) replayOps()
    }

    private fun finishOp(op: OfflineOp) {
        offlineOps.update { list -> list.filterNot { it.id == op.id } }
        if (op.file != null) offline.dropBlob(op.id)
        queuedPreviews.remove(op.id)
        persistOps()
    }

    /** X on a queued message, or Dismiss on a failed one. */
    internal fun cancelOp(id: String) {
        val op = offlineOps.value.firstOrNull { it.id == id } ?: return
        if (opsJob?.isActive == true && offlineOps.value.firstOrNull { it.sendable }?.id == id && !deliveryOffline.value) {
            stopBatch = true // it is going out right now: stop the upload, the worker then drops it
            transfers.active.value?.cancel()
            return
        }
        finishOp(op)
    }

    private fun newOpId() = java.util.UUID.randomUUID().toString()

    /** Put a message from the composer in the outbox: text, card, or each attachment (photos, videos, files, voice). */
    private fun queueDraft(chat: Chat, draft: Draft, composer: Boolean = true) {
        val service = api ?: return
        if (chat.blocked || chat.official) return
        val now = System.currentTimeMillis() / 1000
        if (draft.file == null && draft.card == null) {
            val text = draft.text.trim()
            if (text.isEmpty() || text.toByteArray().size > 16000 || '\u0000' in text) return
            drafts.update { it - chat.id }
            enqueue(OfflineOp(newOpId(), "text", chat.id, now, text = text, reply = draft.reply, fx = draft.fx))
            return
        }
        // Out of the box at once: trimming takes a moment, and a second tap would queue it twice.
        if (composer) drafts.update { it - chat.id }
        fun back() { if (composer) restoreUnsent(chat.id, draft) }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val tag = service.sessionTag()
                val queued = mutableListOf<OfflineOp>()
                draft.card?.let { card ->
                    queued += OfflineOp(newOpId(), "card", chat.id, now, text = draft.text.trim(), reply = draft.reply,
                        fx = draft.fx, card = card.json().toString())
                }
                draft.attachments.forEachIndexed { index, item ->
                    val doc = item.file
                    var bytes = doc.bytes?.clone() ?: doc.uri?.let { uri -> resolver.openInputStream(uri)?.use { readDocument(it, doc.size) } }
                        ?: throw MessagingError("Choose the attachment again.")
                    val cut = doc.cut?.takeIf { it.changes }
                    if (cut != null) {
                        val whole = bytes
                        bytes = try { synchronized(editing) { editClip(getApplication(), whole, cut) } } finally { whole.fill(0) }
                    }
                    val id = newOpId()
                    if (!doc.once && doc.mime.startsWith("image/")) runCatching { if (doc.kind == null) bubblePhoto(bytes) else scaledPhoto(bytes, 480) }.getOrNull()?.let { queuedPreviews.put(id, it) }
                    val length = bytes.size.toLong()
                    val key = try { offline.putBlob(tag, id, bytes) } finally { bytes.fill(0) }
                        ?: throw MessagingError("Couldn't keep this file on the phone. Check storage.")
                    queued += OfflineOp(id, "file", chat.id, now, text = item.caption.trim(), reply = if (index == 0) draft.reply else null,
                        hd = draft.hd, file = QueuedFile(if (cut != null) editedName(doc.name) else doc.name, if (cut != null) "video/mp4" else doc.mime,
                            if (cut != null) length else doc.size ?: 0L, doc.once, doc.kind, doc.recording,
                            doc.duration, doc.waveform, doc.photo, key, doc.backdrop.id))
                }
                offlineOps.update { it + queued }
                persistOps()
                if (!deliveryOffline.value) replayOps()
            } catch (e: MessagingError) {
                back()
                state.update { it.copy(notice = e.detail) }
            } catch (e: Exception) {
                back()
                state.update { it.copy(notice = "Couldn't keep this on the phone. Check storage.") }
            }
        }
    }

    /** The picture of a queued photo, even after Bliss was closed and reopened. */
    internal suspend fun queuedPreview(op: OfflineOp): Bitmap? {
        queuedPreviews.get(op.id)?.let { return it }
        val file = op.file ?: return null
        if (file.once || !file.mime.startsWith("image/")) return null
        val service = api ?: return null
        return withContext(Dispatchers.IO) {
            val bytes = offline.blob(service.sessionTag(), op.id, file.key) ?: return@withContext null
            try { runCatching { if (file.kind == null) bubblePhoto(bytes) else scaledPhoto(bytes, 480) }.getOrNull()?.also { queuedPreviews.put(op.id, it) } } finally { bytes.fill(0) }
        }
    }

    /** Sends what waits in the outbox, oldest first. Stops quietly when the connection drops again. */
    @Volatile private var opsRetryAt = 0L
    private class SecurityHold : Exception()
    private val OfflineOp.sendable get() = failure == null && !(chat in heldChats && (message || kind == "edit"))
    internal fun replayOps(force: Boolean = false) {
        if (opsJob?.isActive == true) return
        if (!force && android.os.SystemClock.elapsedRealtime() < opsRetryAt) return
        val service = api ?: return
        if (force) heldChats.clear()
        if (offlineOps.value.none { it.sendable }) return
        opsJob = viewModelScope.launch(Dispatchers.IO) {
            while (isActive && api === service && !deliveryOffline.value) {
                val op = offlineOps.value.firstOrNull { it.sendable } ?: break
                state.first { !it.busy }
                val failure: String? = try {
                    access.withLock { runOp(service, op) }
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: TransferStopped) {
                    finishOp(op); continue
                } catch (e: SecurityHold) {
                    // Nobody there can read it yet, such as a contact without a linked device: its messages keep their clock until that changes.
                    heldChats += op.chat; continue
                } catch (e: ApiFailure) {
                    if (e.status == 401) { state.value = expired(state.value); return@launch }
                    if (Reach.down || e.status >= 500 || e.status == 429) { // server trouble: try again in a while
                        opsRetryAt = android.os.SystemClock.elapsedRealtime() + 30_000; break
                    }
                    if (e.status == 404 || e.status == 403) "This message or chat is no longer available."
                    else "Couldn't send (${e.status})."
                } catch (e: MessagingError) {
                    e.detail
                } catch (e: java.io.IOException) {
                    opsRetryAt = android.os.SystemClock.elapsedRealtime() + 15_000
                    break // connection lost again: everything stays queued
                } catch (e: Exception) {
                    "Couldn't send this."
                }
                if (failure == null || !op.message) {
                    finishOp(op)
                    val open = state.value.selected?.takeIf { it.id == op.chat }
                    if (failure != null) {
                        state.update { it.copy(notice = failure) }
                        // The server said no: show what it really has.
                        if (open != null) refreshOpen(service, open.id, 0L)
                    } else if (open != null && op.kind in setOf("star", "react", "pin"))
                        // A refresh that was already on its way may have brought the old state back.
                        applyLocally(open) { rows -> rows.map { if (it.id == op.target) it.after(op) else it } }
                } else {
                    offlineOps.update { list -> list.map { if (it.id == op.id) it.copy(failure = failure) else it } }
                    persistOps()
                }
            }
        }
    }

    /** Takes the chat's devices as they are now, and says which those are. */
    private fun acceptDevices(service: BlissApi, chat: Chat, me: Identity): String? {
        val keys = deviceKeys()
        if (chat.encrypted) keys.settle(service.directory(owner(), chat), me)
        return keys.approved(chat.id)
    }

    @Volatile private var lastSentId: String? = null

    private fun runOp(service: BlissApi, op: OfflineOp) {
        val chat = state.value.chats.find { it.id == op.chat } ?: service.chats().find { it.id == op.chat }
            ?: throw MessagingError("This chat is no longer available.")
        val keys = deviceKeys()
        val me = keys.linked() ?: throw MessagingError("Link this phone first.")
        when (op.kind) {
            "text", "card", "file" -> {
                if (chat.blocked) throw MessagingError("Unblock this contact to send.")
                val tag = service.sessionTag()
                val bytes = op.file?.let { offline.blob(tag, op.id, it.key) ?: throw MessagingError("This file is no longer on the phone.") }
                val draft = Draft(text = op.text.orEmpty(), reply = op.reply, fx = op.fx, hd = op.hd,
                    card = op.card?.let { MessageCard.parse(org.json.JSONObject(it)) }, file = op.file?.document(bytes))
                lastSentId = null
                stopBatch = false
                try {
                    if (sendOne(chat, draft, bubbleKey = op.id.takeIf { op.kind == "file" }, once = op.id.takeIf { op.kind == "text" }) != null) throw SecurityHold()
                } finally { bytes?.fill(0) }
                val id = lastSentId
                if (op.kind != "file" && id != null) acknowledgeQueued(service, chat, op, id)
            }
            "star" -> service.star(chat, checkNotNull(op.target), op.flag)
            "react" -> service.react(chat, checkNotNull(op.target), op.value.orEmpty())
            "pin" -> service.pin(chat, checkNotNull(op.target), op.flag)
            "delete" -> service.delete(chat, op.ids.orEmpty(), op.value ?: "me")
            "remind" -> service.remind(Reminder(chat.id, checkNotNull(op.target), 0), op.due)
            "edit" -> {
                val directory = service.directory(owner(), chat)
                val security = keys.settle(directory, me)
                if (security.warning != null || !security.approved) throw SecurityHold()
                service.edit(chat, checkNotNull(op.target), directory.encrypt(me, security.fingerprint, op.text.orEmpty()))
            }
            "forward" -> {
                val wanted = op.ids.orEmpty().toSet()
                val saved = runCatching { offline.messages(service.sessionTag(), chat.id) }.getOrDefault(emptyList())
                val rows = (saved + state.value.entries.filter { it.id in wanted }).filter { it.id in wanted }
                    .distinctBy { it.id }.sortedBy { it.id.toLongOrNull() ?: 0L }
                if (rows.isEmpty()) throw MessagingError("The forwarded messages are no longer on this phone.")
                for (destination in op.destinations.orEmpty()) {
                    val target = state.value.chats.find { it.id == destination } ?: continue
                    if (target.group) throw MessagingError("Open the group to forward there.")
                    forwardBatch(service, owner(), me, acceptDevices(service, target, me), chat, target, rows, emptyList()) {}
                }
            }
        }
    }

    /** A queued text went out: its bubble becomes the sent message in place, like a normal send. */
    private fun acknowledgeQueued(service: BlissApi, chat: Chat, op: OfflineOp, id: String) {
        val item = LocalText(op.id, chat.id, Draft(text = op.text.orEmpty(), reply = op.reply, fx = op.fx,
            card = op.card?.let { MessageCard.parseOrNull(org.json.JSONObject(it)) }), op.time)
        sentRows.add(chat.id, emptyList<Entry>().acknowledge(item, id, chat.timer).single())
        state.update { current ->
            val chats = current.chats.map { if (it.id == chat.id) it.copy(timestamp = op.time, preview = "Encrypted message") else it }
            if (current.selected?.id != chat.id) current.copy(chats = chats)
            else current.copy(chats = chats, entries = sentRows.ticked(chat.id, current.entries.acknowledge(item, id, chat.timer)),
                bubbleKeys = current.bubbleKeys + (id to item.id))
        }
        if (chat.timer == 0L) runCatching {
            val tag = service.sessionTag()
            offline.update(tag, chat, listOf(item.bubble(id)), before = (id.toLong() + 1).toString(), complete = false)
        }
    }

    /** Star, react, pin, edit or delete shown at once on the phone; the server hears about it when reachable. */
    private fun applyLocally(chat: Chat, change: (List<Entry>) -> List<Entry>) {
        val service = api ?: return
        state.update { s -> if (s.selected?.id == chat.id) s.copy(entries = change(s.entries)) else s }
        val rows = state.value.entries.takeIf { state.value.selected?.id == chat.id } ?: return
        viewModelScope.launch(Dispatchers.IO) { runCatching { rememberRows(service.sessionTag(), chat, rows, !state.value.older) } }
    }

    private val sendWaiting = java.util.concurrent.atomic.AtomicBoolean(false)

    fun send() {
        val screen = state.value
        val chat = screen.selected ?: return
        val draft = drafts.value[chat.id] ?: return
        if (chat.blocked) return
        // Tapped while the chat is still opening or refreshing: send as soon as that finishes, not never.
        fun Screen.checking() = busy || opening && security == null
        if (screen.checking()) {
            if (sendWaiting.compareAndSet(false, true)) viewModelScope.launch {
                try {
                    kotlinx.coroutines.withTimeoutOrNull(30_000) { state.first { !it.checking() } }
                } finally { sendWaiting.set(false) }
                val now = state.value
                // Nobody there can read it yet: leave the message in the box.
                val review = !chat.self && !workingOffline() && now.security?.let { it.linked && !it.approved } == true
                if (now.selected?.id == chat.id && !now.checking() && !review) send()
            }
            return
        }
        // No connection, or earlier messages to this chat still waiting: it joins the outbox, in order.
        if (workingOffline() || offlineOps.value.any { it.chat == chat.id && it.message && it.failure == null }) {
            queueDraft(chat, draft)
            return
        }
        if (draft.file != null || draft.card != null) {
            sendAttachment(chat)
            return
        }
        val service = api ?: return
        val account = screen.account ?: return
        val security = screen.security ?: return
        if (!security.approved || security.warning != null || !security.linked ||
            draft.text.isBlank() || draft.text.trim().toByteArray().size > 16000 || '\u0000' in draft.text) return
        val item = LocalText(java.util.UUID.randomUUID().toString(), chat.id, draft, System.currentTimeMillis() / 1000)
        pendingTexts.update { it + item }
        drafts.update { it - chat.id }
        state.update { it.copy(notice = null) }
        // Enter the FIFO on Main, before switching dispatchers. Never clear a later draft.
        viewModelScope.launch {
            sendOrder.withLock {
                withContext(Dispatchers.IO) {
                    access.withLock {
                        if (service !== api || account.id != state.value.account?.id || item !in pendingTexts.value) return@withContext
                        var submitted = false
                        // With this the server knows a message it has already, so sending it again is safe.
                        var repeatable = false
                        try {
                            val keys = deviceKeys()
                            val me = keys.linked() ?: throw MessagingError("Link this phone first.")
                            val queued = outbox.value.any { it.chat == chat.id }
                            val kept = if (queued || deliveryOffline.value) null else sendingDevices(service, chat, me, screen.members)
                            val directory = kept ?: try {
                                if (queued || deliveryOffline.value) throw java.io.IOException()
                                freshDevices(service, chat)
                            } catch (e: java.io.IOException) {
                                // No answer before the first POST: the message joins the outbox, where it is sent in place later.
                                if ((e is ApiFailure && !Reach.down) || e is SSLException) throw e
                                enqueue(OfflineOp(item.id, "text", chat.id, item.time, text = draft.text.trim(), reply = draft.reply, fx = draft.fx))
                                pendingTexts.update { it - item }
                                return@withContext
                            }
                            if (chat.group) directory.checkMembers(screen.members)
                            repeatable = directory.checked
                            fun post(to: Directory, devices: Security, all: Boolean): String {
                                val envelope = to.encrypt(me, devices.fingerprint, draft.text.trim(), fx = draft.fx)
                                submitted = true
                                return service.send(chat, envelope, draft.reply, allDevices = all, once = item.id.takeIf { repeatable })
                            }
                            val id = if (kept != null) sendKept(service, chat, me, kept, screen.members, ::post) else {
                                val devices = keys.settle(directory, me)
                                state.update { if (it.selected?.id == chat.id && it.security != null) it.copy(security = devices) else it }
                                post(directory, devices, false)
                            }
                            require(id.toLong() > 0)
                            sentRows.add(chat.id, emptyList<Entry>().acknowledge(item, id, chat.timer).single())
                            state.update { current ->
                                val chats = current.chats.map { row ->
                                    if (row.id == chat.id) row.copy(timestamp = item.time, preview = "Encrypted message") else row
                                }
                                if (current.selected?.id != chat.id) current.copy(chats = chats)
                                else current.copy(chats = chats, entries = sentRows.ticked(chat.id, current.entries.acknowledge(item, id, chat.timer)),
                                    bubbleKeys = current.bubbleKeys + (id to item.id))
                            }
                            pendingTexts.update { it - item }
                            // A lost event stream must not leave a sent message missing from the next visit.
                            if (chat.timer == 0L) {
                                val warm = sentRows.ticked(chat.id, recentRows.get(chat.id).orEmpty().acknowledge(item, id))
                                recentRows.put(chat.id, warm.takeLast(100))
                                runCatching {
                                    val tag = service.sessionTag()
                                    offline.update(tag, chat, listOf(item.bubble(id)), before = (id.toLong() + 1).toString(), complete = false)
                                    offline.home(tag, LocalHome(account, state.value.chats))
                                }
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (e is ApiFailure && e.status == 401) {
                                state.value = expired(state.value)
                                return@withContext
                            }
                            // The connection dropped before the message reached the server, or it can't be sent twice: keep it in the outbox.
                            if ((!submitted || repeatable) && e is java.io.IOException && e !is SSLException &&
                                (e !is ApiFailure || Reach.down || repeatable && e.status >= 500)) {
                                // Into the outbox first, then out of the sending list: the bubble never blinks.
                                enqueue(OfflineOp(item.id, "text", chat.id, item.time, text = draft.text.trim(), reply = draft.reply, fx = draft.fx))
                                pendingTexts.update { it - item }
                                return@withContext
                            }
                            val reason = when {
                                submitted && (e !is ApiFailure || e.status >= 500) -> "Unconfirmed. Check chat before resending."
                                e is MessagingError -> e.detail
                                e is ApiFailure -> "Not sent. Refresh this chat."
                                else -> "Not sent. Check your connection."
                            }
                            pendingTexts.update { list -> list.map { if (it == item) item.copy(failure = reason) else it } }
                        }
                    }
                }
            }
        }
    }

    /** Attachments being sent, oldest first, in every chat. The composer is free again the moment one joins. */
    internal val uploads = MutableStateFlow<List<Upload>>(emptyList())
    private val uploadSlots = kotlinx.coroutines.sync.Semaphore(UPLOADS_AT_ONCE)
    /** Shrinking and encrypting a file needs several times its size in memory, so that part is done one file at a time. */
    private val sealing = Any()
    /** One video is trimmed at a time. Not under [sealing]: other files go out meanwhile. */
    private val editing = Any()

    /**
     * Upload and send the chat's attachment draft in the background.
     *
     * Unlike [runRequest] this never raises the modal [Screen.busy] flag and never holds [access], so text, voice
     * notes and further attachments go out while it uploads. Each send is its own [Outgoing] with its own progress
     * and X; up to [UPLOADS_AT_ONCE] run side by side and the files of one album keep their order. Dropping [access]
     * is safe because every shared write [sendOne] makes is already atomic (state/drafts flows) or synchronized
     * (the offline cache and the Lru/Concurrent caches).
     */
    private fun sendAttachment(chat: Chat) {
        val service = api ?: return
        val account = state.value.account ?: return
        if (chat.blocked) { state.update { it.copy(notice = "Unblock this contact first.") }; return }
        val staged = drafts.value[chat.id] ?: return
        if (staged.file == null && staged.card == null) return
        if (!staged.readyToUpload) { state.update { it.copy(notice = "Review the remaining attachments before sending.") }; return }
        // The batch leaves the composer at once: the next message or attachment can be written and sent right away.
        val job = Outgoing(newOpId(), chat.id)
        uploads.update { it + Upload(job, staged) }
        drafts.update { it - chat.id }
        fun gone() = service !== api || account.id != state.value.account?.id
        viewModelScope.launch(Dispatchers.IO) {
            var draft = staged
            try {
                uploadSlots.withPermit {
                    while (true) {
                        if (gone()) return@launch
                        val stop = sendOne(chat, draft, bubbleKey = Upload(job, draft).bubbleKey, ticket = job.next()) { _, percent -> job.percent.value = percent }
                        if (stop != null) {
                            // The security code needs a review first. Never lose the files: back in the box, or in the outbox.
                            if (!restoreUnsent(chat.id, draft)) queueDraft(chat, draft, composer = false)
                            state.update { if (it.selected?.id == chat.id) it.copy(security = stop.security, notice = stop.notice) else it }
                            return@launch
                        }
                        // Advance the bubble to the next file once this one is acknowledged.
                        val next = draft.afterAcknowledgement() ?: break
                        uploads.update { list -> list.map { if (it.job === job) it.copy(draft = next) else it } }
                        draft = next
                    }
                }
                uploads.update { list -> list.filterNot { it.job === job } }
                // Refresh ordering and bring the open conversation up to date. What was sent shows already. With more
                // still uploading to this chat the last one does it.
                runCatching {
                    val refreshed = service.chats()
                    val open = state.value
                    val reloaded = if (open.selected?.id == chat.id && uploads.value.none { it.job.chat == chat.id })
                        load(refreshed.find { it.id == chat.id } ?: chat, open.copy(chats = refreshed)) else null
                    if (gone()) return@launch
                    state.update { if (reloaded != null && it.selected?.id == chat.id) it.reloaded(reloaded) else it.copy(chats = refreshed) }
                }.onFailure { e ->
                    if (gone()) return@launch
                    if (e is ApiFailure && e.status == 401) state.update { expired(it) }
                    else state.update { it.copy(notice = "Sent. Refresh to see the latest messages.") }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (gone()) return@launch
                unsent(chat, draft, job.stopped, e)
            } finally {
                uploads.update { list -> list.filterNot { it.job === job } }
            }
        }
    }

    /** An attachment didn't go out: back in the box to try again, or in the outbox when something else is being written there. */
    private fun unsent(chat: Chat, draft: Draft, stopped: Boolean, e: Exception) {
        val restored = restoreUnsent(chat.id, draft)
        if (!restored && !stopped) {
            // The first file may have arrived already: only what comes after it is sent by itself.
            val left = if (e is MessagingError && e.unconfirmed) draft.afterAcknowledgement() else draft
            if (left != null) queueDraft(chat, left, composer = false)
        }
        if (e is ApiFailure && e.status == 401) { state.update { expired(it) }; return }
        if (stopped || e is java.io.IOException && e.canRetryTransfer()) {
            if (restored) retry.value = TransferRetry(chat.id, draft = draft)
            state.update { it.copy(notice = if (stopped) "Upload cancelled." else "Upload interrupted.") }
        } else state.update { sendFailure(it, e) }
    }

    /** Put the still-unsent attachments back in the composer so they can be retried — unless the user has
     *  started a new message there meanwhile (don't clobber what they are writing). False when they don't fit there. */
    private fun restoreUnsent(chat: String, draft: Draft): Boolean {
        if (draft.file == null && draft.card == null && draft.remaining.isEmpty()) return true
        while (true) {
            val map = drafts.value
            if ((map[chat] ?: Draft()) != Draft()) return false
            if (drafts.compareAndSet(map, map + (chat to draft))) return true
        }
    }

    /** Maps a send/upload failure to a user-facing notice, mirroring [tryRequest]'s handling for the send paths. */
    private fun sendFailure(start: Screen, e: Throwable): Screen = when (e) {
        is TransferStopped -> start.copy(notice = "Sending stopped. Unsent files are still here.")
        is MessagingError -> start.copy(notice = e.detail)
        is SSLException -> start.copy(notice = "Cannot verify this server’s TLS certificate. Check its HTTPS address.")
        is ApiFailure -> when {
            e.status == 401 -> expired(start)
            e.reason == "READ_ONLY_CHAT" -> start.copy(notice = "Only Bliss can send messages.")
            e.status == 413 -> start.copy(notice = "File exceeds the server size limit.")
            e.status == 429 -> start.copy(notice = "Too many attempts. Please wait before retrying.")
            e.reason == "DEVICE_REVOKED" -> start.copy(notice = "This phone was unlinked. Check Linked Devices.")
            e.reason == "INVALID_ENVELOPE" -> start.copy(notice = "The device list may have changed. Refresh before retrying.")
            e.reason == "CHECK_MEMBERS" -> start.copy(notice = "Check the email addresses. Use registered accounts outside the group and stay within 100 members.")
            e.status == 404 -> start.copy(notice = "Conversation or contact unavailable.")
            e.status == 409 -> start.copy(notice = "Conflict. Refresh and try again.")
            else -> start.copy(notice = "Request failed (${e.status}). Check your details and server.")
        }
        else -> start.copy(notice = "Could not complete the request. Check your connection and try again.")
    }

    private fun sendOne(chat: Chat, draft: Draft, bubbleKey: String? = null, /** A send beside the main transfer. */ ticket: TransferTicket? = null,
                        /** A queued text: with this it can be sent again after a lost answer. */ once: String? = null,
                        report: ((String, Int) -> Unit)? = null): Screen? {
        fun stopped() = ticket?.cancelled ?: stopBatch
        val text = draft.text.trim()
        val file = draft.file
        if (file?.once == true && (chat.group || text.isNotEmpty() || chat.self || !file.visual))
            throw MessagingError("View-once photos and videos cannot include captions.")
        if (file != null && draft.card != null) throw MessagingError("Send the file and card separately.")
        if ((file != null || draft.card != null) && (text.toByteArray().size > 2048 || '\u0000' in text))
            throw MessagingError("Captions can contain up to 2,048 bytes.")
        if (file == null && draft.card == null && (text.isEmpty() || text.toByteArray().size > 16000)) throw MessagingError("Send between 1 and 16,000 bytes.")
        val service = checkNotNull(api)
        val keys = deviceKeys()
        val me = keys.linked() ?: throw MessagingError("Link this phone first.")
        // Another chat may be open by the time this one's turn comes: its member list is not this group's.
        val members = if (!chat.group) emptyList() else state.value.let { if (it.selected?.id == chat.id) it.members else service.members(chat) }
        // A card goes out without an upload before it that would notice a lost connection: it asks first.
        val kept = if (file != null || once != null) sendingDevices(service, chat, me, members) else null
        val directory = kept ?: freshDevices(service, chat)
        if (chat.group) directory.checkMembers(members)
        val latest = if (kept != null) kept.security(me, keys.approved(chat.id)) else keys.settle(directory, me)
        val repeat = once.takeIf { directory.checked }
        if (latest.warning != null || !latest.approved) {
            return state.value.copy(security = latest, notice = "Check encryption before sending.")
        }
        var localThumb: Bitmap? = null
        var localLength: Long? = null
        var sentGif: ByteArray? = null
        var sealed: ByteArray? = null
        val upload = file?.let {
          fun read() = it.bytes?.clone() ?: resolver.openInputStream(checkNotNull(it.uri))?.use { stream -> readDocument(stream, it.size) }
              ?: throw MessagingError("Choose the attachment again.")
          val piece = it.cut?.takeIf { cut -> cut.changes }?.let { cut -> synchronized(editing) {
              if (stopped()) throw TransferStopped()
              val whole = read()
              try { editClip(getApplication(), whole, cut, ::stopped) } finally { whole.fill(0) }
          } }
          val (info, bytes) = synchronized(sealing) {
            if (stopped()) throw TransferStopped()
            var plain = piece ?: read()
            // N58: photos go at Standard or HD quality, EXIF stripped. GIFs, stickers and documents are never touched.
            val quality = if (draft.hd ?: photoHd.value) PhotoQuality.HD else PhotoQuality.Standard
            var name = it.name
            var mime = it.mime
            if (piece != null) {
                mime = "video/mp4"
                name = editedName(it.name)
            }
            if (recompressible(it.mime, it.kind, it.photo)) recompressPhoto(plain, it.mime, quality)?.let { jpeg ->
                plain.fill(0)
                plain = jpeg
                mime = "image/jpeg"
                name = it.name.substringBeforeLast('.').ifBlank { "photo" } + ".jpg"
            }
            val hd = quality == PhotoQuality.HD && it.photo && it.kind == null && mime.startsWith("image/")
            // Keep a preview of what you sent, so your bubble shows it at once instead of downloading it back.
            if (!it.once && it.mime.startsWith("image/")) localThumb = runCatching { if (it.kind == null) bubblePhoto(plain) else scaledPhoto(plain, 720) }.getOrNull()
            if (!it.once && it.mime.startsWith("video/") && android.os.Build.VERSION.SDK_INT >= 27) localThumb = runCatching {
                val retriever = android.media.MediaMetadataRetriever()
                try {
                    retriever.setDataSource(MemorySource(plain))
                    localLength = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    retriever.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 720, 720)
                } finally { retriever.release() }
            }.getOrNull()
            if (!it.once && it.kind == "gif") sentGif = plain.clone()
            try { MediaInfo.seal(name, mime, plain, it.once, it.kind, it.duration, it.waveform, hd, it.backdrop) } finally { plain.fill(0) }
          }
            if (stopped()) throw TransferStopped()
            sealed = bytes
            info to if (ticket != null) service.upload(chat, bytes, ticket, report) else retryable(TransferRetry(chat.id, draft = draft)) { service.upload(chat, bytes) }
        }
        // A large upload may outlive a recipient change. Check again before wrapping its key.
        // With a kept list the server does that.
        fun post(to: Directory, devices: Security, all: Boolean) = service.send(chat,
            to.encrypt(me, devices.fingerprint, text, upload?.first, draft.card, draft.fx), draft.reply, upload?.second, upload?.first, all, repeat)
        val recipients = if (kept != null || upload == null) directory else freshDevices(service, chat)
        val devices = if (kept != null) latest else keys.settle(recipients, me)
        if (ticket?.finish() == false || ticket == null && stopBatch) throw TransferStopped()
        val serverId = try {
            (if (kept != null) sendKept(service, chat, me, kept, members, ::post) else post(recipients, devices, false)).also { if (ticket == null) lastSentId = it }
        }
        catch (e: Exception) {
            if (repeat != null || e is ApiFailure && e.status < 500 || e !is java.io.IOException && e !is org.json.JSONException) throw e
            if (file != null && file.visual && file.kind == null) {
                restoreUnsent(chat.id, draft.copy(unconfirmed = file))
                throw MessagingError("Delivery unconfirmed. Check the chat before sending again.", unconfirmed = true)
            }
            throw MessagingError("Send unconfirmed. Refresh before retrying.", unconfirmed = true)
        }
        // A queued text or card is acknowledged by its own path, which knows when it was written.
        if ((upload != null || draft.card != null && bubbleKey != null) && serverId.toLongOrNull() != null) {
            val row = sentRow(serverId, text, System.currentTimeMillis() / 1000, chat.timer, draft.reply, upload?.first, draft.card)
            sentRows.add(chat.id, row)
            localThumb?.let { sentThumbs[serverId] = it }
            localLength?.let { clipLengths[serverId] = it }
            sentGif?.let { gifCache.put(serverId, it) }
            // Whoever adds the message first, this or a live update, it takes over from its bubble in the same frame.
            if (bubbleKey != null) state.update {
                if (it.selected?.id != chat.id) it else it.copy(bubbleKeys = it.bubbleKeys + (serverId to bubbleKey))
            }
            // Keep what was uploaded as this phone's saved copy, so the bubble never downloads its own file back.
            // The row goes into this phone's history first: a file is only kept next to a saved message.
            // Of a view-once message only the label is saved, never the file.
            runCatching {
                val tag = service.sessionTag()
                if (row.cacheable || row.keepsake != null) offline.update(tag, chat, listOf(row), before = (serverId.toLong() + 1).toString(), complete = false)
                if (!row.viewOnce) sealed?.let { bytes -> offline.save(tag, chat.id, row, bytes) }
            }
            state.update { if (it.selected?.id != chat.id) it else it.copy(entries = sentRows.ticked(chat.id, it.entries.place(row))) }
            // Leaving the chat and coming back shows it too.
            recentRows.get(chat.id)?.let { warm -> recentRows.put(chat.id, sentRows.ticked(chat.id, warm.place(row)).takeLast(100)) }
        }
        return null
    }

    private val syncRequests = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    internal val syncProgress = MutableStateFlow<SyncProgress?>(null)
    internal val syncEpoch = MutableStateFlow(0)
    /** A video call that goes on in a small window when Bliss is left, and whether you are muted in it. */
    internal val callFloats = MutableStateFlow<Pair<String, Boolean>?>(null)
    /** Bliss is that small window right now. */
    internal val floating = MutableStateFlow(false)

    private fun <T : Any> cachedRequest(service: BlissApi, name: String, type: Class<T>,
                                        immutable: Boolean = false, request: () -> T): T {
        val tag = service.sessionTag()
        val local = runCatching { offline.get(tag, name, type) }.getOrNull()
        if ((immutable || deliveryOffline.value) && local != null) return local
        return try {
            request().also { runCatching { offline.put(tag, name, it) } }
        } catch (e: java.io.IOException) {
            if ((e is ApiFailure && !Reach.down) || e is SSLException || local == null) throw e
            local
        }
    }

    internal fun quickPreference(client: BlissApi, field: String, change: Boolean?): Boolean {
        val tag = client.sessionTag()
        val saved = runCatching { offline.get(tag, "preferences", Preferences::class.java) }.getOrNull()
        val receipts = field == "enabled"
        val fallback = if (receipts) saved?.receipts else saved?.presence
        if (change == null && deliveryOffline.value && fallback != null) return fallback
        return try {
            if (change != null) client.preference(field, change)
            val value = if (receipts) client.receipts() else client.privacy().getBoolean("showPresence")
            if (saved != null) runCatching {
                offline.put(tag, "preferences", if (receipts) saved.copy(receipts = value) else saved.copy(presence = value))
            }
            value
        } catch (e: java.io.IOException) {
            if (change != null || e is ApiFailure || e is SSLException || fallback == null) throw e
            fallback
        }
    }

    internal fun contactDetails(client: BlissApi, chat: Chat, user: String?): ContactDetails = try {
        if (user != null) cachedRequest(client, "member:${chat.id}:$user", ContactDetails::class.java) {
            client.contact(chat, user)
        } else cachedRequest(client, "contact:${chat.id}", ContactDetails::class.java) { client.contact(chat, null) }
    } catch (e: ApiFailure) {
        // Not found (yourself, or details hidden): still show who it is instead of an error.
        if (e.status != 404) throw e
        val member = memberOf(client, chat, user)
        ContactDetails(user.orEmpty(), member?.name ?: chat.name, if (user == null) chat.avatar else "", "", "", "", "",
            hidden = true, blocked = chat.blocked, direct = "", groups = emptyList())
    }
            .let { person ->
                if (!chat.blocked) person else person.copy(blocked = true, hidden = true, avatar = "", email = "",
                    phone = "", location = "", about = "")
            }

    /** From the open chat, or from the saved list when the group isn't open. */
    private fun memberOf(client: BlissApi, chat: Chat, user: String?): Member? = if (user == null) null
        else state.value.members.find { it.id == user } ?: savedMembers(client, chat.id).find { it.id == user }

    /** What this phone already knows about a contact, shown while [contactDetails] asks the server. */
    internal fun localContact(client: BlissApi, chat: Chat, user: String?): ContactDetails? {
        val saved = if (chat.blocked) null else offline.get(client.sessionTag(),
            if (user == null) "contact:${chat.id}" else "member:${chat.id}:$user", ContactDetails::class.java)
        if (saved != null) return saved
        val member = memberOf(client, chat, user)
        val name = (if (user == null) chat.name else member?.name) ?: return null
        return ContactDetails(user.orEmpty(), name, if (chat.blocked) "" else if (user == null) chat.avatar else member?.avatar.orEmpty(),
            "", "", "", "", hidden = false, blocked = chat.blocked, direct = "", groups = emptyList())
    }

    internal fun localReceipts(client: BlissApi, chat: Chat, row: Entry): MessageDetails? =
        if (!row.cacheable) null else offline.get(client.sessionTag(), "receipt:${chat.id}:${row.id}", MessageDetails::class.java)

    internal fun receiptDetails(client: BlissApi, chat: Chat, row: Entry): MessageDetails =
        if (!row.cacheable) client.messageInfo(chat, row)
        else cachedRequest(client, "receipt:${chat.id}:${row.id}", MessageDetails::class.java) {
            client.messageInfo(chat, row)
        }

    internal suspend fun synchronize(account: Account) = withContext(Dispatchers.IO) {
        val service = api ?: return@withContext
        fun current() = isActive && api === service && state.value.account == account && state.value.cacheEnabled
        while (current()) {
            try {
                if (deliveryOffline.value) {
                    delay(5000)
                    continue
                }
                val client = service.snapshot()
                val tag = client.sessionTag()
                if (!offline.enabled(tag)) return@withContext
                val user = client.session()
                if (!current() || user.id != account.id) return@withContext
                while (current() && state.value.busy) delay(200)
                if (!current()) return@withContext
                val previous = state.value
                val chats = client.chats()
                if (!current()) return@withContext
                if (!state.compareAndSet(previous, previous.copy(account = user, chats = chats))) {
                    delay(500)
                    continue
                }
                offline.home(tag, LocalHome(user, chats))
                (previous.chats.map { it.id }.toSet() - chats.map { it.id }.toSet()).forEach(::forgetChat)
                if (!current()) return@withContext
                val me = deviceKeys().linked()
                val identity = savedAs(me)
                var count = 0
                val pending = chats.filter {
                    val cursor = offline.get(tag, "cursor:${it.id}", SyncCursor::class.java)
                    cursor == null || !cursor.complete || cursor.identity != identity || cursor.timestamp != it.timestamp
                }
                if (pending.isNotEmpty()) syncProgress.value = SyncProgress(0, pending.size, 0)
                fun optional(block: () -> Unit) {
                    try { block() } catch (e: ApiFailure) { if (e.status == 401) throw e }
                }
                optional { offline.put(tag, "preferences", readPreferences(client)) }
                optional {
                    val profile = client.profile()
                    offline.put(tag, "profile", profile)
                    if (profile.avatar.isNotEmpty()) avatarBytes(client, profile.avatar)
                }
                var retry = false
                for ((index, chat) in pending.withIndex()) {
                    if (!current()) return@withContext
                    if (chat.avatar.isNotEmpty()) optional { avatarBytes(client, chat.avatar) }
                    if (!chat.group && !chat.self) optional { contactDetails(client, chat, null) }
                    try {
                        val done = syncChatHistory(client, offline, tag, user.id, me, identity, chat, ::current,
                            commit = { batch, before, complete, checkpoint, revision ->
                                kotlinx.coroutines.runBlocking {
                                    access.withLock {
                                        if (!current() || state.value.chats.none { it.id == chat.id && it.timestamp == chat.timestamp })
                                            return@withLock false
                                        if (offline.revision(chat.id) != revision) return@withLock false
                                        offline.update(tag, chat, batch, before, complete, checkpoint)
                                        // Keep the warm copy current (not dropped), so opening this chat stays instant.
                                        localRows(tag, chat.id)
                                        savedEpoch.value++
                                        true
                                    }
                                }
                            },
                            saved = { rows -> syncProgress.value = SyncProgress(index, pending.size, count + rows) })
                        if (!current()) return@withContext
                        if (!done) retry = true
                        count = syncProgress.value?.messages ?: count
                    } catch (e: ApiFailure) {
                        if (e.status == 401) throw e
                        if (e.status in listOf(403, 404)) offline.forget(tag, setOf(chat.id)) else retry = true
                    }
                    syncProgress.value = SyncProgress(index + 1, pending.size, count)
                }
                // Like WhatsApp's auto-download: keep recent media on the phone so it opens without internet.
                prefetchMedia(client, tag, state.value.chats)
                if (!retry) {
                    syncProgress.value = null
                    syncRequests.receive()
                    delay(1000)
                    continue
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiFailure) {
                if (e.status == 401) {
                    access.withLock { if (current()) state.value = expired(state.value) }
                    return@withContext
                }
            } catch (_: java.io.IOException) {
                // Resume from the last transaction after connectivity returns.
            } catch (_: Exception) {
                // Storage hiccup or an unexpected row: try again later, quietly.
                delay(60_000)
            } finally { syncProgress.value = null }
            delay(15000)
        }
    }

    /**
     * Downloads media of recent messages that isn't on the phone yet: photos, voice notes, stickers and GIFs up to 3 MB
     * on mobile data, anything up to 25 MB on Wi-Fi. Each file is saved once (encrypted) and never downloaded again.
     */
    private suspend fun prefetchMedia(client: BlissApi, tag: String, chats: List<Chat>) {
        val connectivity = getApplication<Application>().getSystemService(android.net.ConnectivityManager::class.java)
        for (chat in chats.sortedByDescending { it.timestamp }.take(40)) {
            if (deliveryOffline.value) return
            val rows = runCatching { offline.messages(tag, chat.id) }.getOrNull() ?: continue
            val newest = rows.lastOrNull()?.id ?: continue
            val done = runCatching { offline.get(tag, "media-done:${chat.id}", String::class.java) }.getOrNull()
            if (done == newest) continue
            var complete = true
            for (row in rows.asReversed()) {
                val media = row.media ?: continue
                if (!row.cacheable || row.category == null) continue
                val metered = runCatching { connectivity?.isActiveNetworkMetered }.getOrNull() ?: true
                val small = (media.image || media.kind == "sticker" || media.kind == "gif" || (media.playable && !media.video)) && media.size <= 3_000_000
                if (!small && media.size > 25_000_000) continue // too big to fetch by itself; opens on tap
                if (!small && metered) { complete = false; continue } // waits for Wi-Fi
                if (offline.saved(tag, chat.id, row)) continue
                if (deliveryOffline.value) return
                try { mediaBytes(client, chat, row).fill(0) }
                catch (e: CancellationException) { throw e }
                catch (e: ApiFailure) { if (e.status == 401) throw e }
                catch (_: Exception) { complete = false }
                kotlinx.coroutines.yield()
            }
            if (complete) runCatching { offline.put(tag, "media-done:${chat.id}", newest) }
        }
    }

    private fun avatarBytes(client: BlissApi, path: String) =
        cachedRequest(client, "avatar:$path", ByteArray::class.java, immutable = true) { client.avatar(path) }

    suspend fun observe(account: Account) {
        val service = api ?: return
        fun current() = state.value.account == account && api === service
        kotlinx.coroutines.coroutineScope {
            // What came in shows at once; asking the server for the rest happens behind it, one round at a time.
            val stale = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
            val catchUp = launch {
                var missed = 0
                for (signal in stale) {
                    delay(300)
                    while (state.value.busy) delay(200)
                    if (!current()) continue
                    // The screen moved on while the answer was on its way: ask again, but not forever.
                    if (refreshLive(service, account)) missed = 0 else if (++missed < 4) stale.trySend(Unit) else missed = 0
                }
            }
            // The sender's second tick: as soon as a message is here. The delivery loop does what fails.
            val arrived = kotlinx.coroutines.channels.Channel<Pair<String, String>>(kotlinx.coroutines.channels.Channel.UNLIMITED)
            val confirming = launch(Dispatchers.IO) {
                for (first in arrived) {
                    val newest = hashMapOf(first)
                    while (true) { val (chat, id) = arrived.tryReceive().getOrNull() ?: break; newest[chat] = id }
                    if (current()) runCatching { service.confirm(newest.toList()) }.onSuccess { deliveredSent.putAll(newest) }
                }
            }
            var settle: kotlinx.coroutines.Job? = null
            while (current()) {
                val since = android.os.SystemClock.elapsedRealtime()
                service.changes().collect { live ->
                    if (!current()) return@collect
                    // N58: the account was reset on another device (or this one): wipe local data and reload.
                    if (live is Live.Reset) { resetReload(service); return@collect }
                    if (live is Live.Receipt) {
                        showTicks(live)
                        // That is all there is to it. A look at the rest, and saving it, can wait until it's quieter.
                        if (settle?.isActive != true) settle = launch { delay(10_000); stale.trySend(Unit) }
                        return@collect
                    }
                    if (live is Live.Message) {
                        // An open chat says "read" by itself, which includes this.
                        live.toConfirm()?.takeIf { it.first != state.value.selected?.id }?.let(arrived::trySend)
                        withContext(Dispatchers.IO) { showLive(service, live) }
                    }
                    stale.trySend(Unit)
                }
                // The server ends a stream every ten minutes: on to the next one at once. One that failed waits.
                delay(if (android.os.SystemClock.elapsedRealtime() - since > 30_000) 200 else 4000)
            }
            settle?.cancel()
            confirming.cancel()
            catchUp.cancel()
        }
    }

    /** How far one's messages got, without asking the server for anything. */
    private fun showTicks(receipt: Live.Receipt) {
        sentRows.tick(receipt)
        recentRows.get(receipt.chat)?.let { rows -> rows.ticked(receipt).let { if (it !== rows) recentRows.put(receipt.chat, it) } }
        state.update { s ->
            if (s.selected?.id != receipt.chat) s else s.entries.ticked(receipt).let { if (it === s.entries) s else s.copy(entries = it) }
        }
    }

    /** Puts a message that was pushed into the open chat right away. Saving it, and the chat list, come with the refresh after it. */
    private fun showLive(service: BlissApi, live: Live.Message) {
        val chat = state.value.takeIf { !it.opening }?.selected?.takeIf { it.id == live.chat && !it.official } ?: return
        val directory = keptDevices(service, chat) ?: return
        val me = runCatching { deviceKeys().linked() }.getOrNull()
        val row = live.opened { directory.decrypt(it, me, recovery) } ?: return
        if (api !== service) return
        sentRows.add(chat.id, row)
        state.update { if (it.selected?.id != chat.id || it.opening) it else it.copy(entries = it.entries.place(row)) }
    }

    /** False when something else changed the screen meanwhile, so this answer was left out. */
    private suspend fun refreshLive(service: BlissApi, account: Account): Boolean {
        val previous = state.value
        val fresh = try {
            withContext(Dispatchers.IO) {
                access.withLock {
                    if (state.value !== previous) return@withLock previous
                    val chats = service.chats()
                    val removed = previous.chats.map { it.id }.toSet() - chats.map { it.id }.toSet()
                    if (removed.isNotEmpty()) {
                        removed.forEach(::forgetChat)
                        offline.forget(service.sessionTag(), removed)
                    }
                    runCatching { offline.home(service.sessionTag(), LocalHome(account, chats)) }
                    if (previous.cacheEnabled && chats.any { updated ->
                            previous.chats.none { it.id == updated.id && it.timestamp == updated.timestamp }
                        }) syncRequests.trySend(Unit)
                    val next = previous.copy(chats = chats,
                        calls = if (previous.page == Page.Calls) service.calls() else previous.calls)
                    val selected = previous.selected ?: return@withLock next
                    val chat = chats.find { it.id == selected.id }
                    if (chat == null) {
                        drafts.update { it - selected.id }
                        return@withLock next.copy(page = Page.Chats, selected = null, entries = emptyList(),
                            members = emptyList(), security = null, preview = null)
                    }
                    load(chat, next)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiFailure) {
            if (e.status == 401 && state.value === previous) expired(previous) else previous
        } catch (_: Exception) { previous }
        return state.compareAndSet(previous, fresh)
    }

    /** What this account holds in memory. Kept on disk: switching accounts comes back to it. */
    private fun forgetMemory() {
        VoicePlayer.stop()
        warmPreferences = null
        knownSecurity.clear()
        statusRows = null
        preloaded = null
        previews.clear()
        pendingAlert.value = null
        mic.end(false)
        voiceTaken.value = null
        uploads.value.forEach { it.job.cancel() }
        uploads.value = emptyList()
        pendingTexts.value = emptyList()
        offlineOps.value = emptyList()
        heldChats.clear()
        queuedPreviews.evictAll()
        recentRows.evictAll()
        recentThumbnails.evictAll()
        sentThumbs.clear()
        sentRows.clear()
        deviceLists.clear()
        clipLengths.clear()
        gifCache.evictAll()
        stillStickers.clear()
        stickerUsage.unload()
        pendingStickers.value = emptyList()
        stickerMemory.evictAll()
        savedStickers.value = null
        avatars.evictAll()
        homeProfile = null
        retry.value = null
        deliveryWaits.value = emptyMap()
        deliveryOffline.value = false
        recentDirectory = null
        reminders.value = emptyList()
        runCatching { Reminders(getApplication<Application>()).clear() }
        waiting.value = emptyList()
        pendingJump.value = null
        scheduledEnabled.value = false
        outboxEnabled.value = true
        recovery = null
        accountSecurity.value = null
        drafts.value = emptyMap()
        pending = null
        challenge = ""
    }

    private fun clearPrivateState() {
        clearSignedInTraces(getApplication())
        state.value.account?.id?.let(stickerUsage::clear)
        clearStickerCache()
        forgetMemory()
        queue.clear()
        offline.clear()
        Alerts(getApplication<Application>()).clear()
        incomingShare.value = null
        forgetSlot(slot)
    }

    private fun expired(previous: Screen): Screen {
        clearPrivateState()
        return Screen(Page.Login, previous.server, notice = "Session expired. Sign in again.")
    }

    fun leave(switchServer: Boolean) = runRequest {
        val service = checkNotNull(api)
        Alerts(getApplication<Application>()).clear()
        val warning = try {
            service.logout()
            null
        } catch (e: Exception) {
            if (e is ApiFailure && e.status == 401) null
            else "Could not confirm server logout. Revoke this session from another device."
        }
        clearPrivateState()
        if (switchServer) {
            // Another server: every account on this phone signs out with it.
            for (other in accounts.value) runCatching { signOutSlot(service.origin, other) }
            moveTo(0)
            prefs.edit().remove("server").apply()
            api = null
            Screen(notice = warning)
        } else {
            val next = accounts.value.firstOrNull { it.slot != slot }
            if (next == null) Screen(Page.Login, service.origin.toString(), notice = warning)
            else {
                // Like WhatsApp: signing out of one account opens the next one.
                moveTo(next.slot)
                try { open(service.origin.toString(), restoring = true).copy(notice = warning ?: "Signed out. Switched to ${next.name}.") }
                catch (e: Exception) {
                    if (e is ApiFailure && e.status == 401) throw e
                    Screen(Page.Chats, service.origin.toString(), notice = "Could not load ${next.name}. Retry loading chats.")
                }
            }
        }
    }

    // ---- N58: several accounts ----

    private fun saveAccounts(list: List<SavedAccount>) {
        accounts.value = list
        accountStore.save(list)
    }

    /** The signed-in account in this slot; the same person signed in elsewhere moves here. */
    private fun rememberSlot(user: Account) {
        val existing = accounts.value.find { it.slot == slot && it.id == user.id }
        val (list, replaced) = rememberAccount(accounts.value,
            SavedAccount(slot, user.id, user.name, existing?.email.orEmpty(), existing?.avatar.orEmpty()))
        saveAccounts(list)
        returnSlot = null
        val origin = api?.origin ?: return
        replaced.forEach { old -> runCatching { wipeSlot(origin, old) } }
    }

    private fun noteProfile(profile: Profile) {
        val list = accounts.value
        val mine = list.find { it.slot == slot } ?: return
        val updated = mine.copy(name = profile.name, email = profile.email, avatar = profile.avatar)
        if (updated != mine) saveAccounts(list.map { if (it.slot == slot) updated else it })
    }

    private fun forgetSlot(target: Int) {
        if (accounts.value.any { it.slot == target }) saveAccounts(accounts.value.filterNot { it.slot == target })
    }

    /** Everything this phone keeps for an account that is not on screen, except its device keys. */
    private fun wipeSlot(origin: okhttp3.HttpUrl, account: SavedAccount) {
        val app = getApplication<Application>()
        val space = slotSpace(account.slot)
        KeyStoreSession(app, origin, account.slot).clear()
        OfflineCache(app, space).clear()
        SealedFile(app, "pending$space", "bliss.pending.v1$space", "").clear()
        runCatching { java.io.File(app.noBackupFilesDir, "stickers$space").deleteRecursively() }
        stickerLibrary.edit().remove(account.id).apply()
        stickerUsage.clear(account.id)
        forgetSlot(account.slot)
    }

    /** Signs another slot out on the server (best effort) and wipes what this phone kept for it. */
    private fun signOutSlot(origin: okhttp3.HttpUrl, account: SavedAccount) {
        if (account.slot == slot) return
        runCatching { BlissApi(origin, SessionJar(origin, KeyStoreSession(getApplication(), origin, account.slot))).logout() }
        wipeSlot(origin, account)
    }

    /** Point the per-account stores at [target]. Callers have already forgotten the previous account's memory. */
    private fun moveTo(target: Int) {
        slot = target
        accountStore.active = target
        offline.use(slotSpace(target))
        queue.use(slotSpace(target))
    }

    @Volatile private var alertsMoving = false

    /** Alerts follow the account on screen: unregister the old one, register the new one when it opens. */
    private fun releaseAlerts(service: BlissApi?) {
        val app = getApplication<Application>()
        if (service == null || !runCatching { Alerts(app).boundTo(service) }.getOrDefault(false)) return
        alertsMoving = true
        val old = runCatching { service.snapshot() }.getOrNull()
        Alerts(app).clear(signOut = false)
        if (old != null) viewModelScope.launch(Dispatchers.IO) { runCatching { old.unregister() } }
    }

    private fun rebindAlerts(service: BlissApi) {
        if (!alertsMoving) {
            viewModelScope.launch(Dispatchers.IO) { Alerts(getApplication<Application>()).autoEnable(service) }
            return
        }
        alertsMoving = false
        viewModelScope.launch(Dispatchers.IO) { runCatching { Alerts(getApplication<Application>()).toggle(service, true) } }
    }

    /** Opens another signed-in account (or an empty slot's sign-in page). Never shows the previous account's chats. */
    fun switchAccount(target: Int) {
        val current = state.value
        if (current.busy || target !in 0 until MAX_ACCOUNTS || (target == slot && current.account != null)) return
        val server = api?.origin?.toString() ?: current.server
        if (server.isBlank()) return
        releaseAlerts(api)
        forgetMemory()
        incomingShare.value = null
        api = null
        moveTo(target)
        state.value = Screen(server = server, starting = true)
        runRequest {
            try { open(server, restoring = true) }
            catch (e: Exception) {
                if (e is ApiFailure && e.status == 401) throw e
                if (e is CancellationException) throw e
                Screen(Page.Chats, server, notice = "Could not load this account. Retry loading chats.")
            }
        }
    }

    /** Settings › Accounts › Add account: the sign-in page in a free slot; Cancel comes back here. */
    fun addAccount() {
        if (state.value.busy) return
        val free = freeSlot(accounts.value, slot)
        if (free == null) { state.update { it.copy(notice = "You can add up to $MAX_ACCOUNTS accounts.") }; return }
        returnSlot = slot.takeIf { state.value.account != null }
        switchAccount(free)
    }

    fun cancelAddAccount() {
        val back = returnSlot ?: accounts.value.firstOrNull { it.slot != slot }?.slot ?: return
        returnSlot = null
        switchAccount(back)
    }

    internal val signingOut = MutableStateFlow<Set<Int>>(emptySet())

    /** Signs one account out. The one on screen signs out like Settings › Sign out; others quietly. */
    fun signOutAccount(target: Int) {
        if (target == slot) { leave(false); return }
        val account = accounts.value.find { it.slot == target } ?: return
        val origin = api?.origin ?: return
        if (target in signingOut.value) return
        signingOut.update { it + target }
        viewModelScope.launch(Dispatchers.IO) {
            try { signOutSlot(origin, account) } finally { signingOut.update { it - target } }
        }
    }

    /** Unread chats in another signed-in account, read with that account's own (read-only) session. */
    internal suspend fun accountUnread(account: SavedAccount): Int? = withContext(Dispatchers.IO) {
        if (account.slot == slot) return@withContext state.value.chats.count { !it.archived && it.unread > 0 }
        val origin = api?.origin ?: return@withContext null
        runCatching {
            val saved = KeyStoreSession(getApplication(), origin, account.slot).snapshot() ?: return@runCatching null
            val client = BlissApi(origin, SessionJar(origin, object : SessionStore {
                override fun read() = saved
                override fun write(value: String) = Unit
                override fun clear() = Unit
            }))
            if (!client.hasSession()) null else client.alertChats().count { !it.archived && it.unread > 0 }
        }.getOrNull()
    }

    // ---- N58: reset account ----

    /** Bumped after a reset so the chat list closes Settings and shows the notice. */
    internal val resetEpoch = MutableStateFlow(0)
    @Volatile private var resetAt = 0L

    /** Everything this phone keeps for the account except its device keys and the sign-in. */
    private fun wipeForReset() {
        clearSignedInTraces(getApplication())
        state.value.account?.id?.let(stickerUsage::clear)
        clearStickerCache()
        forgetMemory()
        queue.clear()
        offline.clear()
        MessageAlerts(getApplication<Application>()).dismissAll()
    }

    fun resetAccount(password: String) = runRequest {
        val service = checkNotNull(api)
        try { service.resetAccount(password) }
        catch (e: ApiFailure) {
            throw when {
                e.reason == "WRONG_PASSWORD" || e.status == 403 -> MessagingError("Wrong password. Try again.")
                e.status == 400 -> MessagingError("Type RESET in capital letters to confirm.")
                e.status == 429 -> MessagingError("Too many attempts. Please wait before retrying.")
                else -> e
            }
        }
        resetAt = android.os.SystemClock.elapsedRealtime()
        wipeForReset()
        resetEpoch.update { it + 1 }
        reloadAfterReset(service)
    }

    private fun reloadAfterReset(service: BlissApi): Screen = try {
        signedIn(service).copy(notice = "Your account was reset")
    } catch (e: Exception) {
        if (e is ApiFailure && e.status == 401) throw e
        Screen(Page.Chats, service.origin.toString(), state.value.account, notice = "Your account was reset")
    }

    /** The server said this account was reset elsewhere. Ignored right after this phone reset it. */
    private fun resetReload(service: BlissApi) {
        if (android.os.SystemClock.elapsedRealtime() - resetAt < 30_000) return
        viewModelScope.launch {
            state.first { !it.busy }
            // The event for this phone's own reset can arrive before the reset request returns.
            if (api !== service || android.os.SystemClock.elapsedRealtime() - resetAt < 30_000) return@launch
            runRequest {
                resetAt = android.os.SystemClock.elapsedRealtime()
                wipeForReset()
                resetEpoch.update { it + 1 }
                reloadAfterReset(service)
            }
        }
    }

    // ---- N58: status replies, events and RSVP, text size, photo quality ----

    /** Settings › Storage and data › Photo upload quality: HD when on. */
    internal val photoHd = MutableStateFlow(prefs.getBoolean("photo-hd", false))
    internal fun setPhotoHd(on: Boolean) {
        photoHd.value = on
        prefs.edit().putBoolean("photo-hd", on).apply()
    }

    internal fun setDraftHd(chat: String, on: Boolean) {
        if (state.value.busy) return
        drafts.update { map -> map[chat]?.let { map + (chat to it.copy(hd = on)) } ?: map }
    }

    /**
     * Sends a card message straight away (status replies and reactions, RSVPs), without the draft.
     * Throws [MessagingError] with a sentence to show.
     */
    internal suspend fun postCard(chatId: String, card: MessageCard, text: String = "") = withContext(Dispatchers.IO) {
        val service = api ?: throw MessagingError("Sign in again.")
        val account = state.value.account ?: throw MessagingError("Sign in again.")
        val body = text.trim()
        if (body.toByteArray().size > 2048 || '\u0000' in body) throw MessagingError("Keep it under 2,048 bytes.")
        access.withLock {
            if (api !== service || state.value.account?.id != account.id) throw MessagingError("Account changed.")
            val chat = state.value.chats.find { it.id == chatId } ?: service.chats().find { it.id == chatId }
                ?: throw MessagingError("Chat unavailable.")
            if (chat.blocked) throw MessagingError("Unblock this contact first.")
            val keys = DeviceKeys(getApplication(), state.value.server, account.id)
            val me = keys.linked() ?: throw MessagingError("Link this phone first.")
            val directory = service.directory(account.id, chat)
            val security = keys.settle(directory, me)
            if (!security.linked || !security.approved || security.warning != null)
                throw MessagingError(security.warning ?: "Open the chat and check encryption first.")
            val envelope = directory.encrypt(me, security.fingerprint, body, card = card)
            service.send(chat, envelope, null)
        }
    }

    /** Answers an event in the open chat; the latest answer per person wins. */
    fun rsvp(chat: Chat, event: Entry, answer: String) {
        val card = runCatching { MessageCard.Rsvp(event.id, answer) }.getOrNull() ?: return
        viewModelScope.launch {
            val result = runCatching { postCard(chat.id, card) }
            val error = result.exceptionOrNull()
            if (error != null) {
                state.update { it.copy(notice = (error as? MessagingError)?.detail ?: "Not sent. Check your connection.") }
                return@launch
            }
            state.first { !it.busy }
            if (state.value.selected?.id == chat.id) runRequest { load(state.value.selected ?: chat) }
        }
    }

    /** A status id to open when the Updates page shows (from a status quote in a chat). */
    internal val pendingStatus = MutableStateFlow<String?>(null)

    internal fun openStatus(card: MessageCard.Status) {
        val service = api ?: return
        viewModelScope.launch {
            val now = System.currentTimeMillis() / 1000
            val rows = withContext(Dispatchers.IO) { runCatching { service.snapshot().statuses() }.getOrNull() } ?: statusRows
            val row = rows?.firstOrNull { it.active(now) && card.matches(it) }
            if (row == null || api !== service) {
                state.update { it.copy(notice = "This status is no longer available") }
                return@launch
            }
            statusRows = rows
            pendingStatus.value = row.key
            if (!state.value.busy) navigate(Page.Updates)
        }
    }
}

/**
 * What signing out must remove besides the offline library and in-memory state: the IDs of played effects
 * and opened gifts, recently used emoji, and any camera captures or voice recordings left in the cache.
 */
internal fun clearSignedInTraces(context: android.content.Context) {
    EffectHistory.clear(context)
    forgetRecentEmoji(context)
    context.cacheDir.resolve("capture").deleteRecursively()
    context.cacheDir.listFiles { file -> file.name.startsWith("voice-") && file.name.endsWith(".m4a") }?.forEach { it.delete() }
}
