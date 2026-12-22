package app.bliss.mobile

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

class N8Test {
    @Test fun namesAndEmailLists() {
        assertTrue(validGroupName("é".repeat(60)))
        assertFalse(validGroupName("é".repeat(61)))
        assertFalse(validGroupName("   "))
        assertEquals(listOf("one@example.test", "two@example.test"),
            groupEmails(" One@example.test; two@example.test,\none@example.test "))
    }

    @Test fun membershipAndAuthorChecks() {
        val generator = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
        fun identity(id: String): Identity {
            val enc = generator.generateKeyPair()
            return Identity(ReaderKey(id.repeat(24), Envelope.encode(enc.public), enc.private), generator.generateKeyPair())
        }
        val chat = Chat("group-test", "Test", "", 0, 0, false, false, false, group = true)
        val me = identity("a")
        val them = identity("b")
        val people = listOf(Member("a", "A", true, true, ""), Member("b", "B", false, false, ""))
        val members = JSONArray(people.map { JSONObject().put("userId", it.id).put("me", it.self) })
        val devices = JSONArray(listOf(me, them).map {
            JSONObject().put("id", it.reader.id).put("userId", it.reader.id.take(1))
                .put("enc", it.reader.enc).put("sig", Envelope.encode(it.signing.public))
        })
        fun directory() = Directory("a", chat, JSONObject().put("members", members).put("devices", devices))
        val initial = directory()
        initial.checkMembers(people)
        assertThrows(MessagingError::class.java) { initial.checkMembers(people.take(1)) }
        val approved = initial.security(me, null).fingerprint
        members.getJSONObject(0).put("me", false)
        members.getJSONObject(1).put("me", true)
        val sender = Directory("b", chat, JSONObject().put("members", members).put("devices", devices))
        members.getJSONObject(0).put("me", true)
        members.getJSONObject(1).put("me", false)
        val row = JSONObject().put("isOwn", false).put("authorId", "b")
            .put("e2ee", sender.encrypt(them, approved, "group"))
        assertEquals("group", initial.decrypt(row, me, null).text)
        val fx = MessageFx("neon", "stars")
        val styled = JSONObject(row.toString()).put("e2ee", sender.encrypt(them, approved, "styled", fx = fx))
        assertEquals(fx, initial.decrypt(styled, me, null).fx)
        assertThrows(IllegalArgumentException::class.java) { initial.decrypt(row.put("authorId", "c"), me, null) }
        members.put(JSONObject().put("userId", "c").put("me", false))
        assertThrows(MessagingError::class.java) { directory().encrypt(me, approved, "missing device") }
        members.remove(2)
        members.remove(1)
        devices.remove(1)
        assertThrows(MessagingError::class.java) { directory().encrypt(me, approved, "member removed") }
    }
}
