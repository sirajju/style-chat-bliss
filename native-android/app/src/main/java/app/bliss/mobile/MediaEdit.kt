package app.bliss.mobile

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** What to do to a video before it is sent, in milliseconds. [end] null runs to the end. */
data class Cut(val start: Long = 0, val end: Long? = null, val mute: Boolean = false) {
    val trimmed get() = start > 0 || end != null
    val changes get() = trimmed || mute
}

/** The shortest piece that can be kept. */
internal const val MIN_TRIM_MS = 1000L

/** Where the two ends stand after one of them is dragged to [to]: in order, inside the video and never closer than [MIN_TRIM_MS]. */
internal fun dragTrim(start: Long, end: Long, total: Long, first: Boolean, to: Long): Pair<Long, Long> {
    val gap = minOf(MIN_TRIM_MS, total)
    return if (first) to.coerceIn(0, (end - gap).coerceAtLeast(0)) to end
    else start to to.coerceIn(minOf(start + gap, total), total)
}

/** About how many bytes are left of [size] when only part of the video is kept. */
internal fun keptSize(size: Long, start: Long, end: Long, total: Long): Long = if (total <= 0) size else size * (end - start).coerceIn(0, total) / total

/** "view-IMG.mov" becomes "view-IMG.mp4": an edited video is always written as MP4. */
internal fun editedName(name: String) = name.substringBeforeLast('.').ifBlank { "video" } + ".mp4"

/**
 * [plain] cut and silenced as [cut] says, as an MP4. Exact to the frame: what was cut away is not in the result.
 * Blocks for as long as it takes, on a background thread only. Never falls back to the uncut video.
 */
@OptIn(UnstableApi::class)
internal fun editClip(context: Context, plain: ByteArray, cut: Cut, stopped: () -> Boolean = { false }): ByteArray {
    val dir = File(context.cacheDir, "edits").apply { mkdirs() }
    // Left behind if Bliss was ended in the middle of one.
    dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 15 * 60_000 }?.forEach { it.delete() }
    val source = File.createTempFile("source", ".tmp", dir)
    val result = File.createTempFile("result", ".mp4", dir)
    val thread = HandlerThread("clip").apply { start() }
    val handler = Handler(thread.looper)
    val done = CompletableFuture<Unit>()
    var running: Transformer? = null
    try {
        source.writeBytes(plain)
        handler.post {
            try {
                val item = MediaItem.Builder().setUri(Uri.fromFile(source)).apply {
                    if (cut.trimmed) setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(cut.start)
                        .apply { cut.end?.let { setEndPositionMs(it) } }.build())
                }.build()
                running = Transformer.Builder(context).setLooper(thread.looper).addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) { done.complete(Unit) }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        done.completeExceptionally(exportException)
                    }
                }).build().also { it.start(EditedMediaItem.Builder(item).setRemoveAudio(cut.mute).build(), result.path) }
            } catch (e: Exception) { done.completeExceptionally(e) }
        }
        val limit = System.currentTimeMillis() + 5 * 60_000
        while (true) {
            try { done.get(200, TimeUnit.MILLISECONDS); break }
            catch (_: TimeoutException) {
                if (stopped()) throw TransferStopped()
                if (System.currentTimeMillis() > limit) throw MessagingError("Editing this video took too long. Try a shorter piece.")
            } catch (e: ExecutionException) {
                android.util.Log.w("BlissEdit", "video not edited: ${(e.cause as? ExportException)?.errorCodeName ?: e.cause?.javaClass?.simpleName}")
                throw MessagingError("This phone couldn't edit this video. Send it without trimming or with its sound.")
            }
        }
        val length = result.length()
        if (length > MEDIA_LIMIT) throw MessagingError("The video is over 25 MiB. Trim it a little more.")
        if (length <= 0) throw MessagingError("This phone couldn't edit this video. Send it without trimming or with its sound.")
        return result.readBytes()
    } finally {
        // Ends an unfinished one; on its own thread, as it must be.
        handler.post { runCatching { running?.cancel() }; source.delete(); result.delete() }
        thread.quitSafely()
    }
}
