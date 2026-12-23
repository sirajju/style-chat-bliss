package app.bliss.mobile

import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.CancellationException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal const val MIB = 1024 * 1024
internal const val MAX_ARCHIVE = 600L * MIB
internal const val MAX_PART = 64 * MIB
internal const val MAX_ROWS = 50000
internal class ExportReport(var messages: Int = 0, var attachments: Int = 0, var omitted: Int = 0,
                            var unavailable: Int = 0, var limited: Int = 0)

internal fun zipName(value: String) = safeName(value).map {
    if (it in ":*?\"<>|") '_' else it
}.joinToString("").take(80).trimEnd('.', ' ').ifEmpty { "file" }

private class StoredZip(private val zip: ZipOutputStream) {
    private var entries = 0
    private var estimated = 22L
    fun put(name: String, chunks: List<ByteArray>) {
        val bytes = chunks.sumOf { it.size.toLong() }
        estimated += bytes + 76 + 2 * name.toByteArray().size
        if (bytes > MAX_PART || estimated > MAX_ARCHIVE || ++entries >= 65535)
            throw MessagingError("Archive too large. Export fewer chats or leave out media.")
        val checksum = CRC32()
        chunks.forEach { checksum.update(it) }
        zip.putNextEntry(ZipEntry(name).apply {
            method = ZipEntry.STORED
            size = bytes
            compressedSize = bytes
            crc = checksum.value
        })
        chunks.forEach { zip.write(it) }
        zip.closeEntry()
    }
}

internal class ChatExporter(private val me: String,
                            private val page: (Chat, String?) -> List<Entry>,
                            private val download: (Chat, Entry) -> ByteArray,
                            private val progress: (String) -> Unit) {
    private val stamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneId.systemDefault())

    private fun history(chat: Chat, report: ExportReport): List<Entry> {
        val pages = ArrayDeque<List<Entry>>()
        var before: String? = null
        var count = 0
        var chars = 0L
        while (true) {
            progress("${chat.name} · $count messages")
            val batch = page(chat, before)
            require(batch.size <= 100)
            for (row in batch.asReversed()) {
                require(row.id.toLong() in 1 until (before?.toLong() ?: Long.MAX_VALUE))
                before = row.id
                chars += (row.legacy?.caption ?: row.text).length + row.author.length + (row.card?.details?.length ?: 0)
                if (chars > 12 * MIB) throw MessagingError("That chat contains too much text for a mobile export.")
            }
            pages.addFirst(batch)
            count += batch.size
            if (batch.size < 100) break
            if (count >= MAX_ROWS) {
                if (page(chat, before).isNotEmpty()) report.limited++
                break
            }
        }
        return pages.flatten()
    }

    fun write(out: OutputStream, chats: List<Chat>, all: Boolean, media: Boolean): ExportReport {
        require(chats.isNotEmpty() && (all || chats.size == 1))
        val report = ExportReport()
        var remaining = 500L * MIB
        val used = mutableSetOf<String>()
        val exported = Instant.now()
        ZipOutputStream(out.buffered()).use { stream ->
            val zip = StoredZip(stream)
            for (chat in chats) {
                val base = zipName(chat.name)
                var folder = base
                var suffix = 1
                while (!used.add(folder.lowercase())) folder = "$base-${++suffix}"
                val prefix = if (all) "$folder/" else ""
                val header = JSONObject().put("app", "Bliss").put("version", 1).put("exportedAt", exported.toString())
                    .put("chat", JSONObject().put("name", chat.name).put("group", chat.group))
                val json = mutableListOf((header.toString().dropLast(1) + ",\"messages\":[").toByteArray())
                val lines = mutableListOf(("\uFEFFChat with ${chat.name}, exported from Bliss on ${stamp.format(exported)}.\n" +
                    "This file is not encrypted. Keep it somewhere safe.\n\n").toByteArray())
                var textBytes = 0L
                for (row in history(chat, report)) {
                    if (row.expires > 0 && row.expires <= Instant.now().epochSecond) continue
                    if (report.messages % 100 == 0) progress("Writing ${chat.name} · ${report.messages} messages")
                    val time = Instant.ofEpochSecond(row.timestamp)
                    val sender = when {
                        row.system -> ""
                        row.own -> me
                        chat.group -> row.author.ifBlank { "Unknown" }
                        else -> chat.name
                    }
                    val item = JSONObject().put("id", row.id).put("time", time.toString())
                    if (sender.isNotEmpty()) item.put("sender", sender)
                    if (row.own) item.put("own", true)
                    val file = row.media?.let { BackupFile(it.name, it.mime, it.size, row.text) } ?: row.legacy
                    val body = when {
                        row.deleted -> {
                            item.put("deleted", true)
                            "This message was deleted"
                        }
                        row.viewOnce || row.once != null || row.media?.once == true -> {
                            item.put("text", "<view once media, not exported>")
                            item.getString("text")
                        }
                        !row.readable && row.legacy == null -> {
                            report.unavailable++
                            item.put("text", "<message unavailable on this device>")
                            item.getString("text")
                        }
                        else -> {
                            val text = file?.caption ?: row.text
                            if (text.isNotEmpty()) item.put(if (row.system) "system" else "text", text)
                            if (row.edited) item.put("edited", true)
                            if (row.reply != null) item.put("replyTo", row.reply)
                            if (row.reactions.isNotEmpty()) item.put("reactions", JSONArray(row.reactions.map {
                                JSONObject().put("emoji", it.emoji).put("count", it.count).put("mine", it.mine)
                            }))
                            val detail = when {
                                row.card != null -> {
                                    item.put("card", row.card.json())
                                    row.card.title + " " + row.card.details.replace('\n', ' ')
                                }
                                file != null -> {
                                    item.put("attachment", JSONObject().put("name", file.name)
                                        .put("mime", file.mime).put("size", file.size))
                                    val bytes = if (media && file.size <= remaining) {
                                        progress("Downloading ${chat.name} · ${report.attachments + 1}")
                                        try { download(chat, row) }
                                        catch (e: CancellationException) { throw e }
                                        catch (e: ApiFailure) { if (e.status == 401) throw e else null }
                                        catch (_: Exception) { null }
                                    } else null
                                    if (bytes != null && bytes.size == file.size) {
                                        val path = "media/${(++report.attachments).toString().padStart(5,'0')}-${zipName(file.name)}"
                                        try {
                                            progress("Writing attachment ${report.attachments}")
                                            zip.put(prefix + path, listOf(bytes))
                                        } finally { bytes.fill(0) }
                                        remaining -= file.size
                                        item.put("file", path)
                                        "<attached: $path>"
                                    } else {
                                        report.omitted++
                                        val reason = when {
                                            !media -> ""
                                            file.size > remaining -> ": over the export size limit"
                                            else -> ": could not download or verify"
                                        }
                                        "<media omitted$reason> ${file.name}"
                                    }
                                }
                                else -> ""
                            }
                            listOf(detail, text).filter { it.isNotEmpty() }.joinToString(" ")
                        }
                    }
                    val from = if (sender.isEmpty()) "" else "$sender: "
                    val edit = if (item.optBoolean("edited")) " <edited>" else ""
                    lines.add("[${stamp.format(time)}] $from$body$edit\n".toByteArray())
                    json.add(((if (json.size == 1) "" else ",") + item.toString()).toByteArray())
                    textBytes += lines.last().size + json.last().size
                    if (textBytes > 48 * MIB) throw MessagingError("Too much text to export on this phone.")
                    report.messages++
                }
                json.add("]}".toByteArray())
                zip.put(prefix + "chat.txt", lines)
                zip.put(prefix + "chat.json", json)
            }
            progress("Finishing ZIP…")
        }
        return report
    }
}
