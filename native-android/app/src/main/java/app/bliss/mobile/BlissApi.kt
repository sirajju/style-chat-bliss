package app.bliss.mobile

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
                val unread: Int, val pinned: Boolean, val archived: Boolean, val marked: Boolean)
data class Entry(val id: String, val text: String, val own: Boolean, val timestamp: Long, val system: Boolean)
data class Account(val id: String, val name: String)
data class Form(val email: String, val password: String, val name: String, val code: String)
class ApiFailure(val status: Int, val reason: String) : IOException()

private fun <T> JSONArray.rows(map: (JSONObject) -> T) = List(length()) { map(getJSONObject(it)) }

internal fun chatsFrom(json: String) = JSONArray(json).rows {
    val preview = if (!it.isNull("lastE2ee")) "Encrypted message" else it.optString("lastMessage")
    Chat(it.getString("id"), if (it.optBoolean("self")) "Message yourself" else it.getString("name"),
        preview, it.optLong("timestamp"), it.optInt("unreadCount"), it.optBoolean("pinned"),
        it.optBoolean("archived"), it.optBoolean("markedUnread"))
}

internal fun historyFrom(json: String) = JSONArray(json).rows {
    val text = when {
        it.optBoolean("deleted") -> "Message deleted"
        !it.isNull("e2ee") -> "Encrypted message · Open on a linked device"
        !it.isNull("attachment") -> "Attachment"
        !it.isNull("card") -> "Shared card"
        else -> it.optString("text")
    }
    Entry(it.getString("id"), text, it.optBoolean("isOwn"), it.getLong("timestamp"), !it.isNull("system"))
}

// All calls are serialized on the repository's IO dispatcher. Never follow a
// redirect with a password, recovery code or session, even to another HTTPS host.
class BlissApi(val origin: HttpUrl, private val jar: SessionJar,
               transport: OkHttpClient = OkHttpClient()) {
    private val client = transport.newBuilder().cookieJar(jar)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(25, TimeUnit.SECONDS).build()

    private fun request(path: String, data: JSONObject? = null): String {
        val url = origin.newBuilder().addPathSegment("api")
        path.split('/').forEach { url.addPathSegment(it) }
        val request = Request.Builder().url(url.build()).header("Accept", "application/json")
        if (data != null) request.post(data.toString().toRequestBody("application/json".toMediaType()))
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
    fun history(chat: Chat): List<Entry> {
        require(chat.id.isNotBlank() && chat.id.none { it == '/' } && chat.id !in listOf(".", ".."))
        return historyFrom(request("chats/${chat.id}/messages"))
    }
}
