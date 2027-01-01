package app.bliss.mobile

import android.animation.ValueAnimator
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.random.Random

// The style's character on the tab bar: it goes along to the page you open, does a trick when tapped, brings new
// messages, sleeps, poses while you film, celebrates an empty inbox, plays, peeks over a long list and dresses for the hour.

internal enum class Mood { Plain, Happy, Sleepy, Wow }
internal enum class Wear { None, Cap, Sun }
internal enum class Act { Step, Trick, Mail, Wake, Dance, Toy }

/** Nightcap late in the evening, sunglasses around noon. */
internal fun wearAt(hour: Int) = when (hour) { in 22..23, in 0..5 -> Wear.Cap; in 11..14 -> Wear.Sun; else -> Wear.None }

/** One character, in the drawing's own units: it stands on (0,0) and [tall] is where its head ends. */
internal class BuddyLook(val name: String) {
    val body by lazy { art(name + "Friend") }
    val arm by lazy { art(name + "Arm") }
    val cap by lazy { art(name + "Cap") }
    val sun by lazy { art(name + "Sun") }
    val toy by lazy { art(name + "Toy") }
    fun face(mood: Mood) = art(name + mood.name)
    val tall = when (name) { "Garden" -> 46f; "Cats" -> 62f; "Rainy" -> 48f; "Space" -> 84f; "Snacks" -> 56f; "Ocean" -> 44f; "Forest" -> 68f; "FestivalSnow" -> 76f; "FestivalParty" -> 62f; else -> 58f }
    /** The frog holds its leaf to the right of itself. */
    val shift = if (name == "Rainy") -8f else 0f
    val rolls = name in listOf("Cats", "Snacks", "Forest", "FestivalSnow", "FestivalParty")
    val trick = when (name) { "Garden" -> 2.4f; "Cats" -> 2.4f; "Rainy" -> 2f; "Space" -> 2.4f; "Snacks" -> 2.4f; "Ocean" -> 2.7f; "Forest" -> 1.8f; "Festival" -> 1.6f; "FestivalSnow" -> 1.5f; else -> 1.4f }
    fun seconds(act: Act) = when (act) { Act.Step -> .34f; Act.Trick -> trick; Act.Mail -> .85f; Act.Wake -> .45f; Act.Dance -> 1.9f; Act.Toy -> 2.7f }
}

/** How it stands at one moment. [slot] is only used while it hops from one place on the bar to the next. */
internal data class Stance(val slot: Float = 0f, val x: Float = 0f, val up: Float = 0f, val turn: Float = 0f, val wide: Float = 1f, val high: Float = 1f, val mood: Mood? = null,
                           /** The hat, the cherry or the flame by itself. */
                           val partUp: Float = 0f, val partTurn: Float = 0f, val partHigh: Float = 1f)

/** Passes through [stops] as [p] goes from 0 to 1, slowing down at each. */
internal fun through(p: Float, vararg stops: Float): Float {
    val at = p.coerceIn(0f, 1f) * (stops.size - 1)
    val i = at.toInt().coerceAtMost(stops.size - 2)
    val part = at - i
    return stops[i] + (stops[i + 1] - stops[i]) * (1 - cos(PI.toFloat() * part)) / 2
}
private fun straight(p: Float, vararg stops: Float): Float {
    val at = p.coerceIn(0f, 1f) * (stops.size - 1)
    val i = at.toInt().coerceAtMost(stops.size - 2)
    return stops[i] + (stops[i + 1] - stops[i]) * (at - i)
}

/** The camera button stands higher than the bar. */
internal const val CAMERA_SLOT = 2
internal fun standAt(slot: Int) = if (slot == CAMERA_SLOT) 36f else 0f

private const val TOY_JUMP = 1.5f

internal fun stance(act: Act, look: BuddyLook, t: Float, from: Int = 0, to: Int = 0): Stance {
    val p = (t / look.seconds(act)).coerceIn(0f, 1f)
    return when (act) {
        Act.Step -> Stance(from + (to - from) * p, up = standAt(from) + (standAt(to) - standAt(from)) * p + 4 * 38 * p * (1 - p),
            wide = through(p, 1f, 1.1f, .93f, .95f, 1.1f, 1f), high = through(p, 1f, .86f, 1.09f, 1.06f, .87f, 1f), mood = Mood.Happy)
        Act.Mail -> Stance(up = through(p, 0f, 34f, 0f, 16f, 0f), wide = through(p, 1f, .95f, 1.1f, 1f, 1f), high = through(p, 1f, 1.06f, .88f, 1f, 1f), mood = Mood.Happy)
        Act.Wake -> Stance(up = through(p, 0f, 14f, 0f), mood = Mood.Wow)
        Act.Dance -> Stance(x = through(p, 0f, -10f, 0f, 10f, 0f, -10f, 0f, 10f, 0f), up = through(p, 0f, 18f, 0f, 18f, 0f, 18f, 0f, 18f, 0f),
            turn = through(p, 0f, -10f, 0f, 10f, 0f, -10f, 0f, 10f, 0f), mood = Mood.Happy)
        Act.Toy -> {
            val jump = (t - TOY_JUMP) / .76f
            if (jump < 0) Stance(turn = through(t / TOY_JUMP, 0f, 4f, 4f)) else if (jump > 1) Stance(mood = Mood.Happy)
            else Stance(up = through(jump, 0f, 0f, 50f, 54f, 0f, 0f), wide = through(jump, 1f, 1.12f, .94f, 1f, 1.1f, 1f), high = through(jump, 1f, .82f, 1.08f, 1f, .86f, 1f), mood = Mood.Wow)
        }
        Act.Trick -> when (look.name) {
            "Garden" -> (t / .9f).let { Stance(wide = through(it, 1f, 1.12f, .9f, 1f), high = through(it, 1f, .8f, 1.16f, 1f), mood = Mood.Happy) }
            "Cats" -> (t / 1.3f).let { Stance(wide = through(it, 1f, 1.22f, 1.22f, .9f, 1f), high = through(it, 1f, .74f, .74f, 1.14f, 1f), mood = Mood.Happy) }
            "Rainy" -> if (t < FLY_CAUGHT) Stance(mood = if (t < FLY_CAUGHT - .12f) null else Mood.Wow) else ((t - FLY_CAUGHT - .15f) / .7f).let {
                Stance(wide = through(it, 1f, 1.1f, 1f, 1.08f, 1f), high = through(it, 1f, .9f, 1f, .92f, 1f), mood = Mood.Happy) }
            "Space" -> Stance(up = through(p, 0f, 54f, 84f, 64f, 0f), turn = through(p, 0f, 40f, 190f, 330f, 360f), mood = Mood.Wow)
            "Snacks" -> Stance(turn = through(t / 1.4f, 0f, -9f, 9f, -7f, 7f, 0f), mood = Mood.Happy)
            "Ocean" -> (t / 1.5f).let { Stance(wide = through(it, 1f, 1.14f, .94f, 1.1f, 1f), high = through(it, 1f, .9f, 1.06f, .92f, 1f), mood = Mood.Wow) }
            // Turning round, seen from the front.
            "Forest" -> if (t < 1.1f) (t / 1.1f).let { Stance(up = straight(it, 0f, 7f, 0f, 7f, 0f, 7f, 0f, 7f, 0f), wide = straight(it, 1f, .1f, -1f, -.1f, 1f, .1f, -1f, -.1f, 1f), mood = Mood.Happy) }
                else Stance(turn = through((t - 1.1f) / .7f, 0f, -8f, 7f, 0f), mood = Mood.Wow)
            "FestivalSnow" -> Stance(partUp = through(t, 0f, 50f, 0f), partTurn = through(t, 0f, -360f), wide = through((t - 1) / .4f, 1f, 1.08f, 1f), high = through((t - 1) / .4f, 1f, .92f, 1f), mood = if (t < 1) Mood.Wow else Mood.Happy)
            "FestivalParty" -> Stance(partUp = through(t / 1.1f, 0f, 38f, 0f, 11f, 0f), wide = through(t / .8f, 1f, 1.12f, .95f, 1f), high = through(t / .8f, 1f, .85f, 1.08f, 1f), mood = Mood.Happy)
            else -> Stance(partHigh = through(t / 1.4f, 1f, 1.6f, 1.2f, 1.7f, 1f), mood = Mood.Happy)
        }
    }
}

private const val FLY_CAUGHT = 1.12f
private val confetti = listOf(0xFFF28B82, 0xFFFFD36B, 0xFF8ECFF6, 0xFFA8D878, 0xFFCDB6F5).map(::Color)
private val sprinkles = listOf(0xFFE5636B, 0xFF7FAE45, 0xFF8868C8, 0xFF3A86C2, 0xFFF0A92E).map(::Color)

/** Little things going up one after the other, from the head of the character. */
private fun DrawScope.rising(name: String, count: Int, tall: Float, t: Float) {
    val thing = art(name) ?: return
    repeat(count) { i ->
        val p = (t - i * .22f) / 1.4f
        if (p > 0 && p < 1) translate(floatArrayOf(-22f, 20f, -6f, 26f, 8f)[i % 5], -tall - 4 - straight(p, -6f, 24f, 60f)) {
            scale(through(p, .5f, 1f, 1.1f), Offset.Zero) { drawArt(thing, strength = straight(p, 0f, 1f, .8f, 0f)) }
        }
    }
}

/** Flung up and falling apart. The same every time, but not in a line. */
private inline fun DrawScope.flung(count: Int, spread: Float, high: Float, tall: Float, t: Float, crossinline thing: DrawScope.(Int, Float) -> Unit) = repeat(count) { i ->
    val p = t / (1.1f + i % 4 * .12f)
    if (p > 0 && p < 1) {
        val side = (i / (count - 1f) - .5f) * 2
        val up = high * (.55f + (i * 37 % 10) * .07f)
        translate(side * (12 + spread * p), -tall - 6 - 4 * up * p * (1 - p) + 22 * p * p) { rotate(side * 260 * p, Offset.Zero) { thing(i, straight(p, 1f, 1f, 1f, 0f)) } }
    }
}

/** What comes with an act: hearts, sparks, the flower, the fly and the tongue, confetti. */
internal fun DrawScope.actProps(act: Act, look: BuddyLook, t: Float) {
    if (act == Act.Dance) flung(14, 120f, 110f, look.tall, t) { i, seen -> drawRect(confetti[i % 5], Offset(-4f, -5f), Size(8f, 10f), alpha = seen) }
    if (act == Act.Trick) when (look.name) {
        "Cats", "Snacks" -> rising("Heart", 4, look.tall, t)
        "Ocean" -> rising("Bubble", 6, look.tall, t)
        "Festival" -> flung(7, 80f, 80f, look.tall, t) { _, seen -> art("Spark")?.let { drawArt(it, strength = seen) } }
        "FestivalParty" -> flung(10, 85f, 75f, look.tall, t) { i, seen -> drawLine(sprinkles[i % 5], Offset(-5f, 0f), Offset(5f, 0f), 5f, StrokeCap.Round, alpha = seen) }
        "Garden" -> (t - .33f).takeIf { it > 0 && it < 2 }?.let { at ->
            val size = when { at < .6f -> through(at / .6f, 0f, 1.15f, 1f); at < 1.7f -> 1f; else -> 1 - (at - 1.7f) / .3f }
            translate(0f, -look.tall - 22) { scale(size.coerceAtLeast(.01f), Offset.Zero) { rotate(-120 * (1 - (at / .5f).coerceAtMost(1f)) + 6 * at, Offset.Zero) { art("Flower")?.let { drawArt(it) } } } }
        }
        "Rainy" -> {
            val mouth = Offset(-3f, -21f)
            val fly = Offset(82f, -40f)
            val out = when { t < FLY_CAUGHT - .12f -> 0f; t < FLY_CAUGHT -> 1 - (FLY_CAUGHT - t) / .12f; else -> 1 - (t - FLY_CAUGHT) / .15f }.coerceIn(0f, 1f)
            val tip = mouth + (fly - mouth) * out
            if (out > 0) { drawLine(Color(0xFF22282A), mouth, tip, 9f, StrokeCap.Round); drawLine(Color(0xFFE5636B), mouth, tip, 5.5f, StrokeCap.Round) }
            val near = (t / (FLY_CAUGHT - .2f)).coerceAtMost(1f)
            val at = if (t < FLY_CAUGHT) fly + Offset(through(near, 76f, 30f, 14f, 0f), through(near, -30f, 8f, -12f, 0f)) else tip
            if (t < FLY_CAUGHT + .15f) translate(at.x, at.y) { art("Fly")?.let { drawArt(it) } }
        }
    }
}

/** The character itself on (0,0). [alive]: seconds into its blinking and wagging, 0 at rest. */
internal fun DrawScope.drawBuddy(look: BuddyLook, pose: Stance, mood: Mood, wear: Wear, alive: Float, wave: Float? = null, letter: Boolean = false, ink: Color = Color(0xFF5A7FC0)) {
    val asleep = mood == Mood.Sleepy
    // A hat on a hat looks silly: the snowman takes his off for the nightcap.
    val cap = wear == Wear.Cap
    withTransform({
        translate(pose.x, -pose.up)
        rotate(pose.turn, Offset.Zero)
        scale(pose.wide, pose.high * if (asleep) 1 - .02f * (1 - cos(2 * PI.toFloat() * alive / 2.6f)) else 1f, Offset.Zero)
    }) {
        look.body?.let { drawArt(it, alive, part = {
            translate(0f, -pose.partUp)
            rotate(pose.partTurn, Offset(0f, -68f))
            scale(1f + (pose.partHigh - 1) * .3f, pose.partHigh, Offset(0f, -28f))
        }, hide = if (cap && look.name == "FestivalSnow") 'h' else null) }
        look.face(mood)?.let { drawArt(it, alive) }
        if (wave != null) look.arm?.let { arm -> rotate(7 + 17 * sin(2 * PI.toFloat() * wave / .5f), arm.marks.first().bounds.bottomRight) { drawArt(arm) } }
        if (cap) look.cap?.let { drawArt(it) }
        if (wear == Wear.Sun && !asleep) look.sun?.let { drawArt(it) }
        if (asleep) art("Zed")?.let { zed -> repeat(3) { i ->
            val p = (alive / 2.6f + i / 3f) % 1f
            translate(floatArrayOf(24f, 30f, 26f)[i], -look.tall + floatArrayOf(8f, 0f, -9f)[i] + 8 - 16 * p) {
                scale(floatArrayOf(.8f, 1f, 1.3f)[i], Offset.Zero) { drawArt(zed, tint = ink, strength = straight(p, .2f, 1f, 1f, .2f)) }
            }
        } }
        if (letter) translate(0f, -look.tall - (if (look.name == "Garden") 30 else 15) + bobAt(alive)) { art("Letter")?.let { drawArt(it) } }
    }
}

/** What it remembers while a chat lies over the list. */
internal class Buddy {
    var at by mutableIntStateOf(0)
    var asleep by mutableStateOf(false)
    var letter by mutableStateOf(false)
    /** Unread messages when last seen; -1 before the first look. */
    var unread = -1
    var owner = ""
    var act by mutableStateOf<Act?>(null)
        private set
    val time = mutableFloatStateOf(0f)
    var from = 0
        private set
    var to = 0
        private set
    var touched by mutableIntStateOf(0)
        private set
    var startled = false
    private val turn = Mutex()

    fun touch() { if (asleep) { asleep = false; startled = true }; touched++ }

    private suspend fun play(next: Act, look: BuddyLook) {
        val seconds = look.seconds(next)
        time.floatValue = 0f
        act = next
        try {
            val start = withFrameNanos { it }
            do withFrameNanos { time.floatValue = ((it - start) / 1e9f).coerceIn(0f, seconds) } while (time.floatValue < seconds)
        } finally { act = null }
    }
    /** Unless it is busy with something else. */
    suspend fun perform(next: Act, look: BuddyLook) { if (ValueAnimator.areAnimatorsEnabled() && turn.tryLock()) try { play(next, look) } finally { turn.unlock() } }
    /** One hop after the other. [target] may change on the way. */
    suspend fun goTo(look: BuddyLook, target: () -> Int) = turn.withLock {
        while (at != target()) {
            from = at
            to = at + (target() - at).sign
            if (ValueAnimator.areAnimatorsEnabled()) play(Act.Step, look)
            at = to
        }
    }
}

/** What the home page knows that it reacts to. */
internal class BuddyDay(val page: Int, /** Nothing lies over the tabs. */ val active: Boolean, /** The list leaves the end of the screen free. */ val room: Boolean, val scrolling: Boolean,
                        /** The round preview is open over the button. */ val held: Boolean, val filming: Boolean, val typing: Boolean,
                        /** Below zero while the chats are not there yet. */ val unread: Int, val owner: String)

private const val ONE = .86f
/** How much of its head looks over the bar when there is no room. */
private const val PEEK = 34f

/** Two layers: it stands behind the bar, and passes in front of the camera button. [cell] is a fifth of the bar. */
@Composable
internal fun BuddyLayer(buddy: Buddy, style: AppStyle, day: BuddyDay, cell: Dp, front: Boolean, tapped: () -> Unit = {}) {
    val look = remember(style.look) { BuddyLook(style.look) }
    val lively = Look.moving && !stillMotion
    val near by animateFloatAsState(if (lively && day.filming) 1f else 0f, tween(340, easing = FastOutSlowInEasing), label = "pose")
    val wave = if (near > 0) playing(true) else null
    // Under the edge of the round preview, above the words beside the button.
    val wider by animateFloatAsState(if (day.held) 1f else 0f, tween(if (near == 0f) 0 else 340), label = "wider")
    var ducked by remember { mutableStateOf(false) }
    LaunchedEffect(day.scrolling) { if (!day.scrolling) delay(450); ducked = day.scrolling }
    val away = look.tall + 42
    val low by animateFloatAsState(when {
        !lively -> if (day.room && day.page == 0) 0f else away
        buddy.act == Act.Step || day.filming -> 0f
        day.room -> 0f
        ducked || day.typing -> away
        else -> look.tall - PEEK
    }, if (stillMotion) snap() else spring(.66f, 300f), label = "low")
    val alive = playing(Look.moving && day.active && low < away - 1)
    val wear = if (!lively) Wear.None else remember(day.active, day.page) { wearAt(java.time.LocalTime.now().hour) }
    val dark = night
    Canvas(Modifier.fillMaxSize()) {
        val act = buddy.act
        val t = buddy.time.floatValue
        val passing = act == Act.Step && (buddy.from == CAMERA_SLOT || buddy.to == CAMERA_SLOT) || near > 0
        if (passing != front || low >= away - .5f) return@Canvas
        val one = ONE * density
        val pose = if (act == null) Stance() else stance(act, look, t, buddy.from, buddy.to)
        val home = if (!lively) 0f else if (act == Act.Step) pose.slot else buddy.at.toFloat()
        val own = cell.toPx() * (home + .5f)
        // While filming: beside the button, where nothing else is.
        val beside = cell.toPx() * 2.5f - (80 + 40 * wider).dp.toPx() * if (home > 2) -1 else 1
        val x = own + (beside - own) * near
        val mood = when { near > 0 -> Mood.Happy; buddy.asleep -> Mood.Sleepy; pose.mood != null -> pose.mood; buddy.letter -> Mood.Happy; else -> Mood.Plain }
        clipRect(-200f, -2000f, size.width + 200, if (!front) 30.dp.toPx() else if (act == Act.Step) size.height else 1.dp.toPx()) {
            val toy = look.toy
            if (act == Act.Toy && toy != null) {
                // Past it in the moment of its jump.
                val far = size.width + 40 * one
                val roll = far + (own - far) * t / (TOY_JUMP + .38f)
                translate(roll, 1.dp.toPx()) { scale(one, Offset.Zero) { translate(0f, -14f) { rotate(if (look.rolls) -t * 340 else 0f, Offset.Zero) { drawArt(toy) } } } }
            }
            translate(x + look.shift * one, (1 - 14 * wider * near).dp.toPx() + (low - 4 * 24 * near * (1 - near)) * one) {
                scale(one, Offset.Zero) {
                    val moving = if (act != null) t % PLAY_SECONDS else alive.floatValue
                    drawBuddy(look, pose, mood, if (buddy.asleep) Wear.Cap else wear, moving, wave?.floatValue, buddy.letter && near == 0f, if (dark) Color(0xFFA9C4F5) else Color(0xFF5A7FC0))
                    if (act != null) actProps(act, look, t)
                }
            }
        }
    }
    if (front || !lively) return

    val now by rememberUpdatedState(day)
    val on = day.active && !day.filming
    LaunchedEffect(buddy, look, on) { if (on) snapshotFlow { now.page }.collect { buddy.goTo(look) { now.page } } }
    LaunchedEffect(buddy, look, on, day.unread, day.owner) {
        if (buddy.owner != day.owner) { buddy.owner = day.owner; buddy.unread = -1; buddy.letter = false }
        if (!on || day.unread < 0) return@LaunchedEffect
        val before = buddy.unread
        buddy.unread = day.unread
        when {
            before < 0 -> Unit
            day.unread > before -> { buddy.touch(); buddy.letter = true; buddy.perform(Act.Mail, look) }
            day.unread < before -> {
                buddy.letter = false
                if (day.unread == 0) { delay(700); buddy.perform(Act.Dance, look) }
            }
        }
    }
    LaunchedEffect(buddy, look, on, buddy.touched) {
        if (buddy.startled) { buddy.startled = false; buddy.perform(Act.Wake, look) }
        if (on) { delay(60_000); if (!buddy.letter) buddy.asleep = true }
    }
    val free = on && day.room && day.page == 0 && !buddy.asleep && !buddy.letter
    LaunchedEffect(buddy, look, free) { while (free) { delay(Random.nextLong(25_000, 50_000)); if (!now.scrolling && !now.typing) buddy.perform(Act.Toy, look) } }

    val scope = rememberCoroutineScope()
    if (on && day.room && low < 2) Box(Modifier.offset(cell * buddy.at + cell / 2 - 29.dp, (-60).dp).size(58.dp, 60.dp).semantics { contentDescription = "Your character" }
        .clickable(remember { MutableInteractionSource() }, null, onClickLabel = if (buddy.letter) "Open the new message" else "Play") {
            if (buddy.letter) { buddy.letter = false; tapped() } else scope.launch { buddy.touch(); buddy.perform(Act.Trick, look) }
        })
}

/** A character standing by itself, for choosing one. */
@Composable
internal fun Character(style: AppStyle, mood: Mood, modifier: Modifier) {
    val look = remember(style.look) { BuddyLook(style.look) }
    Canvas(modifier) {
        val one = minOf(size.width / 84f, size.height / 92f)
        translate(size.width / 2 + look.shift * one, size.height - 5 * one) { scale(one, Offset.Zero) { drawBuddy(look, Stance(), mood, Wear.None, 0f) } }
    }
}
