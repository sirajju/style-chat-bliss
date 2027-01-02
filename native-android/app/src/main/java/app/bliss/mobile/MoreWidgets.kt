package app.bliss.mobile

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.view.View
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt

// The days until a date, somebody's newest photo, three people to call, the character, a note to yourself and a voice message.

internal const val CALL = "app.bliss.mobile.CALL."
internal const val VOICE = "app.bliss.mobile.VOICE."
/** Not for [MainActivity]: writing a note doesn't open Bliss. */
internal const val NOTE = "app.bliss.mobile.NOTE"

class CountdownWidget : BlissWidget()
class PhotoWidget : BlissWidget()
class CallsWidget : BlissWidget()
class BuddyWidget : BlissWidget()
class NoteWidget : BlissWidget()
class VoiceWidget : BlissWidget()

internal class WidgetDays(val name: String, val left: Long, val action: String)
internal class WidgetPhoto(val from: String, val picture: Bitmap?, val frame: MediaFrame?, val caption: String, val action: String)
/** [name]: null while the app lock hides it. */
internal class WidgetVoice(val name: String?, val action: String)

/** The chat a widget was made for, or the one whose day comes first. */
internal fun readDays(app: Context, offline: OfflineCache, tag: String, home: LocalHome, chosen: Map<Int, String?>): Map<Int, WidgetDays> {
    if (chosen.isEmpty()) return emptyMap()
    val today = java.time.LocalDate.now()
    val all = home.chats.filter { !it.blocked && it.countdown != null && it.countdown != "0" }.mapNotNull { chat ->
        val item = runCatching { offline.get(tag, "countdown:${chat.id}", Countdown::class.java) }.getOrNull()?.takeIf { it.message == chat.countdown }
        item?.left(today)?.let { WidgetDays(item.name, it, openAction(chatToken(home.account.id, chat.id))) }
    }
    return chosen.mapNotNull { (id, token) -> (if (token == null) all.minByOrNull { it.left } else all.find { it.action == openAction(token) })?.let { id to it } }.toMap()
}

/** Who a widget without a choice is for. It stays with them, also when somebody else moves to the top of the list. */
private fun settle(app: Context, home: LocalHome, id: Int, token: String?) = favourite(home.chats, home.account.id, token)?.also {
    if (token == null) Widgets.choose(app, id, chatToken(home.account.id, it.id))
}

internal fun readVoices(app: Context, home: LocalHome, chosen: Map<Int, String?>) = chosen.mapNotNull { (id, token) ->
    settle(app, home, id, token)?.let { id to WidgetVoice(it.name.trim().substringBefore(' '), VOICE + chatToken(home.account.id, it.id)) }
}.toMap()

/** Photos somebody else sent, to keep: none that disappear, and none to see only once. */
internal fun Entry.forWidget() = !own && !system && !deleted && readable && expires == 0L && once == null && !viewOnce && media?.let { it.image && it.kind == null && !it.once } == true

/** The newest one that is on this phone already; nothing is downloaded for it. */
internal fun readPhotos(app: Context, offline: OfflineCache, tag: String, home: LocalHome, chosen: Map<Int, String?>, now: Long) = chosen.mapNotNull { (id, token) ->
    settle(app, home, id, token)?.let { chat ->
        val row = offline.messages(tag, chat.id).filter { it.forWidget() }.sortedByDescending { it.timestamp }.find { offline.saved(tag, chat.id, it) }
        val picture = row?.let { runCatching { offline.encrypted(tag, chat.id, it)?.let(checkNotNull(it.media)::open)?.let { plain -> try { scaledPhoto(plain, 400) } finally { plain.fill(0) } } }.getOrNull() }
        id to WidgetPhoto(chat.name.trim().substringBefore(' '), picture, row?.media?.frame, row?.text.orEmpty(), openAction(chatToken(home.account.id, chat.id)))
    }
}.toMap()

private fun Context.sharp(most: Float = 2f) = resources.displayMetrics.density.coerceAtMost(most)

internal fun WidgetContent.countdown(app: Context, sheet: WidgetSheet, width: Int, height: Int, id: Int) {
    val item = days[id]
    sheet.picture(R.id.scene, background(width, height, app.sharp()))
    say(sheet, note ?: if (item == null) "Choose Countdown in the menu of a chat." else null, R.id.words)
    sheet.tap(R.id.scene, item?.action ?: Intent.ACTION_MAIN)
    if (item == null) return
    sheet.tap(R.id.words, item.action)
    sheet.words(R.id.name, item.name, ink)
    sheet.words(R.id.time, if (item.left == 0L) "Today!" else "${item.left}", ink)
    sheet.words(R.id.text, if (item.left == 1L) "day to go" else "days to go", ink.copy(alpha = .8f))
    sheet.show(R.id.text, if (item.left == 0L) View.GONE else View.VISIBLE)
}

/** In its frame, or with round corners. */
private fun DrawScope.photo(item: WidgetPhoto, image: Bitmap) {
    val ratio = framedRatio(image)
    fun DrawScope.part(hole: Rect, corner: Float) = clipPath(Path().apply { addRoundRect(RoundRect(hole, CornerRadius(corner))) }) {
        val one = maxOf(hole.width / image.width, hole.height / image.height)
        val wide = image.width * one; val high = image.height * one
        drawImage(image.asImageBitmap(), dstOffset = IntOffset((hole.center.x - wide / 2).roundToInt(), (hole.center.y - high / 2).roundToInt()), dstSize = IntSize(wide.roundToInt(), high.roundToInt()))
    }
    val frame = item.frame
    if (frame == null) {
        val fit = if (size.width / size.height > ratio) Size(size.height * ratio, size.height) else Size(size.width, size.width / ratio)
        part(Rect(Offset((size.width - fit.width) / 2, (size.height - fit.height) / 2), fit), 22 * density)
    } else {
        // Room around it for a tail or a heart.
        val fit = frame.fit(Size(size.width * .9f, size.height * .94f), ratio)
        inset((size.width - fit.width) / 2, (size.height - fit.height) / 2) {
            frameBehind(frame)
            part(frame.hole(size), frame.corner * size.width / 300f)
            frameInFront(frame, item.caption)
        }
    }
}

internal fun WidgetContent.latestPhoto(app: Context, sheet: WidgetSheet, width: Int, height: Int, id: Int) {
    val item = photos[id]
    val image = item?.picture
    sheet.picture(R.id.scene, if (image == null) background(width, height, app.sharp()) else picture(width, height, app.sharp()) { photo(item, image) })
    say(sheet, note ?: if (item == null) "Open a chat's menu and choose Add to home screen." else if (image == null) "The next photo ${item.from} sends you shows here." else null)
    if (image != null) sheet.label(R.id.scene, "The newest photo from ${item.from}")
    sheet.tap(R.id.scene, item?.action ?: Intent.ACTION_MAIN)
}

internal fun WidgetContent.quickCalls(app: Context, sheet: WidgetSheet, width: Int, height: Int) {
    sheet.picture(R.id.scene, background(width, height, app.sharp(), scenery = false))
    sheet.tap(R.id.scene, Intent.ACTION_MAIN)
    say(sheet, note ?: if (calls.isEmpty()) "The people you chat with show here." else null)
    listOf(Triple(R.id.chat1, R.id.face1, R.id.name1), Triple(R.id.chat2, R.id.face2, R.id.name2), Triple(R.id.chat3, R.id.face3, R.id.name3)).forEachIndexed { i, (cell, face, name) ->
        val who = calls.getOrNull(i)?.takeIf { i < width / 84 }
        sheet.show(cell, if (who == null) View.GONE else View.VISIBLE)
        if (who == null) return@forEachIndexed
        sheet.picture(face, face(who, app.sharp(3f)))
        sheet.words(name, who.name, ink)
        sheet.label(cell, "Call ${who.name}")
        sheet.tap(cell, who.action)
    }
}

internal fun WidgetContent.buddy(app: Context, sheet: WidgetSheet, width: Int, height: Int) {
    sheet.show(R.id.note, View.GONE)
    sheet.label(R.id.scene, if (letters == 0) "Nothing unread" else if (letters == 1) "1 unread chat" else "$letters unread chats")
    sheet.tap(R.id.scene, Intent.ACTION_MAIN)
    sheet.picture(R.id.scene, picture(width, height, app.sharp()) {
        clipPath(Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(26 * density))) }) {
            drawRect(if (style == AppStyle.Classic) paint.bright.copy(alpha = if (dark) .25f else .45f).let { it.compositeOver(if (dark) Night.canvas else Color.White) } else style.sky(dark))
            val look = BuddyLook(if (style == AppStyle.Classic) "Garden" else style.look)
            val one = minOf(size.width / 120f, size.height / 116f)
            translate(size.width / 2, size.height - 20 * one) { scale(one, one, Offset.Zero) {
                drawRect(paint.bright, Offset(-size.width, 4f), Size(size.width * 2, 60f))
                translate(look.shift, 6f) { scale(1.05f, 1.05f, Offset.Zero) { drawBuddy(look, Stance(), if (letters == 0) Mood.Sleepy else Mood.Happy, Wear.None, 0f) } }
                val envelope = art("Letter")
                // The first lies on top; more than three would hide the character.
                if (envelope != null) for (i in minOf(letters, 3) - 1 downTo 0) translate(36f - i * 6, -66f - i * 7) { scale(.9f, .9f, Offset.Zero) { drawArt(envelope) } }
            } }
        }
    })
}

internal fun WidgetContent.noteToSelf(app: Context, sheet: WidgetSheet, width: Int, height: Int) {
    sheet.picture(R.id.scene, picture(width, height, app.sharp()) {
        drawRoundRect(if (style == AppStyle.Classic) (if (dark) Night.canvas else paint.page) else style.sky(dark), cornerRadius = CornerRadius(26 * density))
        val tall = minOf(46f, height - 20f) * density
        val edge = 14 * density
        val round = Offset(size.width - edge - tall / 2, center.y)
        drawRoundRect(if (dark) Night.canvas else Color.White, Offset(edge, center.y - tall / 2), Size(size.width - edge * 2 - tall - 10 * density, tall), CornerRadius(tall / 2))
        drawCircle(paint.bright, tall / 2, round)
        icon(app, R.drawable.ic_pencil, paint.onAccent, round, tall * .46f)
    })
    sheet.words(R.id.text, "Note to self", ink.copy(alpha = .8f))
    sheet.label(R.id.scene, "Write a note to yourself")
    sheet.tap(R.id.scene, if (film == null) Intent.ACTION_MAIN else NOTE)
}

internal fun WidgetContent.voice(app: Context, sheet: WidgetSheet, width: Int, height: Int, id: Int) {
    val item = voices[id]
    val words = height >= 96 && width >= 84
    val side = minOf(width, height - if (words) 22 else 0).coerceIn(40, 150)
    sheet.picture(R.id.face, picture(side, side, app.sharp(2.5f)) {
        val round = size.minDimension / 2
        drawCircle(paint.bright, round)
        drawCircle(if (dark) Night.canvas else Color.White, round * .9f)
        drawCircle(if (style == AppStyle.Classic) paint.bright.copy(alpha = .3f) else style.sky(dark), round * .84f)
        icon(app, R.drawable.ic_mic, ink, center, round * .8f)
    })
    val name = if (item?.name == null) "Voice note" else "Voice to ${item.name}"
    sheet.show(R.id.name, if (words) View.VISIBLE else View.GONE)
    sheet.words(R.id.name, name, null)
    sheet.label(android.R.id.background, if (item?.name == null) "Record a voice note" else "Record a voice note for ${item.name}")
    sheet.tap(android.R.id.background, item?.action ?: Intent.ACTION_MAIN)
}

/** What the launcher's list shows. */
internal fun WidgetContent.sample(): WidgetContent {
    val faces = listOf("Maya" to 2, "Leo" to 0, "Alex" to 1, "Sam" to 0).map { (name, unread) -> WidgetFace(name, unread, null, Intent.ACTION_MAIN) }
    val view = picture(180, 240, 1f) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF5B80B8), Color(0xFFDFAE86)), endY = size.height * .75f))
        drawCircle(Color(0xFFFFE3A8), 21f, Offset(60f, 110f))
        drawPath(Path().apply { moveTo(0f, 156f); quadraticTo(70f, 120f, 130f, 170f); lineTo(180f, 205f); lineTo(180f, 240f); lineTo(0f, 240f); close() }, Color(0xFF48704F))
        drawPath(Path().apply { moveTo(36f, 240f); quadraticTo(70f, 160f, 180f, 166f); lineTo(180f, 240f); close() }, Color(0xFF2F4D3A))
    }
    return WidgetContent(style, paint, dark, faces, null, mapOf(0 to WidgetPerson(WidgetFace("Maya", 2, null, Intent.ACTION_MAIN), "See you tomorrow!", Intent.ACTION_MAIN)),
        WidgetReminder("Mon 4 Jan, 9:00 am", "Did you book the tickets?", "Maya", Intent.ACTION_MAIN), Intent.ACTION_MAIN,
        mapOf(0 to WidgetDays("Weekend trip", 12, Intent.ACTION_MAIN)), mapOf(0 to WidgetPhoto("Maya", view, MediaFrame.Lovely, "", Intent.ACTION_MAIN)),
        mapOf(0 to WidgetVoice("Maya", Intent.ACTION_MAIN)), faces.take(3).map { WidgetFace(it.name, 0, null, Intent.ACTION_MAIN) }, 1)
}
