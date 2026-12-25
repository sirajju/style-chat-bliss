package app.bliss.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.DocumentsContract
import java.io.ByteArrayOutputStream

/** The most stickers a library holds (the server's limit). */
internal const val STICKER_LIMIT = 120
private const val STICKER_FILE_LIMIT = 2 shl 20

/** Where WhatsApp keeps the stickers you have received or saved, as a starting folder for the picker. */
internal fun whatsappStickerFolder(): Uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents",
    "primary:Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers")

/** The side to scale a sticker to so it fits the server's 64–512 px, keeping its shape; null if it can't fit. */
internal fun stickerScale(width: Int, height: Int): Pair<Int, Int>? {
    if (width <= 0 || height <= 0) return null
    val long = maxOf(width, height).toDouble()
    val short = minOf(width, height).toDouble()
    val factor = when {
        long > 512 -> 512 / long
        short < 64 -> 64 / short
        else -> 1.0
    }
    val w = Math.round(width * factor).toInt()
    val h = Math.round(height * factor).toInt()
    return if (minOf(w, h) >= 64 && maxOf(w, h) <= 512) w to h else null
}

internal fun isStickerFile(name: String, mime: String) =
    mime == "image/webp" || mime == "image/png" || name.endsWith(".webp", true) || name.endsWith(".png", true)

/** The picture files directly inside a folder chosen with the system folder picker, newest first. */
internal fun stickerFiles(context: Context, tree: Uri): List<Uri> {
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    val found = mutableListOf<Pair<Uri, Long>>()
    context.contentResolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { c ->
        while (c.moveToNext()) {
            val name = c.getString(1).orEmpty()
            if (isStickerFile(name, c.getString(2).orEmpty()))
                found += DocumentsContract.buildDocumentUriUsingTree(tree, c.getString(0)) to c.getLong(3)
        }
    }
    return found.sortedByDescending { it.second }.map { it.first }
}

/** The bytes of a sticker file, or null if it can't be read or is over 2 MiB. */
internal fun stickerBytes(context: Context, file: Uri): ByteArray? = runCatching {
    // At most 2 MiB: WhatsApp stickers are 100 KB (static) to 500 KB (animated).
    val bytes = context.contentResolver.openInputStream(file)?.use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(65536)
        while (out.size() <= STICKER_FILE_LIMIT) { val n = input.read(buffer); if (n < 0) break; out.write(buffer, 0, n) }
        out.toByteArray()
    }
    bytes?.takeIf { it.size <= STICKER_FILE_LIMIT }
}.getOrNull()

/** A sticker (WebP, animated ones by their first frame) as a PNG the server accepts, or null. */
internal fun stickerPng(bytes: ByteArray): ByteArray? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val (w, h) = stickerScale(bounds.outWidth, bounds.outHeight) ?: return null
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
    val bitmap = if (decoded.width == w && decoded.height == h) decoded else Bitmap.createScaledBitmap(decoded, w, h, true)
    try {
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray().takeIf { it.size <= 1 shl 20 }
        }
    } finally {
        bitmap.recycle()
        if (decoded !== bitmap) decoded.recycle()
    }
}.getOrNull()

internal class StickerImport(val added: Int, val already: Int, val skipped: Int, val full: Boolean) {
    val summary: String get() = buildList {
        add(if (added == 1) "Imported 1 sticker" else "Imported $added stickers")
        if (already > 0) add("$already already saved")
        if (skipped > 0) add("$skipped couldn’t be read")
        if (full) add("library full ($STICKER_LIMIT)")
    }.joinToString(" · ")
}

/** Imports every sticker in [files] into the library, skipping ones already saved, until it is full. */
internal fun importStickers(context: Context, api: BlissApi, files: List<Uri>, progress: (Int, Int) -> Unit): StickerImport {
    val saved = api.stickers().toMutableSet()
    var added = 0; var already = 0; var skipped = 0; var full = false
    for ((index, file) in files.withIndex()) {
        progress(index + 1, files.size)
        val bytes = stickerBytes(context, file)
        // Animated WhatsApp stickers are saved as they are so they keep moving; others become PNG.
        val animated = bytes != null && isUploadableAnimatedWebp(bytes)
        val upload = if (animated) bytes else bytes?.let(::stickerPng)
        if (bytes == null || upload == null) { skipped++; continue }
        if (saved.size >= STICKER_LIMIT) { full = true; break }
        val id = try { api.addSticker(upload) }
        catch (e: ApiFailure) {
            if (e.status == 409) { full = true; break }
            // The server refused the animation (an unusual layout): save its first frame instead.
            val still = if (animated && e.status == 400) stickerPng(bytes) else null
            if (still == null) { skipped++; continue }
            try { api.addSticker(still) }
            catch (again: ApiFailure) { if (again.status == 409) { full = true; break }; skipped++; continue }
        }
        if (saved.add(id)) added++ else already++
    }
    return StickerImport(added, already, skipped, full)
}
