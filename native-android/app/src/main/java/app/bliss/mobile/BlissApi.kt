package app.bliss.mobile

import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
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
                val self: Boolean = false, val group: Boolean = false, val blocked: Boolean = false)
data class Entry(val id: String, val text: String, val own: Boolean, val timestamp: Long, val system: Boolean,
                 val status: String = "", val deleted: Boolean = false, val expires: Long = 0,
                 val reactions: List<Reaction> = emptyList(), val reply: String? = null,
                 val author: String = "")
data class Reaction(val emoji: String, val count: Int, val mine: Boolean)
data class Account(val id: String, val name: String)
data class Form(val email: String, val password: String, val name: String, val code: String)
class ApiFailure(val status: Int, val reason: String) : IOException()

internal fun <T> JSONArray.rows(map: (JSONObject) -> T) = List(length()) { map(getJSONObject(it)) }

internal fun chatsFrom(json: String) = JSONArray(json).rows {
    val preview = if (!it.isNull("lastE2ee")) "Encrypted message" else it.optString("lastMessage")
    Chat(it.getString("id"), if (it.optBoolean("self")) "Message yourself" else it.getString("name"),
        preview, it.optLong("timestamp"), it.optInt("unreadCount"), it.optBoolean("pinned"),
        it.optBoolean("archived"), it.optBoolean("markedUnread"), it.optBoolean("self"),
        it.optBoolean("group"), it.optBoolean("blocked"))
}

internal fun historyFrom(json: String, decrypt: ((JSONObject) -> String)? = null) = JSONArray(json).rows {
    val text = when {
        it.optBoolean("deleted") -> "Message deleted"
        !it.isNull("e2ee") -> runCatching {
            decrypt?.invoke(it) ?: "Encrypted message · Open on a linked device"
        }.getOrDefault("Unable to verify encrypted message")
        !it.isNull("attachment") -> "Attachment"
        !it.isNull("card") -> "Shared card"
        else -> it.optString("text")
    }
    val reactions = it.optJSONArray("reactions")?.rows { r ->
        Reaction(r.getString("emoji"), r.getInt("count"), r.optBoolean("mine"))
    }.orEmpty()
    Entry(it.getString("id"), text, it.optBoolean("isOwn"), it.getLong("timestamp"), !it.isNull("system"),
        it.optString("status"), it.optBoolean("deleted"), it.optLong("expiresAt"), reactions,
        it.optJSONObject("replyTo")?.optString("id"), it.optString("author"))
}

// All calls are serialized on the repository's IO dispatcher. Never follow a
// redirect with a password, recovery code or session, even to another HTTPS host.
class BlissApi(val origin: HttpUrl, private val jar: SessionJar,
               transport: OkHttpClient = OkHttpClient()) {
    private val client = transport.newBuilder().cookieJar(jar)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(25, TimeUnit.SECONDS).build()

    private fun request(path: String, data: JSONObject? = null, method: String = "POST"): String {
        val url = origin.newBuilder().addPathSegment("api")
        path.split('/').forEach { url.addPathSegment(it) }
        val request = Request.Builder().url(url.build()).header("Accept", "application/json")
        if (data != null) request.method(method, data.toString().toRequestBody("application/json".toMediaType()))
        client.newCall(request.build()).execute().use { response ->
            if (response.code == 401) jar.clear()
            val body = response.body ?: throw IOException()
            if (body.source().request(8L * 1024 * 1024 + 1)) throw IOException("Response too large")
            val text = body.string()
            if (!response.isSuccessful) throw ApiFailure(response.code,
                runCatching { JSONObject(text).optString("code") }.getOrDefault(""))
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
                data.put("firstName", form.name.trim()).put("lastName", "")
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
        if (page == Page.Forgot || !hasSession()) throw IOException()
        return null
    }

    fun chats() = chatsFrom(request("chats"))
    fun history(chat: Chat, decrypt: ((JSONObject) -> String)? = null): List<Entry> {
        require(chat.id.isNotBlank() && chat.id.none { it == '/' } && chat.id !in listOf(".", ".."))
        return historyFrom(request("chats/${chat.id}/messages"), decrypt)
    }

    internal fun registerDevice(enc: String, sig: String) = JSONObject(request("devices",
        JSONObject().put("enc", enc).put("sig", sig).put("label", "Bliss Android"))).getString("id")

    internal fun recovery() = JSONObject(request("e2ee/recovery"))

    internal fun directory(owner: String, chat: Chat): Directory {
        require(chat.id.matches(Regex("[a-zA-Z0-9_-]+")))
        return Directory(owner, chat, JSONObject(request("chats/${chat.id}/devices")))
    }

    internal fun startChat(email: String?): Chat {
        val response = if (email == null) request("chats/self", JSONObject())
            else request("chats", JSONObject().put("email", email.trim()))
        val id = JSONObject(response).getString("id")
        return chats().single { it.id == id && !it.group && it.self == (email == null) }
    }

    internal fun send(chat: Chat, envelope: JSONObject, reply: String?): String {
        val body = JSONObject().put("e2ee", envelope)
        if (reply != null) body.put("replyId", reply)
        if (body.toString().toByteArray().size > 65536) throw MessagingError("Message too large.")
        return JSONObject(request("chats/${chat.id}/messages", body)).getString("id")
    }

    internal fun react(chat: Chat, id: String, emoji: String) {
        require(id.toLong() > 0)
        request("chats/${chat.id}/messages/$id/reaction", JSONObject().put("emoji", emoji), "PUT")
    }

    // Invalidation only. Never allow a stream to mutate a later login's cookie jar.
    internal fun changes(): Flow<Unit> = callbackFlow {
        val cookie = jar.loadForRequest(origin).singleOrNull() ?: run { trySend(Unit); close(); return@callbackFlow }
        val stream = client.newBuilder().cookieJar(CookieJar.NO_COOKIES)
            .readTimeout(50, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).build()
        val call = stream.newCall(Request.Builder().url(origin.newBuilder().addPathSegments("api/events").build())
            .header("Cookie", "${cookie.name}=${cookie.value}").header("Accept", "text/event-stream").build())
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { close() }
            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        if (!it.isSuccessful) { trySend(Unit); return }
                        val source = it.body?.source() ?: return
                        while (!call.isCanceled() && !source.exhausted()) {
                            if (source.readUtf8LineStrict(65536).startsWith("event:")) trySend(Unit)
                        }
                    }
                } catch (_: IOException) {
                    // The foreground collector reconnects with backoff.
                } finally { close() }
            }
        })
        awaitClose { call.cancel() }
    }.conflate().flowOn(Dispatchers.IO)
}
