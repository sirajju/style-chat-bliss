package app.bliss.mobile

import com.google.crypto.tink.StreamingAead
import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.*
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import java.nio.channels.Channels
import java.nio.channels.SeekableByteChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.SecureRandom
import java.time.Instant
import java.util.zip.CRC32
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private const val SALT = 16
private fun archiveCipher(password: CharArray, salt: ByteArray): StreamingAead {
    require(password.size in 12..512)
    val spec = PBEKeySpec(password, salt, 600000, 256)
    val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    return try { AesGcmHkdfStreaming(key, "HmacSha256", 32, 256 * 1024, SALT) }
        finally { key.fill(0) }
}

// The ZIP is never extracted to disk. Only the encrypted, fully validated candidate can replace a vault.
internal class ArchiveStore(private val dir: File, scope: String) {
    private val file = File(dir, "imports-${scope.digest()}.bin")
    private val aad = "bliss-archive-v1|$scope".toByteArray()
    fun exists() = file.isFile
    fun bytes() = file.length()
    fun remove() { Files.deleteIfExists(file.toPath()) }

    fun save(input: InputStream, password: CharArray, progress: (String) -> Unit): ArchiveBook {
        val salt = ByteArray(SALT).also(SecureRandom()::nextBytes)
        val cipher = archiveCipher(password, salt)
        val temp = File.createTempFile("import-", ".pending", dir)
        try {
            temp.outputStream().use { output ->
                output.write(salt)
                cipher.newEncryptingStream(output, aad).use { sealed ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        require(n > 0)
                        total += n
                        if (total > MAX_ARCHIVE) throw MessagingError("Choose a Bliss ZIP up to 600 MiB.")
                        progress("Protecting archive · ${total / MIB} MiB")
                        sealed.write(buffer, 0, n)
                    }
                    buffer.fill(0)
                }
            }
            val index = readIndex(temp, cipher, progress)
            progress("Saving private archive…")
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return ArchiveBook(file, cipher, aad, salt, index)
        } finally { temp.delete() }
    }

    fun unlock(password: CharArray, progress: (String) -> Unit): ArchiveBook {
        val salt = ByteArray(SALT)
        file.inputStream().use { DataInputStream(it).readFully(salt) }
        val cipher = archiveCipher(password, salt)
        return ArchiveBook(file, cipher, aad, salt, readIndex(file, cipher, progress))
    }

    private fun readIndex(source: File, cipher: StreamingAead, progress: (String) -> Unit) =
        source.inputStream().use { input ->
            cipher.newSeekableDecryptingChannel(input.channel, aad).use { channel ->
                indexZip(channel, progress)
            }
        }
}

internal data class Part(val path: String, val start: Long, val size: Int)
internal class ArchivedChat(val title: String, val count: Int, val part: Part)
internal class ArchivedLine(val time: String, val sender: String, val body: String, val file: String?)
internal class ArchiveIndex(val chats: List<ArchivedChat>, val parts: Map<String, Part>)

internal class ArchiveBook(private val source: File, private val cipher: StreamingAead,
                          private val aad: ByteArray, private val salt: ByteArray, private val index: ArchiveIndex) {
    val chats get() = index.chats

    private fun <T> read(part: Part, consume: (InputStream) -> T): T = source.inputStream().use { input ->
        cipher.newSeekableDecryptingChannel(input.channel, aad).use { channel ->
            consume(part.open(channel))
        }
    }

    fun page(chat: ArchivedChat, start: Int, checkActive: () -> Unit): List<ArchivedLine> {
        require(chat in chats && start >= 0)
        val result = mutableListOf<ArchivedLine>()
        read(chat.part) { input ->
            parseChat(chat.part, input, checkActive) { i, line ->
                if (i in start until start + 200) result.add(line)
            }
        }
        return result
    }

    // A system picker can trigger app lock. Retain only a reference scoped to this import.
    fun reference(path: String) = (salt.b64() + path).digest()
    fun pathFor(token: String) = index.parts.keys.firstOrNull { it.matches(mediaPath) && reference(it) == token }

    fun saveAttachment(path: String, out: OutputStream, checkActive: () -> Unit) {
        val part = index.parts.getValue(path)
        require(path.matches(mediaPath))
        read(part) { input ->
            val buffer = ByteArray(65536)
            while (true) {
                checkActive()
                val n = input.read(buffer)
                if (n == -1) break
                out.write(buffer, 0, n)
            }
        }
    }
}

private val mediaPath = Regex("([^/]+/)?media/[^/]+")
private val chatPath = Regex("([^/]+/)?chat\\.json")
private fun Part.open(channel: SeekableByteChannel): InputStream {
    val input = Channels.newInputStream(channel.position(start))
    return object : InputStream() {
        var left = size
        override fun read(): Int {
            if (left == 0) return -1
            val b = input.read()
            if (b < 0) throw EOFException()
            left--
            return b
        }
        override fun read(bytes: ByteArray, off: Int, len: Int): Int {
            if (left == 0) return -1
            val n = input.read(bytes, off, minOf(len, left))
            if (n <= 0) throw EOFException()
            left -= n
            return n
        }
    }
}

private fun SeekableByteChannel.block(at: Long, length: Int): ByteBuffer {
    position(at)
    val buffer = ByteBuffer.allocate(length).order(LITTLE_ENDIAN)
    while (buffer.hasRemaining()) if (read(buffer) <= 0) throw EOFException()
    buffer.flip()
    return buffer
}

private fun ByteBuffer.word(offset: Int) = getShort(offset).toInt() and 65535

// Same restricted stored ZIP dialect as src/lib/zip.ts. Cross-check both directories and every CRC.
internal fun indexZip(channel: SeekableByteChannel, progress: (String) -> Unit): ArchiveIndex {
    val length = channel.size()
    require(length in 22..MAX_ARCHIVE)
    val end = channel.block(length - 22, 22)
    val count = end.word(10)
    val start = end.getInt(16).toLong()
    val size = end.getInt(12)
    require(end.getInt(0) == 0x06054b50 && end.getInt(4) == 0 && end.word(20) == 0)
    require(count > 0 && count == end.word(8) && size in 1..32*MIB && start >= 0 && start + size == length - 22)
    val parts = linkedMapOf<String, Part>()
    val checksums = mutableListOf<Int>()
    var pos = start
    var offset = 0L
    repeat(count) {
        if (it % 100 == 0) progress("Checking ZIP · $it / $count")
        require(pos + 46 <= length - 22)
        val c = channel.block(pos, 46)
        val n = c.word(28)
        val bytes = c.getInt(24)
        require(c.getInt(0) == 0x02014b50 && c.word(8) == 0x800 && c.word(10) == 0)
        require(c.getInt(20) == bytes && bytes in 0..MAX_PART && c.getInt(30) == 0 && c.word(34) == 0)
        require(c.getInt(42).toLong() == offset && n in 1..1024 && offset + 30 + n + bytes <= start)
        val path = Charsets.UTF_8.newDecoder().decode(channel.block(pos + 46, n)).toString()
        require(path !in parts && '\\' !in path && '\u0000' !in path && path.split('/').none { it.isEmpty() || it == "." || it == ".." })
        parts[path] = Part(path, offset + 30 + n, bytes)
        checksums.add(c.getInt(16))
        pos += 46 + n
        offset += 30 + n + bytes
    }
    require(pos == length - 22 && offset == start)
    val chats = mutableListOf<ArchivedChat>()
    val buffer = ByteArray(65536)
    parts.values.forEachIndexed { i, part ->
        val name = part.path.toByteArray()
        val local = channel.block(part.start - 30 - name.size, 30 + name.size)
        require(local.getInt(0) == 0x04034b50 && local.word(6) == 0x800 && local.word(8) == 0)
        require(local.getInt(14) == checksums[i] && local.getInt(18) == part.size && local.getInt(22) == part.size)
        require(local.word(26) == name.size && local.word(28) == 0 && name.indices.all { local[30 + it] == name[it] })
        val crc = CRC32()
        val input = part.open(channel)
        while (true) {
            progress("Verifying · ${i + 1} / $count")
            val n = input.read(buffer)
            if (n < 0) break
            crc.update(buffer, 0, n)
        }
        require(crc.value.toInt() == checksums[i])
        if (part.path.matches(chatPath)) {
            chats.add(parseChat(part, part.open(channel), { progress("Checking chat ${chats.size + 1}") }) { _, line ->
                require(line.file == null || line.file in parts)
            })
        }
    }
    require(chats.isNotEmpty())
    return ArchiveIndex(chats, parts)
}

private fun JsonReader.fieldText(limit: Int = 65536): String {
    require(peek() == JsonToken.STRING)
    return nextString().also { require(it.length <= limit) }
}

private fun JsonReader.cardDetails(): String {
    val fields = mutableMapOf<String, String>()
    beginObject()
    while (hasNext()) {
        val name = nextName()
        if (name in setOf("type", "name", "phone", "email", "label", "lat", "lng") &&
            peek() in listOf(JsonToken.STRING, JsonToken.NUMBER)) {
            fields[name] = nextString().also { require(it.length <= 512) }
        } else skipValue()
    }
    endObject()
    val names = when (fields["type"]) {
        "contact" -> listOf("name", "phone", "email")
        "location" -> listOf("label", "lat", "lng")
        else -> emptyList()
    }
    return names.mapNotNull { fields[it] }.joinToString(" · ")
}

private fun JsonReader.line(folder: String): ArchivedLine {
    var time = ""
    var sender = ""
    var text = ""
    var card = ""
    var deleted = false
    var file: String? = null
    beginObject()
    while (hasNext()) {
        val field = nextName()
        if (peek() == JsonToken.NULL) { nextNull(); continue }
        when (field) {
            "time" -> time = Instant.parse(fieldText(64)).toString()
            "sender" -> sender = fieldText(1024)
            "text" -> text = fieldText()
            "system" -> if (peek() == JsonToken.STRING && text.isEmpty()) text = fieldText() else skipValue()
            "card" -> card = cardDetails()
            "deleted" -> deleted = nextBoolean()
            "file" -> {
                val path = fieldText(1024)
                require(path.startsWith("media/") && path.count { it == '/' } == 1 && path.matches(mediaPath))
                file = folder + path
            }
            else -> skipValue()
        }
    }
    endObject()
    require(time.isNotEmpty())
    if (deleted) return ArchivedLine(time, sender, "Deleted message", null)
    val body = listOf(text, card).filter { it.isNotEmpty() }.joinToString("\n")
    return ArchivedLine(time, sender, if (body.isEmpty() && file == null) "Media omitted" else body, file)
}

private fun parseChat(part: Part, input: InputStream, checkActive: () -> Unit,
                      consume: (Int, ArchivedLine) -> Unit): ArchivedChat {
    val json = JsonReader(InputStreamReader(input, Charsets.UTF_8.newDecoder()))
    json.strictness = Strictness.STRICT
    var app = ""
    var version = 0
    var title: String? = null
    var count = -1
    json.beginObject()
    while (json.hasNext()) {
        when (json.nextName()) {
            "app" -> app = json.fieldText(16)
            "version" -> {
                require(json.peek() == JsonToken.NUMBER)
                version = json.nextInt()
            }
            "chat" -> {
                json.beginObject()
                while (json.hasNext()) {
                    if (json.nextName() == "name") title = json.fieldText(1024) else json.skipValue()
                }
                json.endObject()
            }
            "messages" -> {
                require(count == -1)
                count = 0
                json.beginArray()
                val folder = part.path.removeSuffix("chat.json")
                while (json.hasNext()) {
                    if (count % 100 == 0) checkActive()
                    require(count < MAX_ROWS)
                    consume(count++, json.line(folder))
                }
                json.endArray()
            }
            else -> json.skipValue()
        }
    }
    json.endObject()
    require(app == "Bliss" && version == 1 && count >= 0 && json.peek() == JsonToken.END_DOCUMENT)
    return ArchivedChat(checkNotNull(title), count, part)
}
