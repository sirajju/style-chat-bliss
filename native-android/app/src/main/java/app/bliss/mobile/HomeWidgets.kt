package app.bliss.mobile

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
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

// The home screen widgets besides the row of chats: one person, the next reminder, and a button that films. More in MoreWidgets.kt.

internal const val SELFIE = "app.bliss.mobile.SELFIE."
internal const val VIDEO = "app.bliss.mobile.VIDEO."
private const val PINNED = "app.bliss.mobile.PINNED."

/** What can be put on a widget: on the home screen, or in a picture of one. */
internal interface WidgetSheet {
    fun picture(place: Int, image: Bitmap)
    fun words(place: Int, text: String, ink: Color?)
    fun show(place: Int, visibility: Int)
    fun label(place: Int, text: String)
    fun tap(place: Int, action: String)
}
private class HomeSheet(val app: Context, val views: RemoteViews) : WidgetSheet {
    override fun picture(place: Int, image: Bitmap) = views.setImageViewBitmap(place, image)
    override fun words(place: Int, text: String, ink: Color?) { views.setTextViewText(place, text); ink?.let { views.setTextColor(place, it.toArgb()) } }
    override fun show(place: Int, visibility: Int) = views.setViewVisibility(place, visibility)
    override fun label(place: Int, text: String) = views.setContentDescription(place, text)
    override fun tap(place: Int, action: String) = views.setOnClickPendingIntent(place, if (action == NOTE) openNote(app) else openBliss(app, action))
}

/** One kind of widget. [width] and [height]: its usual size, also in the launcher's list. */
internal class WidgetKind(val receiver: Class<out BlissWidget>, val name: String, val about: String, val layout: Int, val width: Int, val height: Int,
                          /** Made for one chat. */ val personal: Boolean,
                          val fill: WidgetContent.(app: Context, sheet: WidgetSheet, width: Int, height: Int, id: Int) -> Unit)

internal val widgetKinds = listOf(
    WidgetKind(ChatsWidget::class.java, "Your chats", "The people at the top of your list", R.layout.chats_widget, 320, 130, false) { app, sheet, w, h, _ -> chats(app, sheet, w, h) },
    WidgetKind(FavouriteWidget::class.java, "One person", "Their last message, and buttons to write or call", R.layout.favourite_widget, 250, 130, true) { app, sheet, w, h, id -> person(app, sheet, w, h, id) },
    WidgetKind(ReminderWidget::class.java, "Next reminder", "When, what and from whom", R.layout.reminder_widget, 250, 130, false) { app, sheet, w, h, _ -> reminder(app, sheet, w, h) },
    WidgetKind(SelfieWidget::class.java, "Selfie video", "One tap and you are filming", R.layout.selfie_widget, 84, 110, false) { app, sheet, w, h, _ -> selfie(app, sheet, w, h) },
    WidgetKind(CountdownWidget::class.java, "Countdown", "The days left until a chat's date", R.layout.countdown_widget, 150, 150, true) { app, sheet, w, h, id -> countdown(app, sheet, w, h, id) },
    WidgetKind(PhotoWidget::class.java, "Latest photo", "The newest photo one person sent you", R.layout.picture_widget, 150, 170, true) { app, sheet, w, h, id -> latestPhoto(app, sheet, w, h, id) },
    WidgetKind(CallsWidget::class.java, "Quick calls", "Three people. It asks before it calls", R.layout.calls_widget, 320, 76, false) { app, sheet, w, h, _ -> quickCalls(app, sheet, w, h) },
    WidgetKind(BuddyWidget::class.java, "Your character", "Sleeps, or holds a letter for each unread chat", R.layout.picture_widget, 150, 150, false) { app, sheet, w, h, _ -> buddy(app, sheet, w, h) },
    WidgetKind(NoteWidget::class.java, "Note to self", "Write without opening Bliss", R.layout.note_widget, 320, 76, false) { app, sheet, w, h, _ -> noteToSelf(app, sheet, w, h) },
    WidgetKind(VoiceWidget::class.java, "Voice note", "One person's chat, already recording", R.layout.selfie_widget, 84, 110, true) { app, sheet, w, h, id -> voice(app, sheet, w, h, id) },
)

/** Draws all of them, off the main thread. */
internal object Widgets {
    private val painter = Executors.newSingleThreadExecutor { Thread(it, "bliss-widget") }
    private val asked = java.util.concurrent.atomic.AtomicBoolean()

    /** Something they show changed. Several calls in a row draw them once. */
    fun refresh(context: Context, receiver: AppWidgetProvider? = null) {
        val app = context.applicationContext ?: return
        val manager = runCatching { AppWidgetManager.getInstance(app) }.getOrNull() ?: return
        val ids = runCatching { widgetKinds.associateWith { manager.getAppWidgetIds(ComponentName(app, it.receiver)).toList() }.filterValues { it.isNotEmpty() } }.getOrNull() ?: return
        if (ids.isEmpty() || receiver == null && !asked.compareAndSet(false, true)) return
        val done = receiver?.goAsync()
        painter.execute {
            try {
                if (receiver == null) { Thread.sleep(400); asked.set(false) }
                val content = WidgetContent.read(app, ids.mapKeys { it.key.receiver })
                ids.forEach { (kind, all) -> all.forEach { id ->
                    val (width, height) = size(app, manager.getAppWidgetOptions(id), kind.width, kind.height)
                    manager.updateAppWidget(id, kind.views(app, content, width, height, id))
                } }
            } catch (e: Exception) {
                android.util.Log.w("BlissWidget", "widget: ${e.javaClass.simpleName}")
            } finally { done?.finish() }
        }
    }

    private fun WidgetKind.views(app: Context, content: WidgetContent, width: Int, height: Int, id: Int) =
        RemoteViews(app.packageName, layout).also { content.fill(app, HomeSheet(app, it), width, height, id) }

    /** The launcher's list shows them in the style in use, with made-up people (Android 15). Android takes only a few an hour. */
    fun showcase(context: Context) {
        if (Build.VERSION.SDK_INT < 35) return
        val app = context.applicationContext ?: return
        painter.execute {
            runCatching {
                val content = WidgetContent.sample(app)
                val version = app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode
                val look = "${content.style.name}|${content.paint.name}|${content.dark}|$version"
                if (choices(app).getString("showcase", null) == look) return@runCatching
                val manager = AppWidgetManager.getInstance(app)
                if (widgetKinds.all { manager.setWidgetPreview(ComponentName(app, it.receiver), android.appwidget.AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN,
                        it.views(app, content, it.width, it.height, 0)) }) choices(app).edit().putString("showcase", look).apply()
            }.onFailure { android.util.Log.w("BlissWidget", "preview: ${it.javaClass.simpleName}") }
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
    /** The chat one of them was made for goes with it. */
    override fun onDeleted(context: Context, ids: IntArray) = ids.forEach { Widgets.choose(context, it, null) }
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = Widgets.refresh(context, this)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle?) = Widgets.refresh(context, this)
}

/** One person: their last message, and buttons to write or call. */
class FavouriteWidget : BlissWidget() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Widgets.pinned(context, intent)) Widgets.refresh(context, this) else super.onReceive(context, intent)
    }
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

internal fun WidgetContent.say(sheet: WidgetSheet, text: String?, vararg rest: Int) {
    sheet.show(R.id.note, if (text == null) View.GONE else View.VISIBLE)
    sheet.words(R.id.note, text.orEmpty(), ink)
    rest.forEach { sheet.show(it, if (text == null) View.VISIBLE else View.GONE) }
}

internal fun WidgetContent.person(app: Context, sheet: WidgetSheet, width: Int, height: Int, id: Int) {
    val density = app.resources.displayMetrics.density
    val person = people[id]
    sheet.picture(R.id.scene, background(width, height, density.coerceAtMost(2f), if (person == null) 0 else 112))
    say(sheet, note ?: if (person == null) "Open a chat's menu and choose Add to home screen." else null, R.id.person, R.id.buttons)
    sheet.tap(R.id.scene, person?.face?.action ?: Intent.ACTION_MAIN)
    if (person == null) return
    sheet.picture(R.id.face, face(person.face, density))
    sheet.words(R.id.name, person.face.name, ink)
    sheet.words(R.id.text, person.text, ink.copy(alpha = .8f))
    sheet.picture(R.id.write, button(app, R.drawable.ic_messagecircle, density))
    sheet.picture(R.id.call, button(app, R.drawable.ic_video, density))
    sheet.label(R.id.write, "Message ${person.face.name}")
    sheet.label(R.id.call, "Video call ${person.face.name}")
    sheet.tap(R.id.person, person.face.action)
    sheet.tap(R.id.write, person.face.action)
    sheet.tap(R.id.call, person.call)
}

internal fun WidgetContent.reminder(app: Context, sheet: WidgetSheet, width: Int, height: Int) {
    val next = reminder
    sheet.picture(R.id.scene, background(width, height, app.resources.displayMetrics.density.coerceAtMost(2f)))
    say(sheet, note ?: if (next == null) "No reminders. Hold a message and choose Remind me." else null, R.id.words)
    sheet.tap(R.id.scene, next?.action ?: Intent.ACTION_MAIN)
    if (next == null) return
    sheet.tap(R.id.words, next.action)
    sheet.words(R.id.time, next.time, ink)
    sheet.words(R.id.text, next.text, ink)
    sheet.words(R.id.chat, next.chat, ink.copy(alpha = .75f))
}

internal fun WidgetContent.selfie(app: Context, sheet: WidgetSheet, width: Int, height: Int) {
    val words = height >= 96 && width >= 84
    sheet.picture(R.id.face, selfie(app, minOf(width, height - if (words) 22 else 0).coerceIn(40, 150), app.resources.displayMetrics.density.coerceAtMost(2.5f)))
    sheet.show(R.id.name, if (words) View.VISIBLE else View.GONE)
    sheet.label(android.R.id.background, "Record a selfie video")
    sheet.tap(android.R.id.background, film ?: Intent.ACTION_MAIN)
}

/** A round button in the colour of the app. */
internal fun WidgetContent.button(app: Context, icon: Int, density: Float) = picture(44, 44, density) {
    drawCircle(paint.bright, 21 * density)
    icon(app, icon, paint.onAccent, center, 20 * density)
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.icon(app: Context, icon: Int, tint: Color, at: Offset, side: Float) {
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
