package app.bliss.mobile

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Base64

class StatusTest {
    private val chat = Chat("ab", "Alice", "", 0, 0, false, false, false)
    private val id = "12".repeat(16)

    @Test fun webStatusOpensOnlyWithMatchingAuthorAndMedia() {
        val fixture = JSONObject(checkNotNull(javaClass.classLoader?.getResourceAsStream("status-web-v1.json"))
            .bufferedReader().use { it.readText() })
        val data = JSONObject().put("devices", fixture.getJSONArray("devices"))
            .put("members", JSONArray("""[{"userId":"alice","me":false},{"userId":"bob","me":true}]"""))
        val reader = data.getJSONArray("devices").getJSONObject(1)
        val privateKey = KeyFactory.getInstance("EC").generatePrivate(
            PKCS8EncodedKeySpec(fixture.getString("readerPkcs8").bytes64()))
        val keys = ReaderKey(reader.getString("id"), reader.getString("enc"), privateKey)
        val identity = Identity(keys, java.security.KeyPairGenerator.getInstance("EC").generateKeyPair())
        val directory = Directory("bob", chat, data)
        val post = fixture.getJSONObject("post")
        val env = post.getJSONArray("entries").getJSONObject(0).getJSONObject("envelope")
        fun row(author: String = "alice", media: String? = post.getString("media")) =
            StatusRow(author, "Alice", chat.id, 10, author == "bob", env, media)
        val content = directory.openStatus(row(), identity, null)
        assertEquals("Test status", content.text)
        val file = checkNotNull(content.file)
        assertEquals("video/webm", file.mime)
        val encrypted = Base64.getDecoder().decode(fixture.getString("ciphertext"))
        assertEquals("synthetic status video", String(file.open(encrypted)))
        assertThrows(Exception::class.java) { directory.openStatus(row("bob"), identity, null) }
        assertThrows(Exception::class.java) { directory.openStatus(row(media = null), identity, null) }
        assertThrows(Exception::class.java) { directory.openStatus(row(media = "a".repeat(32)), identity, null) }
        assertThrows(Exception::class.java) { directory.decrypt(JSONObject().put("e2ee", env).put("isOwn", false), identity, null) }
    }

    @Test fun audienceAndExpiry() {
        assertFalse(validAudience(emptyList()))
        assertFalse(validAudience(listOf(chat, chat)))
        assertFalse(validAudience(listOf(chat.copy(group = true))))
        assertFalse(validAudience(listOf(chat.copy(self = true))))
        assertFalse(validAudience(listOf(chat.copy(blocked = true))))
        val audience = List(11) { chat.copy(id = "chat$it") }
        assertTrue(validAudience(audience.take(10)))
        assertFalse(validAudience(audience))
        val status = StatusRow("alice", "Alice", "ab", 100, false, JSONObject().put("sig","s"), null)
        assertTrue(status.active(86499))
        assertFalse(status.active(86500))
    }

    @Test fun boundedSignedMetadataAndText() {
        val text = JSONObject().put("t", "a".repeat(500))
        assertNull(statusContent(text, null).file)
        assertThrows(Exception::class.java) { statusContent(text, id) }
        assertFalse(validStatusText("a".repeat(501)))
        assertFalse(validStatusText("a\u0000"))
        val info = MediaInfo.seal("private-name", "image/jpeg", byteArrayOf(1)).first
        val meta = info.statusMetadata(id)
        assertFalse(meta.toString().contains("private-name"))
        for ((key, value) in listOf("v" to 2, "size" to 0, "size" to 1.5, "size" to MEDIA_LIMIT + 1,
            "mime" to "text/html", "iv" to "bad", "k" to "bad")) {
            val bad = JSONObject(meta.toString()).put(key, value)
            assertThrows(Exception::class.java) { statusContent(JSONObject().put("statusMedia", bad), id) }
        }
    }

    @Test fun uncertainCommitNeverAutomaticallyRetries() {
        var attempts = 0
        val error = assertThrows(MessagingError::class.java) {
            commitStatus { attempts++; throw java.io.IOException() }
        }
        assertEquals(1, attempts)
        assertTrue(error.detail.contains("unconfirmed"))
        assertThrows(ApiFailure::class.java) { commitStatus { throw ApiFailure(403, "INVALID_AUDIENCE") } }
    }
}
