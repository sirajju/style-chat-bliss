package app.bliss.mobile

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Properties

class EnvelopeTest {
    private fun resource(name: String) = checkNotNull(javaClass.classLoader?.getResourceAsStream(name))
    private fun fixture(name: String) = JSONObject(resource("$name-v1.json").bufferedReader().use { it.readText() })

    @Test fun webEnvelopeAndTampering() {
        val v = fixture("e2ee-envelope")
        val alice = v.getJSONObject("devices").getJSONObject("alice")
        val bob = v.getJSONObject("devices").getJSONObject("bob")
        val sender = Device(alice.getString("id"), alice.getString("userId"), alice.getString("enc"), alice.getString("sig"))
        val key = KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(bob.getString("encPkcs8").bytes64()))
        val reader = ReaderKey(bob.getString("id"), bob.getString("enc"), key)
        val chat = v.getString("chatId")
        val e = v.getJSONObject("envelope")
        assertEquals(v.getJSONObject("expectedPayload").getString("t"), Envelope.decrypt(chat, e, sender, reader).getString("t"))
        assertThrows(Exception::class.java) { Envelope.decrypt("other", e, sender, reader) }
        assertThrows(Exception::class.java) { Envelope.decrypt(chat, e, sender, reader.copy(id = "missing")) }
        for (field in listOf("ct", "sig", "epk", "iv", "v")) {
            val altered = JSONObject(e.toString()).put(field, if (field == "v") 2 else "AAAA")
            assertThrows(Exception::class.java) { Envelope.decrypt(chat, altered, sender, reader) }
        }
    }

    @Test fun safetyNumberMatchesWebRegardlessOfOrder() {
        val v = fixture("safety-number")
        val users = listOf("b", "a").map { v.getJSONObject(it) }
        val devices = users.flatMap { user ->
            val keys = user.getJSONArray("keys")
            (0 until keys.length()).map { Device("$it", user.getString("userId"), "", keys.getString(it)) }
        }
        assertEquals(v.getString("expected"), Envelope.safety(users.map { it.getString("userId") }, devices.reversed()))
    }

    @Test fun recoveryBoundToAccountAndCode() {
        val v = fixture("recovery-code")
        val owner = v.getString("userId")
        val code = v.getString("code")
        val sealed = v.getJSONObject("sealed")
        assertEquals(v.getString("encPub"), Envelope.recover(owner, "id", code.lowercase(), sealed).enc)
        assertThrows(Exception::class.java) { Envelope.recover("other", "id", code, sealed) }
        assertThrows(Exception::class.java) { Envelope.recover(owner, "id", "0".repeat(24), sealed) }
    }

    @Test fun historicalRecoveryOnlyOpensCoveredMessages() {
        val p = Properties().apply { resource("historical-recovery-v1.properties").use { load(it) } }
        fun value(k: String) = checkNotNull(p.getProperty(k))
        val sealed = JSONObject()
        for (k in listOf("v","salt","iter","iv","ct")) sealed.put(k, value("recovery.$k"))
        val reader = Envelope.recover(value("owner"), value("recovery.id"), value("recovery.code"), sealed)
        val sender = Device(value("sender.id"), "sender", "", value("sender.sig"))
        for (stage in listOf("before","covered","after")) {
            val e = JSONObject()
            for (k in listOf("v","s","epk","iv","ct","sig")) e.put(k, value("$stage.$k"))
            e.put("k", JSONArray(value("$stage.k").split(",").map {
                val (d, iv, w) = it.split(".")
                JSONObject().put("d", d).put("iv", iv).put("w", w)
            }))
            fun read() = Envelope.decrypt(value("chat"), e, sender, reader)
            if (stage == "covered") assertEquals(JSONObject(String(value("$stage.expected").bytes64())).getString("t"), read().getString("t"))
            else assertThrows(Exception::class.java) { read() }
        }
    }

    @Test fun deviceReviewAndSelfChat() {
        val generator = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        val enc = generator.generateKeyPair()
        val me = Identity(ReaderKey("a".repeat(24), Envelope.encode(enc.public), enc.private), generator.generateKeyPair())
        val chat = Chat("self-1","Me","",0,0,false,false,false,self = true)
        val device = JSONObject().put("id",me.reader.id).put("userId","me")
            .put("enc",me.reader.enc).put("sig",Envelope.encode(me.signing.public))
        val data = JSONObject().put("self",true).put("encrypted",true)
            .put("members",JSONArray().put(JSONObject().put("me",true).put("userId","me")))
            .put("devices",JSONArray().put(device))
        fun directory() = Directory("me",chat,data)
        val dir = directory()
        val approved = dir.security(me,null).fingerprint
        assertThrows(MessagingError::class.java) { dir.encrypt(me,null,"hello") }
        val row = JSONObject().put("isOwn",true).put("e2ee",dir.encrypt(me,approved,"hello"))
        assertEquals("hello",dir.decrypt(row,me,null).text)
        assertThrows(IllegalArgumentException::class.java) { dir.decrypt(row.put("isOwn",false),me,null) }
        for (card in listOf(MessageCard.Contact("Ada", "", "ada@example.com"),
            MessageCard.Place(1.25, -2.5, 10.0, "Meeting point"))) {
            assertThrows(MessagingError::class.java) { dir.encrypt(me, null, "", card = card) }
            val encrypted = dir.encrypt(me, approved, "", card = card)
            assertFalse(encrypted.has("c"))
            val content = dir.decrypt(JSONObject().put("isOwn", true).put("e2ee", encrypted), me, null)
            assertEquals(card, content.card)
            assertEquals("", content.text)
            assertTrue(content.readable)
        }
        // A view-once photo before and after the server erased its file, also from a server that then stops calling it encrypted.
        val once = MediaInfo.seal("p.jpg", "image/jpeg", byteArrayOf(1), once = true).first
        val photo = JSONObject().put("isOwn", true).put("e2ee", dir.encrypt(me, approved, "", media = once))
        fun seen(attachment: JSONObject) = dir.decrypt(photo.put("attachment", attachment), me, null).text
        assertEquals("View once · Photo", seen(JSONObject().put("encrypted", true).put("viewOnce", true)))
        assertEquals("Opened · Photo", seen(JSONObject().put("encrypted", true).put("viewOnce", true).put("openedCount", 1)))
        assertEquals("Opened · Photo", seen(JSONObject().put("viewOnce", true).put("openedCount", 1)))
        assertThrows(Exception::class.java) { seen(JSONObject().put("encrypted", true)) }
        val second = JSONObject(device.toString()).put("id","b".repeat(24))
        data.getJSONArray("devices").put(second)
        assertThrows(MessagingError::class.java) { directory().encrypt(me,approved,"hello") }
        // The new device is taken without asking, and the chat is told once.
        val kept = mutableListOf<Pair<String, Boolean>>()
        fun accept(before: String?, changed: Boolean = false) = directory().accept(me, before, changed) { list, news -> kept += list to news }
        val now = accept(approved)
        assertTrue(now.approved && now.warning == null && now.changed)
        assertEquals(listOf(now.fingerprint to true), kept)
        assertNotEquals(approved, now.fingerprint)
        directory().encrypt(me, now.fingerprint, "hello")
        assertFalse("the first list is no change", accept(null).changed)
        kept.clear()
        assertTrue("until it's seen", accept(now.fingerprint, changed = true).changed)
        assertFalse(accept(now.fingerprint).changed)
        assertEquals("nothing new to keep", 0, kept.size)
        // A phone that isn't linked accepts nothing.
        assertFalse(directory().accept(null, approved, false) { _, _ -> fail() }.approved)
        // What waited with the old list is sealed again for the new one.
        val waiting = PendingText("id", chat.id, approved, dir.encrypt(me, approved, "later"), "7")
        val fresh = waiting.sealedFor(directory(), me, now.fingerprint)
        assertEquals(2, fresh.envelope.getJSONArray("k").length())
        assertEquals("later", directory().decrypt(JSONObject().put("isOwn", true).put("e2ee", fresh.envelope), me, null).text)
        assertEquals("7", fresh.reply)
        assertSame(waiting, waiting.sealedFor(dir, me, approved))
        second.put("userId","stranger")
        assertThrows(IllegalArgumentException::class.java) { directory() }
    }
}
