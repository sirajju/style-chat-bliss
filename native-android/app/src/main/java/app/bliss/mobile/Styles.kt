package app.bliss.mobile

import android.animation.ValueAnimator
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlinx.coroutines.delay

/**
 * The drawings of the whole app: a scene over the chat list, a friend on the tab bar, something small on every
 * profile picture, and a wallpaper. Classic has none. The names are stored on the phone: don't rename.
 */
internal enum class AppStyle(private val sky: Long, private val nightSky: Long, private val wall: Long, private val nightWall: Long, /** The colour theme that comes with it. */ val paint: String) {
    Classic(0xFFF4F6F4, 0xFF0F1211, 0xFFF4F6F4, 0xFF0F1211, "Lime"),
    Garden(0xFFCDEBF3, 0xFF17303A, 0xFFE9F2DB, 0xFF131A11, "Lime"),
    Cats(0xFFFFE2BD, 0xFF3A2A1C, 0xFFFBEEDB, 0xFF1B150F, "Honey"),
    Rainy(0xFFB9D9E4, 0xFF1B333D, 0xFFE0EDF1, 0xFF10191D, "Ocean"),
    Space(0xFFCFC0F2, 0xFF241C42, 0xFFEBE5F6, 0xFF13101F, "Lilac"),
    Snacks(0xFFFFD3C2, 0xFF3D241B, 0xFFFAE9DF, 0xFF1B1310, "Coral"),
    Ocean(0xFFB5E2EA, 0xFF12323F, 0xFFDDF0F2, 0xFF0E181C, "Ocean"),
    Forest(0xFFDCE9C9, 0xFF1A2C2A, 0xFFE7EFDF, 0xFF111813, "Mint"),
    /** Lamps and lanterns in autumn, snow in winter, a party the rest of the year. */
    Festival(0xFFF9D3DF, 0xFF33203A, 0xFFF9E8EE, 0xFF1A1219, "Rose");

    fun sky(dark: Boolean) = Color(if (dark) nightSky else sky)
    fun wall(dark: Boolean) = Color(if (dark) nightWall else wall)
    /** The name of its drawings: Festival has several. */
    val look get() = name + if (this == Festival) festivity(festiveMonth ?: java.time.LocalDate.now().monthValue) else ""
    fun scene(dark: Boolean) = art(look + if (dark) "Night" else "Day")
    val tile get() = art(look + "Tile")
    val friend get() = art(look + "Friend")

    companion object {
        fun named(name: String?) = entries.find { it.name == name } ?: Classic
        /** Those with drawings, in the order their wallpapers are stored. Only ever append. */
        val drawn = listOf(Garden, Cats, Rainy, Space, Snacks, Ocean, Forest, Festival)
    }
}

/** Screenshot tests stay in one month. */
internal var festiveMonth: Int? = null

/** What Festival celebrates in a month of the year. */
internal fun festivity(month: Int) = when (month) { 12, 1, 2 -> "Snow"; 9, 10, 11 -> ""; else -> "Party" }

/** What the chats without a wallpaper of their own show while a style is on. */
internal enum class StyleWall(val label: String) { Pattern("Pattern"), Scene("Scene"), Off("None") }

// ---------- Drawings

internal class Mark(val path: Path, val fill: String, val line: String, val width: Float, val alpha: Float, val moves: String) {
    val bounds = path.getBounds()
}

/** One of the drawings in [StyleMarks], read once. */
internal class Art(val marks: List<Mark>) {
    constructor(text: String) : this(read(text))

    /** The colour of the ground, where it goes on below the scene. */
    val ground = marks.lastOrNull { it.fill.length == 6 && it.bounds.width > 300 && it.bounds.bottom > 250 }?.let { Color(0xFF000000 or it.fill.toLong(16)) }

    /** Only what stands on the ground, in one piece each: no sun, clouds or whale. For places too low for the whole scene. */
    val standing by lazy {
        val loose = marks.filterTo(ArrayList()) { 't' !in it.moves && it.bounds.top > 0 }
        val kept = HashSet<Mark>()
        var found = loose.filter { it.bounds.bottom >= 100 }
        while (found.isNotEmpty()) {
            kept += found
            loose.removeAll(found.toSet())
            found = loose.filter { mark -> kept.any { it.bounds.width < 200 && holds(it.bounds, mark.bounds) } }
        }
        Art(marks.filter { it in kept })
    }
    /** Touches it, and doesn't only fly past. */
    private fun holds(one: Rect, other: Rect) = maxOf(one.top, other.top) - minOf(one.bottom, other.bottom) < 2f &&
        minOf(one.right, other.right) - maxOf(one.left, other.left) >= .25f * minOf(one.width, other.width)
    /** Only the ground itself, to go on beside the scene. */
    val floor by lazy { Art(marks.filter { it.bounds.width > 300 && it.bounds.top > 0 }) }
    /** Where its first piece begins from the left, and its highest from the top. */
    val start by lazy { marks.filter { it.bounds.width < 200 && it.bounds.left > 0 }.minOfOrNull { it.bounds.left } ?: 0f }
    val head by lazy { marks.minOfOrNull { it.bounds.top - it.width / 2 } ?: 0f }
}

private fun read(text: String) = text.lines().map { row ->
    val part = row.split("|")
    val m = part[1].split(",").map(String::toFloat)
    val path = PathParser().parsePathString(part[0]).toPath()
    path.transform(Matrix().also {
        it[0, 0] = m[0]; it[0, 1] = m[1]; it[1, 0] = m[2]; it[1, 1] = m[3]; it[3, 0] = m[4]; it[3, 1] = m[5]
    })
    Mark(path, part[2], part[3], part[4].toFloat(), part[5].toFloat(), part[6])
}

private val arts = HashMap<String, Art?>()
internal fun art(name: String): Art? = synchronized(arts) { arts.getOrPut(name) { StyleMarks.of(name)?.let(::Art) } }

/** How long the characters move before they rest, and the rest: a phone lying on the chat list isn't kept busy. */
internal const val PLAY_SECONDS = 5.2f
private const val REST_MS = 9_000L

internal fun wagAt(t: Float) = 4.5f * (1 - cos(2 * PI.toFloat() * t / 2.6f))
internal fun bobAt(t: Float) = -2f * (1 - cos(2 * PI.toFloat() * t / 2.6f))
internal fun blinkAt(t: Float) = listOf(.5f, 3.4f).minOf { (abs(t - it) / .09f).coerceIn(.1f, 1f) }
/** Falls out of its place and comes back into it from above. */
internal fun rainAt(t: Float): Float { val part = t / 1.04f % 1f; return if (part < .5f) part * 28 else part * 28 - 28 }

/** [t]: seconds into the movement, 0 at rest. [tint] is the theme's colour and [own] the profile picture's, where a drawing leaves them open. */
internal fun DrawScope.drawArt(art: Art, t: Float = 0f, tint: Color = Color.Black, own: Color = Color.Gray, strength: Float = 1f, top: Boolean = true,
                               /** Moves the piece that can come off (a hat, a cherry, a flame). */ part: (androidx.compose.ui.graphics.drawscope.DrawTransform.() -> Unit)? = null, hide: Char? = null) {
    fun colour(text: String) = when (text) { "*" -> tint; "@" -> own; else -> Color(0xFF000000 or text.toLong(16)) }
    for (mark in art.marks) {
        if (!top && 't' in mark.moves || hide != null && hide in mark.moves) continue
        fun DrawScope.mark() {
            if (mark.fill.isNotEmpty()) drawPath(mark.path, colour(mark.fill), mark.alpha * strength)
            if (mark.line.isNotEmpty()) drawPath(mark.path, colour(mark.line), mark.alpha * strength, Stroke(mark.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (mark.moves.isEmpty() || t == 0f && part == null) mark() else withTransform({
            if (part != null && 'h' in mark.moves) part()
            if (t == 0f) return@withTransform
            if ('b' in mark.moves) translate(0f, bobAt(t))
            if ('r' in mark.moves) translate(0f, rainAt(t))
            if ('w' in mark.moves) rotate(wagAt(t), mark.bounds.bottomLeft)
            if ('e' in mark.moves) scale(1f, blinkAt(t), mark.bounds.center)
        }) { mark() }
    }
}

/** Seconds into the movement while [run]; 0 in between, when nothing is drawn again. */
@Composable
internal fun playing(run: Boolean): FloatState {
    val time = remember { mutableFloatStateOf(0f) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    if (!stillMotion) LaunchedEffect(run, lifecycle) {
        time.floatValue = 0f
        if (run && ValueAnimator.areAnimatorsEnabled()) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                delay(700) // Not while the screen is still arriving.
                while (true) {
                    val from = withFrameNanos { it }
                    do withFrameNanos { time.floatValue = ((it - from) / 1e9f).coerceIn(0f, PLAY_SECONDS) } while (time.floatValue < PLAY_SECONDS)
                    time.floatValue = 0f
                    delay(REST_MS)
                }
            } finally { time.floatValue = 0f }
        }
    }
    return time
}

// ---------- Wallpaper

private const val TILE = 176

/** The style's small drawings all over, from one picture that repeats. */
@Composable
private fun Doodles(style: AppStyle, tint: Color, strength: Float, modifier: Modifier) {
    val density = LocalDensity.current.density
    val brush = remember(style, tint, strength, density) {
        val side = (TILE * density).toInt().coerceAtLeast(1)
        val picture = ImageBitmap(side, side)
        style.tile?.let { tile ->
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(picture), Size(side.toFloat(), side.toFloat())) {
                scale(side / TILE.toFloat(), Offset.Zero) { drawArt(tile, tint = tint, strength = strength) }
            }
        }
        ShaderBrush(ImageShader(picture, TileMode.Repeated, TileMode.Repeated))
    }
    Canvas(modifier) { drawRect(brush) }
}

/** The scene standing on the bottom edge: the ground behind the message box, the sky fading into [wall] above. */
private fun DrawScope.standing(style: AppStyle, dark: Boolean) {
    val scene = style.scene(dark) ?: return
    val one = minOf(300.dp.toPx(), size.height * .46f) / 172f
    val sky = style.sky(dark)
    val up = size.height - 172 * one
    drawRect(Brush.verticalGradient(listOf(sky.copy(alpha = 0f), sky), up, up + 78 * one), Offset(0f, up), Size(size.width, size.height - up))
    // Wider than the scene: it goes on as its own mirror image, so the ground never breaks.
    var right = size.width
    var flip = false
    while (right > 0f) {
        withTransform({
            translate(right - 346 * one, up)
            scale(one, one, Offset.Zero)
            if (flip) scale(-1f, 1f, Offset(173f, 0f))
        }) { clipRect(0f, -60f, 346.5f, 260f) { drawArt(scene, top = false) } }
        right -= 346 * one
        flip = !flip
    }
}

@Composable
internal fun StylePaper(style: AppStyle, scene: Boolean, dark: Boolean) {
    val wall = style.wall(dark)
    // Kept as a picture of its own, so messages scroll over it without drawing it again.
    Box(Modifier.fillMaxSize().clipToBounds().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.background(wall)) {
        Doodles(style, if (dark) Look.lime1 else Look.lime2, if (scene) { if (dark) .08f else .1f } else if (dark) .17f else .24f, Modifier.matchParentSize())
        if (scene) Canvas(Modifier.matchParentSize()) { standing(style, dark) }
    }
}

// ---------- Home

/** The room the scene takes between the title and the search box. */
internal val sceneRoom = 72.dp
/** Where the characters stand in a scene, from its top. */
private const val FLOOR = 131f

/** Scrolling down the list folds the scene away first; pulling down at the top brings it back. */
internal class SceneFold(private val room: Float, start: Float) : NestedScrollConnection {
    var gone by mutableFloatStateOf(start.coerceIn(0f, room))
        private set
    /** A list that fits keeps its scene. */
    var long: () -> Boolean = { true }
    /** 0 in full, 1 folded away. */
    val part get() = if (room == 0f) 1f else gone / room
    val left get() = room - gone
    private fun take(y: Float): Offset {
        val before = gone
        gone = (gone - y).coerceIn(0f, room)
        return Offset(0f, before - gone)
    }
    override fun onPreScroll(available: Offset, source: NestedScrollSource) = if (available.y < 0 && (gone > 0 || long())) take(available.y) else Offset.Zero
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) = if (available.y > 0) take(available.y) else Offset.Zero
}

/** Behind the chat list: faint drawings all over, and the scene under the title. [aside] is how far the chats tab has slid away, in pages. */
@Composable
internal fun BoxScope.StyleBackdrop(style: AppStyle, title: () -> Int, fold: SceneFold, above: Int, covered: Boolean, aside: () -> Float) {
    val dark = night
    val page = sidebar
    val over by animateFloatAsState(if (covered) 0f else 1f, if (stillMotion) androidx.compose.animation.core.snap() else tween(180), label = "above")
    val seen by remember { derivedStateOf { aside() < 1f && fold.part < 1f } }
    val time = playing(Look.moving && seen && !covered)
    Doodles(style, if (dark) Look.lime1 else Look.lime2, if (dark) .07f else .085f, Modifier.matchParentSize())
    if (!seen) return
    val sky = style.sky(dark)
    BoxWithConstraints(Modifier.matchParentSize()) {
        val one = constraints.maxWidth / 346f
        val high = with(LocalDensity.current) { (above + title() + sceneRoom.toPx() + 34 * one).toDp() }
        // Reaches up behind the clock, unless a page lies over the list.
        Canvas(Modifier.offset { IntOffset(0, -above) }.fillMaxWidth().requiredHeight(high).graphicsLayer {
            // Drawn once and then only moved, so sliding between the tabs stays smooth.
            compositingStrategy = CompositingStrategy.Offscreen
            translationX = -aside() * size.width
            alpha = 1f - fold.part
        }) {
            val floor = above + title() + sceneRoom.toPx() - 8.dp.toPx()
            clipRect(top = above * (1f - over)) {
                drawRect(sky)
                translate(0f, floor - FLOOR * one - fold.gone * .5f) {
                    scale(one, one, Offset.Zero) { style.scene(dark)?.let { drawArt(it, time.floatValue) } }
                }
                drawRect(Brush.verticalGradient(listOf(page.copy(alpha = 0f), page), floor - 12 * one, size.height))
            }
        }
    }
}

/** Sits on the tab bar while there is nothing under it, and ducks behind the bar when there is. [middle]: where it sits. */
/** Ears, leaves, steam, an umbrella or a ring around a profile picture of 44 dp. */
internal fun Modifier.styled(style: AppStyle, own: Color): Modifier {
    if (style == AppStyle.Classic) return this
    val under = art(style.name + "Under")
    val over = art(style.name + "Over")
    return drawWithContent {
        fun extra(art: Art?) { if (art != null) translate(size.width / 2, size.height / 2) { scale(size.width / 46f, size.width / 46f, Offset.Zero) { drawArt(art, own = own) } } }
        extra(under)
        drawContent()
        extra(over)
    }
}

// ---------- Settings

/** A style in small: its scene, or for Classic the main button. */
@Composable
internal fun StyleTile(style: AppStyle, on: Boolean, modifier: Modifier, pick: () -> Unit) {
    val dark = night
    val shape = RoundedCornerShape(18.dp)
    Column(modifier.clip(RoundedCornerShape(18.dp)).selectable(on, role = Role.RadioButton, onClick = pick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().height(84.dp).border(if (on) 2.dp else 1.dp, if (on) teal else edge, shape).padding(if (on) 4.dp else 1.dp)
            .clip(RoundedCornerShape(if (on) 14.dp else 17.dp)).background(style.sky(dark)), contentAlignment = Alignment.Center) {
            val scene = style.scene(dark)
            if (scene == null) Box(Modifier.size(42.dp).background(Look.ink, androidx.compose.foundation.shape.CircleShape)
                .border(3.dp, Look.lime1, androidx.compose.foundation.shape.CircleShape), contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_camera, size = 18, color = Color.White) }
            else Canvas(Modifier.fillMaxSize()) {
                val one = maxOf(size.width / 200f, size.height / 138f)
                clipRect { translate(size.width - 344 * one, size.height - 142 * one) { scale(one, one, Offset.Zero) { drawArt(scene) } } }
            }
            if (on) Box(Modifier.align(Alignment.TopEnd).padding(5.dp)) { PickMark(true, 20) }
        }
        Text(style.name, Modifier.padding(top = 6.dp, bottom = 4.dp), style = webType.labelMedium.webLine(), maxLines = 1,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, color = if (on) MaterialTheme.colorScheme.onSurface else subtle)
    }
}
