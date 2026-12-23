package app.bliss.mobile

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.zip.ZipInputStream

class ArchiveTest {
    @get:Rule val folder = TemporaryFolder()
    private val password get() = "test only password".toCharArray()
    private val store get() = ArchiveStore(folder.root, "origin|account")
    private val chat = Chat("ab", "Ada", "", 0, 0, false, false, false)
    private fun example() = Base64.getDecoder().decode(
        checkNotNull(javaClass.classLoader?.getResourceAsStream("web-archive.b64")).use { it.readBytes() })

    @Test fun readWebArchiveAndKeepPreviousCopyOnFailure() {
        val vault = store
        vault.save(example().inputStream(), password) {}
        assertTrue(vault.exists())
        val encrypted = folder.root.listFiles()!!.single().readBytes()
        assertEquals(encrypted.size.toLong(), vault.bytes())
        assertEquals(0L, ArchiveStore(folder.root, "other").bytes())
        assertFalse(String(encrypted).contains("From web"))
        assertThrows(Exception::class.java) { vault.unlock("wrong password".toCharArray()) {} }
        assertThrows(Exception::class.java) { vault.save("bad archive".byteInputStream(),password) {} }
        assertArrayEquals(encrypted, folder.root.listFiles()!!.single().readBytes())
        val opened = vault.unlock(password) {}
        val row = opened.page(opened.chats.single(), 0) {}.single()
        assertEquals("From web", row.body)
        val token = opened.reference(checkNotNull(row.file))
        assertEquals(row.file, opened.pathFor(token))
        assertNull(opened.pathFor("stale"))
        val out = ByteArrayOutputStream()
        opened.saveAttachment(checkNotNull(row.file), out) {}
        assertEquals("fixture content", out.toString())
        assertFalse(ArchiveStore(folder.root,"other").exists())
        vault.remove()
        assertEquals(0L, vault.bytes())
        assertFalse(vault.exists())
    }

    @Test fun corruptAndUnsafeZipRejected() {
        fun reject(bytes: ByteArray) {
            val file = folder.newFile()
            file.writeBytes(bytes)
            assertThrows(Exception::class.java) {
                file.inputStream().use { indexZip(it.channel) {} }
            }
        }
        val original = example()
        reject(original.copyOf(original.size - 1))
        reject(original.clone().apply { this[55] = (this[55].toInt() xor 1).toByte() })
        reject(original.clone().apply { this[8] = 8 })
        reject(String(original, Charsets.ISO_8859_1).replace("Ada/", "../a").toByteArray(Charsets.ISO_8859_1))
    }

    @Test fun exportPagesAndWithholdSensitiveContent() {
        val out = ByteArrayOutputStream()
        val hidden = "MUST NOT EXPORT"
        fun row(n: Int) = Entry(n.toString(), "entry $n", false, 1000L + n, false)
        val entries = (2..101).map(::row).toMutableList()
        entries[0] = row(2).copy(deleted = true, text = hidden)
        entries[1] = row(3).copy(expires = 1, text = hidden)
        entries[2] = row(4).copy(viewOnce = true, text = hidden)
        entries[3] = row(5).copy(readable = false, text = hidden)
        entries[4] = row(6).copy(edited = true, reply = "1", card = MessageCard.Contact("Test","123",""),
            reactions = listOf(Reaction("👍", 1, true)))
        val report = ChatExporter("Me", { _, before -> if (before == null) entries else {
            assertEquals("2", before)
            listOf(row(1))
        } }, { _, _ -> error("No downloads expected") }, {}).write(out, listOf(chat), false, true)
        assertEquals(100,report.messages)
        assertEquals(1,report.unavailable)
        assertFalse(String(out.toByteArray()).contains(hidden))
        ZipInputStream(out.toByteArray().inputStream()).use {
            assertEquals("chat.txt", it.nextEntry.name)
            assertTrue(String(it.readBytes()).contains("view once media, not exported"))
            assertEquals("chat.json",it.nextEntry.name)
            val rows = JSONObject(String(it.readBytes())).getJSONArray("messages")
            assertEquals("1",rows.getJSONObject(0).getString("id"))
            assertEquals("101",rows.getJSONObject(99).getString("id"))
            assertEquals("Test",rows.getJSONObject(4).getJSONObject("card").getString("name"))
        }
    }

    @Test fun fullBackupStreamsMediaAndSeparatesDuplicateChatNames() {
        val data = ByteArray(700000) { it.toByte() }
        val file = MediaInfo.seal("sample.jpg", "image/jpeg", data).first
        val row = Entry("9","caption",true,1000,false,media = file)
        val out = ByteArrayOutputStream()
        val report = ChatExporter("Me",{ _, _ -> listOf(row) },{ _, _ -> data.clone() },{})
            .write(out,listOf(chat,chat.copy(id="cd",name="ada")),true,true)
        assertEquals(2,report.attachments)
        val book = store.save(out.toByteArray().inputStream(), password) {}
        assertEquals(listOf("Ada","ada"), book.chats.map { it.title })
        val lines = book.chats.map { book.page(it,0) {}.single() }
        assertNotEquals(lines.first().file,lines.last().file)
        val saved = ByteArrayOutputStream()
        book.saveAttachment(checkNotNull(lines.last().file), saved) {}
        assertArrayEquals(data,saved.toByteArray())
        File("build/outputs/native-archive-test.zip").apply { parentFile?.mkdirs(); writeBytes(out.toByteArray()) }
    }

    @Test fun attachmentLabelsAndViewOncePrivacy() {
        val history = historyFrom("""[
          {"id":"1","timestamp":100,"attachment":{"viewOnce":true,"name":"secret.jpg","size":12}},
          {"id":"2","timestamp":101,"text":"Old caption","attachment":{"name":"old.png","size":3,"mime":"image/png"}},
          {"id":"3","timestamp":102,"text":"Hidden caption","attachment":{"encrypted":true,"name":"hidden","size":3}}
        ]""")
        val calls = mutableListOf<String>()
        val export = ChatExporter("Me", { _, _ -> history }, { _, row ->
            calls.add(row.id)
            throw java.io.IOException()
        }, {})
        val out = ByteArrayOutputStream()
        val report = export.write(out, listOf(chat), false, true)
        assertEquals(listOf("2"), calls)
        assertEquals(1, report.omitted)
        assertEquals(1, report.unavailable)
        val raw = String(out.toByteArray())
        assertTrue(raw.contains("Old caption"))
        assertFalse(raw.contains("secret.jpg"))
        assertFalse(raw.contains("Hidden caption"))
    }

    @Test fun cancelledReplacementAndDamagedStorage() {
        val vault = store
        vault.save(example().inputStream(), password) {}
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            vault.save(example().inputStream(), password) { if (it.startsWith("Saving")) throw java.util.concurrent.CancellationException() }
        }
        assertEquals(1, vault.unlock(password) {}.chats.size)
        val only = folder.root.listFiles()!!.single()
        val bytes = only.readBytes()
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        only.writeBytes(bytes)
        assertThrows(Exception::class.java) { vault.unlock(password) {} }
    }
}
