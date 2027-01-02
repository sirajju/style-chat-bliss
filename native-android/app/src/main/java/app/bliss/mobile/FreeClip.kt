package app.bliss.mobile

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.launch

/** How far up the main button has to be pulled, in dp, or how fast flicked (dp a second), to start filming. */
internal const val PULL_FULL = 64f
/** Far enough to start on letting go. Once there it stays so until the finger clearly came back: resting on the limit would make it flicker. */
internal fun isArmed(was: Boolean, up: Float) = up >= if (was) PULL_FULL * .8f else PULL_FULL
internal fun startsFilming(up: Float, speed: Float) = up >= PULL_FULL || up >= 20f && speed >= 700f

/**
 * A video filmed without holding and without a picture on screen: pull the main button up and let go, tap it to stop.
 * It goes on while you use Bliss, so it belongs to the whole app. The light around the screen ([FreeClipHost]) shows that it runs.
 */
internal class FreeClip(context: Context, private val done: (Shot, Boolean) -> Unit) {
    private val rig = CameraRig(context)
    /** From letting go of the button until the video is there. */
    var on by mutableStateOf(false)
    /** How far the button is pulled up: 1 is far enough. */
    var pull by mutableFloatStateOf(0f)
    private var forStatus = false
    private var say: (String) -> Unit = {}

    fun start(owner: LifecycleOwner, rotation: Int, status: Boolean, say: (String) -> Unit) {
        if (on) return
        on = true
        forStatus = status
        this.say = say
        owner.lifecycleScope.launch {
            val ready = rig.bindUnseen(owner, rotation)
            if (!on) return@launch rig.release() // stopped while the camera was still opening
            if (!ready || !rig.record(::finished)) { end(); say("Could not open the camera.") }
        }
    }

    fun stop() {
        if (!on) return
        if (rig.busy) rig.stop() else { end(); say("Too short to keep.") }
    }

    private fun end() { on = false; rig.release() }

    private fun finished(shot: Shot?) {
        end()
        if (shot != null) done(shot, forStatus)
        else say(if (rig.tooShort) "Too short to keep." else "Could not record the video. Try again.")
    }
}

/** Over every screen: the light around the edges while filming, and a stop button where the main button isn't. Also runs the quick voice recording. */
@Composable
internal fun BoxScope.FreeClipHost(s: Screen, model: BlissModel) {
    val free = model.freeClip
    val mic = model.mic
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val calling by model.callOnScreen.collectAsStateWithLifecycle()
    LaunchedEffect(calling) { if (calling) { free.stop(); if (mic.quickly) mic.end(true, quiet = true) } }
    LaunchedEffect(mic.capture) { while (mic.quickly) { mic.tick(); kotlinx.coroutines.delay(100) } }
    LaunchedEffect(s.account == null) { if (s.account == null && mic.quickly) mic.end(false) }
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) { free.pull = 0f; free.stop(); if (mic.quickly) mic.end(true, quiet = true) } }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
    DisposableEffect(free.on || mic.quickly) { view.keepScreenOn = free.on || mic.quickly; onDispose { view.keepScreenOn = false } }
    FilmingLight(free.on, { free.pull }, Modifier.matchParentSize())
    val home = s.page == Page.Chats || s.page == Page.Calls || s.page == Page.Updates
    AnimatedVisibility(free.on && !home, Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(end = 10.dp),
        enter = scaleIn(spring(dampingRatio = .6f, stiffness = 500f)), exit = scaleOut()) { StopFilming(free::stop) }
    AnimatedVisibility(mic.quickly && !home, Modifier.align(Alignment.CenterEnd).safeDrawingPadding().padding(end = 18.dp),
        enter = scaleIn(spring(dampingRatio = .6f, stiffness = 500f)), exit = scaleOut()) {
        Box(contentAlignment = Alignment.Center) { VoiceRing(mic.levels, mic.quickly, 52.dp); StopFilming { mic.end(true) } }
    }
    // At home the list asks who gets it; from anywhere else it is asked here.
    val shot by model.captured.collectAsStateWithLifecycle()
    if (!home && s.account != null) shot?.let {
        SendTo(it, s, model, status = { model.statusShot.value = it; model.captured.value = null; model.navigate(Page.Updates) }) { model.captured.value = null; it.discard() }
    }
    val spoken by model.voiceTaken.collectAsStateWithLifecycle()
    if (!home && !calling && mic.quick && s.account != null) spoken?.let { SendVoiceTo(it, s, model) { model.voiceTaken.value = null } }
}

@Composable
internal fun StopFilming(click: () -> Unit) =
    Box(Modifier.size(52.dp).shadow(10.dp, CircleShape).background(Look.danger, CircleShape).clip(CircleShape)
        .clickable(role = Role.Button, onClick = click).semantics { contentDescription = "Stop recording" }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(18.dp).background(Color.White, RoundedCornerShape(5.dp)))
    }

/** While pulling, light rises from under the button; letting go sends it around the screen, where it circles until the end. */
@Composable
internal fun FilmingLight(on: Boolean, pull: () -> Float, modifier: Modifier) {
    val shown by animateFloatAsState(if (on) 1f else 0f, if (stillMotion) snap() else tween(if (on) 500 else 300), label = "filming")
    val wave = remember { Animatable(1f) }
    LaunchedEffect(on) { if (on && !stillMotion) { wave.snapTo(0f); wave.animateTo(1f, tween(750, easing = LinearOutSlowInEasing)) } }
    // Nothing runs while nothing shows.
    val round = if (shown > 0f && !stillMotion) rememberInfiniteTransition(label = "round").animateFloat(0f, 1f, infiniteRepeatable(tween(5200, easing = LinearEasing)), label = "round") else remember { mutableFloatStateOf(.1f) }
    val bright = lerp(Look.lime1, Color.White, if (night) .35f else 0f)
    Canvas(modifier) {
        val far = pull()
        if (far > 0f) rising(far)
        if (wave.value < 1f) {
            val reach = size.height * 1.15f * wave.value
            drawCircle(Brush.radialGradient(0f to Color.Transparent, .72f to Color.Transparent, .9f to Look.lime1.copy(alpha = .5f * (1 - wave.value)), 1f to Color.Transparent,
                center = Offset(size.width / 2, size.height), radius = reach.coerceAtLeast(1f)), reach, Offset(size.width / 2, size.height))
        }
        if (shown > 0f) edgeLight(round.value, shown, bright)
    }
}

private fun DrawScope.rising(far: Float) {
    val strong = far.coerceIn(0f, 1f)
    val reach = size.width * (.35f + .6f * strong)
    drawCircle(Brush.radialGradient(listOf(Look.lime1.copy(alpha = .3f * strong), Look.lime1.copy(alpha = .14f * strong), Color.Transparent),
        Offset(size.width / 2, size.height), reach), reach, Offset(size.width / 2, size.height))
}

private fun DrawScope.edgeLight(turn: Float, shown: Float, bright: Color) {
    val way = turn * 2 * PI.toFloat()
    val middle = Offset(size.width / 2, size.height / 2)
    val arm = Offset(cos(way) * size.width * .7f, sin(way) * size.height * .6f)
    val breath = .8f + .2f * sin(way * 3)
    // Many faint lines over each other fade inwards without steps; the last is the bright edge.
    for ((wide, alpha) in (18 downTo 2).map { it * 2f to .055f } + (3f to 1f)) {
        val line = wide.dp.toPx()
        val a = alpha * shown * (if (wide > 3f) breath else 1f)
        val brush = Brush.linearGradient(listOf(bright.copy(alpha = a), Look.lime2.copy(alpha = a * .55f), Look.danger.copy(alpha = a * .8f)), middle + arm, middle - arm)
        drawRoundRect(brush, Offset.Zero, Size(size.width, size.height), CornerRadius(30.dp.toPx()), style = Stroke(line))
    }
}
