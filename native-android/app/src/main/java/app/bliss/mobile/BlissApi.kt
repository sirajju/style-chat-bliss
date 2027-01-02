package app.bliss.mobile

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.buffer
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.Response
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

data class Chat(val id: String, val name: String, val preview: String, val timestamp: Long,
                val unread: Int, val pinned: Boolean, val archived: Boolean, val marked: Boolean,
                val self: Boolean = false, val group: Boolean = false, val blocked: Boolean = false, val avatar: String = "",
                val timer: Long = 0, val encrypted: Boolean = false, val mutedUntil: Long = 0, val incoming: Long = 0,
                /** Whether the last message is yours (for a call: you placed it). Null on servers that don't say. */
                val lastOwn: Boolean? = null,
                /** The read-only chat with Bliss itself: notices, and for the owner, account requests. */
                val official: Boolean = false,
                /** The newest message not yet confirmed as delivered to this account (the sender's second tick). */
                val pendingDelivery: String? = null,
                /** The chat style everyone here sees, plus one; 0 when each has their own. */
                val sharedStyle: Int = 0, val sharedStyleRev: Long = 0,
                /** Whether this server can share one at all. */
                val sharesStyle: Boolean = false,
                /** The event message everyone here counts down to, "0" without one. Null on servers that can't, and in older saved copies. */
                val countdown: String? = null, val countdownWho: Int = 0)
data class BackupFile(val name: String, val mime: String, val size: Int, val caption: String)
data class Entry(val id: String, val text: String, val own: Boolean, val timestamp: Long, val system: Boolean,
                 val status: String = "", val deleted: Boolean = false, val expires: Long = 0,
                 val reactions: List<Reaction> = emptyList(), val reply: String? = null,
                 val author: String = "", val media: MediaInfo? = null, val readable: Boolean = true, val starred: Boolean = false,
                 val once: MediaInfo? = null, val recovered: Boolean = false,
                 val pinned: Boolean = false, val edited: Boolean = false, val encrypted: Boolean = false, val card: MessageCard? = null,
                 val viewOnce: Boolean = false, val legacy: BackupFile? = null, val authorId: String = "", val fx: MessageFx? = null,
                 val forwarded: Boolean = false,
                 /** The server's system tag, such as "approval:<id>" on an account request. Null on older saved copies. */
                 val notice: String? = null)
data class Content(val text: String, val media: MediaInfo? = null, val readable: Boolean = true,
                   val once: MediaInfo? = null, val recovered: Boolean = false, val card: MessageCard? = null, val fx: MessageFx? = null,
                   val forwarded: Boolean = false)
data class Reaction(val emoji: String, val count: Int, val mine: Boolean)
data class Account(val id: String, val name: String)
data class Form(val email: String, val password: String, val name: String, val code: String, val surname: String = "")
class ApiFailure(val status: Int, val reason: String) : IOException()

internal fun <T> JSONArray.rows(map: (JSONObject) -> T) = List(length()) { map(getJSONObject(it)) }

internal fun chatsFrom(json: String) = JSONArray(json).rows {
    val preview = if (!it.isNull("lastE2ee")) "Encrypted message" else it.optString("lastMessage")
    Chat(it.getString("id"), it.getString("name"),
        preview, it.optLong("timestamp"), it.optInt("unreadCount"), it.optBoolean("pinned"),
        it.optBoolean("archived"), it.optBoolean("markedUnread"), it.optBoolean("self"),
        it.optBoolean("group"), it.optBoolean("blocked"), it.optString("avatar"),
        it.optLong("disappearing"), it.optBoolean("encrypted"), it.optLong("mutedUntil"),
        it.optString("lastIncomingId").toLongOrNull() ?: 0L,
        if (it.has("lastOwn")) it.optBoolean("lastOwn") else null, it.optBoolean("official"),
        it.optString("pendingDelivery").ifBlank { null }, it.optInt("sharedStyle"), it.optLong("sharedStyleRev"), it.has("sharedStyle"),
        if (it.has("countdown")) it.optString("countdown", "0") else null, it.optInt("countdownWho"))
}

internal fun historyFrom(json: String, decrypt: ((JSONObject) -> Content)? = null) = JSONArray(json).rows {
    val legacy = it.optJSONObject("attachment")?.takeIf { att ->
        it.isNull("e2ee") && !it.optBoolean("deleted") && !att.optBoolean("viewOnce") &&
            !att.optBoolean("encrypted") && att.optLong("size") in 1L..MEDIA_LIMIT.toLong()
    }?.let { att -> BackupFile(safeName(att.optString("name")), att.optString("mime").take(100), att.getInt("size"), it.optString("text")) }
    val content = when {
        it.optBoolean("deleted") -> Content("Message deleted", readable = false)
        !it.isNull("e2ee") -> runCatching {
            decrypt?.invoke(it) ?: Content("Encrypted message · Open on a linked device", readable = false)
        }.getOrDefault(Content("Unable to verify encrypted message", readable = false))
        !it.isNull("attachment") -> Content("Attachment", readable = false)
        !it.isNull("card") -> MessageCard.parseOrNull(it.optJSONObject("card")).let { card ->
            Content(if (card == null) cardFallbackText(it.optString("text")) else it.optString("text"), card = card)
        }
        else -> Content(it.optString("text"), fx = parseFx(it.optJSONObject("fx")))
    }
    val reactions = it.optJSONArray("reactions")?.rows { r ->
        Reaction(r.getString("emoji"), r.getInt("count"), r.optBoolean("mine"))
    }.orEmpty()
    Entry(it.getString("id"), content.text, it.optBoolean("isOwn"), it.getLong("timestamp"), !it.isNull("system"),
        it.optString("status"), it.optBoolean("deleted"), it.optLong("expiresAt"), reactions,
        it.optJSONObject("replyTo")?.optString("id"), it.optString("author"), content.media, content.readable, it.optBoolean("bookmarked"),
        content.once, content.recovered, it.optBoolean("pinned"), it.optBoolean("edited"), !it.isNull("e2ee"), content.card,
        it.optJSONObject("attachment")?.optBoolean("viewOnce") == true, legacy, it.optString("authorId"), content.fx, content.forwarded,
        if (it.isNull("system")) null else it.optString("system"))
}

/** Whether the Bliss server answered the last request. Unreachable counts as offline, like no network. */
internal object Reach {
    @Volatile var down = false
        private set
    fun answered() { down = false }
    fun failed() { down = true }
    /** Only "can't reach it at all" counts; a slow answer is not the server being down. */
    fun unreachable(e: IOException) = e is java.net.ConnectException || e is java.net.UnknownHostException ||
        e is java.net.NoRouteToHostException || e is java.net.PortUnreachableException ||
        (e is java.net.SocketTimeoutException && e.message.orEmpty().contains("connect", ignoreCase = true))
}

// All calls are serialized on the repository's IO dispatcher. Never follow a
// redirect with a password, recovery code or session, even to another HTTPS host.
class BlissApi internal constructor(val origin: HttpUrl, private val jar: SessionJar,
               transport: OkHttpClient = OkHttpClient(), way: NearRoute.Way = NearRoute.Way()) {
    internal val near = NearRoute(origin, jar, way)
    private val client = transport.newBuilder().cookieJar(jar)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(6, TimeUnit.SECONDS)
        // A copy of a session brings its own, which must not use the session it was copied from.
        .apply { interceptors().removeAll { it is NearRoute } }
        .addInterceptor { chain ->
            // Remember whether the server answers, so the app works from the phone while it doesn't.
            // A proxy in front (e.g. a tunnel) answers 502/504/52x while Bliss itself is down.
            try { chain.proceed(chain.request()).also { if (it.code == 502 || it.code == 504 || it.code in 520..530) Reach.failed() else Reach.answered() } }
            catch (e: IOException) { if (!chain.call().isCanceled() && Reach.unreachable(e)) Reach.failed(); throw e }
        }
        // Inside the one above: while the forwarder fails and the normal way works, Bliss is reachable.
        .addInterceptor(near)
        .callTimeout(25, TimeUnit.SECONDS).build()

    /** Measures whether the forwarder this server names, if any, is the faster way from here. */
    internal fun findNearest() {
        val address = NearRoute.address(JSONObject(request("platform")).optString("near"))
        // The same connections as the app's, without the session and without touching [Reach].
        val probe = client.newBuilder().cookieJar(CookieJar.NO_COOKIES).callTimeout(4, TimeUnit.SECONDS)
            .apply { interceptors().clear() }.build()
        near.choose(address) { host ->
            val start = System.nanoTime()
            runCatching {
                probe.newCall(Request.Builder().url(host.newBuilder().addPathSegments("api/health").build()).build()).execute().use {
                    if (!it.isSuccessful || host != origin && it.header(NearRoute.MARK) == null) null
                    else { it.body?.bytes(); (System.nanoTime() - start) / 1e6 }
                }
            }.getOrNull()
        }
    }

    private fun request(path: String, data: JSONObject? = null, method: String = "POST", before: String? = null, user: String? = null, expected: Int? = null, timeoutSeconds: Long? = null): String {
        val url = origin.newBuilder().addPathSegment("api")
        path.split('/').forEach { url.addPathSegment(it) }
        if (user != null) url.addQueryParameter("user", user)
        if (before != null) {
            require(before.toLong() > 0)
            url.addQueryParameter("before", before)
        }
        val request = Request.Builder().url(url.build()).header("Accept", "application/json")
        if (method == "DELETE" && data == null) request.delete()
        else if (data != null) request.method(method, data.toString().toRequestBody("application/json".toMediaType()))
        val call = client.newCall(request.build())
        readTicket?.bind(call)
        if (timeoutSeconds != null) call.timeout().timeout(timeoutSeconds, TimeUnit.SECONDS)
        if (path.endsWith("/typing") || path.endsWith("/presence")) call.timeout().timeout(4, TimeUnit.SECONDS)
        call.execute().use { response ->
            if (response.code == 401) jar.clear()
            val body = response.body ?: throw IOException()
            if (body.source().request(8L * 1024 * 1024 + 1)) throw IOException("Response too large")
            val text = body.string()
            if (!response.isSuccessful) {
                val failure = runCatching { JSONObject(text) }.getOrNull()
                val code = failure?.optString("code").orEmpty()
                // The account is waiting, banned, or the server is in maintenance: one page explains it.
                PlatformGate.from(response.code, code, failure)?.let { PlatformGate.state.value = it }
                throw ApiFailure(response.code, code)
            }
            if (expected != null && response.code != expected) throw IOException("Unexpected response")
            return text
        }
    }

    fun health() { if (!JSONObject(request("health")).getBoolean("ok")) throw IOException() }
    fun session(): Account {
        val user = JSONObject(request("auth/get-session"))
        return Account(user.getString("id"), user.getString("name"))
    }
    fun hasSession() = jar.loadForRequest(origin).isNotEmpty()
    fun clear() = jar.clear()
    fun logout() {
        try {
            if (hasSession() && JSONObject(request("auth/logout", JSONObject())).optString("code") != "LOGOUT_SUCCESS")
                throw IOException()
        } finally { clear() }
    }

    fun authenticate(page: Page, form: Form, challenge: String): String? {
        val data = JSONObject().put("email", form.email.trim())
        if (page != Page.Forgot) data.put("password", form.password)
        val path = when (page) {
            Page.Login -> "login"
            Page.Register, Page.Verify -> {
                data.put("firstName", form.name.trim()).put("lastName", form.surname.trim())
                "register"
            }
            Page.Forgot -> "forgot"
            Page.Reset -> "reset"
            else -> error("Invalid authentication screen")
        }
        if (page == Page.Verify || page == Page.Reset)
            data.put("challenge", challenge).put("code", form.code.trim())
        val raw = request("auth/$path", data)
        if (page == Page.Reset) { require(raw.trim() == "true"); return null }
        val result = JSONObject(raw)
        if (result.has("challenge")) return result.getString("challenge").also { require(it.isNotBlank()) }
        if (result.optString("code") == "REGISTER_PENDING") {
            PlatformGate.state.value = Gate("pending", "", 0)
            throw ApiFailure(403, "ACCOUNT_PENDING")
        }
        if (page == Page.Forgot || !hasSession()) throw IOException()
        return null
    }

    /** Passkeys: the server's WebAuthn options, then the phone's signed answer. */
    internal fun passkeyOptions(login: Boolean): Pair<String, JSONObject> {
        val body = JSONObject(request("auth/passkey/${if (login) "login" else "register"}/options", JSONObject()))
        return body.getString("challengeId") to body.getJSONObject("publicKey")
    }
    internal fun passkeySignIn(challengeId: String, answer: JSONObject) {
        request("auth/passkey/login/verify", answer.put("challengeId", challengeId), expected = 200)
        if (!hasSession()) throw IOException()
    }
    internal fun passkeySave(challengeId: String, answer: JSONObject) {
        request("auth/passkey/register/verify", answer.put("challengeId", challengeId).put("label", "Bliss on ${android.os.Build.MODEL}".take(60)), expected = 201)
    }

    internal fun passkeys(): List<PasskeyInfo> = JSONArray(request("auth/passkey/list")).rows {
        PasskeyInfo(it.getString("id"), it.optString("label"), it.optLong("created"), it.optLong("lastUsed"))
    }
    internal fun removePasskey(id: String) {
        // Credential ids are base64url, so they stay one path segment.
        require(id.matches(Regex("[A-Za-z0-9_=-]{1,1024}")))
        request("auth/passkey/$id", null, "DELETE")
    }

    /** Settings › Account: email verification and the saved ways back into the account. */
    internal fun security(): AccountSecurity {
        val json = JSONObject(request("security"))
        // Older servers don't report recoveryCode / recoveryKey: don't remind about what we can't see.
        return AccountSecurity(json.optBoolean("verified"), json.optBoolean("mail"),
            json.optBoolean("recoveryCode", true), json.optBoolean("recoveryKey", true))
    }
    /** A new one-time recovery code (replaces any older one); 403 PASSWORD_REQUIRED on a wrong password. */
    internal fun newRecoveryCode(password: String): String =
        JSONObject(request("security/recovery", JSONObject().put("password", password))).getString("code")
    /** Without a challenge the server emails a code and answers { challenge }; with one it checks the code. */
    internal fun verifyEmail(challenge: String, code: String): String? {
        val raw = request("security/verify", JSONObject().put("challenge", challenge).put("code", code))
        if (challenge.isEmpty()) return JSONObject(raw).getString("challenge").also { require(it.isNotBlank()) }
        return null
    }

    /** Encryption recovery key: null when the account has none. */
    internal fun recoveryStatus(): Long? = try { JSONObject(request("e2ee/recovery")).optLong("created") }
        catch (e: ApiFailure) { if (e.status == 404) null else throw e }
    internal fun saveRecovery(made: NewRecovery) {
        request("e2ee/recovery", JSONObject().put("enc", made.enc).put("sig", made.sig).put("sealed", made.sealed), "PUT", expected = 201)
    }
    internal fun removeRecovery() { request("e2ee/recovery", null, "DELETE") }

    /** The server's preview of a plain (not end-to-end encrypted) text message's first link; null when there is none. */
    internal fun linkPreview(chat: String, message: String): LinkPreview? {
        require(chat.matches(Regex("[a-zA-Z0-9_-]+")) && message.matches(Regex("[0-9]+")))
        val raw = request("chats/$chat/messages/$message/link-preview", timeoutSeconds = 12)
        if (raw.isBlank()) return null
        return linkPreviewFrom(JSONObject(raw))
    }

    /** The owner approves or declines an account request from the Bliss chat. */
    internal fun decideRequest(user: String, approve: Boolean) {
        require(user.matches(Regex("[A-Za-z0-9_-]{1,80}")))
        request("platform/requests/$user", JSONObject().put("approve", approve))
    }

    fun chats() = chatsFrom(request("chats"))
    internal fun alertChats() = chatsFrom(request("chats", timeoutSeconds = 6))
    fun history(chat: Chat, before: String? = null, decrypt: ((JSONObject) -> Content)? = null): List<Entry> {
        require(chat.id.isNotBlank() && chat.id.none { it == '/' } && chat.id !in listOf(".", ".."))
        return historyFrom(request("chats/${chat.id}/messages", before = before), decrypt)
    }

    internal fun registerDevice(enc: String, sig: String) = JSONObject(request("devices",
        JSONObject().put("enc", enc).put("sig", sig).put("label", "Bliss Android"))).getString("id")

    internal fun recovery() = JSONObject(request("e2ee/recovery"))

    internal fun directory(owner: String, chat: Chat): Directory {
        require(chat.id.matches(Regex("[a-zA-Z0-9_-]+")))
        return Directory(owner, chat, JSONObject(request("chats/${chat.id}/devices")))
    }

    internal fun contact(chat: Chat, user: String?): ContactDetails {
        require(!chat.self && if (chat.group) !user.isNullOrBlank() else user == null)
        val details = contactFrom(JSONObject(request("chats/${chat.id}/profile", user = user)))
        require(user == null || details.id == user)
        return details
    }

    internal fun messageInfo(chat: Chat, row: Entry): MessageDetails {
        require(row.own && !row.deleted && !row.system && row.id.toLong() > 0)
        return detailsFrom(JSONObject(request("chats/${chat.id}/messages/${row.id}/info")))
    }

    internal fun chatPreference(chat: Chat, key: String, value: Any): Chat {
        require(when (key) {
            "pinned", "archived", "unread" -> value is Boolean
            "mute" -> value is Long && value in -1L..31622400L
            else -> false
        })
        val result = JSONObject(request("chats/${chat.id}/prefs", JSONObject().put(key, value), "PUT"))
        return chat.copy(pinned = result.getBoolean("pinned"), archived = result.getBoolean("archived"),
            marked = result.getBoolean("markedUnread"), mutedUntil = result.getLong("mutedUntil"))
    }

    private fun activityPath(chat: Chat): String {
        require(!chat.group && !chat.self && !chat.blocked && chat.id.matches(Regex("[a-zA-Z0-9_-]+")))
        return "chats/${chat.id}"
    }

    internal fun connected(chat: Chat): Boolean? =
        JSONObject(request(activityPath(chat) + "/presence")).opt("connected") as? Boolean

    /** What the other person is doing: "" (nothing), "typing" or "recording" a voice note. */
    internal fun typing(chat: Chat): String {
        val json = JSONObject(request(activityPath(chat) + "/typing"))
        if (!json.optBoolean("typing")) return ""
        return if (json.optString("activity") == "recording") "recording" else "typing"
    }

    internal fun setTyping(chat: Chat, active: Boolean, recording: Boolean = false) {
        // Plain typing sends only { typing }, which older servers also accept.
        val body = JSONObject().put("typing", active)
        if (active && recording) body.put("activity", "recording")
        request(activityPath(chat) + "/typing", body, "PUT")
    }

    internal fun timer(chat: Chat, seconds: Long) {
        require(seconds in timers)
        request("chats/${chat.id}/disappearing", JSONObject().put("seconds", seconds), "PUT")
    }

    internal fun reminders() = JSONArray(request("reminders")).rows {
        Reminder(it.getString("chatId"), it.getString("messageId"), it.getLong("due"))
    }

    internal fun remind(item: Reminder, due: Long) {
        require(item.message.toLong() > 0 && item.chat.matches(Regex("[a-zA-Z0-9_-]+")))
        request("chats/${item.chat}/messages/${item.message}/reminder",
            JSONObject().put("due", due).put("previousDue", item.due), if (due == 0L) "DELETE" else "PUT")
    }

    internal fun capability(feature: String): Boolean {
        require(feature == "scheduled" || feature == "outbox")
        val result = JSONObject(request("$feature/capability"))
        return result.optBoolean("enabled") && (feature != "outbox" || result.optInt("version") == 1)
    }

    internal fun scheduled(chat: Chat) = JSONArray(request("chats/${chat.id}/scheduled")).rows {
        Scheduled(it.getString("id"), it.getLong("due"), it.getLong("revision"), it.getString("state"),
            it.optJSONObject("e2ee"), reason = it.optString("reason"))
    }

    /** Everything to be sent later, in every chat. */
    internal fun waiting() = JSONArray(request("scheduled")).rows {
        Scheduled(it.getString("id"), it.getLong("due"), it.getLong("revision"), it.getString("state"),
            it.optJSONObject("e2ee"), chat = it.getString("chatId"), reason = it.optString("reason"))
    }

    /** [name] goes into the message everybody sees about it. */
    internal fun shareStyle(chat: Chat, style: Int, name: String?): Long {
        require(style in 0..9999)
        fun put(body: JSONObject) = JSONObject(request("chats/${chat.id}/style", body, "PUT")).getLong("rev")
        val plain = JSONObject().put("style", style)
        if (name == null) return put(plain)
        // A server from before the names refuses them.
        return try { put(JSONObject().put("style", style).put("name", name)) }
        catch (e: ApiFailure) { if (e.status == 400) put(plain) else throw e }
    }

    /** [message] is an event in this chat; "0" takes the countdown away. */
    internal fun countdown(chat: Chat, message: String, who: Int) {
        require(message.all(Char::isDigit) && who in 0..99)
        request("chats/${chat.id}/countdown", JSONObject().put("message", message).put("who", who), "PUT")
    }

    internal fun schedule(chat: Chat, id: String, due: Long, revision: Long, envelope: JSONObject?) {
        require(!chat.group && !chat.self && java.util.UUID.fromString(id).toString() == id)
        val path = "chats/${chat.id}/scheduled"
        val body = JSONObject().put("due", due).put("revision", revision).put("e2ee", envelope)
        if (revision == 0L) request(path, body.put("id", id))
        else request("$path/$id", body, if (envelope == null) "DELETE" else "PUT")
    }

    internal fun submit(owner: String, item: PendingText, method: String): String {
        require(method in setOf("GET", "POST", "DELETE"))
        val path = "outbox/$owner/${item.chat}/${item.id}"
        val body = if (method == "POST") JSONObject().put("e2ee", item.envelope).put("replyId", item.reply) else null
        val result = JSONObject(request(path, body, method)).getString("state")
        require(result == "sent" || result == "cancelled")
        return result
    }

    internal fun groupPhoto(chat: Chat, bytes: ByteArray): String {
        require(chat.group)
        val body = JSONObject().put("photo", java.util.Base64.getEncoder().encodeToString(bytes))
        return JSONObject(request("groups/${chat.id}/photo", body, "PUT")).getString("avatar")
    }

    internal fun reports(chat: Chat): List<Report> {
        require(chat.group)
        return JSONArray(request("groups/${chat.id}/reports")).rows {
            Report(it.getString("id"), it.getString("author"), it.getString("reason"), it.getString("text"), it.optLong("created"))
        }
    }

    internal fun moderate(chat: Chat, id: String, remove: Boolean) {
        require(chat.group && id.matches(Regex("[a-f0-9]{16}")))
        request("groups/${chat.id}/reports/$id", JSONObject().put("action", if (remove) "remove" else "dismiss"))
    }

    internal fun members(chat: Chat): List<Member> {
        require(chat.group && chat.id.matches(Regex("group-[a-zA-Z0-9_-]+")))
        return JSONArray(request("groups/${chat.id}")).rows {
            Member(it.getString("id"), it.getString("name"), it.getBoolean("admin"),
                it.getBoolean("self"), it.optString("avatar"))
        }
    }

    internal fun group(chat: Chat?, action: String, name: String, emails: List<String>, target: String): String {
        require(if (chat == null) action == "create" else chat.group &&
            chat.id.matches(Regex("group-[a-zA-Z0-9_-]+")) &&
            action in listOf("add", "rename", "remove", "promote", "demote", "leave"))
        val body = JSONObject().put("action", action)
        if (action == "create" || action == "rename") {
            require(validGroupName(name))
            body.put("name", name.trim())
        }
        if (action == "create" || action == "add") {
            require(emails.size in 1..99)
            body.put("emails", JSONArray(emails))
        }
        if (action in listOf("remove", "promote", "demote")) {
            require(target.isNotBlank())
            body.put("target", target)
        }
        val result = if (chat == null) request("groups", body) else request("groups/${chat.id}", body, "PATCH")
        return JSONObject(result).getString("id").also { require(chat == null || chat.id == it) }
    }

    internal fun startChat(email: String?): Chat {
        val response = if (email == null) request("chats/self", JSONObject())
            else request("chats", JSONObject().put("email", email.trim()))
        val id = JSONObject(response).getString("id")
        return chats().single { it.id == id && !it.group && it.self == (email == null) }
    }

    internal fun send(chat: Chat, envelope: JSONObject, reply: String?, blob: String? = null, info: MediaInfo? = null,
                      /** Have the server refuse it (DEVICES_CHANGED) unless it is for every device of now. */ allDevices: Boolean = false,
                      /** Sending again with the same one never makes a second message. */ once: String? = null): String {
        val body = JSONObject().put("e2ee", envelope)
        if (allDevices) body.put("allDevices", true)
        if (once != null) body.put("clientId", once)
        require(info == null || blob != null)
        require(info?.once != true || !chat.self && !chat.group)
        if (blob != null) body.put("media", JSONObject().put("file", blob).apply {
            if (info?.once == true) put("viewOnce", true)
            info?.kind?.let { put("kind", it) }
        })
        if (reply != null) body.put("replyId", reply)
        if (body.toString().toByteArray().size > 65536) throw MessagingError("Message too large.")
        return JSONObject(request("chats/${chat.id}/messages", body)).getString("id")
    }

    internal fun calls() = JSONArray(request("call-history")).rows {
        RecentCall(it.getString("id"), it.getString("chat"), it.getString("name"),
            it.getString("mode") == "video", it.getLong("started"), it.getString("outcome"), it.getBoolean("outgoing"))
    }

    internal fun reactionSticker(key: String): ByteArray {
        require(key.matches(Regex("[0-9a-f]{20}")))
        val url = origin.newBuilder().addPathSegments("api/reaction-stickers").addPathSegment(key).build()
        return binary(url, null, 1 shl 20)
    }

    internal fun stickers(): List<String> {
        val ids = JSONArray(request("stickers"))
        return List(ids.length()) { ids.getString(it) }.filter { it.matches(Regex("[a-f0-9]{32}")) }
    }

    /** Saves a PNG or animated WebP (64–512 px a side) to your sticker library and returns its id; the same picture returns the existing id. */
    internal fun addSticker(png: ByteArray): String {
        require(png.size in 1..(1 shl 20))
        val url = origin.newBuilder().addPathSegments("api/stickers").build()
        return JSONObject(String(binary(url, png, 4096))).getString("id").also { require(it.matches(Regex("[a-f0-9]{32}"))) }
    }

    /** Puts a saved sticker first, on all your devices. */
    internal fun stickerToTop(id: String) {
        require(id.matches(Regex("[a-f0-9]{32}")))
        request("stickers/$id/top", method = "POST")
    }

    internal fun removeSticker(id: String) {
        require(id.matches(Regex("[a-f0-9]{32}")))
        request("stickers/$id", method = "DELETE")
    }

    internal fun gifs(term: String): List<GifChoice> {
        if (term.toByteArray().size > 100) throw MessagingError("Shorten the search to 100 bytes.")
        val url = origin.newBuilder().addPathSegments("api/gifs/search").addQueryParameter("q", term).build()
        return JSONObject(String(binary(url, null, 1 shl 20))).getJSONArray("items").rows {
            GifChoice(it.getString("id"), it.getString("title"), it.getString("preview"))
        }
    }

    internal fun gifPreview(path: String): ByteArray {
        require(path.startsWith("/gifs/preview?"))
        val url = origin.newBuilder().addPathSegments("api/gifs/preview")
            .encodedQuery(path.substringAfter('?')).build()
        return binary(url, null, 3 shl 20)
    }

    internal fun libraryFile(id: String, gif: Boolean): ByteArray {
        require(id.matches(if (gif) Regex("[A-Za-z0-9_-]{1,64}") else Regex("[a-f0-9]{32}")))
        val url = origin.newBuilder().addPathSegment("api")
        if (gif) url.addPathSegments("gifs/file").addQueryParameter("id", id)
        else url.addPathSegment("stickers").addPathSegment(id)
        return binary(url.build(), null, if (gif) 8 shl 20 else 1 shl 20)
    }

    internal fun consume(chat: Chat, entry: Entry): ByteArray {
        val info = checkNotNull(entry.once)
        require(info.once && !chat.self && !chat.group && !entry.own && !entry.deleted && entry.id.toLong() > 0)
        require(entry.expires == 0L || entry.expires > System.currentTimeMillis() / 1000)
        return info.open(transfer(chat, "messages/${entry.id}/view", byteArrayOf(), info.cipherSize))
    }

    internal fun star(chat: Chat, id: String, enabled: Boolean) {
        require(id.toLong() > 0)
        request("chats/${chat.id}/messages/$id/flags", JSONObject().put("bookmarked", enabled), "PUT")
    }

    private fun messagePath(chat: Chat, id: String): String {
        require(id.toLong() > 0)
        return "chats/${chat.id}/messages/$id"
    }

    internal fun edit(chat: Chat, id: String, envelope: JSONObject) {
        request(messagePath(chat, id), JSONObject().put("e2ee", envelope), "PATCH")
    }

    internal fun pin(chat: Chat, id: String, enabled: Boolean) {
        request(messagePath(chat, id) + "/flags", JSONObject().put("pinned", enabled), "PUT")
    }

    internal fun report(chat: Chat, id: String, reason: String, text: String) {
        require(!chat.self && reason in reportReasons && text.isNotBlank())
        request(messagePath(chat, id) + "/report", JSONObject().put("reason", reason).put("text", text))
    }

    internal fun block(chat: Chat, enabled: Boolean) {
        require(!chat.self && !chat.group)
        if (enabled) request("chats/${chat.id}/block", JSONObject())
        else request("chats/${chat.id}/block", method = "DELETE")
    }

    internal fun stars() = JSONArray(request("starred"))
    internal fun devices() = JSONArray(request("devices")).rows {
        LinkedDevice(it.getString("id"), it.getString("label"), it.getLong("lastSeen"), it.getBoolean("recovery"))
    }

    internal fun revoke(id: String) {
        require(id.matches(Regex("[a-f0-9]{24}")))
        request("devices/$id", method = "DELETE")
    }

    internal fun privacy() = JSONObject(request("privacy"))
    internal fun receipts() = JSONObject(request("privacy/read-receipts")).getBoolean("enabled")
    internal fun preference(field: String, on: Boolean) {
        val body = JSONObject()
        when (field) {
            "enabled", "showPresence" -> body.put(field, on)
            "photoVisibility", "infoVisibility" -> body.put(field, if (on) "chats" else "nobody")
            else -> error("Unknown preference")
        }
        request(if (field == "enabled") "privacy/read-receipts" else "privacy", body, "PUT")
    }

    internal fun push() = JSONObject(request("android/push"))
    internal fun register(token: String, binding: String, refresh: Boolean) {
        request("android/push", JSONObject().put("binding", binding).put("token", token).put("refresh", refresh), "PUT")
    }
    internal fun unregister() { request("android/push", method = "DELETE") }

    internal fun incomingAlert(): CallInfo? {
        val uid = JSONObject(request("auth/get-session", timeoutSeconds = 3)).getString("id")
        return ringing().incomingFor(uid)
    }

    internal fun ringing() = JSONArray(request("calls", timeoutSeconds = 3)).rows { CallInfo.parse(it) }
    internal fun dial(chat: Chat, video: Boolean): CallInfo {
        require(!chat.group && !chat.self && !chat.blocked && chat.id.matches(Regex("[a-zA-Z0-9_-]+")))
        return CallInfo.parse(JSONObject(request("chats/${chat.id}/calls",
            JSONObject().put("mode", if (video) "video" else "audio"))))
    }
    internal fun call(call: CallInfo) = JSONObject(request("calls/${call.id}", timeoutSeconds = 3))
    internal fun iceServers() = JSONArray(request("ice-servers"))
    internal fun signal(call: CallInfo, kind: String, data: JSONObject? = null): CallInfo =
        CallInfo.parse(JSONObject(request("calls/${call.id}/signals", JSONObject().put("kind", kind).put("data", data))))

    // Freeze the current session for call signaling. Late responses cannot change a new login.
    internal fun snapshot(ticket: TransferTicket? = null): BlissApi {
        val cookie = jar.loadForRequest(origin).single().toString()
        return BlissApi(origin, SessionJar(origin, object : SessionStore {
            override fun read() = cookie
            override fun write(value: String) = Unit
            override fun clear() = Unit
        }), client, near.way).also { it.readTicket = ticket }
    }

    private var readTicket: TransferTicket? = null

    internal fun sessionTag() = (origin.toString() + jar.loadForRequest(origin).single().value).digest()

    internal fun profile(edit: Profile? = null): Profile {
        val body = edit?.body()
        val raw = JSONObject(request("profile", body, "PUT"))
        return Profile(raw.getString("name"), raw.getString("email"), raw.optString("about"),
            raw.optString("phone"), raw.optString("location"), raw.optString("avatar"))
    }

    // Avatars are served by the chosen server. A delayed image response cannot change the session.
    private val photos by lazy { client.newBuilder().cookieJar(CookieJar.NO_COOKIES).build() }
    internal fun avatar(path: String): ByteArray {
        require(path.matches(Regex("/(profile/photos|group-photos)/[a-f0-9]{64}")))
        val cookie = jar.loadForRequest(origin).single()
        val call = Request.Builder().url(origin.newBuilder().addPathSegments("api$path").build())
            .header("Cookie", "${cookie.name}=${cookie.value}").build()
        photos.newCall(call).execute().use { response ->
            val body = checkNotNull(response.body)
            require(response.isSuccessful && !body.source().request(256 * 1024L + 1))
            return body.bytes()
        }
    }

    internal fun delete(chat: Chat, ids: List<String>, scope: String) {
        require(ids.size in 1..500 && ids.all { it.toLong() > 0 })
        val body = JSONObject().put("scope", scope)
        when (scope) {
            "clear" -> body.put("through", ids.single())
            "me", "everyone" -> body.put("ids", JSONArray(ids))
            else -> error("Invalid deletion scope")
        }
        request("chats/${chat.id}/delete-messages", body)
    }

    /** Tells senders their messages reached this phone (their second, grey tick), like WhatsApp. */
    internal fun deliver(chats: List<Chat>) = confirm(chats.mapNotNull { c -> c.pendingDelivery?.let { c.id to it } })

    /** Tells the server that messages up to these reached the phone: (chat, newest message). */
    internal fun confirm(newest: List<Pair<String, String>>) {
        val receipts = org.json.JSONArray()
        newest.take(200).forEach { (chat, id) ->
            receipts.put(JSONObject().put("chatId", chat).put("messageId", id))
        }
        if (receipts.length() > 0) request("receipts/delivery", JSONObject().put("receipts", receipts), "PUT")
    }

    internal fun receipt(chat: Chat, id: String) {
        require(id.toLong() > 0)
        request("chats/${chat.id}/receipt", JSONObject().put("messageId", id).put("read", true), "PUT")
    }

    private val transfers by lazy {
        // Files always take the normal way.
        client.newBuilder().callTimeout(180, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS).apply { interceptors().removeAll { it is NearRoute } }.build()
    }

    internal var control: TransferControl? = null
    internal var progress: ((String, Int) -> Unit)? = null

    private fun <T> controlled(work: (TransferTicket?) -> T): T {
        val controller = control ?: return work(null)
        return controller.run(work)
    }

    private fun transfer(chat: Chat, path: String, bytes: ByteArray?, limit: Int, ticket: TransferTicket? = null,
                         report: ((String, Int) -> Unit)? = progress): ByteArray {
        require(chat.id.matches(Regex("[a-zA-Z0-9_-]+")))
        val url = origin.newBuilder().addPathSegments("api/chats").addPathSegment(chat.id).addPathSegments(path).build()
        try {
            return binary(url, bytes, limit, report, ticket = ticket)
        } finally {
            report?.invoke("", 0)
        }
    }

    private fun binary(url: HttpUrl, bytes: ByteArray?, limit: Int,
                       report: ((String, Int) -> Unit)? = null, expected: Int? = null, ticket: TransferTicket? = null): ByteArray {
        val request = Request.Builder().url(url)
        if (bytes != null) request.post(object : okhttp3.RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = bytes.size.toLong()
            override fun writeTo(sink: okio.BufferedSink) {
                var sent = 0
                while (sent < bytes.size) {
                    val n = minOf(65536, bytes.size - sent)
                    sink.write(bytes, sent, n)
                    sent += n
                    report?.invoke("Uploading", sent * 100 / bytes.size)
                }
            }
        })
        transfers.newCall(request.build()).also { ticket?.bind(it) }.execute().use { response ->
            if (response.code == 401) jar.clear()
            if (!response.isSuccessful) throw ApiFailure(response.code, "MEDIA_FAILED")
            val body = response.body ?: throw IOException()
            if (expected != null && response.code != expected) throw IOException("Unexpected media response")
            if (body.contentLength() > limit) throw IOException()
            if (report != null && bytes == null) {
                // Encrypted media has an exact authenticated length, including chunk tags.
                val result = ByteArray(limit)
                val input = body.byteStream()
                var read = 0
                while (read < limit) {
                    val n = input.read(result, read, minOf(65536, limit - read))
                    if (n <= 0) throw IOException()
                    read += n
                    report("Downloading", read * 100 / limit)
                }
                if (input.read() != -1) throw IOException()
                return result
            }
            if (body.source().request(limit.toLong() + 1)) throw IOException()
            return body.bytes()
        }
    }

    internal fun statuses() = JSONArray(request("updates", expected = 200)).rows(::statusRow)

    /** Tells the server this update was opened. With read receipts off, the server keeps nothing. */
    internal fun viewedStatus(author: String, created: Long) {
        request("updates/views", JSONObject().put("author", author).put("created", created), expected = 200)
    }

    internal fun statusViews(): StatusViews = statusViews(JSONObject(request("updates/views", expected = 200)))

    internal fun publishStatus(body: JSONObject) {
        request("updates", body, expected = 201)
    }

    internal fun deleteStatus() {
        request("updates", method = "DELETE", expected = 200)
    }

    internal fun uploadStatus(bytes: ByteArray, report: (String, Int) -> Unit): String {
        require(bytes.size in 17..(MEDIA_LIMIT + 16))
        val url = origin.newBuilder().addPathSegments("api/updates/blob").build()
        val response = binary(url, bytes, 4096, report, expected = 201)
        return JSONObject(String(response)).getString("id").also { require(statusId.matches(it)) }
    }

    internal fun statusBytes(id: String, file: MediaInfo, report: (String, Int) -> Unit): ByteArray =
        file.open(statusCipher(id, file, report))

    internal fun statusCipher(id: String, file: MediaInfo, report: (String, Int) -> Unit): ByteArray {
        require(statusId.matches(id) && (file.video || file.image))
        val url = origin.newBuilder().addPathSegments("api/updates/media").addPathSegment(id).build()
        return binary(url, null, file.cipherSize, report, expected = 200)
    }

    /** With its own [ticket] an upload runs beside the main transfer, without touching its slot or progress. */
    internal fun upload(chat: Chat, bytes: ByteArray, ticket: TransferTicket? = null,
                        report: ((String, Int) -> Unit)? = null): String {
        require(bytes.size in 17..(MEDIA_LIMIT + 16))
        val response = if (ticket != null) transfer(chat, "blobs", bytes, 4096, ticket, report)
            else controlled { transfer(chat, "blobs", bytes, 4096, it) }
        val id = JSONObject(String(response)).getString("id")
        require(id.matches(Regex("[a-f0-9]{32}")))
        return id
    }

    internal fun backupBytes(chat: Chat, entry: Entry): ByteArray {
        require(entry.id.toLong() > 0 && !entry.viewOnce && entry.once == null && !entry.deleted)
        val legacy = entry.legacy
        return if (legacy != null && !entry.encrypted) {
            transfer(chat, "messages/${entry.id}/attachment", null, legacy.size)
        } else download(chat, entry.id, checkNotNull(entry.media))
    }

    // Only ordinary encrypted attachments can resume. Keep ciphertext in memory
    // and authenticate the entire result before exposing any plaintext.
    private fun attachmentBytes(url: HttpUrl, size: Int, ticket: TransferTicket?): ByteArray {
        val buffer = ByteArray(size)
        var offset = 0
        var validator: String? = null
        repeat(2) { attempt ->
            val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
            if (attempt > 0) {
                request.header("Range", "bytes=$offset-").header("If-Range", checkNotNull(validator))
                progress?.invoke("Resuming", offset * 100 / size)
            }
            transfers.newCall(request.build()).also { ticket?.bind(it) }.execute().use { response ->
                if (response.code == 401) jar.clear()
                if (!response.isSuccessful) throw ApiFailure(response.code, "MEDIA_FAILED")
                val tag = response.header("ETag")
                when {
                    response.code == 200 -> {
                        offset = 0
                        validator = tag?.takeIf { it.startsWith('"') && it.endsWith('"') && it.length > 2 }
                    }
                    response.code == 206 && attempt > 0 && tag == validator &&
                        response.header("Content-Range") == "bytes $offset-${size - 1}/$size" -> Unit
                    else -> throw IOException("Unexpected attachment range")
                }
                val body = response.body ?: throw IOException()
                if (body.contentLength() != -1L && body.contentLength() != (size - offset).toLong())
                    throw IOException("Unexpected attachment size")
                val input = body.byteStream()
                while (offset < size) {
                    val count = try {
                        input.read(buffer, offset, minOf(65536, size - offset)).also {
                            if (it <= 0) throw IOException("Truncated attachment")
                        }
                    } catch (e: IOException) {
                        if (attempt == 0 && offset > 0 && validator != null && e !is javax.net.ssl.SSLException)
                            return@use
                        throw e
                    }
                    offset += count
                    progress?.invoke("Downloading", offset * 100 / size)
                }
                if (input.read() != -1) throw IOException("Oversized attachment")
                return buffer
            }
        }
        throw IOException("Interrupted attachment")
    }

    internal fun download(chat: Chat, id: String, media: MediaInfo, verified: (ByteArray) -> Unit = {}): ByteArray {
        require(id.toLong() > 0 && !media.once && chat.id.matches(Regex("[a-zA-Z0-9_-]+")))
        val url = origin.newBuilder().addPathSegments("api/chats").addPathSegment(chat.id)
            .addPathSegments("messages/$id/media").build()
        val bytes = try { controlled { attachmentBytes(url, media.cipherSize, it) } } finally { progress?.invoke("", 0) }
        return try { media.open(bytes).also { verified(bytes) } }
        catch (_: Exception) { throw MessagingError("Could not verify this attachment. Nothing was saved.") }
    }

    internal fun react(chat: Chat, id: String, emoji: String) {
        require(id.toLong() > 0)
        request("chats/${chat.id}/messages/$id/reaction", JSONObject().put("emoji", emoji), "PUT")
    }

    /** N58: wipe this account on the server (keeps the sign-in). 403 WRONG_PASSWORD, 400 without the confirmation, 429. */
    internal fun resetAccount(password: String) {
        request("account/reset", JSONObject().put("password", password).put("confirm", "RESET"))
    }

    // Never allow a stream to mutate a later login's cookie jar.
    // Every event is kept and in order: a message is shown from here, so none may be folded into the next.
    internal fun changes(): Flow<Live> = callbackFlow {
        val cookie = jar.loadForRequest(origin).singleOrNull() ?: run { trySend(Live.Change); close(); return@callbackFlow }
        val stream = client.newBuilder().cookieJar(CookieJar.NO_COOKIES)
            .readTimeout(50, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()
        val call = stream.newCall(Request.Builder().url(origin.newBuilder().addPathSegments("api/events").addQueryParameter("v", "2").addQueryParameter("ticks", "1").build())
            .header("Cookie", "${cookie.name}=${cookie.value}").header("Accept", "text/event-stream").build())
        val before = near.using
        var heard = false
        // A shorter way was found meanwhile: end this one, and the next connection takes it.
        val move = { if (before == null) call.cancel() }
        near.onUse = move
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { close() }
            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        if (!it.isSuccessful) { trySend(Live.Change); return }
                        val source = it.body?.source() ?: return
                        var name = ""
                        while (!call.isCanceled() && !source.exhausted()) {
                            val line = source.readUtf8LineStrict(262144)
                            heard = true
                            if (line.startsWith("event:")) name = line.removePrefix("event:").trim()
                            else if (line.startsWith("data:") && name.isNotEmpty()) {
                                trySend(liveFrom(name, line.removePrefix("data:").trim()))
                                name = ""
                            }
                        }
                    }
                } catch (_: IOException) {
                    // The foreground collector reconnects with backoff.
                } finally {
                    // The server speaks first. Silence means the forwarder holds live events back.
                    if (!heard && before != null && !call.isCanceled()) { near.leave(); near.way.forget() }
                    close()
                }
            }
        })
        awaitClose { if (near.onUse === move) near.onUse = null; call.cancel() }
    }.buffer(kotlinx.coroutines.channels.Channel.UNLIMITED).flowOn(Dispatchers.IO)
}

/** What the server says while Bliss is open. */
internal sealed interface Live {
    /** Something is different: ask for it. */
    data object Change : Live
    /** The account was reset. */
    data object Reset : Live
    /** A message, new or changed, as the chat's history would give it. Still encrypted. */
    class Message(val chat: String, val op: String, val row: JSONObject) : Live
    /** How far one's own messages in a chat got: everyone has those up to [delivered], and read those up to [read]. */
    data class Receipt(val chat: String, val delivered: Long, val read: Long) : Live
}

internal fun liveFrom(name: String, data: String): Live = when (name) {
    "reset" -> Live.Reset
    "message" -> runCatching { JSONObject(data).let { Live.Message(it.getString("chat"), it.getString("op"), it.getJSONObject("message")) } }.getOrDefault(Live.Change)
    "receipt" -> runCatching { JSONObject(data).let { Live.Receipt(it.getString("chat"), it.getString("delivered").toLong(), it.getString("read").toLong()) } }.getOrDefault(Live.Change)
    else -> Live.Change
}

/** The chat and number of a new message from someone else: what this phone confirms as delivered. */
internal fun Live.Message.toConfirm(): Pair<String, String>? {
    if (op != "new" || row.optBoolean("isOwn") || !row.isNull("system")) return null
    return row.optString("id").takeIf { (it.toLongOrNull() ?: 0L) > 0 }?.let { chat to it }
}

/** A new message from someone else that this phone can show as it is; null when the chat has to be asked for. */
internal fun Live.Message.opened(decrypt: (JSONObject) -> Content): Entry? {
    if (op != "new" || row.optBoolean("isOwn") || !row.isNull("system")) return null
    return runCatching { historyFrom(org.json.JSONArray().put(row).toString(), decrypt).single() }.getOrNull()
        ?.takeIf { (it.readable || it.once != null) && it.id.toLongOrNull() != null }
}
