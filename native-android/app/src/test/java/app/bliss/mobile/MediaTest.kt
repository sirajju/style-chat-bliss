package app.bliss.mobile

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class MediaTest {
    @Test fun webMediaAndAuthentication() {
        val v = JSONObject(checkNotNull(javaClass.getResourceAsStream("/media-file-v1.json"))
            .bufferedReader().use { it.readText() })
        val text = v.getString("plaintextUtf8").toByteArray()
        val f = v.getJSONObject("key").put("s", text.size).put("n", "a.txt").put("m", "text/plain")
        val info = MediaInfo.parse(f)
        val bytes = Base64.getDecoder().decode(v.getString("ciphertextB64"))
        assertArrayEquals(text, info.open(bytes))
        assertThrows(Exception::class.java) { info.open(bytes.copyOf(bytes.size - 1)) }
        bytes[0] = bytes[0].inc()
        assertThrows(Exception::class.java) { info.open(bytes) }
        assertThrows(Exception::class.java) { MediaInfo.parse(f.put("once", true)) }
    }

    @Test fun attachmentsAndProviderLimits() {
        val input = ByteArray(65537) { it.toByte() }
        assertArrayEquals(input, readDocument(input.inputStream(), null))
        assertThrows(MessagingError::class.java) { readDocument(input.inputStream(), 1L) }
        assertThrows(MessagingError::class.java) { readDocument(input.inputStream(), MEDIA_LIMIT + 1L) }
        assertThrows(MessagingError::class.java) { readDocument(byteArrayOf().inputStream(), null) }
        val (info, bytes) = MediaInfo.seal("../x\u202E.png", "image/png", input)
        assertFalse(info.name.contains('/'))
        assertFalse(info.name.contains('\u202E'))
        assertEquals(input.size + 16, bytes.size)
        assertArrayEquals(input, MediaInfo.parse(info.metadata()).open(bytes))
    }

    @Test fun webVideoChunksRequireCorrectPositionAndLength() {
        val chunk = 512 * 1024
        val plain = ByteArray(chunk + 17) { it.toByte() }
        val key = ByteArray(32) { it.toByte() }
        val f = JSONObject().put("n","a.mp4").put("v",2).put("m","video/mp4").put("s",plain.size)
            .put("iv",Base64.getEncoder().encodeToString(ByteArray(12)))
            .put("k",Base64.getEncoder().encodeToString(key))
        fun block(i: Int, length: Int) = Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(key,"AES"),
                GCMParameterSpec(128,ByteBuffer.allocate(12).putInt(8,i).array()))
            updateAAD("bliss-video-v2|${plain.size}|$i".toByteArray())
            doFinal(plain, i * chunk, length)
        }
        val bytes = block(0,chunk) + block(1,17)
        val info = MediaInfo.parse(f)
        assertArrayEquals(plain, info.open(bytes))
        bytes[chunk + 16] = bytes[chunk + 16].inc()
        assertThrows(Exception::class.java) { info.open(bytes) }
        assertThrows(Exception::class.java) { MediaInfo.parse(f.put("v",3)) }
    }
}
