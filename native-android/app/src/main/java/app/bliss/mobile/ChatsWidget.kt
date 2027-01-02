package app.bliss.mobile

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Shader
import android.view.View
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

private const val PLACES = 4

/** Pinned chats first, as in the list, then the newest. */
internal fun widgetChats(chats: List<Chat>, places: Int = PLACES) = chats.filter { !it.archived && !it.blocked && !it.official }
    .sortedWith(compareByDescending<Chat> { it.pinned }.thenByDescending { it.timestamp }).take(places)

/** Up to four chats on the home screen, standing in the app's style. With the app lock on it shows nobody. */
class ChatsWidget : BlissWidget() {
    companion object { internal fun refresh(context: Context) = Widgets.refresh(context) }
}

internal class WidgetFace(val name: String, val unread: Int, val photo: Bitmap?, val action: String)

/** What the widget shows, read from this phone's copy only: it never asks the server. */
internal class WidgetContent(val style: AppStyle, val paint: AppPaint, val dark: Boolean, val faces: List<WidgetFace>, val note: String?,
                             /** By widget. */ val people: Map<Int, WidgetPerson> = emptyMap(), val reminder: WidgetReminder? = null,
                             /** What the selfie button asks for; null while signed out. */ val film: String? = null,
                             /** By widget, like the people. */ val days: Map<Int, WidgetDays> = emptyMap(), val photos: Map<Int, WidgetPhoto> = emptyMap(),
                             val voices: Map<Int, WidgetVoice> = emptyMap(),
                             /** The three to call. */ val calls: List<WidgetFace> = emptyList(), /** Chats with something unread. */ val letters: Int = 0) {
    companion object {
        /** Who is signed in, or null. */
        private fun owner(app: Context): String? = runCatching {
            val tag = backgroundSession(app)?.first?.sessionTag() ?: return null
            val offline = OfflineCache(app, slotSpace(AccountStore(app).active))
            try { offline.get(tag, "home", LocalHome::class.java)?.account?.id } finally { offline.close() }
        }.getOrNull()

        /** In the colours of the app, with nobody in it. */
        private fun plain(app: Context): WidgetContent {
            val prefs = app.getSharedPreferences("connection", 0)
            val dark = when (prefs.getString("theme", null)) {
                ThemeMode.Dark.name -> true
                ThemeMode.Light.name -> false
                else -> app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            val style = AppStyle.named(prefs.getString("style", null))
            val paint = paints.find { it.name == prefs.getString("paint", null) } ?: paints.first()
            return WidgetContent(style, paint, dark, emptyList(), null)
        }

        /** Made-up people, for the launcher's list. */
        fun sample(app: Context) = plain(app).sample()

        /** [ids]: the widgets on the home screen, by kind. Only what those show is read. */
        fun read(app: Context, ids: Map<Class<out BlissWidget>, List<Int>>): WidgetContent {
            val look = plain(app)
            val style = look.style; val paint = look.paint; val dark = look.dark
            fun chosen(kind: Class<out BlissWidget>) = ids[kind].orEmpty().associateWith { Widgets.chosen(app, it) }
            fun content(faces: List<WidgetFace>, note: String?) = WidgetContent(style, paint, dark, faces, note)
            if (app.getSharedPreferences("app-lock", 0).getBoolean("enabled", false)) 
                return WidgetContent(style, paint, dark, emptyList(), "Bliss is locked. Tap to open.", film = owner(app)?.let { SELFIE + selfieToken(it) },
                    voices = chosen(VoiceWidget::class.java).mapNotNull { (id, token) -> token?.let { id to WidgetVoice(null, VOICE + it) } }.toMap())
            val tag = runCatching { backgroundSession(app)?.first?.sessionTag() }.getOrNull() ?: return content(emptyList(), "Tap to open Bliss")
            val offline = OfflineCache(app, slotSpace(AccountStore(app).active))
            try {
                val home = offline.get(tag, "home", LocalHome::class.java) ?: return content(emptyList(), "Tap to open Bliss")
                fun face(chat: Chat): WidgetFace {
                    val photo = chat.avatar.takeIf { it.isNotEmpty() }?.let { runCatching { offline.get(tag, "avatar:$it", ByteArray::class.java) }.getOrNull() }
                        ?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    return WidgetFace(if (chat.self) "You" else chat.name.trim().substringBefore(' '), chat.unread, photo, openAction(chatToken(home.account.id, chat.id)))
                }
                val faces = widgetChats(home.chats).map(::face)
                val now = System.currentTimeMillis() / 1000
                val people = chosen(FavouriteWidget::class.java).mapNotNull { (id, token) -> favourite(home.chats, home.account.id, token)?.let { chat ->
                    val last = offline.messages(tag, chat.id).lastOrNull { !it.system && !it.deleted && (it.expires == 0L || it.expires > now) }
                    id to WidgetPerson(face(chat), last?.let { (if (it.own) "You: " else "") + alertText(it) } ?: "Say hello", VIDEO + chatToken(home.account.id, chat.id))
                } }.toMap()
                val next = if (ReminderWidget::class.java !in ids) null else nextReminder(Reminders(app).all(), now)?.let { alarm ->
                    val chat = home.chats.find { it.id == alarm.chat }
                    val row = offline.messages(tag, alarm.chat, (alarm.message.toLong() + 1).toString()).find { it.id == alarm.message }?.takeIf { it.readable && !it.deleted }
                    WidgetReminder(reminderTime(alarm.next ?: alarm.due, now), row?.let(::alertText) ?: "Tap to see the message.", chat?.name.orEmpty(), reminderAction(alarm.token))
                }
                return WidgetContent(style, paint, dark, faces, if (faces.isEmpty()) "Your chats show here" else null, people, next, SELFIE + selfieToken(home.account.id),
                    readDays(app, offline, tag, home, chosen(CountdownWidget::class.java)), readPhotos(app, offline, tag, home, chosen(PhotoWidget::class.java), now),
                    readVoices(app, home, chosen(VoiceWidget::class.java)),
                    if (CallsWidget::class.java !in ids) emptyList() else widgetChats(home.chats.filter { !it.self && !it.group }, 3)
                        .map { chat -> face(chat).let { WidgetFace(it.name, 0, it.photo, CALL + chatToken(home.account.id, chat.id)) } },
                    widgetChats(home.chats, Int.MAX_VALUE).count { it.unread > 0 && !it.muted(now) })
            } finally { offline.close() }
        }
    }

    fun chats(app: Context, sheet: WidgetSheet, width: Int, height: Int) {
        val density = app.resources.displayMetrics.density
        // A picture sent to the launcher must stay small: never sharper than twice the plan.
        sheet.picture(R.id.scene, background(width, height, density.coerceAtMost(2f)))
        sheet.tap(R.id.scene, Intent.ACTION_MAIN)
        say(sheet, note)
        listOf(Triple(R.id.chat1, R.id.face1, R.id.name1), Triple(R.id.chat2, R.id.face2, R.id.name2),
            Triple(R.id.chat3, R.id.face3, R.id.name3), Triple(R.id.chat4, R.id.face4, R.id.name4)).forEachIndexed { i, (cell, face, name) ->
            val chat = faces.getOrNull(i)
            // Narrow: fewer, not smaller.
            val room = i < (width - 16) / 62
            sheet.show(cell, if (!room) View.GONE else if (chat == null) View.INVISIBLE else View.VISIBLE)
            if (chat == null || !room) return@forEachIndexed
            sheet.picture(face, face(chat, density))
            sheet.words(name, chat.name, ink)
            sheet.label(cell, chat.name + if (chat.unread > 0) ", ${chat.unread} unread" else "")
            sheet.tap(cell, chat.action)
        }
    }

    fun picture(width: Int, height: Int, density: Float, draw: DrawScope.() -> Unit): Bitmap {
        val image = ImageBitmap((width * density).toInt().coerceAtLeast(1), (height * density).toInt().coerceAtLeast(1))
        CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), Size(image.width.toFloat(), image.height.toFloat()), draw)
        return image.asAndroidBitmap()
    }

    /** The sky, and the scene standing on the bottom edge under the names. */
    fun background(width: Int, height: Int, density: Float, /** Kept free at the right, for buttons. */ free: Int = 0, /** False: only the colour of the sky, for the low ones. */ scenery: Boolean = true,
                   /** The characters stand at the right only, clear of words at the left. */ lone: Boolean = false) = picture(width, height, density) {
        val card = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(26 * density))) }
        clipPath(card) {
            val sky = if (style == AppStyle.Classic) (if (dark) Night.canvas else paint.page) else style.sky(dark)
            drawRect(sky)
            if (!scenery) return@clipPath
            val scene = style.scene(dark)?.standing
            if (scene == null) drawCircle(Brush.radialGradient(listOf(paint.bright.copy(alpha = if (dark) .25f else .55f), Color.Transparent),
                Offset(size.width * .85f, size.height), size.height), size.height, Offset(size.width * .85f, size.height))
            else {
                // The faces need the upper part: what is left below them decides how big the characters are.
                // A tall tree may reach up behind the names a little, but never out of the widget.
                val room = (height - 84).coerceAtLeast(20) * density
                val one = minOf(size.width / 346f, room / 76f, (room + 16 * density) / (142 - scene.head))
                // The ground goes on over the whole width. The characters only stand where they fit in one piece.
                fun put(right: Float, draw: DrawScope.() -> Unit) = translate(right - 346 * one, size.height - 140 * one) { scale(one, one, Offset.Zero, draw) }
                val begin = size.width - free * density
                var right = begin
                do {
                    val end = if (right == begin) 400f else 346.5f
                    put(right) { clipRect(-60f, 0f, end, 262f) { drawArt(scene) } }
                    right -= 346 * one
                } while (!lone && right - (346 - scene.start) * one > 0)
                // Every other one mirrored, so the ground never breaks.
                fun ground(at: Float, flip: Boolean) = put(at) { clipRect(0f, 0f, 346.5f, 262f) { scale(if (flip) -1f else 1f, 1f, Offset(173f, 0f)) { drawArt(scene.floor) } } }
                if (free > 0) ground(begin + 346 * one, true)
                var flip = true
                while (right > 0f) { ground(right, flip); flip = !flip; right -= 346 * one }
            }
        }
    }

    /** A profile picture with what the style adds to it, and the unread count. */
    fun face(chat: WidgetFace, density: Float) = picture(58, 58, density) {
        val (fill, ink) = Look.avatarTint(chat.name, dark)
        val middle = Offset(size.width / 2, size.height / 2 + 4 * density)
        val round = 20.5f * density
        fun extra(part: String) { art(style.name + part)?.let { translate(middle.x, middle.y) { scale(round / 23f, round / 23f, Offset.Zero) { drawArt(it, own = fill) } } } }
        extra("Under")
        drawCircle(fill, round, middle)
        drawIntoCanvas { canvas ->
            val brush = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (chat.photo != null) {
                brush.shader = BitmapShader(chat.photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    val part = round * 2 / minOf(chat.photo.width, chat.photo.height)
                    setLocalMatrix(android.graphics.Matrix().apply { setScale(part, part); postTranslate(middle.x - round, middle.y - round) })
                }
                canvas.nativeCanvas.drawCircle(middle.x, middle.y, round, brush)
            } else canvas.nativeCanvas.write(initials(chat.name), middle.x, middle.y, 17 * density, ink, brush)
            if (chat.unread > 0) {
                val spot = Offset(middle.x + round * .78f, middle.y + round * .72f)
                brush.shader = null
                brush.color = (if (dark) Night.canvas else Color.White).toArgb()
                canvas.nativeCanvas.drawCircle(spot.x, spot.y, 10 * density, brush)
                brush.color = paint.bright.toArgb()
                canvas.nativeCanvas.drawCircle(spot.x, spot.y, 8.5f * density, brush)
                canvas.nativeCanvas.write(if (chat.unread > 9) "9+" else "${chat.unread}", spot.x, spot.y, 10 * density, paint.onAccent, brush)
            }
        }
        extra("Over")
    }

    private fun android.graphics.Canvas.write(text: String, x: Float, y: Float, size: Float, ink: Color, brush: Paint) {
        brush.color = ink.toArgb()
        brush.textSize = size
        brush.textAlign = Paint.Align.CENTER
        brush.typeface = android.graphics.Typeface.DEFAULT_BOLD
        drawText(text, x, y - (brush.ascent() + brush.descent()) / 2, brush)
    }
}
