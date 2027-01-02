package app.bliss.mobile

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.TextureView
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

// What fills the empty space around a photo or video. Only the name travels with the message: the file itself stays as it was.

/** [Glow] is the picture itself, out of focus, and what everything shows unless the sender chose something else. */
enum class Backdrop(val id: String, val label: String, internal val scene: AppStyle? = null) {
    Glow("glow", "Glow"), Soft("soft", "Soft glow"), Lights("lights", "Lights"), Hearts("hearts", "Hearts"), Sky("sky", "Night sky"),
    Garden("garden", "Garden", AppStyle.Garden), Cats("cats", "Cats", AppStyle.Cats), Rainy("rainy", "Rainy", AppStyle.Rainy), Space("space", "Space", AppStyle.Space),
    Snacks("snacks", "Snacks", AppStyle.Snacks), Ocean("ocean", "Ocean", AppStyle.Ocean), Forest("forest", "Forest", AppStyle.Forest), Festival("festival", "Festival", AppStyle.Festival),
    Plain("plain", "Plain");

    /** Something in it moves by itself. */
    val lively get() = this != Glow && this != Soft && this != Plain

    companion object {
        /** Unknown ones, from a newer Bliss: the usual. */
        fun named(id: String?) = entries.find { it.id == id } ?: Glow
        /** To choose from: of the scenes only the one that goes with the chat, and the one chosen already. */
        internal fun offered(theme: AppStyle, chosen: Backdrop) = entries.filter { it.scene == null || it.scene == theme || it == chosen }
    }
}

private const val SIDE = 32

/** The colours of a picture or a playing video, as a tiny picture that is soft already. */
@Stable
internal class Ambient {
    var picture by mutableStateOf<ImageBitmap?>(null)
        private set
    /** From five places, for the lights. */
    var tones by mutableStateOf<List<Color>>(emptyList())
        private set
    /** Light at the top, where the clock is. */
    var bright by mutableStateOf(true)
        private set
    private var past: FloatArray? = null
    private var at = 0L

    fun still(bitmap: Bitmap?) {
        if (bitmap == null) return
        runCatching {
            val plain = if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
            take(Bitmap.createScaledBitmap(plain, SIDE, SIDE, true), 1f)
        }
    }

    /** At most eight times a second, and a little at a time: the light follows the video instead of flickering with it. */
    fun film(view: TextureView) {
        val now = SystemClock.uptimeMillis()
        if (now - at < 120) return
        // After a pause or a jump nothing follows that would take it the rest of the way.
        val share = if (now - at > 500) 1f else .4f
        at = now
        view.post { runCatching { if (view.isAvailable) take(view.getBitmap(Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)), share) } }
    }

    private fun take(small: Bitmap, share: Float) {
        val dots = IntArray(SIDE * SIDE)
        small.getPixels(dots, 0, SIDE, 0, 0, SIDE, SIDE)
        val fresh = soften(dots)
        past?.takeIf { share < 1f }?.let { old -> for (i in fresh.indices) fresh[i] = old[i] + (fresh[i] - old[i]) * share }
        past = fresh
        fun part(i: Int) = fresh[i].roundToInt().coerceIn(0, 255)
        for (i in dots.indices) dots[i] = 0xFF shl 24 or (part(i * 3) shl 16) or (part(i * 3 + 1) shl 8) or part(i * 3 + 2)
        picture = Bitmap.createBitmap(dots, SIDE, SIDE, Bitmap.Config.ARGB_8888).asImageBitmap()
        tones = listOf(7 to 5, 23 to 8, 9 to 17, 25 to 20, 11 to 28).map { (x, y) -> Color(dots[y * SIDE + x]) }
        val light = (0 until SIDE * 4).sumOf { .3 * part(it * 3) + .59 * part(it * 3 + 1) + .11 * part(it * 3 + 2) } / (SIDE * 4 * 255)
        // Not back and forth around the middle.
        if (abs(light - .5) > .06) bright = light > .5
    }
}

/** Blurred, and a little more colourful: red, green and blue of every dot after each other. */
internal fun soften(dots: IntArray, side: Int = SIDE): FloatArray {
    var from = FloatArray(side * side * 3) { i -> (dots[i / 3] shr (16 - i % 3 * 8) and 255).toFloat() }
    var to = FloatArray(from.size)
    repeat(3) {
        for (way in 0..1) {
            for (y in 0 until side) for (x in 0 until side) for (c in 0..2) {
                var sum = 0f
                for (d in -2..2) sum += from[((if (way == 0) y else (y + d).coerceIn(0, side - 1)) * side + (if (way == 0) (x + d).coerceIn(0, side - 1) else x)) * 3 + c]
                to[(y * side + x) * 3 + c] = sum / 5
            }
            val done = to; to = from; from = done
        }
    }
    for (i in from.indices step 3) {
        val grey = .3f * from[i] + .59f * from[i + 1] + .11f * from[i + 2]
        for (c in 0..2) from[i + c] = (grey + (from[i + c] - grey) * 1.35f).coerceIn(0f, 255f)
    }
    return from
}

private val heart by lazy { Path().apply {
    moveTo(0f, .42f); cubicTo(-.62f, 0f, -.5f, -.46f, -.22f, -.46f); cubicTo(-.08f, -.46f, 0f, -.36f, 0f, -.26f)
    cubicTo(0f, -.36f, .08f, -.46f, .22f, -.46f); cubicTo(.5f, -.46f, .62f, 0f, 0f, .42f); close()
} }
private val hearts = listOf(Color(0xFFF0527A), Color(0xFFFF9DB5), Color.White)

/** [t] in seconds. [floor]: how much of the lower edge is covered, so a scene stands above it. */
internal fun DrawScope.drawBackdrop(backdrop: Backdrop, ambient: Ambient, page: Color, dark: Boolean, t: Float = 0f, floor: Float = 0f) {
    val w = size.width
    val h = size.height
    drawRect(page)
    fun glow(wash: Float) {
        val picture = ambient.picture ?: return
        drawImage(picture, dstOffset = IntOffset((-w * .16f).roundToInt(), (-h * .1f).roundToInt()), dstSize = IntSize((w * 1.32f).roundToInt(), (h * 1.2f).roundToInt()))
        drawRect(page, alpha = wash)
    }
    when (backdrop) {
        Backdrop.Plain -> Unit
        Backdrop.Glow -> glow(if (dark) .34f else 0f)
        Backdrop.Soft -> glow(if (dark) .68f else .62f)
        Backdrop.Lights -> {
            glow(if (dark) .55f else .3f)
            val tones = ambient.tones.ifEmpty { listOf(Look.lime1) }
            repeat(22) { i ->
                val r = w * (.05f + .01f * (i * 7 % 10))
                val x = i * 83 % 100 / 100f * w + sin(t * .25f + i) * w * .06f
                val y = (i * 47 % 100 / 100f * h - t * h * .008f * (1 + i % 3)).mod(h + 2 * r) - r
                drawCircle(lerp(tones[i % tones.size], Color.White, .45f), r, Offset(x, y), alpha = (.28f + .2f * sin(t * .7f + i * 2)) * if (dark) .7f else 1f)
            }
        }
        Backdrop.Hearts -> {
            glow(if (dark) .5f else .42f)
            repeat(20) { i ->
                val s = w * (.07f + .013f * (i * 7 % 10))
                val x = i * 61 % 100 / 100f * w + sin(t * .5f + i) * w * .04f
                val y = (i * 53 % 100 / 100f * h - t * h * .02f * (1 + i % 3 * .4f)).mod(h + 2 * s) - s
                withTransform({ translate(x, y); rotate(sin(t * .6f + i) * 13, Offset.Zero); scale(s, s, Offset.Zero) }) { drawPath(heart, hearts[i % 3], if (dark) .42f else .55f) }
            }
        }
        Backdrop.Sky -> {
            drawRect(Brush.verticalGradient(listOf(Color(0xFF0E1230), Color(0xFF33305F))))
            ambient.tones.lastOrNull()?.let { drawRect(Brush.verticalGradient(listOf(it.copy(alpha = 0f), it.copy(alpha = .5f)), h * .68f, h), Offset(0f, h * .68f), Size(w, h * .32f)) }
            repeat(90) { i ->
                drawCircle(if (i % 9 == 0) Color(0xFFFFE9A8) else Color.White, w * if (i % 7 == 0) .0062f else .0032f,
                    Offset(i * 71 % 101 / 101f * w, i * 43 % 97 / 97f * h * .94f), alpha = .35f + .6f * abs(sin(t * .6f + i * 1.9f)))
            }
        }
        else -> {
            val style = backdrop.scene ?: return
            drawRect(Brush.verticalGradient(listOf(style.sky(dark), style.wall(dark))))
            val art = style.scene(dark) ?: return
            val one = w / 346
            val up = h - floor - 142 * one
            // The ground goes on down to the edge, behind whatever covers it.
            art.ground?.let { drawRect(it, Offset(0f, up + 255 * one), Size(w, (h - up - 255 * one).coerceAtLeast(0f))) }
            translate(0f, up) { scale(one, one, Offset.Zero) { drawArt(art, t % PLAY_SECONDS, top = false) } }
        }
    }
}

/** True: dark symbols in the status bar can be read on it. */
internal fun Backdrop.light(ambient: Ambient, dark: Boolean) = !dark && this != Backdrop.Sky &&
    (this == Backdrop.Soft || this == Backdrop.Plain || scene != null || ambient.bright)

/** [alive]: false while the video stands still. */
@Composable
internal fun BackdropPaper(backdrop: Backdrop, ambient: Ambient, alive: Boolean, modifier: Modifier, page: Color = MaterialTheme.colorScheme.background, floor: () -> Float = { 0f }) {
    val dark = night
    val time = remember { mutableFloatStateOf(0f) }
    if (backdrop.lively && alive && !stillMotion) LaunchedEffect(backdrop) {
        var last = 0L
        while (true) withFrameNanos {
            if (last != 0L) time.floatValue += ((it - last) / 1e9f).coerceAtMost(.1f)
            last = it
        }
    }
    Canvas(modifier.clipToBounds()) { drawBackdrop(backdrop, ambient, page, dark, if (backdrop.lively) time.floatValue else 0f, floor()) }
}
