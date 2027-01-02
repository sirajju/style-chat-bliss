package app.bliss.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RectF
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.TextureView
import androidx.camera.core.CameraEffect
import androidx.camera.effects.OverlayEffect
import androidx.camera.view.PreviewView
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizer
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/*
 * Hand effects for the main button's camera and video calls (CallHands): hold up a shape and something happens in the picture, drawn into the video itself.
 * Off unless switched on. Everything is recognised on this phone; no picture leaves it, and the recogniser's own usage
 * statistics are cut out when the app is built (see build.gradle.kts).
 */

/** Released apps carry the recogniser for 64-bit phones only (build.gradle.kts). Elsewhere the effects aren't offered. */
internal val handsAble get() = android.os.Build.SUPPORTED_64_BIT_ABIS.orEmpty().any { it == "arm64-v8a" || BuildConfig.DEBUG }

internal enum class HandEffect(val label: String, val shape: String, val both: Boolean) {
    Hearts("Hearts", "A heart with both hands", true),
    Love("I love you", "Thumb, first and little finger", false),
    Like("Like", "Thumb up", false),
    Fireworks("Fireworks", "Both thumbs up", true),
    Dislike("Dislike", "Thumb down", false),
    Rain("Rain", "Both thumbs down", true),
    Balloons("Balloons", "Peace sign", false),
    Confetti("Confetti", "Two peace signs", true),
    Lasers("Lasers", "Two I love you signs", true)
}

/** One hand: the shape the recogniser named, and its 21 points, with x and y in the same unit. */
internal class HandPose(val shape: String, val points: List<Pair<Float, Float>>)

private const val WRIST = 0
private const val THUMB_TIP = 4
private const val INDEX_MIDDLE = 6
private const val INDEX_TIP = 8
private const val MIDDLE_KNUCKLE = 9

private fun HandPose.gap(a: Int, other: HandPose, b: Int) =
    hypot(points[a].first - other.points[b].first, points[a].second - other.points[b].second)

/** From the wrist to the knuckles: how large this hand is in the picture. */
private val HandPose.span get() = gap(WRIST, this, MIDDLE_KNUCKLE)

/**
 * Two hands making a heart: the first fingers meet on top, bent down to each other, the thumbs meet below them, and the hands
 * come from either side, so the wrists are far apart. In praying or folded hands the wrists are together. The limits come from
 * photos of people doing this (HandEffectsTest).
 */
internal fun isHeart(a: HandPose, b: HandPose): Boolean {
    if (a.points.size < 21 || b.points.size < 21) return false
    val size = (a.span + b.span) / 2
    if (size <= 0f || maxOf(a.span, b.span) > 1.8f * minOf(a.span, b.span)) return false
    if (a.gap(INDEX_TIP, b, INDEX_TIP) > .75f * size || a.gap(THUMB_TIP, b, THUMB_TIP) > .8f * size) return false
    if (a.gap(WRIST, b, WRIST) < 1.5f * size) return false
    fun height(point: Int) = (a.points[point].second + b.points[point].second) / 2
    return height(THUMB_TIP) - height(INDEX_TIP) > .35f * size && height(INDEX_MIDDLE) < height(INDEX_TIP) + .15f * size
}

/**
 * Thumb up, thumb down, peace sign or the "I love you" sign, read from the points alone. The recogniser finds a tilted hand well but often can't name it.
 * Tried on photos tilted up to 35 degrees, small, dark and blurred (HandEffectsTest).
 */
internal fun shapeOf(hand: HandPose): String {
    val p = hand.points
    val size = if (p.size < 21) 0f else hand.span
    if (size <= 0f) return ""
    fun far(a: Int, b: Int) = hand.gap(a, hand, b)
    // A finger's knuckle and its tip; the joint between them is one after the knuckle.
    fun bent(knuckle: Int) = far(WRIST, knuckle + 3) < far(WRIST, knuckle + 1)
    fun straight(knuckle: Int) = far(WRIST, knuckle + 3) > 1.15f * far(WRIST, knuckle + 1) && far(knuckle, knuckle + 3) > .55f * size
    if (bent(5) && bent(9) && bent(13) && bent(17)) {
        val x = p[THUMB_TIP].first - p[2].first
        val y = p[THUMB_TIP].second - p[2].second
        val long = hypot(x, y)
        if (long < .85f * (far(2, 3) + far(3, THUMB_TIP)) || long < .45f * size || abs(y) < 1.2f * abs(x)) return ""
        if (listOf(5, INDEX_MIDDLE, 10).any { far(THUMB_TIP, it) < .4f * size }) return ""
        val others = listOf(5, INDEX_MIDDLE, 10, 14, 18).map { p[it].second }
        return if (y < 0 && others.all { p[THUMB_TIP].second < it }) "Thumb_Up" else if (y > 0 && others.all { p[THUMB_TIP].second > it }) "Thumb_Down" else ""
    }
    // The little finger is short. A thumb laid over the bent fingers makes it the horns, another sign.
    if (straight(5) && bent(9) && bent(13) && far(WRIST, 20) > 1.15f * far(WRIST, 18) && far(17, 20) > .4f * size && p[INDEX_TIP].second < p[5].second)
        return if (far(THUMB_TIP, 5) > .55f * size && far(THUMB_TIP, MIDDLE_KNUCKLE) > .7f * size) "ILoveYou" else ""
    return if (straight(5) && straight(9) && bent(13) && bent(17) && far(INDEX_TIP, 12) > .3f * size && p[INDEX_TIP].second < p[5].second) "Victory" else ""
}

/** Thumbs this close together are on their way to a heart or coming from one. */
private fun together(hands: List<HandPose>) = hands.size >= 2 && hands.all { it.points.size >= 21 } &&
    hands[0].gap(THUMB_TIP, hands[1], THUMB_TIP) < .6f * (hands[0].span + hands[1].span)

internal fun effectOf(hands: List<HandPose>): HandEffect? {
    if (hands.size >= 2 && isHeart(hands[0], hands[1])) return HandEffect.Hearts
    val near = together(hands)
    val named = setOf("Thumb_Up", "Thumb_Down", "Victory", "ILoveYou")
    val shapes = hands.map { if (it.shape in named || near) it.shape else shapeOf(it) }
    fun count(shape: String) = shapes.count { it == shape }
    return when {
        count("Thumb_Up") > 1 -> HandEffect.Fireworks
        count("Thumb_Down") > 1 -> HandEffect.Rain
        count("Victory") > 1 -> HandEffect.Confetti
        count("Thumb_Up") > 0 && count("Thumb_Down") > 0 -> null
        count("Thumb_Up") > 0 -> HandEffect.Like
        count("Thumb_Down") > 0 -> HandEffect.Dislike
        count("Victory") > 0 -> HandEffect.Balloons
        count("ILoveYou") > 1 -> HandEffect.Lasers
        count("ILoveYou") > 0 -> HandEffect.Love
        else -> null
    }
}

/**
 * A shape has to be held for a moment, works once until the hand changes, and effects never follow each other closely.
 * It goes by most of the last looks: on a slow phone or in poor light some of them miss the hand, and that mustn't start it over.
 */
internal class HandGate {
    private val looks = ArrayDeque<Pair<Long, HandEffect?>>()
    private var last: HandEffect? = null
    private var seen = 0L
    private var quiet = 0L

    fun see(effect: HandEffect?, now: Long): HandEffect? {
        looks.addLast(now to effect)
        while (now - looks.first().first > WINDOW_MS) looks.removeFirst()
        if (last != null && now - seen > LOST_MS) last = null
        if (effect == last && effect != null) { seen = now; return null }
        if (effect == null || now < quiet) return null
        // One of two hands was missed this time: that isn't the one-handed shape.
        if (looks.any { it.second != null && it.second == effect.twice }) return null
        val since = looks.first { it.second == effect }.first
        val counted = looks.filter { it.first >= since }
        if (now - since < HOLD_MS || counted.count { it.second == effect } * 2 <= counted.size) return null
        last = effect
        seen = now
        quiet = now + QUIET_MS
        return effect
    }

    /** The same shape with both hands. */
    private val HandEffect.twice get() = when (this) {
        HandEffect.Like -> HandEffect.Fireworks
        HandEffect.Dislike -> HandEffect.Rain
        HandEffect.Balloons -> HandEffect.Confetti
        HandEffect.Love -> HandEffect.Lasers
        else -> null
    }

    companion object {
        const val WINDOW_MS = 1_000L
        const val HOLD_MS = 350L
        const val LOST_MS = 500L
        const val QUIET_MS = 2_500L
    }
}

// ---------- Drawing

internal const val EFFECT_SECONDS = 3.2f
private const val ROSE = 0xFFF0527A.toInt()
private const val PINK = 0xFFFF9DB5.toInt()
private const val LIME = 0xFFCFE14F.toInt()
private const val SKY = 0xFF6FC3F7.toInt()
private const val SUN = 0xFFFFC857.toInt()
private const val LILAC = 0xFFB79CF2.toInt()
private val party = intArrayOf(ROSE, LIME, SKY, SUN, LILAC, 0xFFFF8A65.toInt())

private val heart by lazy { Path().apply {
    moveTo(0f, .42f); cubicTo(-.62f, 0f, -.5f, -.46f, -.22f, -.46f); cubicTo(-.08f, -.46f, 0f, -.36f, 0f, -.26f)
    cubicTo(0f, -.36f, .08f, -.46f, .22f, -.46f); cubicTo(.5f, -.46f, .62f, 0f, 0f, .42f); close()
} }
/** Lucide's thumbs-up, 24 units wide. */
private val thumb by lazy {
    androidx.core.graphics.PathParser.createPathFromPathData("M15 5.88 14 10h5.83a2 2 0 0 1 1.92 2.56l-2.33 8A2 2 0 0 1 17.5 22H8.500V9.500L12 2a3.13 3.13 0 0 1 3 3.88Z M2 11.500a1.500 1.500 0 0 1 1.500-1.500H6.500V22H3.500A1.500 1.500 0 0 1 2 20.500Z")
}

private fun fade(t: Float, from: Float, to: Float) = (1f - (t - from) / (to - from)).coerceIn(0f, 1f)
private fun shade(color: Int, alpha: Float) = Color.argb((255 * alpha.coerceIn(0f, 1f)).toInt(), Color.red(color), Color.green(color), Color.blue(color))

/** One moment of an effect, [t] seconds in, over a picture of [w] by [h]. ([x], [y]), from 0 to 1, is where the hands were. */
internal fun Canvas.drawHandEffect(effect: HandEffect, t: Float, w: Float, h: Float, x: Float, y: Float) {
    if (t < 0f || t > EFFECT_SECONDS) return
    val unit = min(w, h)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val chance = Random(7)
    when (effect) {
        HandEffect.Hearts -> repeat(18) { i ->
            val side = chance.nextFloat() * 2 - 1
            val size = unit * (.1f + .14f * chance.nextFloat())
            val begin = i * .09f
            val sway = chance.nextFloat() * 6f
            val age = t - begin
            if (age < 0f) return@repeat
            val grow = (age * 5f).coerceAtMost(1f)
            paint.color = shade(if (i % 3 == 0) PINK else ROSE, fade(age, 1f, 1.9f))
            save()
            translate(x * w + side * unit * .42f * (age * .9f).coerceAtMost(1f) + sin(age * 3f + sway) * unit * .03f, y * h - age * unit * .52f)
            rotate(side * 16f)
            scale(size * grow, size * grow)
            drawPath(heart, paint)
            restore()
        }
        HandEffect.Love -> {
            val cx = (x * w).coerceIn(unit * .36f, w - unit * .36f)
            val cy = (y * h - unit * .5f).coerceAtLeast(unit * .36f)
            // Small ones fly out from behind the big one, all the way round.
            repeat(14) { i ->
                val way = (i + chance.nextFloat() * .6f) * 2 * PI.toFloat() / 14
                val size = unit * (.06f + .07f * chance.nextFloat())
                val age = t - .25f - (i % 3) * .5f
                if (age < 0f) return@repeat
                val far = unit * (.16f + .42f * (1f - (1f - (age / 1.4f).coerceAtMost(1f)).let { it * it }))
                paint.color = shade(when (i % 3) { 0 -> PINK; 1 -> ROSE; else -> SUN }, fade(age, .7f, 1.5f))
                save()
                translate(cx + cos(way) * far, cy + sin(way) * far)
                rotate(cos(way) * 18f)
                scale(size, size)
                drawPath(heart, paint)
                restore()
            }
            // The big one pops up, then beats twice a second like a heart does: strong, then weak.
            val pop = if (t < .2f) t / .2f * 1.15f else 1.15f - .15f * ((t - .2f) / .15f).coerceAtMost(1f)
            val beat = if (t < .5f) 0f else ((t - .5f) % .9f).let { .09f * sin((it / .2f).coerceAtMost(1f) * PI.toFloat()) + .05f * sin(((it - .25f) / .2f).coerceIn(0f, 1f) * PI.toFloat()) }
            val alpha = fade(t, 2.6f, 3.1f)
            val size = unit * .68f * pop * (1f + beat)
            save()
            translate(cx, cy)
            rotate(-5f)
            scale(size, size)
            paint.color = shade(Color.WHITE, alpha)
            save(); scale(1.09f, 1.09f); drawPath(heart, paint); restore()
            paint.color = shade(ROSE, alpha)
            drawPath(heart, paint)
            restore()
            save()
            translate(cx, cy)
            rotate(-5f)
            // Written at a normal size and scaled: letters a fraction of a pixel high come out broken.
            scale(size / 100f, size / 100f)
            paint.color = shade(Color.WHITE, alpha)
            paint.typeface = android.graphics.Typeface.create("cursive", android.graphics.Typeface.BOLD)
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 21f
            val words = "I love you"
            paint.textSize *= (72f / paint.measureText(words)).coerceAtMost(1f)
            drawText(words, 0f, -2f, paint)
            restore()
        }
        HandEffect.Like, HandEffect.Dislike -> {
            val up = effect == HandEffect.Like
            // Pops up a little too large and settles, then drifts off.
            val pop = if (t < .18f) t / .18f * 1.18f else 1.18f - .18f * ((t - .18f) / .14f).coerceAtMost(1f)
            val alpha = fade(t, 1.9f, 2.5f)
            val size = unit * .3f * pop
            save()
            translate((x * w).coerceIn(unit * .2f, w - unit * .2f), (y * h - unit * .3f - (t - .4f).coerceAtLeast(0f) * unit * .1f).coerceAtLeast(unit * .2f))
            paint.color = shade(if (up) LIME else 0xFF15181A.toInt(), alpha)
            val round = size * .36f
            // One shape, so it fades evenly. The tight corner of Bliss's own bubbles points to the hand.
            val tight = size * .07f
            drawPath(Path().apply { addRoundRect(RectF(-size / 2, -size / 2, size / 2, size / 2), floatArrayOf(round, round, round, round, tight, tight, round, round), Path.Direction.CW) }, paint)
            paint.color = shade(if (up) 0xFF15181A.toInt() else Color.WHITE, alpha)
            scale(size / 40f, size / 40f * if (up) 1f else -1f)
            rotate(-10f * sin((t * 9f).coerceAtMost(2 * PI.toFloat())))
            translate(-12f, -12f)
            drawPath(thumb, paint)
            restore()
        }
        HandEffect.Fireworks -> {
            drawColor(shade(Color.BLACK, .28f * fade(t, 2.3f, 3.1f) * (t * 4f).coerceAtMost(1f)))
            paint.strokeCap = Paint.Cap.ROUND
            repeat(6) { i ->
                val cx = w * (.16f + .68f * chance.nextFloat())
                val cy = h * (.12f + .36f * chance.nextFloat())
                val reach = unit * (.2f + .16f * chance.nextFloat())
                val age = t - i * .32f
                if (age < 0f) return@repeat
                if (age < .3f) {
                    // On its way up.
                    paint.strokeWidth = unit * .008f
                    paint.color = shade(Color.WHITE, .8f)
                    val at = h - (h - cy) * (age / .3f)
                    drawLine(cx, at, cx, min(h, at + unit * .08f), paint)
                    return@repeat
                }
                val open = ((age - .3f) / .7f).coerceAtMost(1f).let { 1f - (1f - it) * (1f - it) }
                val alpha = fade(age, .8f, 1.5f)
                paint.strokeWidth = unit * .01f
                repeat(22) { ray ->
                    val way = ray * 2 * PI.toFloat() / 22
                    val far = reach * open * if (ray % 2 == 0) 1f else .66f
                    val drop = unit * .1f * (age - .3f) * (age - .3f)
                    paint.color = shade(party[(i + ray % 2) % party.size], alpha)
                    drawLine(cx + cos(way) * far * .72f, cy + sin(way) * far * .72f + drop, cx + cos(way) * far, cy + sin(way) * far + drop, paint)
                }
            }
        }
        HandEffect.Rain -> {
            val strong = (t * 3f).coerceAtMost(1f) * fade(t, 2.5f, 3.2f)
            drawColor(shade(0xFF1B2A3A.toInt(), .42f * strong))
            paint.strokeCap = Paint.Cap.ROUND
            repeat(90) {
                val near = chance.nextFloat()
                val column = chance.nextFloat() * 1.2f - .1f
                val row = (chance.nextFloat() + t * (1.1f + .9f * near)) % 1.2f - .1f
                val long = unit * (.05f + .07f * near)
                paint.strokeWidth = unit * (.003f + .005f * near)
                paint.color = shade(0xFFC9E4F7.toInt(), strong * (.35f + .5f * near))
                drawLine(column * w, row * h, column * w - long * .16f, row * h + long, paint)
            }
        }
        HandEffect.Balloons -> repeat(11) { i ->
            val column = (i + .5f) / 11f + (chance.nextFloat() - .5f) * .08f
            val size = unit * (.13f + .08f * chance.nextFloat())
            val begin = chance.nextFloat() * .8f
            val speed = .5f + .18f * chance.nextFloat()
            val age = t - begin
            if (age < 0f) return@repeat
            val cx = column * w + sin(age * 2f + i) * unit * .025f
            val cy = h + size - age * speed * (h + 2 * size)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = unit * .004f
            paint.color = shade(Color.WHITE, .7f)
            drawPath(Path().apply { moveTo(cx, cy + size * .6f); quadTo(cx + size * .16f * sin(age * 4f), cy + size, cx, cy + size * 1.45f) }, paint)
            paint.style = Paint.Style.FILL
            paint.color = shade(party[i % party.size], .94f)
            drawOval(cx - size * .46f, cy - size * .58f, cx + size * .46f, cy + size * .56f, paint)
            drawPath(Path().apply { moveTo(cx, cy + size * .5f); lineTo(cx - size * .09f, cy + size * .66f); lineTo(cx + size * .09f, cy + size * .66f); close() }, paint)
            paint.color = shade(Color.WHITE, .4f)
            drawOval(cx - size * .28f, cy - size * .42f, cx - size * .1f, cy - size * .14f, paint)
        }
        HandEffect.Confetti -> repeat(110) { i ->
            val column = chance.nextFloat()
            val begin = chance.nextFloat() * .7f
            val speed = .55f + .5f * chance.nextFloat()
            val turn = chance.nextFloat() * 360f
            val spin = (chance.nextFloat() - .5f) * 700f
            val size = unit * (.016f + .016f * chance.nextFloat())
            val age = t - begin
            if (age < 0f) return@repeat
            paint.color = shade(party[i % party.size], fade(t, 2.5f, 3.1f))
            save()
            translate(column * w + sin(age * 3f + i) * unit * .04f, -size * 2 + age * speed * h)
            rotate(turn + spin * age)
            // Thin when it is edge-on, as paper is.
            scale(1f, .25f + .75f * abs(cos(age * 6f + i)))
            drawRect(-size, -size * .6f, size, size * .6f, paint)
            restore()
        }
        HandEffect.Lasers -> {
            val strong = (t * 5f).coerceAtMost(1f) * fade(t, 2.4f, 3f)
            drawColor(shade(Color.BLACK, .34f * strong))
            paint.strokeCap = Paint.Cap.ROUND
            repeat(8) { i ->
                val left = i % 2 == 0
                val way = (if (left) -62f else -118f) + sin(t * 2.6f + i * .9f) * 34f
                val rad = way * PI.toFloat() / 180f
                val x0 = if (left) -.02f * w else 1.02f * w
                val y0 = h * (1.02f - .05f * (i / 2))
                val far = hypot(w, h)
                for ((width, alpha) in listOf(.034f to .16f, .016f to .35f, .005f to 1f)) {
                    paint.strokeWidth = unit * width
                    paint.color = shade(if (width < .01f) Color.WHITE else party[i % party.size], alpha * strong)
                    drawLine(x0, y0, x0 + cos(rad) * far, y0 + sin(rad) * far, paint)
                }
            }
        }
    }
}

// ---------- The camera's side

/** An ordinary thumb up is named with a certainty of .5 to .8. */
private const val NAME_SURE = .4f
private const val HAND_SURE = .3f

/** An effect under way. */
internal class HandMoment(val effect: HandEffect, val x: Float, val y: Float, private val began: Long = SystemClock.elapsedRealtime()) {
    fun seconds(now: Long = SystemClock.elapsedRealtime()) = (now - began) / 1000f
}

/** Draws [moment] into a photo that was just taken, as it stood [seconds] in. Returns whether the file was changed. */
internal fun stampPhoto(file: File, moment: HandMoment, seconds: Float): Boolean = runCatching {
    val photo = checkNotNull(scaledPhoto(file.readBytes(), 2560)).let { if (it.isMutable && it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, true) }
    Canvas(photo).drawHandEffect(moment.effect, seconds, photo.width.toFloat(), photo.height.toFloat(), moment.x, moment.y)
    val next = File(file.parentFile, file.name + ".part")
    next.outputStream().use { check(photo.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
    photo.recycle()
    check(next.renameTo(file))
}.onFailure { Log.w("BlissHands", "photo kept plain: ${it.message}") }.isSuccess

/** An effect still to be drawn into a video: what, where, and when it begins, in milliseconds. */
internal class HandMark(val effect: HandEffect, val x: Float, val y: Float, val at: Long)

/** Draws for every camera in turn. It stays: CameraX still hands work to it for a while after a camera is let go. */
private val drawing by lazy { HandlerThread("hand-effects").apply { start() } }

/** The recogniser itself. Everything on one thread of the caller's own. */
internal class HandEyes(private val context: Context, private val model: File) {
    private var recognizer: GestureRecognizer? = null

    /** False when this phone can't. */
    fun open(): Boolean = runCatching {
        if (recognizer == null) recognizer = GestureRecognizer.createFromOptions(context, GestureRecognizer.GestureRecognizerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath(model.path).build())
            .setRunningMode(RunningMode.VIDEO).setNumHands(2)
            // Forgiving about what is a hand: the shape and the time it is held decide.
            .setMinHandDetectionConfidence(HAND_SURE).setMinHandPresenceConfidence(HAND_SURE).setMinTrackingConfidence(HAND_SURE).build())
    }.onFailure { Log.w("BlissHands", "no recogniser", it) }.isSuccess

    fun look(picture: Bitmap): List<HandPose> = runCatching {
        val found = recognizer?.recognizeForVideo(BitmapImageBuilder(picture).build(), SystemClock.uptimeMillis()) ?: return emptyList()
        found.landmarks().mapIndexed { i, points ->
            HandPose(found.gestures().getOrNull(i)?.firstOrNull()?.takeIf { it.score() > NAME_SURE }?.categoryName().orEmpty(),
                points.map { it.x() * picture.width to it.y() * picture.height })
        }
    }.onFailure { Log.w("BlissHands", "look failed: ${it.message}") }.getOrDefault(emptyList())

    fun close() { recognizer?.close(); recognizer = null }
}

/** Watches the preview for hand shapes and draws what they set off. Make it on the main thread, [close] it after the camera let go. */
internal class HandCamera(private val context: Context, model: File) {
    private val looking = Executors.newSingleThreadExecutor()
    @Volatile var moment: HandMoment? = null
        private set
    private var marked = false
    private val eyes = HandEyes(context, model)
    private var closed = false
    /** Hears each effect once the camera no longer draws them into the video itself ([detach]). */
    private var later: ((HandMoment) -> Unit)? = null
    /** The effect the screen has to draw over the picture, after [detach]. */
    var onScreen by mutableStateOf<HandMoment?>(null)
        private set
    private val gate = HandGate()

    val overlay: CameraEffect = OverlayEffect(CameraEffect.PREVIEW or CameraEffect.VIDEO_CAPTURE, 0, Handler(drawing.looper)) {
        Log.w("BlissHands", "drawing failed: ${it.message}")
    }.apply {
        setOnDrawListener { frame ->
            val now = moment?.takeIf { it.seconds() <= EFFECT_SECONDS }
            // Nothing going on: the frame passes untouched, except once to wipe the last of an effect.
            if (now != null || marked) {
                val canvas = frame.overlayCanvas
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                marked = now != null
                if (now != null) {
                    // The frame still lies as the sensor sees it; it is cropped, turned and mirrored after this.
                    val crop = frame.cropRect
                    val aside = frame.rotationDegrees % 180 != 0
                    val w = (if (aside) crop.height() else crop.width()).toFloat()
                    val h = (if (aside) crop.width() else crop.height()).toFloat()
                    canvas.save()
                    canvas.translate(crop.exactCenterX(), crop.exactCenterY())
                    canvas.rotate(-frame.rotationDegrees.toFloat())
                    if (frame.isMirroring) canvas.scale(-1f, 1f)
                    canvas.translate(-w / 2, -h / 2)
                    canvas.clipRect(0f, 0f, w, h)
                    canvas.drawHandEffect(now.effect, now.seconds(), w, h, now.x, now.y)
                    canvas.restore()
                }
            }
            true
        }
    }

    /** Looks about eight times a second until cancelled. [began] hears each effect, [failed] that it can't look at all. */
    suspend fun watch(view: PreviewView, failed: () -> Unit = {}, began: (HandEffect) -> Unit) {
        val background = looking.asCoroutineDispatcher()
        val ready = withContext(background) { eyes.open() }
        if (!ready) return failed()
        val power = context.getSystemService(PowerManager::class.java)
        while (true) {
            delay(110)
            // A hot phone films on without looking for hands.
            if (android.os.Build.VERSION.SDK_INT >= 29 && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) { delay(3000); continue }
            val live = (0 until view.childCount).firstNotNullOfOrNull { view.getChildAt(it) as? TextureView }?.takeIf { it.isAvailable && it.width > 0 } ?: continue
            val wide = live.width * abs(live.scaleX)
            val high = live.height * abs(live.scaleY)
            if (wide <= 0f || high <= 0f) continue
            val small = 320f / min(wide, high)
            val picture = live.getBitmap((wide * small).toInt().coerceIn(1, 960), (high * small).toInt().coerceIn(1, 960)) ?: continue
            val hands = withContext(background) { eyes.look(picture) }
            val effect = gate.see(effectOf(hands), SystemClock.elapsedRealtime()) ?: continue
            // The middle of the hands, from the whole frame to the part of it that shows.
            val all = hands.flatMap { it.points }
            val at = floatArrayOf(all.map { it.first }.average().toFloat() / picture.width * live.width, all.map { it.second }.average().toFloat() / picture.height * live.height)
            live.matrix.mapPoints(at)
            val begun = HandMoment(effect, ((at[0] + live.left) / view.width).coerceIn(0f, 1f), ((at[1] + live.top) / view.height).coerceIn(0f, 1f))
            val marking = later
            if (marking == null) moment = begun else { onScreen = begun; marking(begun) }
            began(effect)
        }
    }

    /** The camera let go of [overlay] for good, but the looking goes on: from here the screen shows the effects and [mark] hears them. */
    fun detach(mark: (HandMoment) -> Unit) {
        if (later != null) return
        later = mark
        moment = null
        (overlay as OverlayEffect).close()
    }

    fun close() {
        if (closed) return
        closed = true
        onScreen = null
        if (later == null) (overlay as OverlayEffect).close()
        looking.execute { eyes.close() }
        looking.shutdown()
    }
}

// ---------- The recogniser's model: 8 MB, fetched once when the effects are first switched on

internal sealed interface HandModel {
    data object Missing : HandModel
    data class Coming(val percent: Int) : HandModel
    data object Failed : HandModel
    data object Ready : HandModel
}

internal const val HAND_MODEL_BYTES = 8_373_440L
internal const val HAND_MODEL_SUM = "97952348cf6a6a4915c2ea1496b4b37ebabc50cbbf80571435643c455f2b0482"
private const val HAND_MODEL_URL = "https://storage.googleapis.com/mediapipe-models/gesture_recognizer/gesture_recognizer/float16/1/gesture_recognizer.task"

internal class HandModelStore(private val dir: File, private val url: String = HAND_MODEL_URL, private val sum: String = HAND_MODEL_SUM,
                              private val size: Long = HAND_MODEL_BYTES, private val http: () -> OkHttpClient = { OkHttpClient() }) {
    val file = File(dir, "gesture-1.task")
    val state = MutableStateFlow(if (file.length() == size) HandModel.Ready else HandModel.Missing)

    /** Blocking. Only a file that is exactly the one this app was built with is kept. */
    @Synchronized
    fun fetch() {
        if (state.value == HandModel.Ready) return
        state.value = HandModel.Coming(0)
        val part = File(dir, "gesture-1.part")
        state.value = try {
            dir.mkdirs()
            val digest = MessageDigest.getInstance("SHA-256")
            http().newCall(Request.Builder().url(url).build()).execute().use { answer ->
                if (!answer.isSuccessful) throw IOException("status ${answer.code}")
                val body = checkNotNull(answer.body).byteStream()
                part.outputStream().use { out ->
                    val block = ByteArray(64 * 1024)
                    var got = 0L
                    while (true) {
                        val n = body.read(block)
                        if (n < 0) break
                        got += n
                        if (got > size) throw IOException("too long")
                        digest.update(block, 0, n)
                        out.write(block, 0, n)
                        state.value = HandModel.Coming((got * 100 / size).toInt().coerceAtMost(99))
                    }
                }
            }
            if (digest.digest().joinToString("") { "%02x".format(it) } != sum) throw IOException("not the expected file")
            if (!part.renameTo(file)) throw IOException("could not keep the file")
            HandModel.Ready
        } catch (e: Exception) {
            part.delete()
            HandModel.Failed
        }
    }
}
