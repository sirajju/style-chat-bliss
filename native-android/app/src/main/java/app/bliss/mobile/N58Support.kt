package app.bliss.mobile

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.provider.CalendarContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.isSpecified
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.ByteArrayOutputStream

/** The signed-in accounts on this phone and which one is on screen. Not backed up. */
internal class AccountStore(context: Context) {
    private val prefs = context.getSharedPreferences("accounts", 0)
    var active: Int
        get() = prefs.getInt("active", 0).coerceIn(0, MAX_ACCOUNTS - 1)
        set(value) { prefs.edit().putInt("active", value.coerceIn(0, MAX_ACCOUNTS - 1)).commit() }
    fun list() = decodeAccounts(prefs.getString("list", null))
    fun save(list: List<SavedAccount>) { prefs.edit().putString("list", encodeAccounts(list)).commit() }
}

/** Settings › Chats › Text size and Chat font, stored on this phone only. */
internal object ChatText {
    val setting = MutableStateFlow(ChatTextSetting())
    fun load(context: Context) {
        val prefs = context.getSharedPreferences("connection", 0)
        setting.value = chatTextSetting(prefs.getString("text-size", null), prefs.getString("chat-font", null))
    }
    fun save(context: Context, value: ChatTextSetting) {
        setting.value = value
        context.getSharedPreferences("connection", 0).edit()
            .putString("text-size", value.size.name).putString("chat-font", value.font.name).apply()
    }
}

private val roundedFamily: FontFamily by lazy {
    // A rounded system font when the phone has one; Android falls back to the default sans-serif otherwise.
    runCatching { FontFamily(android.graphics.Typeface.create("sans-serif-rounded", android.graphics.Typeface.NORMAL)) }
        .getOrDefault(FontFamily.Default)
}

internal fun chatFontFamily(font: ChatFont): FontFamily = when (font) {
    ChatFont.System -> FontFamily.Default
    ChatFont.Rounded -> roundedFamily
    ChatFont.Serif -> FontFamily.Serif
    ChatFont.Monospace -> FontFamily.Monospace
}

private fun TextUnit.scaled(by: Float) = if (isSpecified) this * by else this

internal fun TextStyle.forChat(setting: ChatTextSetting) = copy(
    fontSize = fontSize.scaled(setting.size.scale), lineHeight = lineHeight.scaled(setting.size.scale),
    fontFamily = if (setting.font == ChatFont.System) fontFamily else chatFontFamily(setting.font))

/** Message text, quotes, captions and the composer follow the chat text size and font; the rest of the UI does not. */
@Composable
internal fun chatStyle(base: TextStyle): TextStyle {
    val setting by ChatText.setting.collectAsState()
    return base.forChat(setting)
}

internal fun Document.asPhoto() = if (!mime.startsWith("image/")) this
    else Document(uri, name, mime, size, bytes, once, kind, recording, duration, waveform, photo = true, backdrop = backdrop)

/** The photo turned the way its EXIF orientation says, as it will be sent; decoding alone ignores it. */
internal fun Bitmap.upright(jpeg: ByteArray): Bitmap {
    val orientation = runCatching { ExifInterface(jpeg.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        .getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    return if (orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED) this
        else Bitmap.createBitmap(this, 0, 0, width, height, orientationMatrix(orientation), true)
}

private fun orientationMatrix(orientation: Int) = Matrix().apply {
    when (orientation) {
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
        ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
        ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(-90f)
    }
}

/**
 * Re-encodes a photo as a JPEG at [quality]: the longest side within the limit, the orientation applied and
 * every EXIF field (location, camera) dropped. Null keeps the original: GIFs, PNG or WebP with transparency,
 * or anything that cannot be decoded.
 */
internal fun recompressPhoto(plain: ByteArray, mime: String, quality: PhotoQuality): ByteArray? {
    if (mime.lowercase() == "image/gif") return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(plain, 0, plain.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val orientation = if (mime.lowercase() == "image/jpeg") runCatching {
        ExifInterface(plain.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL) else ExifInterface.ORIENTATION_NORMAL
    val (width, height) = photoTarget(bounds.outWidth, bounds.outHeight, quality)
    val options = BitmapFactory.Options().apply { inSampleSize = decodeStep(maxOf(bounds.outWidth, bounds.outHeight), maxOf(width, height)) }
    val decoded = BitmapFactory.decodeByteArray(plain, 0, plain.size, options) ?: return null
    try {
        if (decoded.hasAlpha() && mime.lowercase() != "image/jpeg") return null
        val sized = if (decoded.width == width && decoded.height == height) decoded
            else Bitmap.createScaledBitmap(decoded, width, height, true)
        val upright = if (orientation == ExifInterface.ORIENTATION_NORMAL || orientation == ExifInterface.ORIENTATION_UNDEFINED) sized
            else Bitmap.createBitmap(sized, 0, 0, sized.width, sized.height, orientationMatrix(orientation), true)
        val out = ByteArrayOutputStream()
        check(upright.compress(Bitmap.CompressFormat.JPEG, quality.jpeg, out))
        if (upright !== sized) upright.recycle()
        if (sized !== decoded) sized.recycle()
        return out.toByteArray().takeIf { it.isNotEmpty() && it.size <= MEDIA_LIMIT }
    } finally { decoded.recycle() }
}

/** A status card thumbnail: a JPEG at most 96 px and 6 KB, as base64. Empty when it cannot be made small enough. */
internal fun statusThumb(bitmap: Bitmap?): String {
    bitmap ?: return ""
    val scale = 96f / maxOf(bitmap.width, bitmap.height)
    val small = if (scale >= 1f) bitmap else Bitmap.createScaledBitmap(bitmap,
        maxOf(1, (bitmap.width * scale).toInt()), maxOf(1, (bitmap.height * scale).toInt()), true)
    for (q in listOf(70, 55, 40, 25)) {
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, q, out)
        if (out.size() <= 6144) return java.util.Base64.getEncoder().encodeToString(out.toByteArray())
    }
    return ""
}

/** Add to calendar: the phone's calendar app with the event filled in. */
internal fun calendarIntent(card: MessageCard.Event): Intent = Intent(Intent.ACTION_INSERT)
    .setData(CalendarContract.Events.CONTENT_URI)
    .putExtra(CalendarContract.Events.TITLE, card.name)
    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, card.start * 1000)
    .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, (card.end ?: if (card.allDay) card.start + 86400 else card.start + 3600) * 1000)
    .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, card.allDay)
    .apply {
        if (card.place.isNotEmpty()) putExtra(CalendarContract.Events.EVENT_LOCATION, card.place)
        if (card.note.isNotEmpty()) putExtra(CalendarContract.Events.DESCRIPTION, card.note)
    }
