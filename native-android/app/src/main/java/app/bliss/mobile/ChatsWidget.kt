package app.bliss.mobile

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Shader
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import java.util.concurrent.Executors

private const val PLACES = 4

/** Pinned chats first, as in the list, then the newest. */
internal fun widgetChats(chats: List<Chat>) = chats.filter { !it.archived && !it.blocked && !it.official }
    .sortedWith(compareByDescending<Chat> { it.pinned }.thenByDescending { it.timestamp }).take(PLACES)

/** Up to four chats on the home screen, standing in the app's style. With the app lock on it shows nobody. */
class ChatsWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context, this)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) = refresh(context, this)

    companion object {
        private val painter = Executors.newSingleThreadExecutor { Thread(it, "bliss-widget") }
        private val asked = java.util.concurrent.atomic.AtomicBoolean()

        /** Something it shows changed. Several calls in a row draw it once. */
        internal fun refresh(context: Context, receiver: AppWidgetProvider? = null) {
            val app = context.applicationContext ?: return
            val manager = runCatching { AppWidgetManager.getInstance(app) }.getOrNull() ?: return
            val ids = runCatching { manager.getAppWidgetIds(ComponentName(app, ChatsWidget::class.java)) }.getOrNull() ?: return
            if (ids.isEmpty() || receiver == null && !asked.compareAndSet(false, true)) return
            val done = receiver?.goAsync()
            painter.execute {
                try {
                    if (receiver == null) { Thread.sleep(400); asked.set(false) }
                    val content = WidgetContent.read(app)
                    for (id in ids) manager.updateAppWidget(id, content.views(app, manager.getAppWidgetOptions(id)))
                } catch (e: Exception) {
                    android.util.Log.w("BlissWidget", "widget: ${e.javaClass.simpleName}")
                } finally { done?.finish() }
            }
        }
    }
}

internal class WidgetFace(val name: String, val unread: Int, val photo: Bitmap?, val action: String)

/** What the widget shows, read from this phone's copy only: it never asks the server. */
internal class WidgetContent(val style: AppStyle, val paint: AppPaint, val dark: Boolean, val faces: List<WidgetFace>, val note: String?) {
    companion object {
        fun read(app: Context): WidgetContent {
            val prefs = app.getSharedPreferences("connection", 0)
            val dark = when (prefs.getString("theme", null)) {
                ThemeMode.Dark.name -> true
                ThemeMode.Light.name -> false
                else -> app.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            }
            val style = AppStyle.named(prefs.getString("style", null))
            val paint = paints.find { it.name == prefs.getString("paint", null) } ?: paints.first()
            fun content(faces: List<WidgetFace>, note: String?) = WidgetContent(style, paint, dark, faces, note)
            if (app.getSharedPreferences("app-lock", 0).getBoolean("enabled", false)) return content(emptyList(), "Bliss is locked. Tap to open.")
            val tag = runCatching { backgroundSession(app)?.first?.sessionTag() }.getOrNull() ?: return content(emptyList(), "Tap to open Bliss")
            val offline = OfflineCache(app, slotSpace(AccountStore(app).active))
            try {
                val home = offline.get(tag, "home", LocalHome::class.java) ?: return content(emptyList(), "Tap to open Bliss")
                val faces = widgetChats(home.chats).map { chat ->
                    val photo = chat.avatar.takeIf { it.isNotEmpty() }?.let { runCatching { offline.get(tag, "avatar:$it", ByteArray::class.java) }.getOrNull() }
                        ?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                    WidgetFace(if (chat.self) "You" else chat.name.trim().substringBefore(' '), chat.unread, photo, openAction(chatToken(home.account.id, chat.id)))
                }
                return content(faces, if (faces.isEmpty()) "Your chats show here" else null)
            } finally { offline.close() }
        }
    }

    fun views(app: Context, options: Bundle?): RemoteViews {
        val density = app.resources.displayMetrics.density
        val upright = app.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
        fun side(first: String, second: String, usual: Int) = (options?.getInt(if (upright) first else second) ?: 0).takeIf { it > 0 } ?: usual
        val width = side(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 320)
        val height = side(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 130)
        val ink = (if (dark) Night.text else Look.ink).toArgb()
        // A picture sent to the launcher must stay small: never sharper than twice the plan.
        val sharp = density.coerceAtMost(2f)
        return RemoteViews(app.packageName, R.layout.chats_widget).apply {
            setImageViewBitmap(R.id.scene, background(width, height, sharp))
            setOnClickPendingIntent(R.id.scene, openBliss(app, Intent.ACTION_MAIN))
            setViewVisibility(R.id.note, if (note == null) View.GONE else View.VISIBLE)
            setTextViewText(R.id.note, note.orEmpty())
            setTextColor(R.id.note, ink)
            listOf(Triple(R.id.chat1, R.id.face1, R.id.name1), Triple(R.id.chat2, R.id.face2, R.id.name2),
                Triple(R.id.chat3, R.id.face3, R.id.name3), Triple(R.id.chat4, R.id.face4, R.id.name4)).forEachIndexed { i, (cell, face, name) ->
                val chat = faces.getOrNull(i)
                // Narrow: fewer, not smaller.
                val room = i < (width - 16) / 62
                setViewVisibility(cell, if (!room) View.GONE else if (chat == null) View.INVISIBLE else View.VISIBLE)
                if (chat == null || !room) return@forEachIndexed
                setImageViewBitmap(face, face(chat, density))
                setTextViewText(name, chat.name)
                setTextColor(name, ink)
                setContentDescription(cell, chat.name + if (chat.unread > 0) ", ${chat.unread} unread" else "")
                setOnClickPendingIntent(cell, openBliss(app, chat.action))
            }
        }
    }

    private fun picture(width: Int, height: Int, density: Float, draw: DrawScope.() -> Unit): Bitmap {
        val image = ImageBitmap((width * density).toInt().coerceAtLeast(1), (height * density).toInt().coerceAtLeast(1))
        CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(image), Size(image.width.toFloat(), image.height.toFloat()), draw)
        return image.asAndroidBitmap()
    }

    /** The sky, and the scene standing on the bottom edge under the names. */
    fun background(width: Int, height: Int, density: Float) = picture(width, height, density) {
        val card = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(26 * density))) }
        clipPath(card) {
            val sky = if (style == AppStyle.Classic) (if (dark) Night.canvas else paint.page) else style.sky(dark)
            drawRect(sky)
            val scene = style.scene(dark)
            if (scene == null) drawCircle(Brush.radialGradient(listOf(paint.bright.copy(alpha = if (dark) .25f else .55f), Color.Transparent),
                Offset(size.width * .85f, size.height), size.height), size.height, Offset(size.width * .85f, size.height))
            else {
                // The faces need the upper part: what is left below them decides how big the characters are.
                val one = minOf(size.width / 346f, (height - 84).coerceAtLeast(20) * density / 76f)
                var right = size.width
                while (right > 0f) {
                    translate(right - 346 * one, size.height - 140 * one) { scale(one, one, Offset.Zero) {
                        clipPath(Path().apply { addRect(Rect(0f, 64f, 346.5f, 262f)) }) { drawArt(scene, top = false) }
                    } }
                    right -= 346 * one
                }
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
