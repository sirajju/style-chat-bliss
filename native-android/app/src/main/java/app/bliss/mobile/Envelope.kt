package app.bliss.mobile

import org.json.JSONArray
import org.json.JSONObject
import java.math.BigInteger
import java.security.*
import java.security.interfaces.ECPublicKey
import java.security.spec.*
import java.util.Base64
import java.util.Locale
import javax.crypto.*
import javax.crypto.spec.*

internal data class Device(val id: String, val user: String, val enc: String, val sig: String,
                           val revoked: Boolean = false, val recovery: Boolean = false)
internal data class ReaderKey(val id: String, val enc: String, val privateKey: PrivateKey)
internal data class Identity(val reader: ReaderKey, val signing: KeyPair)
internal fun ByteArray.b64(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(this)
internal fun String.bytes64(): ByteArray = Base64.getUrlDecoder().decode(this)
internal fun String.digest() = MessageDigest.getInstance("SHA-256").digest(toByteArray()).b64()

// Bliss v1 wire format shared with src/lib/e2ee.ts. All crypto operations use JCA.
internal object Envelope {
    private val random = SecureRandom()
    private fun random(size: Int) = ByteArray(size).also(random::nextBytes)
    private val curve = AlgorithmParameters.getInstance("EC").run {
        init(ECGenParameterSpec("secp256r1"))
        getParameterSpec(ECParameterSpec::class.java)
    }

    private fun fixed(number: BigInteger): ByteArray {
        require(number.signum() >= 0 && number.bitLength() <= 256)
        val bytes = number.toByteArray()
        return (ByteArray(32) + bytes).copyOfRange(bytes.size, bytes.size + 32)
    }

    fun encode(key: PublicKey): String {
        val point = (key as ECPublicKey).w
        return (byteArrayOf(4) + fixed(point.affineX) + fixed(point.affineY)).b64()
    }

    private fun publicKey(encoded: String): PublicKey {
        val raw = encoded.bytes64()
        require(raw.size == 65 && raw[0].toInt() == 4)
        val point = ECPoint(BigInteger(1, raw.copyOfRange(1, 33)), BigInteger(1, raw.copyOfRange(33, 65)))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, curve))
    }

    // WebCrypto uses fixed-width r || s. Android's ECDSA provider uses DER.
    private fun der(raw: ByteArray): ByteArray {
        require(raw.size == 64)
        fun integer(offset: Int): ByteArray {
            val value = BigInteger(1, raw.copyOfRange(offset, offset + 32)).toByteArray()
            return byteArrayOf(2, value.size.toByte()) + value
        }
        val body = integer(0) + integer(32)
        return byteArrayOf(48, body.size.toByte()) + body
    }

    private fun rawSignature(der: ByteArray): ByteArray {
        val input = der.inputStream()
        require(input.read() == 48 && input.read() == input.available())
        fun integer(): ByteArray {
            require(input.read() == 2)
            val size = input.read()
            require(size in 1..33)
            val bytes = ByteArray(size)
            require(input.read(bytes) == size)
            return fixed(BigInteger(bytes))
        }
        return (integer() + integer()).also { require(input.available() == 0) }
    }

    private fun hmac(key: ByteArray, data: ByteArray) = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        doFinal(data)
    }

    private fun wrapKey(privateKey: PrivateKey, peer: String, epk: String, recipient: String): ByteArray {
        val agreement = if (privateKey.format == null) KeyAgreement.getInstance("ECDH", "AndroidKeyStore")
            else KeyAgreement.getInstance("ECDH")
        val secret = agreement.run {
            init(privateKey)
            doPhase(publicKey(peer), true)
            generateSecret()
        }
        try {
            val prk = hmac(epk.bytes64() + recipient.bytes64(), secret)
            try { return hmac(prk, "bliss-e2ee-v1 wrap".toByteArray() + byteArrayOf(1)) }
            finally { prk.fill(0) }
        } finally { secret.fill(0) }
    }

    private fun aes(mode: Int, key: ByteArray, iv: ByteArray, aad: String, data: ByteArray): ByteArray {
        require(key.size == 32 && iv.size == 12)
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            updateAAD(aad.toByteArray())
            doFinal(data)
        }
    }

    private fun signed(chat: String, e: JSONObject): ByteArray {
        val array = e.getJSONArray("k")
        require(array.length() in 1..512)
        val keys = (0 until array.length()).map { array.getJSONObject(it) }.sortedBy { it.getString("d") }
        require(keys.distinctBy { it.getString("d") }.size == keys.size)
        val wraps = keys.joinToString(",") {
            val id = it.getString("d")
            require(id.matches(Regex("[a-z0-9-]{1,80}")))
            "$id.${it.getString("iv")}.${it.getString("w")}"
        }
        return listOf("bliss-e2ee-v1", chat, e.getString("s"), e.getString("epk"),
            e.getString("iv"), e.getString("ct"), wraps).joinToString("|").toByteArray()
    }

    fun encrypt(chat: String, me: Identity, recipients: List<Device>, text: String, media: MediaInfo? = null, card: MessageCard? = null, fx: MessageFx? = null,
                forwarded: Boolean = false): JSONObject {
        require(media == null || card == null)
        val payload = JSONObject().put("t", text).apply {
            if (media != null) put("f", media.metadata())
            if (card != null) put("c", card.json())
            if (fx != null && media == null && card == null) put("x", fx.json())
            if (forwarded) put("fw", true)
        }
        return encryptPayload(chat, me, recipients, payload)
    }

    fun encryptPayload(chat: String, me: Identity, recipients: List<Device>, data: JSONObject): JSONObject {
        val sender = me.reader.id
        require(recipients.none { it.revoked } && recipients.any {
            it.id == sender && it.enc == me.reader.enc && it.sig == encode(me.signing.public) && !it.recovery
        })
        val ephemeral = KeyPairGenerator.getInstance("EC").run {
            initialize(ECGenParameterSpec("secp256r1"))
            generateKeyPair()
        }
        val epk = encode(ephemeral.public)
        val content = random(32)
        try {
            val iv = random(12)
            val payload = data.toString().toByteArray()
            require(payload.size in 1..23984)
            val ct = aes(Cipher.ENCRYPT_MODE, content, iv, "bliss-e2ee-v1|$chat|$sender", payload)
            val wraps = JSONArray()
            for (d in recipients) {
                val nonce = random(12)
                val key = wrapKey(ephemeral.private, d.enc, epk, d.enc)
                val wrapped = try { aes(Cipher.ENCRYPT_MODE, key, nonce, d.id, content) }
                    finally { key.fill(0) }
                wraps.put(JSONObject().put("d", d.id).put("iv", nonce.b64()).put("w", wrapped.b64()))
            }
            val e = JSONObject().put("v", 1).put("s", sender).put("epk", epk)
                .put("iv", iv.b64()).put("ct", ct.b64()).put("k", wraps)
            val signature = Signature.getInstance("SHA256withECDSA").run {
                initSign(me.signing.private)
                update(signed(chat, e))
                sign()
            }
            return e.put("sig", rawSignature(signature).b64())
        } finally { content.fill(0) }
    }

    fun decrypt(chat: String, e: JSONObject, sender: Device, reader: ReaderKey): JSONObject {
        require(e.getInt("v") == 1 && e.getString("s") == sender.id && !sender.recovery)
        val verified = Signature.getInstance("SHA256withECDSA").run {
            initVerify(publicKey(sender.sig))
            update(signed(chat, e))
            verify(der(e.getString("sig").bytes64()))
        }
        require(verified)
        val keys = e.getJSONArray("k")
        val mine = (0 until keys.length()).map { keys.getJSONObject(it) }.single { it.getString("d") == reader.id }
        val epk = e.getString("epk")
        val kek = wrapKey(reader.privateKey, epk, epk, reader.enc)
        val content = try {
            aes(Cipher.DECRYPT_MODE, kek, mine.getString("iv").bytes64(), reader.id, mine.getString("w").bytes64())
        } finally { kek.fill(0) }
        return try {
            val plain = aes(Cipher.DECRYPT_MODE, content, e.getString("iv").bytes64(),
                "bliss-e2ee-v1|$chat|${sender.id}", e.getString("ct").bytes64())
            JSONObject(String(plain, Charsets.UTF_8))
        } finally { content.fill(0) }
    }

    fun recover(owner: String, id: String, code: String, sealed: JSONObject): ReaderKey {
        val normalized = code.uppercase(Locale.ROOT).filterNot { it.isWhitespace() || it == '-' }
            .replace('O', '0').replace('I', '1').replace('L', '1')
        require(normalized.matches(Regex("[0123456789ABCDEFGHJKMNPQRSTVWXYZ]{24}")))
        val iter = sealed.getInt("iter")
        require(sealed.getInt("v") == 1 && iter in 100000..5000000)
        val spec = PBEKeySpec(normalized.toCharArray(), sealed.getString("salt").bytes64(), iter, 256)
        val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        val plain = try {
            aes(Cipher.DECRYPT_MODE, key, sealed.getString("iv").bytes64(),
                "bliss-e2ee-v1 recovery|$owner", sealed.getString("ct").bytes64())
        } finally { key.fill(0) }
        try {
            val data = JSONObject(String(plain, Charsets.UTF_8))
            val bytes = data.getString("k").bytes64()
            try {
                val privateKey = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(bytes))
                return ReaderKey(id, data.getString("p"), privateKey)
            } finally { bytes.fill(0) }
        } finally { plain.fill(0) }
    }

    fun safety(users: List<String>, devices: List<Device>): String = users.sorted().joinToString("") { user ->
        val keys = devices.filter { it.user == user && !it.revoked }.map { it.sig }.sorted()
        var h = (user + "|" + keys.joinToString(",")).toByteArray()
        val sha = MessageDigest.getInstance("SHA-512")
        repeat(1024) { h = sha.digest(h + user.toByteArray()) }
        (0..25 step 5).joinToString("") { i ->
            val n = (i until i + 5).fold(0L) { value, j -> value * 256 + (h[j].toInt() and 255) }
            (n % 100000).toString().padStart(5, '0')
        }
    }
}
