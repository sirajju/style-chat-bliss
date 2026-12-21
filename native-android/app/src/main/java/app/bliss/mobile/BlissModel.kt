package app.bliss.mobile

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.net.ssl.SSLException

enum class Page { Server, Login, Register, Verify, Forgot, Reset, Chats, History }

data class Draft(val text: String = "", val reply: String? = null)

data class Screen(
    val page: Page = Page.Server,
    val server: String = "",
    val account: Account? = null,
    val chats: List<Chat> = emptyList(),
    val selected: Chat? = null,
    val entries: List<Entry> = emptyList(),
    val busy: Boolean = false,
    val security: Security? = null,
    val notice: String? = null
)

class BlissModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("connection", 0)
    private val state = MutableStateFlow(Screen())
    val screen = state.asStateFlow()
    private var api: BlissApi? = null
    private var challenge = ""
    private var recovery: ReaderKey? = null
    private val access = Mutex()
    private val drafts = MutableStateFlow<Map<String, Draft>>(emptyMap())
    val draftState = drafts.asStateFlow()
    // Keep the registration form only in memory while the email code is pending.
    private var pending: Form? = null
    val challengeEmail get() = pending?.email.orEmpty()
    val challengeName get() = pending?.name.orEmpty()

    init {
        prefs.getString("server", null)?.let {
            state.value = Screen(server = it)
            connect(it, restoring = true)
        }
    }

    // Only one operation can own the session. A late response cannot populate
    // another server's UI or write its cookies after a switch.
    private fun runRequest(work: () -> Screen) {
        val start = state.value
        if (start.busy) return
        state.value = start.copy(busy = true, notice = null)
        viewModelScope.launch(Dispatchers.IO) {
            state.value = try {
                access.withLock { work().copy(busy = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: MessagingError) {
                start.copy(notice = e.detail)
            } catch (e: ApiFailure) {
                when {
                    e.status == 401 && start.page != Page.Login ->
                        expired(start.copy(server = api?.origin?.toString().orEmpty()))
                    e.status == 401 -> start.copy(notice = "Check your email and password.")
                    e.status == 429 -> start.copy(notice = "Too many attempts. Please wait before retrying.")
                    e.reason == "INVALID_CODE" -> start.copy(notice = "Invalid or expired code.")
                    e.reason == "DEVICE_REVOKED" -> start.copy(notice = "This phone was unlinked. Check Linked Devices.")
                    e.reason == "TOO_MANY_DEVICES" -> start.copy(notice = "Remove an old device before linking another.")
                    e.reason == "NO_RECOVERY_KEY" -> start.copy(notice = "No encryption recovery key is registered.")
                    e.reason == "INVALID_ENVELOPE" -> start.copy(notice = "The device list may have changed. Refresh before retrying.")
                    e.status == 404 -> start.copy(notice = "Conversation or contact unavailable.")
                    e.status == 409 -> start.copy(notice = "Could not register. Try signing in.")
                    else -> start.copy(notice = "Request failed (${e.status}). Check your details and server.")
                }
            } catch (_: SSLException) {
                start.copy(notice = "Cannot verify this server’s TLS certificate. Check its HTTPS address.")
            } catch (_: Exception) {
                start.copy(notice = "Could not complete the request. Check your connection and try again.")
            }
        }
    }

    fun connect(address: String, restoring: Boolean = false) = runRequest {
        val origin = runCatching { serverOrigin(address) }.getOrNull()
            ?: return@runRequest Screen(notice = "Enter an HTTPS address without a path, query or credentials.")
        val store = KeyStoreSession(getApplication<Application>(), origin)
        val service = BlissApi(origin, SessionJar(origin, store))
        api = service
        if (!restoring) service.health()
        check(prefs.edit().putString("server", origin.toString()).commit())
        if (service.hasSession()) signedIn(service)
        else Screen(Page.Login, origin.toString())
    }

    private fun signedIn(service: BlissApi): Screen {
        val user = service.session()
        return Screen(Page.Chats, service.origin.toString(), user, service.chats())
    }

    fun navigate(page: Page) {
        val current = state.value
        if (current.busy) return
        challenge = ""
        pending = null
        state.value = current.copy(page = page, selected = null, entries = emptyList(), security = null, notice = null)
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

    fun refresh() = runRequest { signedIn(checkNotNull(api)) }

    private fun owner() = checkNotNull(state.value.account).id
    private fun deviceKeys() = DeviceKeys(getApplication<Application>(), state.value.server, owner())

    private fun load(chat: Chat, current: Screen = state.value): Screen {
        val service = checkNotNull(api)
        val keys = deviceKeys()
        val me = keys.linked()
        val directory = if (chat.group) null else service.directory(owner(), chat)
        val security = directory?.security(me, keys.approved(chat.id))
        val entries = service.history(chat) { row ->
            directory?.decrypt(row, me, recovery) ?: "Encrypted group message"
        }
        return current.copy(page = Page.History, selected = chat, entries = entries, security = security)
    }

    fun open(chat: Chat) = runRequest { load(chat) }

    fun startChat(email: String?) = runRequest {
        val service = checkNotNull(api)
        val chat = service.startChat(email)
        load(chat, state.value.copy(chats = service.chats()))
    }

    fun link() = runRequest {
        deviceKeys().link(checkNotNull(api))
        load(checkNotNull(state.value.selected))
    }

    fun recover(code: String) = runRequest {
        val result = checkNotNull(api).recovery()
        recovery = try {
            Envelope.recover(owner(), result.getString("deviceId"), code, result.getJSONObject("sealed"))
        } catch (_: Exception) { throw MessagingError("Unable to unlock history. Check the 24-character recovery key.") }
        load(checkNotNull(state.value.selected)).copy(notice = "History unlocked for this session where the key matches.")
    }

    fun approve(fingerprint: String) = runRequest {
        val chat = checkNotNull(state.value.selected)
        val keys = deviceKeys()
        val latest = checkNotNull(api).directory(owner(), chat).security(keys.linked(), fingerprint)
        if (!latest.approved || latest.warning != null) throw MessagingError("Device list changed. Refresh and review again.")
        keys.approve(chat.id, fingerprint)
        state.value.copy(security = latest)
    }

    fun editDraft(text: String, reply: String?) {
        val chat = state.value.selected ?: return
        if (state.value.busy) return
        drafts.update { it + (chat.id to Draft(text, reply)) }
    }

    fun send() = runRequest {
        val chat = checkNotNull(state.value.selected)
        val draft = checkNotNull(drafts.value[chat.id])
        val text = draft.text.trim()
        if (text.isEmpty() || text.toByteArray().size > 16000) throw MessagingError("Send between 1 and 16,000 bytes.")
        val service = checkNotNull(api)
        val keys = deviceKeys()
        val me = keys.linked() ?: throw MessagingError("Link this phone first.")
        val directory = service.directory(owner(), chat)
        val latest = directory.security(me, keys.approved(chat.id))
        if (latest.warning != null || !latest.approved) {
            return@runRequest state.value.copy(security = latest, notice = "Check encryption before sending.")
        }
        val envelope = directory.encrypt(me, latest.fingerprint, text)
        service.send(chat, envelope, draft.reply)
        // Commit the draft only after a server acknowledgement. Never resend on a refresh failure.
        drafts.update { it - chat.id }
        try { load(chat, state.value.copy(chats = service.chats())) }
        catch (e: Exception) {
            if (e is ApiFailure && e.status == 401) throw e
            state.value.copy(notice = "Sent. Refresh to see the latest messages.")
        }
    }

    fun react(id: String, emoji: String) = runRequest {
        val chat = checkNotNull(state.value.selected)
        checkNotNull(api).react(chat, id, emoji)
        load(chat)
    }

    // A stream only signals a refresh. Re-read authorized data after reconnects and
    // coalesce bursts. Foreground requests take priority over stale refreshes.
    suspend fun observe(account: Account) {
        val service = api ?: return
        while (state.value.account == account && api === service) {
            service.changes().collect {
                delay(300)
                while (state.value.busy) delay(200)
                if (state.value.account != account || api !== service) return@collect
                val previous = state.value
                val fresh = try {
                    withContext(Dispatchers.IO) {
                        access.withLock {
                            if (state.value !== previous) return@withLock previous
                            val chats = service.chats()
                            val next = previous.copy(chats = chats)
                            val selected = previous.selected ?: return@withLock next
                            val chat = chats.find { it.id == selected.id }
                                ?: return@withLock next.copy(page = Page.Chats, selected = null, entries = emptyList(), security = null)
                            load(chat, next)
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ApiFailure) {
                    if (e.status == 401 && state.value === previous) expired(previous) else previous
                } catch (_: Exception) { previous }
                state.compareAndSet(previous, fresh)
            }
            delay(4000)
        }
    }

    private fun clearPrivateState() {
        recovery = null
        drafts.value = emptyMap()
        pending = null
        challenge = ""
    }

    private fun expired(previous: Screen): Screen {
        clearPrivateState()
        return Screen(Page.Login, previous.server, notice = "Session expired. Sign in again.")
    }

    fun leave(switchServer: Boolean) = runRequest {
        val service = checkNotNull(api)
        val warning = try {
            service.logout()
            null
        } catch (e: Exception) {
            if (e is ApiFailure && e.status == 401) null
            else "Could not confirm server logout. Revoke this session from another device."
        }
        clearPrivateState()
        if (switchServer) {
            prefs.edit().remove("server").apply()
            api = null
            Screen(notice = warning)
        } else Screen(Page.Login, service.origin.toString(), notice = warning)
    }
}
