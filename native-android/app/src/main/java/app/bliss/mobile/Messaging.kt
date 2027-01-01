package app.bliss.mobile

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.annotation.RequiresApi
import org.json.JSONObject
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.ECGenParameterSpec

/** [unconfirmed]: the message may have arrived, so it must not be sent again without a look at the chat. */
internal class MessagingError(val detail: String, val unconfirmed: Boolean = false) : Exception()

// No WebView key export. This install has its own identity per server and account.
internal class DeviceKeys(context: Context, origin: String, owner: String) {
    private val scope = "bliss.v1." + "$origin|$owner".digest()
    private val prefs = context.getSharedPreferences("linked_devices", Context.MODE_PRIVATE)
    private val store by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    private fun read(alias: String): KeyPair? {
        val key = store.getKey(alias, null) as? PrivateKey ?: return null
        return KeyPair(store.getCertificate(alias).publicKey, key)
    }

    @RequiresApi(31)
    private fun pair(alias: String, purpose: Int): KeyPair = read(alias) ?: run {
        val spec = KeyGenParameterSpec.Builder(alias, purpose)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
        if (purpose == KeyProperties.PURPOSE_SIGN) spec.setDigests(KeyProperties.DIGEST_SHA256)
        KeyPairGenerator.getInstance("EC", "AndroidKeyStore").run {
            initialize(spec.build())
            generateKeyPair()
        }
    }

    fun linked(): Identity? {
        val id = prefs.getString(scope, null) ?: return null
        val enc = read("$scope.enc") ?: return null
        return Identity(ReaderKey(id, Envelope.encode(enc.public), enc.private), read("$scope.sig") ?: return null)
    }

    fun link(api: BlissApi) {
        if (Build.VERSION.SDK_INT < 31) throw MessagingError("Device linking requires Android 12 or later.")
        val enc = pair("$scope.enc", KeyProperties.PURPOSE_AGREE_KEY)
        val sig = pair("$scope.sig", KeyProperties.PURPOSE_SIGN)
        val id = api.registerDevice(Envelope.encode(enc.public), Envelope.encode(sig.public))
        check(prefs.edit().putString(scope, id).commit())
    }

    fun approved(chat: String) = prefs.getString("$scope.${chat.digest()}", null)
    /** Takes the chat's current devices as they are, without asking. A change is remembered until [seen], so the chat can mention it. */
    fun settle(directory: Directory, me: Identity?): Security {
        val chat = "$scope.${directory.chat.id.digest()}"
        return directory.accept(me, approved(directory.chat.id), prefs.getBoolean("$chat.changed", false)) { fingerprint, changed ->
            check(prefs.edit().putString(chat, fingerprint).putBoolean("$chat.changed", changed).commit())
        }
    }

    /** The mention of a device change was read. */
    fun seen(chat: String) = prefs.edit().remove("$scope.${chat.digest()}.changed").apply()
}

data class Security(val fingerprint: String, val number: String, val count: Int,
                    val approved: Boolean, val warning: String?, val linked: Boolean, val canApprove: Boolean,
                    /** The devices aren't the ones from before, and nobody has looked at that yet. */
                    val changed: Boolean = false)

internal class Directory(val owner: String, val chat: Chat, data: JSONObject) {
    val snapshot = data.toString()
    private val users = data.getJSONArray("members").rows { it.getString("userId") }
    private val devices = data.getJSONArray("devices").rows {
        Device(it.getString("id"), it.getString("userId"), it.getString("enc"), it.getString("sig"),
            it.optBoolean("revoked"), it.optBoolean("recovery"))
    }
    private val active = devices.filterNot { it.revoked }
    private val fingerprint = active.map {
        listOf(it.user, it.id, it.enc, it.sig, it.recovery).joinToString(":")
    }.sorted().joinToString("|").digest()

    init {
        require(chat.group == chat.id.startsWith("group-") && chat.self == chat.id.startsWith("self-") && data.optBoolean("self") == chat.self)
        require(!chat.self || data.getBoolean("encrypted"))
        require(if (chat.group) users.size in 1..100 else users.size == (if (chat.self) 1 else 2))
        require(users.distinct().size == users.size)
        val me = data.getJSONArray("members").rows { it }.single { it.getBoolean("me") }
        require(me.getString("userId") == owner)
        require(devices.distinctBy { it.id }.size == devices.size)
        require(devices.all { it.user in users && it.id.matches(Regex("[a-f0-9]{24}")) })
    }

    /** Whether everyone's devices of now can read [envelope], and no other. */
    fun covers(envelope: JSONObject) = envelope.getJSONArray("k").rows { it.getString("d") }.toSet() == active.map { it.id }.toSet()

    fun checkMembers(members: List<Member>) {
        if (members.size != users.size || members.map { it.id }.toSet() != users.toSet() ||
            members.singleOrNull { it.self }?.id != owner)
            throw MessagingError("Membership changed. Refresh the group.")
    }

    fun security(identity: Identity?, approved: String?): Security {
        val linked = identity != null && active.any {
            it.id == identity.reader.id && it.user == owner && !it.recovery &&
                it.enc == identity.reader.enc && it.sig == Envelope.encode(identity.signing.public)
        }
        val blocker = when {
            chat.blocked -> "This conversation is blocked."
            identity == null -> "Link this phone to send encrypted messages."
            !linked -> "This device is missing or revoked. Check Linked Devices."
            users.any { user -> active.none { it.user == user && !it.recovery } } ->
                if (chat.group) "Every member needs a linked device before you can send."
                else "Waiting for the other person to link a device."
            active.size > 512 -> "Too many active devices for one message."
            else -> null
        }
        val warning = blocker ?: if (approved != null && approved != fingerprint)
            "Devices changed. Review the new keys before sending." else null
        return Security(fingerprint, Envelope.safety(users, active), active.size,
            approved == fingerprint, warning, linked, blocker == null && approved != fingerprint)
    }

    /** [before] is the device list used last, null the first time. What is [keep]t is used from now on. */
    fun accept(me: Identity?, before: String?, changed: Boolean, keep: (String, Boolean) -> Unit): Security {
        val now = security(me, before)
        if (!now.canApprove) return now.copy(changed = changed)
        val news = changed || before != null
        keep(now.fingerprint, news)
        return security(me, now.fingerprint).copy(changed = news)
    }

    fun encrypt(me: Identity, approved: String?, text: String, media: MediaInfo? = null, card: MessageCard? = null, fx: MessageFx? = null,
                forwarded: Boolean = false): JSONObject {
        requireApproved(me, approved)
        return Envelope.encrypt(chat.id, me, active, text, media, card, fx, forwarded)
    }

    private fun requireApproved(me: Identity, approved: String?) {
        val current = security(me, approved)
        if (!current.linked || current.warning != null || !current.approved)
            throw MessagingError(current.warning ?: "Review recipient devices before sending.")
    }

    fun wrapStatus(me: Identity, approved: String?, payload: JSONObject): JSONObject {
        require(chat.statusEligible)
        requireApproved(me, approved)
        return Envelope.encryptPayload("status:" + chat.id, me, active, payload)
    }

    fun openStatus(row: StatusRow, me: Identity?, recovery: ReaderKey?): StatusContent {
        require(chat.statusEligible && row.chat == chat.id && row.own == (row.author == owner))
        val sender = devices.single { it.id == row.envelope.getString("s") && it.user == row.author }
        val key = checkNotNull(reader(row.envelope, me, recovery))
        val payload = Envelope.decrypt("status:" + chat.id, row.envelope, sender, key)
        return statusContent(payload, row.mediaId)
    }

    fun decrypt(row: JSONObject, me: Identity?, recovery: ReaderKey?): Content {
        val envelope = row.getJSONObject("e2ee")
        val sender = devices.single { it.id == envelope.getString("s") }
        require((sender.user == owner) == row.getBoolean("isOwn"))
        if (chat.group) require(row.getString("authorId") == sender.user)
        val key = reader(envelope, me, recovery) ?: return Content("Encrypted message · Not addressed to this phone", readable = false)
        val payload = Envelope.decrypt(chat.id, envelope, sender, key)
        val forwarded = payload.optBoolean("fw")
        return when {
            payload.has("f") -> {
                val file = payload.getJSONObject("f")
                val attachment = row.getJSONObject("attachment")
                // Older servers stop saying "encrypted" once a view-once file is erased; its envelope was just verified.
                require(attachment.optBoolean("encrypted") || attachment.optBoolean("viewOnce"))
                val info = MediaInfo.parse(file, attachment.optBoolean("viewOnce"))
                if (info.once) {
                    val own = row.getBoolean("isOwn")
                    val opened = attachment.optBoolean("opened") || attachment.optInt("openedCount") > 0
                    return Content(when {
                        opened -> if (info.video) "Opened · Video" else "Opened · Photo"
                        info.video -> "View once · Video"
                        else -> "View once · Photo"
                    }, readable = false, once = info.takeUnless { own || opened })
                }
                require(attachment.getLong("size") == info.cipherSize.toLong())
                Content(payload.optString("t"), info, forwarded = forwarded)
            }
            payload.has("c") -> {
                // An unknown or malformed card never hides the message: show its text instead.
                val card = MessageCard.parseOrNull(payload.optJSONObject("c"))
                val text = payload.optString("t")
                Content(if (card == null) cardFallbackText(text) else text, recovered = key === recovery, card = card, forwarded = forwarded)
            }
            else -> Content(payload.getString("t"), recovered = key === recovery, fx = parseFx(payload.optJSONObject("x")), forwarded = forwarded)
        }
    }

    private fun reader(envelope: JSONObject, me: Identity?, recovery: ReaderKey?): ReaderKey? {
        val recipients = envelope.getJSONArray("k").rows { it.getString("d") }
        return listOfNotNull(me?.reader, recovery).firstOrNull { reader ->
            reader.id in recipients && active.any {
                it.user == owner && it.id == reader.id && it.enc == reader.enc && it.recovery == (reader === recovery)
            }
        }
    }
}
