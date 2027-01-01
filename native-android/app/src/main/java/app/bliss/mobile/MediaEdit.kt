package app.bliss.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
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
    try {
        source.writeBytes(plain)
        val item = MediaItem.Builder().setUri(Uri.fromFile(source)).apply {
            if (cut.trimmed) setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(cut.start)
                .apply { cut.end?.let { setEndPositionMs(it) } }.build())
        }.build()
        try { export(context, EditedMediaItem.Builder(item).setRemoveAudio(cut.mute).build(), result, 5 * 60_000, stopped = stopped) }
        catch (_: TimeoutException) { throw MessagingError("Editing this video took too long. Try a shorter piece.") }
        catch (e: ExecutionException) {
            android.util.Log.w("BlissEdit", "video not edited: ${(e.cause as? ExportException)?.errorCodeName ?: e.cause?.javaClass?.simpleName}")
            throw MessagingError("This phone couldn't edit this video. Send it without trimming or with its sound.")
        }
        val length = result.length()
        if (length > MEDIA_LIMIT) throw MessagingError("The video is over 25 MiB. Trim it a little more.")
        if (length <= 0) throw MessagingError("This phone couldn't edit this video. Send it without trimming or with its sound.")
        return result.readBytes()
    } finally {
        source.delete()
        result.delete()
    }
}

/** Runs one export into [result] and waits for it. Ends with a [TimeoutException] after [limit] ms, or an [ExecutionException] when it failed. */
@OptIn(UnstableApi::class)
private fun export(context: Context, item: EditedMediaItem, result: File, limit: Long, bitrate: Int? = null, stopped: () -> Boolean = { false }) {
    val thread = HandlerThread("clip").apply { start() }
    val handler = Handler(thread.looper)
    val done = CompletableFuture<Unit>()
    var running: Transformer? = null
    try {
        handler.post {
            try {
                running = Transformer.Builder(context).setLooper(thread.looper).apply {
                    if (bitrate != null) setEncoderFactory(DefaultEncoderFactory.Builder(context)
                        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(bitrate).build()).build())
                }.addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) { done.complete(Unit) }
                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        done.completeExceptionally(exportException)
                    }
                }).build().also { it.start(item, result.path) }
            } catch (e: Exception) { done.completeExceptionally(e) }
        }
        val end = System.currentTimeMillis() + limit
        while (true) {
            try { done.get(200, TimeUnit.MILLISECONDS); return }
            catch (e: TimeoutException) {
                if (stopped()) throw TransferStopped()
                if (System.currentTimeMillis() > end) throw e
            }
        }
    } finally {
        // Ends an unfinished one; on its own thread, as it must be.
        handler.post { runCatching { running?.cancel() } }
        thread.quitSafely()
    }
}

/** The effect to draw [at] ms into a video, with how many seconds it has been going. A later one takes over from an earlier one. */
internal fun markAt(marks: List<HandMark>, at: Long): Pair<HandMark, Float>? =
    marks.lastOrNull { it.at <= at }?.let { it to (at - it.at) / 1000f }?.takeIf { it.second <= EFFECT_SECONDS }

/** Draws [marks] into the video in [file]. Should that fail or take too long the video stays as it is. Blocks. */
@OptIn(UnstableApi::class)
internal fun stampVideo(context: Context, file: File, marks: List<HandMark>): Boolean {
    val result = File(file.parentFile, file.name + ".part")
    return runCatching {
        val drawing = object : BitmapOverlay() {
            private var page: Bitmap? = null
            // The video tool multiplies by the transparency itself, and Android's bitmaps already are: this one isn't.
            private var plain: Bitmap? = null
            private var pixels = IntArray(0)
            private var clean = true
            override fun configure(videoSize: Size) {
                super.configure(videoSize)
                page = Bitmap.createBitmap(videoSize.width, videoSize.height, Bitmap.Config.ARGB_8888)
                plain = Bitmap.createBitmap(videoSize.width, videoSize.height, Bitmap.Config.ARGB_8888).apply { isPremultiplied = false }
                pixels = IntArray(videoSize.width * videoSize.height)
                clean = true
            }
            override fun getBitmap(presentationTimeUs: Long): Bitmap {
                val page = checkNotNull(page)
                val plain = checkNotNull(plain)
                val now = markAt(marks, presentationTimeUs / 1000)
                if (now != null || !clean) {
                    page.eraseColor(Color.TRANSPARENT)
                    clean = now == null
                    now?.let { (mark, seconds) -> Canvas(page).drawHandEffect(mark.effect, seconds, page.width.toFloat(), page.height.toFloat(), mark.x, mark.y) }
                    page.getPixels(pixels, 0, page.width, 0, 0, page.width, page.height)
                    plain.setPixels(pixels, 0, page.width, 0, 0, page.width, page.height)
                }
                return plain
            }
        }
        val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(file)))
            .setEffects(Effects(emptyList(), listOf(OverlayEffect(ImmutableList.of<TextureOverlay>(drawing))))).build()
        export(context, item, result, 45_000, bitrate = CLIP_BITRATE)
        check(result.length() in 1..MEDIA_LIMIT.toLong())
        check(result.renameTo(file))
    }.onFailure {
        result.delete()
        android.util.Log.w("BlissHands", "video kept plain: ${(it.cause as? ExportException)?.errorCodeName ?: it.javaClass.simpleName}")
    }.isSuccess
}
