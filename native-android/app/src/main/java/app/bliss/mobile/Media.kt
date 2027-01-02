package app.bliss.mobile

import org.json.JSONObject
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

internal const val MEDIA_LIMIT = 25 * 1024 * 1024
private const val MAX_DURATION_MS = 24 * 3600 * 1000

internal fun validWaveform(value: String) = value.length in 1..400 && value.all { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' }

/** Bar heights 0..1 from a base64url waveform; empty when absent or malformed. */
internal fun waveformBars(value: String?): List<Float> = value?.let {
    runCatching { java.util.Base64.getUrlDecoder().decode(it).map { b -> (b.toInt() and 0xff) / 255f } }.getOrNull()
} ?: emptyList()

internal fun encodeWaveform(levels: List<Float>, bars: Int = 64): String? {
    if (levels.isEmpty()) return null
    val out = List(bars) { i ->
        val from = i * levels.size / bars
        val to = maxOf(from + 1, (i + 1) * levels.size / bars)
        levels.subList(minOf(from, levels.size - 1), minOf(to, levels.size)).maxOrNull() ?: 0f
    }
    val peak = out.maxOrNull()?.takeIf { it > 0f } ?: return null
    val bytes = ByteArray(bars) { i -> maxOf(8, Math.round(out[i] / peak * 255)).toByte() }
    return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
private const val CHUNK = 512 * 1024
private val videos = setOf("video/mp4", "video/webm", "video/quicktime")
private val images = setOf("image/jpeg", "image/png", "image/webp", "image/gif")
private val random = SecureRandom()

internal fun safeName(value: String) = value.take(180).map {
    if (it == '/' || it == '\\' || it.isISOControl() || it.category == CharCategory.FORMAT) '_' else it
}.joinToString("").trim(' ', '.').ifEmpty { "attachment" }

// A document provider can omit or misreport its size. Bound the stream itself.
internal fun readDocument(input: InputStream, reported: Long?): ByteArray {
    if (reported != null && reported > MEDIA_LIMIT) throw MessagingError("Choose a file up to 25 MiB.")
    if (reported != null && reported > 0) {
        val data = ByteArray(reported.toInt())
        var offset = 0
        while (offset < data.size) {
            val n = input.read(data, offset, data.size - offset)
            if (n <= 0) throw MessagingError("Incomplete file. Select the file again.")
            offset += n
        }
        if (input.read() != -1) throw MessagingError("File size changed. Select the file again.")
        return data
    }
    val parts = mutableListOf<ByteArray>()
    var total = 0
    while (total < MEDIA_LIMIT) {
        val part = ByteArray(minOf(65536, MEDIA_LIMIT - total))
        var offset = 0
        while (offset < part.size) {
            val n = input.read(part, offset, part.size - offset)
            if (n < 0) break
            check(n > 0)
            offset += n
        }
        parts.add(part)
        total += offset
        if (offset < part.size) break
    }
    if (total == 0 || input.read() != -1) throw MessagingError("Choose a nonempty file up to 25 MiB.")
    val result = ByteArray(total)
    parts.forEachIndexed { i, bytes ->
        val start = i * 65536
        bytes.copyInto(result, start, 0, minOf(bytes.size, total - start))
        bytes.fill(0)
    }
    return result
}

// Secrets never appear in generated data-class toString output. The signed
// envelope uses standard Base64 for file keys, unlike its outer base64url fields.
class MediaInfo private constructor(val name: String, val mime: String, val size: Int,
                                    private val key: ByteArray, private val iv: ByteArray,
                                    private val chunked: Boolean, val once: Boolean = false,
                                    val kind: String? = null,
                                    /** Length in ms and base64url bar heights, as the web client writes them. */
                                    val duration: Int? = null, val waveform: String? = null,
                                    /** N58: a photo sent in HD; shown as a badge. Absent on older messages. */
                                    val hd: Boolean = false,
                                    /** What the sender put around it; the file itself has no frame. */
                                    internal val backdrop: Backdrop = Backdrop.Glow) {
    init {
        require(!once || ((image || video) && kind == null && !chunked))
        require(kind == null || kind == "sticker" && image || kind == "gif" && (image || video))
    }
    val video get() = mime in videos
    val playable get() = video || mime in setOf("audio/mp4", "audio/mpeg", "audio/ogg", "audio/aac", "audio/webm", "audio/wav", "audio/wave", "application/ogg")
    val image get() = mime in images
    val cipherSize get() = size + 16 * (if (chunked) (size + CHUNK - 1) / CHUNK else 1)

    internal fun metadata(): JSONObject = JSONObject().put("n", name).put("m", mime).put("s", size)
        .put("k", Base64.getEncoder().encodeToString(key)).put("iv", Base64.getEncoder().encodeToString(iv))
        .apply {
            if (chunked) put("v", 2)
            if (once) put("once", true)
            duration?.let { put("d", it) }
            waveform?.let { put("wf", it) }
            if (kind != null) put("kind", kind)
            if (hd) put("hd", true)
            if (backdrop != Backdrop.Glow) put("bg", backdrop.id)
        }

    private fun cipher(mode: Int, index: Int): Cipher {
        val nonce = if (chunked) ByteBuffer.wrap(iv.clone()).putInt(8, index).array() else iv
        val aad = if (chunked) "bliss-video-v2|$size|$index" else "bliss-e2ee-v1 media"
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(aad.toByteArray())
        }
    }

    internal fun open(bytes: ByteArray): ByteArray {
        require(bytes.size == cipherSize)
        if (!chunked) return cipher(Cipher.DECRYPT_MODE, 0).doFinal(bytes)
        val result = ByteArray(size)
        for (offset in 0 until size step CHUNK) {
            val index = offset / CHUNK
            val length = minOf(CHUNK, size - offset)
            val count = cipher(Cipher.DECRYPT_MODE, index)
                .doFinal(bytes, index * (CHUNK + 16), length + 16, result, offset)
            check(count == length)
        }
        return result
    }

    companion object {
        /** Photos and videos that stay: no stickers, GIFs, files or view once. */
        internal fun backed(mime: String, kind: String?, once: Boolean) = !once && kind == null && (mime in images || mime in videos)

        internal fun seal(name: String, mime: String, plain: ByteArray, once: Boolean = false, kind: String? = null,
                          duration: Int? = null, waveform: String? = null, hd: Boolean = false, backdrop: Backdrop = Backdrop.Glow): Pair<MediaInfo, ByteArray> {
            require(plain.size in 1..MEDIA_LIMIT)
            val info = MediaInfo(safeName(name), mime.take(100), plain.size,
                ByteArray(32).also(random::nextBytes), ByteArray(12).also(random::nextBytes), false, once, kind,
                duration?.takeIf { it in 1..MAX_DURATION_MS }, waveform?.takeIf(::validWaveform), hd && mime.startsWith("image/"),
                if (backed(mime, kind, once)) backdrop else Backdrop.Glow)
            return info to info.cipher(Cipher.ENCRYPT_MODE, 0).doFinal(plain)
        }

        internal fun parse(f: JSONObject, once: Boolean = false): MediaInfo {
            require(f.optBoolean("once") == once)
            val mime = f.getString("m").lowercase()
            val size = f.getLong("s")
            require(size in 1..MEDIA_LIMIT.toLong() && mime.length <= 100)
            val key = Base64.getDecoder().decode(f.getString("k"))
            val iv = Base64.getDecoder().decode(f.getString("iv"))
            require(key.size == 32 && iv.size == 12)
            val chunked = f.has("v")
            if (chunked) require(f.getInt("v") == 2 && mime in videos && !f.has("kind") &&
                iv.takeLast(4).all { it == 0.toByte() })
            // Optional hints from the sender: ignore anything malformed rather than rejecting the message.
            val duration = f.optLong("d", 0L).takeIf { it in 1..MAX_DURATION_MS.toLong() }?.toInt()
            val waveform = f.optString("wf").takeIf(::validWaveform)
            return MediaInfo(safeName(f.optString("n")), mime, size.toInt(), key, iv, chunked, once,
                f.optString("kind").ifEmpty { null }, duration, waveform, f.optBoolean("hd") && mime in images,
                if (backed(mime, f.optString("kind").ifEmpty { null }, once)) Backdrop.named(f.optString("bg")) else Backdrop.Glow)
        }
    }
}
