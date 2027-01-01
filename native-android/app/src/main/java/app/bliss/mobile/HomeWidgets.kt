package app.bliss.mobile

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import java.util.concurrent.Executors

// The home screen widgets besides the row of chats: one person, the next reminder, and a button that films.

internal const val SELFIE = "app.bliss.mobile.SELFIE."
internal const val VIDEO = "app.bliss.mobile.VIDEO."
private const val PINNED = "app.bliss.mobile.PINNED."

/** Draws all of them, off the main thread. */
internal object Widgets {
    private val painter = Executors.newSingleThreadExecutor { Thread(it, "bliss-widget") }
    private val asked = java.util.concurrent.atomic.AtomicBoolean()
    private val kinds = listOf(ChatsWidget::class.java, FavouriteWidget::class.java, ReminderWidget::class.java, SelfieWidget::class.java)

    /** Something they show changed. Several calls in a row draw them once. */
    fun refresh(context: Context, receiver: AppWidgetProvider? = null) {
        val app = context.applicationContext ?: return
        val manager = runCatching { AppWidgetManager.getInstance(app) }.getOrNull() ?: return
        val ids = runCatching { kinds.map { manager.getAppWidgetIds(ComponentName(app, it)) } }.getOrNull() ?: return
        if (ids.all { it.isEmpty() } || receiver == null && !asked.compareAndSet(false, true)) return
        val done = receiver?.goAsync()
        painter.execute {
            try {
                if (receiver == null) { Thread.sleep(400); asked.set(false) }
                val content = WidgetContent.read(app, ids[1].associateWith { chosen(app, it) }, ids[2].isNotEmpty())
                fun each(kind: Int, views: (Int, Bundle?) -> RemoteViews) = ids[kind].forEach { manager.updateAppWidget(it, views(it, manager.getAppWidgetOptions(it))) }
                each(0) { _, options -> content.views(app, options) }
                each(1) { id, options -> content.personViews(app, options, id) }
                each(2) { _, options -> content.reminderViews(app, options) }
                each(3) { _, options -> content.selfieViews(app, options) }
            } catch (e: Exception) {
                android.util.Log.w("BlissWidget", "widget: ${e.javaClass.simpleName}")
            } finally { done?.finish() }
        }
    }

    /** Which chat a widget was made for, as the digest the app recognises. None: the first in the list. */
    private fun choices(app: Context) = app.getSharedPreferences("widget-people", 0)
    fun chosen(app: Context, id: Int): String? = choices(app).getString("$id", null)
    fun choose(app: Context, id: Int, token: String?) = choices(app).edit().apply { if (token == null) remove("$id") else putString("$id", token) }.apply()

    fun canAdd(context: Context) = runCatching { AppWidgetManager.getInstance(context).isRequestPinAppWidgetSupported }.getOrDefault(false)

    /** Android asks where to put it. [token]: the person it is for. */
    fun add(context: Context, kind: Class<out AppWidgetProvider>, token: String? = null): Boolean = runCatching {
        // Android writes the new widget's number into this intent, so it can't be a fixed one. It names our own receiver.
        val made = token?.let { PendingIntent.getBroadcast(context, 0, Intent(context, FavouriteWidget::class.java).setAction(PINNED + it),
            PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0) }
        AppWidgetManager.getInstance(context).requestPinAppWidget(ComponentName(context, kind), null, made)
    }.getOrDefault(false)

    fun pinned(app: Context, intent: Intent): Boolean {
        val token = intent.action?.takeIf { it.startsWith(PINNED) }?.removePrefix(PINNED) ?: return false
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) choose(app, id, token)
        return true
    }
}

abstract class BlissWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.refresh(context, this)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) = Widgets.refresh(context, this)
}

/** One person: their last message, and buttons to write or call. */
class FavouriteWidget : BlissWidget() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Widgets.pinned(context, intent)) Widgets.refresh(context, this) else super.onReceive(context, intent)
    }
    override fun onDeleted(context: Context, ids: IntArray) = ids.forEach { Widgets.choose(context, it, null) }
}
class ReminderWidget : BlissWidget()
class SelfieWidget : BlissWidget()

internal class WidgetPerson(val face: WidgetFace, val text: String, val call: String)
internal class WidgetReminder(val time: String, val text: String, val chat: String, val action: String)

/** Whoever the widget was made for; without a choice the first person of the list. */
internal fun favourite(chats: List<Chat>, owner: String, token: String?): Chat? {
    val people = widgetChats(chats.filter { !it.self && !it.group }, Int.MAX_VALUE)
    return if (token == null) people.firstOrNull() else chats.find { !it.group && !it.blocked && chatToken(owner, it.id) == token }
}

/** The next one to ring, or the last one still waiting to be dealt with. */
internal fun nextReminder(rows: List<Alarm>, now: Long): Alarm? {
    val open = rows.filter { it.next != 0L }
    fun Alarm.at() = next ?: due
    return open.filter { it.at() > now }.minByOrNull { it.at() } ?: open.maxByOrNull { it.at() }
}

private fun size(app: Context, options: Bundle?, width: Int, height: Int): Pair<Int, Int> {
    val upright = app.resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
    fun side(first: String, second: String, usual: Int) = (options?.getInt(if (upright) first else second) ?: 0).takeIf { it > 0 } ?: usual
    return side(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, width) to
        side(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, height)
}

internal val WidgetContent.ink get() = if (dark) Night.text else Look.ink

private fun RemoteViews.note(content: WidgetContent, text: String?, vararg rest: Int) {
    setViewVisibility(R.id.note, if (text == null) View.GONE else View.VISIBLE)
    setTextViewText(R.id.note, text.orEmpty())
    setTextColor(R.id.note, content.ink.toArgb())
    rest.forEach { setViewVisibility(it, if (text == null) View.VISIBLE else View.GONE) }
}

internal fun WidgetContent.personViews(app: Context, options: Bundle?, id: Int): RemoteViews {
    val (width, height) = size(app, options, 250, 130)
    val density = app.resources.displayMetrics.density
    val person = people[id]
    return RemoteViews(app.packageName, R.layout.favourite_widget).apply {
        setImageViewBitmap(R.id.scene, background(width, height, density.coerceAtMost(2f), if (person == null) 0 else 112))
        note(this@personViews, note ?: if (person == null) "Open a chat's menu and choose Add to home screen." else null, R.id.person, R.id.buttons)
        setOnClickPendingIntent(R.id.scene, openBliss(app, person?.face?.action ?: Intent.ACTION_MAIN))
        if (person == null) return@apply
        setImageViewBitmap(R.id.face, face(person.face, density))
        setTextViewText(R.id.name, person.face.name)
        setTextColor(R.id.name, ink.toArgb())
        setTextViewText(R.id.text, person.text)
        setTextColor(R.id.text, ink.copy(alpha = .8f).toArgb())
        setImageViewBitmap(R.id.write, button(app, R.drawable.ic_messagecircle, density))
        setImageViewBitmap(R.id.call, button(app, R.drawable.ic_video, density))
        setContentDescription(R.id.write, "Message ${person.face.name}")
        setContentDescription(R.id.call, "Video call ${person.face.name}")
        setOnClickPendingIntent(R.id.person, openBliss(app, person.face.action))
        setOnClickPendingIntent(R.id.write, openBliss(app, person.face.action))
        setOnClickPendingIntent(R.id.call, openBliss(app, person.call))
    }
}

internal fun WidgetContent.reminderViews(app: Context, options: Bundle?): RemoteViews {
    val (width, height) = size(app, options, 250, 130)
    val next = reminder
    return RemoteViews(app.packageName, R.layout.reminder_widget).apply {
        setImageViewBitmap(R.id.scene, background(width, height, app.resources.displayMetrics.density.coerceAtMost(2f)))
        note(this@reminderViews, note ?: if (next == null) "No reminders. Hold a message and choose Remind me." else null, R.id.words)
        setOnClickPendingIntent(R.id.scene, openBliss(app, next?.action ?: Intent.ACTION_MAIN))
        if (next == null) return@apply
        setOnClickPendingIntent(R.id.words, openBliss(app, next.action))
        listOf(R.id.time to next.time, R.id.text to next.text, R.id.chat to next.chat).forEach { (place, words) ->
            setTextViewText(place, words)
            setTextColor(place, (if (place == R.id.chat) ink.copy(alpha = .75f) else ink).toArgb())
        }
    }
}

internal fun WidgetContent.selfieViews(app: Context, options: Bundle?): RemoteViews {
    val (width, height) = size(app, options, 80, 90)
    val words = height >= 96 && width >= 84
    return RemoteViews(app.packageName, R.layout.selfie_widget).apply {
        setImageViewBitmap(R.id.face, selfie(app, minOf(width, height - if (words) 22 else 0).coerceIn(40, 150), app.resources.displayMetrics.density.coerceAtMost(2.5f)))
        setViewVisibility(R.id.name, if (words) View.VISIBLE else View.GONE)
        setContentDescription(android.R.id.background, "Record a selfie video")
        setOnClickPendingIntent(android.R.id.background, openBliss(app, film ?: Intent.ACTION_MAIN))
    }
}

/** A round button in the colour of the app. */
internal fun WidgetContent.button(app: Context, icon: Int, density: Float) = picture(44, 44, density) {
    drawCircle(paint.bright, 21 * density)
    icon(app, icon, paint.onAccent, center, 20 * density)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.icon(app: Context, icon: Int, tint: Color, at: Offset, side: Float) {
    val drawing = app.getDrawable(icon)?.mutate() ?: return
    drawing.setTint(tint.toArgb())
    drawing.setBounds((at.x - side / 2).toInt(), (at.y - side / 2).toInt(), (at.x + side / 2).toInt(), (at.y + side / 2).toInt())
    drawIntoCanvas { drawing.draw(it.nativeCanvas) }
}

/** The character of the style in a bright ring, waving at the camera. */
internal fun WidgetContent.selfie(app: Context, side: Int, density: Float) = picture(side, side, density) {
    val round = size.minDimension / 2
    drawCircle(paint.bright, round)
    drawCircle(if (dark) Night.canvas else Color.White, round * .9f)
    val inside = Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, round * .84f)) }
    drawPath(inside, if (style == AppStyle.Classic) paint.bright.copy(alpha = .3f) else style.sky(dark))
    if (style == AppStyle.Classic) icon(app, R.drawable.ic_video, ink, center, round * .8f)
    else clipPath(inside) {
        val look = BuddyLook(style.look)
        val one = round * 1.2f / look.tall.coerceAtLeast(56f)
        translate(center.x + look.shift * one * .4f, center.y + round * .62f) { scale(one, Offset.Zero) { drawBuddy(look, Stance(), Mood.Happy, Wear.None, 0f, wave = .1f) } }
    }
    val spot = Offset(center.x + round * .66f, center.y + round * .66f)
    drawCircle(if (dark) Night.canvas else Color.White, round * .25f, spot)
    drawCircle(Look.danger, round * .18f, spot)
}
