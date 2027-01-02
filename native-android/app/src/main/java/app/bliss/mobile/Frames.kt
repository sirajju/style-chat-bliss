package app.bliss.mobile

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt

// Frames around a photo or video. Only the name travels with the message: the file itself stays as it was.

/** Every frame is drawn 300 wide. [pads]: top, right, bottom, left. [head]: what stands out above it. [corner]: of the picture. */
enum class MediaFrame(val id: String, val label: String, val pads: List<Float>, val head: Float, val corner: Float) {
    Lovely("love", "Lovely", listOf(22f, 22f, 22f, 22f), 8f, 12f),
    Instant("polaroid", "Instant", listOf(16f, 16f, 62f, 16f), 10f, 3f),
    Film("film", "Film strip", listOf(10f, 38f, 10f, 38f), 0f, 5f),
    Lights("lights", "Fairy lights", listOf(26f, 26f, 26f, 26f), 4f, 14f),
    Garden("garden", "Garden", listOf(20f, 20f, 24f, 20f), 6f, 14f),
    Cat("cats", "Cat", listOf(22f, 20f, 26f, 20f), 30f, 16f),
    Space("space", "Space", listOf(20f, 20f, 20f, 20f), 8f, 14f),
    Ocean("ocean", "Ocean", listOf(20f, 20f, 26f, 20f), 4f, 14f),
    Party("party", "Party", listOf(20f, 16f, 16f, 16f), 6f, 12f),
    Sketch("sketch", "Sketch", listOf(16f, 16f, 16f, 16f), 0f, 4f);

    val inner get() = 300f - pads[1] - pads[3]
    fun tall(ratio: Float) = inner / ratio + pads[0] + pads[2]

    companion object {
        fun named(id: String?) = entries.find { it.id == id }
    }
}

/** The caption goes on the white edge of an instant picture, if it is short enough to be read there. */
internal fun MediaFrame?.writes(caption: String) = this == MediaFrame.Instant && caption.isNotBlank() && caption.length <= 40 && '\n' !in caption

/** How wide and high a frame gets within [room], with a picture of [ratio] in it; [room] may have no end downwards. */
internal fun MediaFrame.fit(room: Size, ratio: Float): Size {
    val high = tall(ratio) + head
    val one = minOf(room.width / 300f, room.height / high)
    return Size(300 * one, high * one)
}

private enum class Move { Beat, Twinkle, TwinkleLate, Wag, Bob }
/** One shape of a frame. */
private class Piece(val path: Path, val fill: Color?, val line: Color?, val width: Float, val alpha: Float, val move: Move?, val pivot: Offset)
private class Figure(val name: String?, val x: Float, val y: Float, val scale: Float, val turn: Float)
private class Sheet { val behind = mutableListOf<Piece>(); val front = mutableListOf<Piece>(); val figures = mutableListOf<Figure>() }

private val line = Color(0xFF22282A)
private fun c(hex: Long) = Color(0xFF000000 or hex)
private const val HEART = "M0 9C-15-1-11-13-4-11-1-10 0-7 0-7S1-10 4-11C11-13 15-1 0 9z"
private const val STAR = "M0-1L.27-.27 1 0 .27.27 0 1-.27.27-1 0-.27-.27z"
private fun shape(data: String) = PathParser().parsePathString(data).toPath()
private fun round(x: Float, y: Float, w: Float, h: Float, r: Float) = Path().apply { addRoundRect(RoundRect(Rect(x, y, x + w, y + h), CornerRadius(r))) }
private fun circle(x: Float, y: Float, r: Float) = Path().apply { addOval(Rect(Offset(x, y), r)) }
private fun Path.put(x: Float, y: Float, scale: Float = 1f, turn: Float = 0f) = apply {
    transform(androidx.compose.ui.graphics.Matrix().apply { translate(x, y); rotateZ(turn); scale(scale, scale) })
}

private fun MutableList<Piece>.add(path: Path, fill: Long? = null, line: Color? = app.bliss.mobile.line, width: Float = 2.2f, move: Move? = null, pivot: Offset = Offset.Zero, alpha: Float = 1f) {
    add(Piece(path, fill?.let(::c), line, width, alpha, move, pivot))
}

/** Points along the rim, [gap] or so apart. */
private fun along(high: Float, gap: Float, each: (Float, Float, Int) -> Unit) {
    val across = (284 / gap).roundToInt()
    val down = ((high - 16) / gap).roundToInt().coerceAtLeast(1)
    var i = 0
    repeat(across) { each(8 + 284f * it / across, 8f, i++) }
    repeat(down) { each(292f, 8 + (high - 16) * it / down, i++) }
    repeat(across) { each(292 - 284f * it / across, high - 8, i++) }
    repeat(down) { each(8f, high - 8 - (high - 16) * it / down, i++) }
}

private fun MutableList<Piece>.plate(high: Float, fill: Long, r: Float = 26f) = add(round(1.5f, 1.5f, 297f, high - 3, r), fill)
private fun MutableList<Piece>.edge(frame: MediaFrame, high: Float) =
    add(round(frame.pads[3], frame.pads[0], frame.inner, high - frame.pads[0] - frame.pads[2], frame.corner))
private fun MutableList<Piece>.flower(x: Float, y: Float, scale: Float, fill: Long) {
    repeat(5) { i ->
        val leaf = Path().apply { addOval(Rect(-6f, -17f, 6f, -1f)) }
        leaf.put(0f, 0f, turn = 72f * i)
        add(leaf.put(x, y, scale), fill, width = 2.2f * scale)
    }
    add(circle(x, y, 5.5f * scale), 0xFFD36B, width = 2.2f * scale)
}

private fun sheet(frame: MediaFrame, high: Float) = Sheet().apply {
    when (frame) {
        MediaFrame.Lovely -> {
            along(high, 26f) { x, y, _ -> behind.add(circle(x, y, 15f), 0xF9BCCB) }
            behind.add(round(8f, 8f, 284f, high - 16, 0f), 0xF9BCCB, null)
            front.edge(frame, high)
            listOf(listOf(24f, 22f, 2.1f, -16f), listOf(276f, high - 24, 2.3f, 14f), listOf(262f, 16f, 1.1f, 18f), listOf(40f, high - 14, 1.2f, -12f)).forEach { (x, y, s, turn) ->
                front.add(shape(HEART).put(x, y, s, turn), 0xE5484D, width = 1.3f * s, move = Move.Beat, pivot = Offset(x, y))
            }
        }
        MediaFrame.Instant -> {
            behind.add(round(1f, 1f, 298f, high - 2, 7f), 0xFFFDF7, c(0xD9D5C8), 1.5f)
            front.add(shape("M112-9l76 4-1 22-76-4z"), 0xE9DDA5, null, alpha = .92f)
        }
        MediaFrame.Film -> {
            behind.add(round(0f, 0f, 300f, high, 8f), 0x17191B, null)
            val holes = (high / 32).toInt()
            repeat(holes) { i ->
                val y = (i + .5f) * high / holes - 9
                listOf(11f, 273f).forEach { x -> behind.add(round(x, y, 16f, 18f, 4f), 0xF3EFE2, null) }
            }
        }
        MediaFrame.Lights -> {
            behind.plate(high, 0x26324A, 28f)
            front.edge(frame, high)
            front.add(round(13f, 13f, 274f, high - 26, 20f), line = c(0x0F1726), width = 2.5f)
            val glow = listOf(0xFFD36BL, 0xF28B82L, 0x8ECFF6L, 0xA8D878L)
            along(high - 10, 33f) { x, y, i ->
                front.add(circle(150 + (x - 150) * .965f, y + 5, 6.5f), glow[i % 4], c(0x0F1726), 1.8f, if (i % 2 == 1) Move.Twinkle else Move.TwinkleLate)
            }
        }
        MediaFrame.Garden -> {
            behind.plate(high, 0xB9DD8B)
            front.edge(frame, high)
            front.flower(22f, 24f, 1.25f, 0xF4A3BD)
            front.flower(50f, 13f, .75f, 0xFFFFFF)
            front.flower(280f, high - 62, .9f, 0xFFFFFF)
            front.flower(276f, high - 26, 1.35f, 0xF4A3BD)
            figures += Figure("Garden", 52f, high - 5, .95f, 0f)
        }
        MediaFrame.Cat -> {
            val tail = "M292 ${high - 40}c34 4 30-44 10-58"
            behind.add(shape("M26 20L30-28 86 8zM274 20L270-28 214 8z"), 0xF5B66B)
            behind.add(shape("M38 6l2-18 22 14zM262 6l-2-18-22 14z"), 0xF4A3BD, null)
            behind.add(shape(tail), width = 15f, move = Move.Wag, pivot = Offset(292f, high - 40))
            behind.add(shape(tail), line = c(0xF5B66B), width = 10f, move = Move.Wag, pivot = Offset(292f, high - 40))
            behind.plate(high, 0xF5B66B, 34f)
            behind.add(shape("M138 5v10M150 4v13M162 5v10"), line = c(0xD98A42), width = 4.5f)
            front.edge(frame, high)
            listOf(84f, 216f).forEach { x ->
                front.add(shape("M-22 16c-5-38 49-38 44 0z").put(x, high - 20), 0xFFF6E6)
                front.add(shape("M-7 15v-9M7 15v-9").put(x, high - 20))
            }
        }
        MediaFrame.Space -> {
            behind.plate(high, 0x2A2356)
            front.edge(frame, high)
            listOf(listOf(60f, 11f, 7f), listOf(120f, 9f, 4f), listOf(190f, 12f, 6f), listOf(11f, 110f, 6f), listOf(289f, 90f, 6f), listOf(289f, 180f, 4f), listOf(11f, 230f, 5f),
                listOf(200f, high - 10, 6f), listOf(90f, high - 10, 5f)).filter { it[1] < high - 6 }.forEachIndexed { i, (x, y, r) ->
                front.add(shape(STAR).put(x, y, r), 0xFFE9A8, null, move = if (i % 2 == 1) Move.Twinkle else Move.TwinkleLate)
            }
            val ring = "M-19-28c-22 11-14 20 14 12S34-38 18-35"
            front.add(circle(0f, -22f, 20f).put(262f, 46f, 1.15f), 0xC9A8F5, width = 2.5f)
            front.add(shape(ring).put(262f, 46f, 1.15f), width = 6.9f)
            front.add(shape(ring).put(262f, 46f, 1.15f), line = c(0xFFD98A), width = 2.9f)
            listOf(-5f, 5f).forEach { x -> front.add(circle(x, -31f, 1.7f).put(262f, 46f, 1.15f), 0x22282A, null) }
            figures += Figure("Space", 44f, high - 4, .72f, 8f)
        }
        MediaFrame.Ocean -> {
            behind.plate(high, 0x8FD0DE)
            front.edge(frame, high)
            front.add(shape("M20 ${high - 34}" + "q21.67-16 43.33 0".repeat(6) + "V${high - 22}H20z"), 0x8FD0DE)
            front.add(round(17f, high - 24, 266f, 14f, 0f), 0x8FD0DE, null)
            listOf(Triple(32f, 40f, 9f), Triple(18f, 62f, 5f), Triple(280f, 120f, 8f), Triple(268f, 140f, 4f)).forEach { (x, y, r) -> front.add(circle(x, y, r), 0xDFF4FA, width = 1.6f, move = Move.Bob) }
            figures += Figure("Ocean", 246f, high - 10, 1.05f, 0f)
        }
        MediaFrame.Party -> {
            behind.plate(high, 0xFFF1D6, 22f)
            front.edge(frame, high)
            front.add(shape("M4 8q73 30 146 6t146-6"))
            val flags = listOf(0xF28B82L, 0xFFD36BL, 0x8ECFF6L, 0xA8D878L, 0xCDB6F5L)
            listOf(30 to 15, 68 to 22, 106 to 23, 144 to 16, 182 to 11, 220 to 13, 258 to 13).forEachIndexed { i, (x, y) -> front.add(shape("M${x - 13} ${y - 2}h26l-13 25z"), flags[i % 5]) }
            val bits = listOf(0xE5636BL, 0x3A86C2L, 0x7FAE45L, 0x8868C8L)
            listOf(Triple(9f, 120f, 20f), Triple(291f, 90f, -30f), Triple(9f, 210f, -20f), Triple(290f, 200f, 40f), Triple(60f, high - 8, 10f), Triple(140f, high - 8, -30f), Triple(230f, high - 8, 20f))
                .filter { it.second < high - 4 }.forEachIndexed { i, (x, y, turn) -> front.add(round(-5f, -3f, 10f, 6f, 1.5f).put(x, y, turn = turn), bits[i % 4], null) }
        }
        MediaFrame.Sketch -> {
            behind.add(round(0f, 0f, 300f, high, 10f), 0xFFFDF7, null)
            front.add(shape("M9 11Q150 4 291 9 297 ${high / 2} 290 ${high - 9} 150 ${high - 3} 8 ${high - 10} 3 ${high / 2} 9 11zM14 7Q150 12 287 14 291 ${high / 2} 294 ${high - 13} 150 ${high - 9} 12 ${high - 6} 10 ${high / 2} 14 7z"), width = 1.8f)
        }
    }
}

/** The shapes are the same every time a frame is drawn at one height; a playing one is drawn 60 times a second. */
private val sheets = object : LinkedHashMap<Pair<MediaFrame, Int>, Sheet>(16, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<MediaFrame, Int>, Sheet>?) = size > 40
}
private fun sheetOf(frame: MediaFrame, high: Float): Sheet = synchronized(sheets) { sheets.getOrPut(frame to (high * 4).roundToInt()) { sheet(frame, high) } }

private fun DrawScope.draw(piece: Piece, t: Float) {
    fun swing(seconds: Float, late: Float = 0f) = (1 - cos(2 * PI.toFloat() * (t / seconds + late))) / 2
    val bright = if (t == 0f) 1f else when (piece.move) { Move.Twinkle -> 1 - .65f * swing(1.6f); Move.TwinkleLate -> 1 - .65f * swing(1.6f, .5f); else -> 1f }
    fun DrawScope.itself() {
        piece.fill?.let { drawPath(piece.path, it, piece.alpha * bright) }
        piece.line?.let { drawPath(piece.path, it, piece.alpha * bright, Stroke(piece.width, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
    }
    if (t == 0f || piece.move == null || piece.move == Move.Twinkle || piece.move == Move.TwinkleLate) itself()
    else withTransform({
        when (piece.move) {
            Move.Beat -> (1 + .16f * swing(1.1f)).let { scale(it, it, piece.pivot) }
            Move.Wag -> rotate(wagAt(t), piece.pivot)
            else -> translate(0f, bobAt(t))
        }
    }) { itself() }
}

/** In the frame's own units. */
private fun DrawScope.units(frame: MediaFrame, block: DrawScope.(high: Float) -> Unit) {
    val one = size.width / 300f
    withTransform({ scale(one, one, Offset.Zero); translate(0f, frame.head) }) { block(size.height / one - frame.head) }
}

internal fun DrawScope.frameBehind(frame: MediaFrame, t: Float = 0f) = units(frame) { high -> sheetOf(frame, high).behind.forEach { draw(it, t) } }

internal fun DrawScope.frameInFront(frame: MediaFrame, caption: String = "", t: Float = 0f) = units(frame) { high ->
    val sheet = sheetOf(frame, high)
    sheet.front.forEach { draw(it, t) }
    sheet.figures.forEach { one ->
        withTransform({ translate(one.x, one.y); scale(one.scale, one.scale, Offset.Zero); rotate(one.turn, Offset.Zero) }) {
            drawBuddy(BuddyLook(checkNotNull(one.name)), Stance(), Mood.Plain, Wear.None, t)
        }
    }
    if (frame.writes(caption)) drawIntoCanvas { canvas ->
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("cursive", Typeface.NORMAL); textAlign = Paint.Align.CENTER; color = line.toArgb(); textSize = 25f }
        val wide = pen.measureText(caption)
        if (wide > 264f) pen.textSize = 25f * 264f / wide
        canvas.nativeCanvas.drawText(caption, 150f, high - 22, pen)
    }
}

/** Where the picture goes in a frame of [size]. */
internal fun MediaFrame.hole(size: Size): Rect {
    val one = size.width / 300f
    return Rect(pads[3] * one, (head + pads[0]) * one, size.width - pads[1] * one, size.height - pads[2] * one)
}

/** [picture] in its [frame], as large as the room allows. It moves while [alive]. */
@Composable
internal fun Framed(frame: MediaFrame, ratio: Float, modifier: Modifier = Modifier, caption: String = "", alive: Boolean = false, picture: @Composable BoxScope.() -> Unit) {
    val time = playing(alive)
    Layout({ Box(Modifier.clip(androidx.compose.foundation.shape.GenericShape { size, _ ->
        addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(frame.corner * size.width / frame.inner)))
    }), content = picture) }, modifier.then(if (frame.writes(caption)) Modifier.semantics { contentDescription = caption } else Modifier).drawWithContent {
        frameBehind(frame, time.floatValue)
        drawContent()
        frameInFront(frame, caption, time.floatValue)
    }) { inside, room ->
        val size = frame.fit(Size(if (room.hasBoundedWidth) room.maxWidth.toFloat() else 300.dp.toPx(), if (room.hasBoundedHeight) room.maxHeight.toFloat() else Float.MAX_VALUE), ratio)
        val hole = frame.hole(size)
        val view = inside.first().measure(Constraints.fixed(hole.width.roundToInt().coerceAtLeast(1), hole.height.roundToInt().coerceAtLeast(1)))
        layout(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)) { view.place(hole.left.roundToInt(), hole.top.roundToInt()) }
    }
}
