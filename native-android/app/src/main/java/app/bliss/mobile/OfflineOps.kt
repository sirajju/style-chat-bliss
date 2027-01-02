package app.bliss.mobile

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Something done while Bliss couldn't reach the server, like WhatsApp's clock: a message (text, photo, file,
 * voice note, location or other card) or an action (star, react, pin, edit, delete, reminder, forward).
 * The list is kept encrypted on the phone and replayed in order once the server answers again.
 * Encryption keys and device checks run at replay time, against the current device list.
 */
internal data class OfflineOp(
    val id: String,
    /** text, file, card, star, react, pin, edit, delete, remind, forward */
    val kind: String,
    val chat: String,
    val time: Long,
    val text: String? = null,
    val reply: String? = null,
    val fx: MessageFx? = null,
    /** The message an action is about. */
    val target: String? = null,
    val ids: List<String>? = null,
    val flag: Boolean = false,
    /** Emoji, delete scope. */
    val value: String? = null,
    val due: Long = 0,
    val destinations: List<String>? = null,
    val file: QueuedFile? = null,
    /** A card's JSON. */
    val card: String? = null,
    val hd: Boolean? = null,
    val failure: String? = null,
) {
    val message get() = kind == "text" || kind == "file" || kind == "card"
}

/** A queued attachment. Its bytes sit in a file encrypted with [key] (AES-GCM); the key lives only in the sealed list. */
internal data class QueuedFile(val name: String, val mime: String, val size: Long, val once: Boolean, val kind: String?,
                               val recording: Boolean, val duration: Int?, val waveform: String?, val photo: Boolean,
                               val key: String, val backdrop: String? = null) {
    fun document(bytes: ByteArray?) = Document(null, name, mime, size, bytes, once, kind, recording, duration, waveform, photo,
        backdrop = Backdrop.named(backdrop))
}

internal object OutboxCipher {
    private val random = SecureRandom()
    fun seal(plain: ByteArray): Pair<String, ByteArray> {
        val key = ByteArray(32).also(random::nextBytes)
        val iv = ByteArray(12).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val out = iv + cipher.doFinal(plain)
        return Base64.getEncoder().encodeToString(key) to out
    }
    fun open(key: String, sealed: ByteArray): ByteArray {
        require(sealed.size > 12 + 16)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(Base64.getDecoder().decode(key), "AES"),
            GCMParameterSpec(128, sealed.copyOfRange(0, 12)))
        return cipher.doFinal(sealed, 12, sealed.size - 12)
    }
}

/** The stand-in device check for a chat opened without a connection: everything can be done; replay checks for real. */
internal val OfflineSecurity = Security("offline", "", 0, approved = true, warning = null, linked = true, canApprove = false)
internal val Security?.offline get() = this?.fingerprint == "offline"
