package app.bliss.mobile

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.URI
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

fun serverOrigin(input: String): HttpUrl {
    val raw = input.trim()
    val uri = URI(raw)
    require(uri.scheme.equals("https", true) && uri.rawUserInfo == null &&
        uri.rawPath in listOf("", "/") && uri.rawQuery == null && uri.rawFragment == null)
    return requireNotNull(raw.toHttpUrlOrNull())
}

interface SessionStore {
    fun read(): String?
    fun write(value: String)
    fun clear()
}

// Only one server is active. The exact origin is authenticated together with the cookie.
// N58: each account slot has its own sealed cookie; slot 0 keeps the original file and key.
class KeyStoreSession(context: Context, origin: HttpUrl, slot: Int = 0) :
    SealedFile(context, "session" + slotSpace(slot), "bliss.session.v1" + slotSpace(slot), origin.toString())

open class SealedFile internal constructor(context: Context, name: String, private val alias: String, scope: String) : SessionStore {
    private val file = AtomicFile(context.noBackupFilesDir.resolve("$name.bin"))
    private val aad = scope.toByteArray()
    private val store get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun existing() = store.getKey(alias, null) as? SecretKey

    override fun read() = readSession(true)

    // A background notification must never clear a newer session on a failed read.
    internal fun snapshot() = readSession(false)
    private fun readSession(clearInvalid: Boolean): String? {
        if (!file.baseFile.exists()) return null
        return try {
            val bytes = file.readFully()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, requireNotNull(existing()), GCMParameterSpec(128, bytes, 0, 12))
            cipher.updateAAD(aad)
            String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        } catch (_: Exception) {
            if (clearInvalid) clear()
            null
        }
    }

    override fun write(value: String) {
        val key = existing() ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(aad)
        val data = cipher.iv + cipher.doFinal(value.toByteArray())
        val out = file.startWrite()
        try {
            out.write(data)
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            throw e
        }
    }

    override fun clear() {
        file.delete()
        store.deleteEntry(alias)
    }
}

class SessionJar(private val origin: HttpUrl, private val store: SessionStore) : CookieJar {
    private fun sameServer(url: HttpUrl) = url.isHttps && url.host == origin.host && url.port == origin.port
    private fun valid(cookie: Cookie) = cookie.name == "bliss_session" && cookie.hostOnly &&
        cookie.domain == origin.host && cookie.path == "/" && cookie.secure && cookie.httpOnly &&
        cookie.persistent && cookie.expiresAt > System.currentTimeMillis() && cookie.value.isNotBlank()

    private var session = store.read()?.let { Cookie.parse(origin, it) }?.takeIf(::valid)
    init { if (session == null) store.clear() }

    @Synchronized
    fun clear() {
        session = null
        store.clear()
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (!sameServer(url)) return
        val next = cookies.lastOrNull { it.name == "bliss_session" } ?: return
        if (!valid(next)) return clear()
        // Cookie.toString serializes an absolute expiry, never a sliding Max-Age.
        store.write(next.toString())
        session = next
    }

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!sameServer(url)) return emptyList()
        val saved = session ?: return emptyList()
        if (!valid(saved)) { clear(); return emptyList() }
        return listOf(saved).filter { it.matches(url) }
    }
}
