package app.bliss.mobile

import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

// Animated WebP stickers (as WhatsApp ships them) are kept as they are and
// play on Android 9+ through ImageDecoder; older phones show the first frame.

private const val STICKER_UPLOAD_LIMIT = 1 shl 20

private fun le32(b: ByteArray, at: Int) = (b[at].toInt() and 255) or ((b[at + 1].toInt() and 255) shl 8) or
    ((b[at + 2].toInt() and 255) shl 16) or ((b[at + 3].toInt() and 255) shl 24)

private fun le24(b: ByteArray, at: Int) = (b[at].toInt() and 255) or ((b[at + 1].toInt() and 255) shl 8) or
    ((b[at + 2].toInt() and 255) shl 16)

private fun tag(b: ByteArray, at: Int) = String(b, at, 4, Charsets.ISO_8859_1)

/** Whether [b] is a RIFF/WEBP file (still or animated). */
internal fun isWebp(b: ByteArray) = b.size >= 12 && tag(b, 0) == "RIFF" && tag(b, 8) == "WEBP"

/**
 * The canvas size of an animated WebP — RIFF/WEBP whose first chunk is VP8X with
 * the animation flag, and whose RIFF size matches the data — or null.
 */
internal fun animatedWebpSize(b: ByteArray): Pair<Int, Int>? {
    if (b.size < 30 || !isWebp(b) || (le32(b, 4).toLong() and 0xffffffffL) != (b.size - 8).toLong()) return null
    if (tag(b, 12) != "VP8X" || le32(b, 16) != 10 || (b[20].toInt() and 0x02) == 0) return null
    return le24(b, 24) + 1 to le24(b, 27) + 1
}

/** Whether an animated WebP can be saved as it is: within the server's 1 MiB and 64–512 px a side. */
internal fun isUploadableAnimatedWebp(b: ByteArray): Boolean {
    if (b.size > STICKER_UPLOAD_LIMIT) return false
    val (w, h) = animatedWebpSize(b) ?: return false
    return w in 64..512 && h in 64..512
}

/** The size to decode a [w]×[h] picture at so its longer side is at most [maxSide]. */
internal fun stickerTargetSize(w: Int, h: Int, maxSide: Int): Pair<Int, Int> {
    val long = maxOf(w, h)
    if (long <= maxSide) return w to h
    return maxOf(1, w * maxSide / long) to maxOf(1, h * maxSide / long)
}

/**
 * A looping drawable for an animated WebP sticker, decoded no larger than
 * [maxSide] px; null on Android 8 or for anything that isn't animated.
 */
internal fun animatedStickerDrawable(bytes: ByteArray, maxSide: Int): Drawable? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || animatedWebpSize(bytes) == null) return null
    return runCatching { decodeAnimated(bytes, maxSide) }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.P)
private fun decodeAnimated(bytes: ByteArray, maxSide: Int): Drawable? {
    // The drawable decodes frames from the buffer as it plays: give it its own copy,
    // since shared caches wipe their bytes on eviction.
    val source = android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes.copyOf()))
    val drawable = android.graphics.ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
        val (w, h) = stickerTargetSize(info.size.width, info.size.height, maxSide)
        decoder.setTargetSize(w, h)
    }
    val animated = drawable as? android.graphics.drawable.AnimatedImageDrawable ?: return null
    animated.repeatCount = android.graphics.drawable.AnimatedImageDrawable.REPEAT_INFINITE
    return animated
}

/** Shows a drawable from [animatedStickerDrawable], playing while it is on screen. */
@Composable
internal fun AnimatedStickerView(drawable: Drawable, label: String, modifier: Modifier = Modifier) {
    DisposableEffect(drawable) {
        (drawable as? Animatable)?.start()
        onDispose { (drawable as? Animatable)?.stop() }
    }
    AndroidView({ context ->
        ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = label
        }
    }, modifier, update = { view ->
        if (view.drawable !== drawable) view.setImageDrawable(drawable)
    })
}
