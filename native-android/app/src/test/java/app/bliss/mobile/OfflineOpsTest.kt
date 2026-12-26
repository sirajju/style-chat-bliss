package app.bliss.mobile

import com.google.gson.Gson
import org.junit.Assert.*
import org.junit.Test

class OfflineOpsTest {
    @Test fun queuedFilesAreEncryptedAndTamperProof() {
        val plain = ByteArray(5000) { (it % 251).toByte() }
        val (key, sealed) = OutboxCipher.seal(plain)
        assertFalse(sealed.toList().windowed(16).any { it == plain.take(16) })
        assertArrayEquals(plain, OutboxCipher.open(key, sealed))
        sealed[40] = (sealed[40].toInt() xor 1).toByte()
        assertTrue(runCatching { OutboxCipher.open(key, sealed) }.isFailure)
        val (other, _) = OutboxCipher.seal(plain)
        assertNotEquals(key, other)
    }

    @Test fun outboxSurvivesBeingSavedAndRead() {
        val gson = Gson()
        val ops = arrayOf(
            OfflineOp("a", "text", "chat", 1, text = "hi", reply = "12", fx = MessageFx(effect = "confetti")),
            OfflineOp("b", "file", "chat", 2, text = "caption", file = QueuedFile("p.jpg", "image/jpeg", 10, false, null,
                false, null, null, true, "k"), hd = true),
            OfflineOp("c", "star", "chat", 3, target = "40", flag = true),
            OfflineOp("d", "forward", "chat", 4, ids = listOf("1", "2"), destinations = listOf("x")),
        )
        val back = gson.fromJson(gson.toJson(ops), Array<OfflineOp>::class.java).toList()
        assertEquals(ops.toList(), back)
        assertTrue(back[0].message && back[1].message && !back[2].message)
        assertEquals("confetti", back[0].fx?.effect)
        assertEquals("p.jpg", back[1].file?.document(null)?.name)
    }

    @Test fun onlyUnreachableCountsAsDown() {
        assertTrue(Reach.unreachable(java.net.ConnectException("refused")))
        assertTrue(Reach.unreachable(java.net.UnknownHostException("dns")))
        assertTrue(Reach.unreachable(java.net.SocketTimeoutException("failed to connect to /1.2.3.4")))
        assertFalse(Reach.unreachable(java.net.SocketTimeoutException("timeout")))
        assertFalse(Reach.unreachable(java.io.IOException("Unexpected response")))
        assertTrue(OfflineSecurity.offline)
        assertFalse((null as Security?).offline)
    }
}
