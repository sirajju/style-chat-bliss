package app.bliss.mobile

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.net.ssl.SSLException

enum class Page { Server, Login, Register, Verify, Forgot, Reset, Chats, History }

data class Screen(
    val page: Page = Page.Server,
    val server: String = "",
    val account: Account? = null,
    val chats: List<Chat> = emptyList(),
    val selected: Chat? = null,
    val entries: List<Entry> = emptyList(),
    val busy: Boolean = false,
    val notice: String? = null
)

class BlissModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("connection", 0)
    private val state = MutableStateFlow(Screen())
    val screen = state.asStateFlow()
    private var api: BlissApi? = null
    private var challenge = ""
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
                work().copy(busy = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiFailure) {
                when {
                    e.status == 401 && start.page != Page.Login ->
                        Screen(Page.Login, api?.origin?.toString().orEmpty(), notice = "Session expired. Sign in again.")
                    e.status == 401 -> start.copy(notice = "Check your email and password.")
                    e.status == 429 -> start.copy(notice = "Too many attempts. Please wait before retrying.")
                    e.reason == "INVALID_CODE" -> start.copy(notice = "Invalid or expired code.")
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
        state.value = current.copy(page = page, selected = null, entries = emptyList(), notice = null)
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
    fun open(chat: Chat) = runRequest {
        state.value.copy(page = Page.History, selected = chat, entries = checkNotNull(api).history(chat))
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
        challenge = ""
        pending = null
        if (switchServer) {
            prefs.edit().remove("server").apply()
            api = null
            Screen(notice = warning)
        } else Screen(Page.Login, service.origin.toString(), notice = warning)
    }
}
