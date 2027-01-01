package app.bliss.mobile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

private fun Context.has(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
internal fun Context.say(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
private fun clipClock(millis: Long) = "${millis / 60_000}:${(millis / 1000 % 60).toString().padStart(2, '0')}"

/**
 * One press, two meanings: a tap, or a hold that lasts until the finger lifts or slides [away] to the left.
 * [drag] hears where the finger is meanwhile. With [swipe], a quick move sideways before the hold begins is a third one:
 * it hears how far the finger went in dp (and whether it just began), then [swiped] how fast it was going when it let go.
 * With [pull], a quick move up is a fourth: how far up in dp, then [pulled] how far and how fast when it let go (not a number: taken away).
 * It must come before any graphicsLayer that moves or scales what it is on: measured inside one, the finger seems to go
 * back each time the button follows it, and the button trembles. [stretch] makes a hold's distances that much longer.
 */
@Composable
private fun Modifier.tapOrHold(enabled: Boolean, press: (Boolean) -> Unit, tap: () -> Unit, hold: () -> Unit,
                               lift: () -> Unit, away: () -> Unit, drag: (HoldDrag) -> Unit = {},
                               swipe: ((Float, Boolean) -> Unit)? = null, swiped: (Float) -> Unit = {},
                               pull: ((Float) -> Unit)? = null, pulled: (Float, Float) -> Unit = { _, _ -> },
                               stretch: () -> Float = { 1f }): Modifier {
    val onStretch by rememberUpdatedState(stretch)
    val onPress by rememberUpdatedState(press)
    val onTap by rememberUpdatedState(tap)
    val onHold by rememberUpdatedState(hold)
    val onLift by rememberUpdatedState(lift)
    val onAway by rememberUpdatedState(away)
    val onDrag by rememberUpdatedState(drag)
    val onSwipe by rememberUpdatedState(swipe)
    val onSwiped by rememberUpdatedState(swiped)
    val onPull by rememberUpdatedState(pull)
    val onPulled by rememberUpdatedState(pulled)
    return if (!enabled) this else pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown().also { it.consume() }
            onPress(true)
            try {
                var held = false
                // The moment the finger had clearly gone sideways. On a busy phone that can be the lift itself.
                var sideways: androidx.compose.ui.input.pointer.PointerInputChange? = null
                var upward: androidx.compose.ui.input.pointer.PointerInputChange? = null
                val up = try { withTimeout(320) {
                    if (onSwipe == null) waitForUpOrCancellation()
                    else {
                        var end: androidx.compose.ui.input.pointer.PointerInputChange? = null
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            val x = abs(change.position.x - down.position.x).toDp()
                            if (x > SWIPE_FROM && x > abs(change.position.y - down.position.y).toDp()) { sideways = change; break }
                            if (onPull != null && (down.position.y - change.position.y).toDp() > SWIPE_FROM) { upward = change; break }
                            if (!change.pressed) { end = change; break }
                            if (change.isOutOfBounds(size, extendedTouchPadding)) break
                        }
                        end
                    }
                } }
                catch (_: PointerEventTimeoutCancellationException) { held = true; null }
                val begun = sideways
                val rising = upward
                if (rising != null) {
                    val speed = VelocityTracker()
                    speed.addPosition(down.uptimeMillis, down.position)
                    var change: androidx.compose.ui.input.pointer.PointerInputChange = rising
                    var far = 0f
                    var lifted = false
                    while (true) {
                        if (change.pressed || change === rising) {
                            speed.addPosition(change.uptimeMillis, change.position)
                            far = (down.position.y - change.position.y).toDp().value.coerceAtLeast(0f)
                            onPull?.invoke(far)
                        }
                        if (!change.pressed) { lifted = !change.isConsumed; change.consume(); break }
                        change.consume()
                        change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    }
                    onPulled(if (lifted) far else Float.NaN, -speed.calculateVelocity().y.toDp().value)
                }
                else if (begun != null) {
                    onPress(false)
                    val speed = VelocityTracker()
                    speed.addPosition(down.uptimeMillis, down.position)
                    val from = down.position.x + if (begun.position.x > down.position.x) SWIPE_FROM.toPx() else -SWIPE_FROM.toPx()
                    var change: androidx.compose.ui.input.pointer.PointerInputChange = begun
                    var first = true
                    var lifted = false
                    while (true) {
                        // A lift taken over by a system gesture is no swipe: it goes back to where it was.
                        if (!change.pressed) lifted = !change.isConsumed
                        if (change.pressed || first) {
                            speed.addPosition(change.uptimeMillis, change.position)
                            onSwipe?.invoke((change.position.x - from).toDp().value, first)
                            first = false
                        }
                        change.consume()
                        if (!change.pressed) break
                        change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    }
                    onSwiped(if (lifted) speed.calculateVelocity().x.toDp().value else Float.NaN)
                }
                else if (up != null) { up.consume(); onTap() }
                else if (held) {
                    onHold()
                    val hand = HoldDrag()
                    // Counted from where the hold began, so a finger that drifted before that does not switch anything.
                    var from = down.position
                    var first = true
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (first) { from = change.position; first = false }
                        if (!hand.cancelled) {
                            val by = onStretch()
                            hand.move((change.position.x - from.x).toDp().value / by, (change.position.y - from.y).toDp().value / by)
                            if (hand.cancelled) onAway() else onDrag(hand)
                        }
                        if (!change.pressed) break
                    }
                    if (!hand.cancelled) onLift()
                }
            } finally { onPress(false) }
        }
    }
}

private fun previewView(context: Context) = PreviewView(context).apply {
    // Drawn like any other view, so it can be round, grow and slide with the page.
    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    scaleType = PreviewView.ScaleType.FILL_CENTER
    keepScreenOn = true
}

/** A finger that went this far sideways is swiping, not pressing. */
private val SWIPE_FROM = 10.dp

/** The button's size while it's held or pulled. */
private const val HELD_SCALE = 1.12f

/** How far the finger goes, in dp, to turn the dial by one button. */
private const val DIAL_STEP = 112f

/**
 * The raised centre button. As the camera: tap to open it, hold to record a selfie video that shows live behind it.
 * A quick swipe turns it, like a dial, into Voice ([mic], drawn by [VoiceOverlay]) or New chat ([newChat]).
 */
@Composable
internal fun CameraButton(model: BlissModel, enabled: Boolean, mic: MicRig, modifier: Modifier = Modifier, status: Boolean = false, newChat: () -> Unit, openCamera: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val rig = remember { CameraRig(context) }
    val screenView = androidx.compose.ui.platform.LocalView.current
    // Decided when the hold starts, whatever tab shows by the time it ends.
    var forStatus by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    // The bubble is on screen from the hold until it has shrunk away; the finger decides [holding].
    var shown by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    // Slid down: it goes on filming, in its bubble, without the finger.
    var locked by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<PreviewView?>(null) }
    val grow = remember { Animatable(0f) }
    var asking by remember { mutableStateOf<List<String>>(emptyList()) }
    var thenOpen by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        if (answers.isEmpty()) return@rememberLauncherForActivityResult
        if (answers.values.all { it }) { if (thenOpen) openCamera() else context.say("Ready. Hold the button to record.") }
        else context.say("Allow the ${if (answers[Manifest.permission.CAMERA] == false) "camera" else "microphone"} for Bliss in Android settings.")
    }
    fun missing(vararg names: String) = names.filterNot(context::has)

    // The dial. [now] is the button in front; it stays there until Bliss is closed, then Settings decides again.
    val now by model.buttonNow.collectAsStateWithLifecycle()
    val turn = remember { Animatable(-now.ordinal.toFloat()) }
    var goal by remember { mutableIntStateOf(-now.ordinal) }
    var turnFrom by remember { mutableFloatStateOf(0f) }
    // Where the finger has it: the dial itself follows a frame later.
    var turnTo by remember { mutableFloatStateOf(0f) }
    var turning by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    val near by remember { derivedStateOf { buttonAt(turn.value) } }
    // Asks the model, not [now]: after two quick swipes that still holds the button before, and the dial would jump back to it.
    LaunchedEffect(now) { if (buttonAt(goal.toFloat()) != model.buttonNow.value) { goal = -model.buttonNow.value.ordinal; turn.snapTo(goal.toFloat()) } }
    LaunchedEffect(near) { if (turning) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    LaunchedEffect(turning, now) { if (turning) naming = true else { delay(900); naming = false } }
    fun rest(at: Int, speed: Float = 0f) {
        turning = false
        goal = at
        if (buttonAt(at.toFloat()) != now) naming = true
        model.buttonNow.value = buttonAt(at.toFloat())
        scope.launch { turn.animateTo(at.toFloat(), dialSpring, speed.coerceIn(-DIAL_SPEED, DIAL_SPEED)) }
    }
    // Pulled up and let go: filming goes on by itself until the next tap.
    val free = model.freeClip
    val lifted = remember { Animatable(0f) }
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) { if (armed) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    fun film() {
        val need = missing(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        when {
            shown || mic.recording || free.on -> Unit
            model.callOnScreen.value -> context.say("Finish your call first.")
            need.isNotEmpty() -> { thenOpen = false; asking = need }
            else -> {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                free.start(owner, screenView.display?.rotation ?: 0, status, context::say)
            }
        }
    }
    // Set further down, where the recording is ended.
    var finish: () -> Unit = {}
    fun talk(handsFree: Boolean) {
        val need = missing(Manifest.permission.RECORD_AUDIO)
        when {
            mic.recording || shown -> Unit
            model.callOnScreen.value -> context.say("Finish your call first.")
            need.isNotEmpty() -> { thenOpen = false; asking = need }
            mic.start(handsFree) -> haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    fun tapped() {
        when {
            free.on -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); free.stop() }
            locked -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); finish() }
            shown || mic.recording -> Unit
            now == HomeButton.New -> newChat()
            now == HomeButton.Voice -> talk(true)
            model.callOnScreen.value -> context.say("Finish your call first.")
            missing(Manifest.permission.CAMERA).isEmpty() -> openCamera()
            else -> { thenOpen = true; asking = missing(Manifest.permission.CAMERA) }
        }
    }

    // Where the finger has been dragged: right for light, up for the other camera.
    var light by remember { mutableFloatStateOf(0f) }
    var back by remember { mutableStateOf(false) }
    fun close() {
        holding = false
        locked = false
        light = 0f
        scope.launch {
            grow.animateTo(0f, tween(180))
            rig.release()
            shown = false
            view = null
        }
    }
    fun finished(shot: Shot?) {
        if (shot != null) { if (forStatus) model.statusShot.value = shot else model.captured.value = shot } else rig.trouble?.let(context::say)
        if (shown) close()
    }
    fun lift() {
        if (!holding) return
        holding = false
        light = 0f
        // Let go before the camera was even running: nothing to keep.
        if (rig.recording) rig.stop() else { rig.cancel(); if (!locked) context.say("Keep holding to record."); close() }
    }
    finish = ::lift
    fun discard() {
        if (!holding) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        rig.cancel()
        close()
    }
    if (locked) androidx.activity.compose.BackHandler { discard() }
    val bubble = view
    val eyes = rig.hands
    LaunchedEffect(eyes, bubble) { if (eyes != null && bubble != null) eyes.watch(bubble, { context.say("Hand effects couldn't start on this phone.") }) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
    LaunchedEffect(bubble) {
        val target = bubble ?: return@LaunchedEffect
        if (!rig.bind(owner, target, front = !back, square = true, handModel = model.handModelNow())) { context.say("Could not open the camera."); close(); return@LaunchedEffect }
        if (holding) rig.record(::finished) else rig.release()
    }
    LaunchedEffect(back, rig.recording) {
        // On a phone with one camera, dragging up or down does nothing.
        if (!rig.recording || rig.front != back || !rig.bothSides) return@LaunchedEffect
        // A finger that changes its mind doesn't restart the camera twice.
        delay(100)
        val effects = rig.hands != null
        if (holding && !rig.turn(toFront = !back)) context.say("Could not switch the camera.")
        else if (effects && rig.hands == null) context.say("Hand effects are off for the rest of this video.")
    }
    // The back camera has a real light beside it; the front one gets the screen.
    val torch = light > 0 && shown && rig.ready && !rig.front
    LaunchedEffect(torch) { rig.torch(torch) }
    val glow by animateFloatAsState(if (torch) 0f else light, tween(90), label = "glow")
    ScreenBrightness(if (shown) glow else 0f)
    LaunchedEffect(rig.recording) { if (rig.recording) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    // Leaving Bliss or an incoming call ends the recording; what was filmed is kept.
    val calling by model.callOnScreen.collectAsStateWithLifecycle()
    LaunchedEffect(calling) { if (calling) { lift(); mic.end(true, quiet = true) } }
    LaunchedEffect(enabled) { if (!enabled) mic.end(false) }
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) { lift(); mic.end(true, quiet = true) } }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch); rig.release() }
    }
    val forVoice = now == HomeButton.Voice
    if (asking.isNotEmpty()) PermissionPrimer(now.icon, if (forVoice) "Allow microphone" else if (thenOpen) "Allow camera" else "Allow camera and microphone",
        if (forVoice) "So you can record voice messages." else if (thenOpen) "So you can take photos and videos in Bliss." else "So you can hold the button to record a video of yourself.",
        onContinue = { val names = asking.toTypedArray(); asking = emptyList(); permission.launch(names) }, onLater = { asking = emptyList() })

    val scale by animateFloatAsState(if (shown || armed) HELD_SCALE else if (pressed && free.pull == 0f) .9f else 1f, spring(dampingRatio = .45f, stiffness = 650f), label = "camfab")
    val red = shown || free.on || armed
    val fill by animateColorAsState(if (red) Look.danger else if (night) Look.lime1 else Look.ink, label = "camfill")
    Box(modifier.size(58.dp), contentAlignment = Alignment.Center) {
        if (shown) {
            // Everything else steps back while you film.
            Box(Modifier.matchParentSize().drawBehind {
                drawRect(androidx.compose.ui.graphics.lerp(Color(0xFF0F1112).copy(alpha = .72f), Color.White, glow).let { it.copy(alpha = it.alpha * grow.value.coerceIn(0f, 1f)) }, Offset(-6000f, -6000f), Size(12000f, 12000f))
            })
            // Nothing behind it reacts while it films by itself.
            if (locked) Box(Modifier.requiredSize(2400.dp).pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } })
            RecordBubble(rig.recording, rig.millis, grow.value, glow, light, back, if (!locked) null else LockedTools(
                discard = ::discard, flip = if (rig.bothSides) ({ light = 0f; back = !back }) else null,
                light = if (back && !rig.hasFlash) null else ({ light = if (light > 0) 0f else 1f }))) {
                AndroidView({ context -> previewView(context).also { view = it } }, Modifier.fillMaxSize())
            }
        }
        PullTrail({ lifted.value }, Modifier.matchParentSize())
        CameraDisc(fill, if (red) androidx.compose.ui.graphics.SolidColor(Color.White) else Look.limeBrush, Modifier.requiredSize(66.dp)
            .semantics {
                role = Role.Button
                contentDescription = if (free.on || locked) "Stop recording" else when (now) {
                    HomeButton.Camera -> if (status) "Camera for my status" else "Camera"
                    HomeButton.Voice -> "Record a voice message"
                    HomeButton.New -> "New chat"
                }
                onClick(if (now == HomeButton.Camera) "Open camera" else null) { if (enabled) tapped(); enabled }
                if (enabled) customActions = listOfNotNull(CustomAccessibilityAction("Record a video hands-free") { film(); true }.takeIf { now == HomeButton.Camera && !free.on }) + HomeButton.entries.filter { it != now }.map { other ->
                    CustomAccessibilityAction("Switch to ${other.label}") { rest(goal - stepsFrom(other.ordinal, goal.toFloat()).toInt()); true }
                }
            }
            .tapOrHold(enabled, press = { pressed = it; if (it && now == HomeButton.Camera) rig.warm() }, tap = ::tapped, hold = hold@{
                if (free.on || locked) { tapped(); return@hold }
                if (now == HomeButton.New) { newChat(); return@hold }
                if (now == HomeButton.Voice) { talk(false); return@hold }
                val need = missing(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                when {
                    shown -> Unit
                    model.callOnScreen.value -> context.say("Finish your call first.")
                    need.isNotEmpty() -> { thenOpen = false; asking = need }
                    else -> {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        forStatus = status
                        light = 0f
                        back = false
                        holding = true
                        shown = true
                        scope.launch { grow.snapTo(0f); grow.animateTo(1f, spring(dampingRatio = .72f, stiffness = 380f)) }
                    }
                }
            }, lift = { if (mic.recording) { if (!mic.free) mic.end(true) } else if (!locked) lift() }, away = {
                if (mic.recording && !mic.free) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); mic.end(false) }
                if (!locked) discard()
            }, drag = { hand ->
                // Up means hands-free here: the finger can go.
                if (mic.recording && !mic.free && hand.back) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); mic.letGo() }
                if (holding && !locked && hand.down >= HoldDrag.LOCK_DOWN) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    locked = true
                    light = 0f
                }
                if (holding && !locked) {
                    if (hand.back != back || (hand.light > 0) != (light > 0) || (hand.light == 1f) != (light == 1f))
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    back = hand.back
                    light = hand.light
                }
            }, pull = if (now == HomeButton.Camera && !free.on && !shown) ({ far ->
                armed = isArmed(armed, far)
                free.pull = (far / PULL_FULL).coerceAtMost(1f)
                scope.launch { lifted.snapTo(pulledTo(far)) }
            }) else null, pulled = { far, speed ->
                val enough = armed
                armed = false
                free.pull = 0f
                scope.launch { lifted.animateTo(0f, spring(dampingRatio = .55f, stiffness = 420f)) }
                if (!far.isNaN() && (enough || startsFilming(far, speed))) film()
            }, swipe = if (free.on || shown) null else { far, began ->
                if (began) { turnFrom = turn.value; turning = true }
                turnTo = (turnFrom + far / DIAL_STEP).coerceIn(goal - 1f, goal + 1f)
                val to = turnTo
                scope.launch { turn.snapTo(to) }
            }, swiped = { speed ->
                val steps = if (speed.isNaN()) 0f else speed / DIAL_STEP
                rest(if (speed.isNaN()) goal else settleTurn(goal, turnTo, steps), steps)
            }, stretch = { if (mic.recording) .9f else HELD_SCALE })
            .graphicsLayer { scaleX = scale; scaleY = scale; translationY = -lifted.value.dp.toPx() }) {
            if (shown || free.on) Box(Modifier.size(20.dp).background(Color.White, RoundedCornerShape(6.dp)))
            else if (armed) Box(Modifier.size(20.dp).background(Color.White, CircleShape))
            else DialIcons({ turn.value }, if (night) Look.ink else Color.White)
        }
        if (!shown && !free.on) {
            DialDots(near, Modifier.wrapContentSize(unbounded = true).offset(y = 47.dp))
            DialName(naming && !mic.recording, near.label, Modifier.offset(y = (-66).dp))
        }
    }
}

/** Where the button goes when pulled up: it follows the finger, then resists. */
private fun pulledTo(far: Float) = (if (far <= PULL_FULL) far else PULL_FULL + (far - PULL_FULL) * .2f).coerceAtMost(PULL_FULL + 30f)

/** The light the button pulls up with it. */
@Composable
private fun PullTrail(lifted: () -> Float, modifier: Modifier) = Canvas(modifier) {
    val up = lifted().dp.toPx()
    if (up > 1f) drawLine(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Look.lime1, Look.lime1.copy(alpha = 0f)), center.y - up, center.y + 30.dp.toPx()),
        Offset(center.x, center.y - up), center, 50.dp.toPx(), StrokeCap.Round)
}

/** The camera button for trying out: it feels the same, but no camera opens and nothing is kept. */
@Composable
internal fun PracticeButton(step: Int, modifier: Modifier, holding: (Boolean) -> Unit, tapped: () -> Unit, glow: (Float) -> Unit, moved: (String) -> Unit,
                            filming: (Boolean) -> Unit, turned: () -> Unit) {
    val lifted = remember { Animatable(0f) }
    val turn = remember { Animatable(0f) }
    var goal by remember { mutableIntStateOf(0) }
    var turnFrom by remember { mutableFloatStateOf(0f) }
    var far by remember { mutableFloatStateOf(0f) }
    var free by remember { mutableStateOf(false) }
    var armed by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val grow = remember { Animatable(0f) }
    var pressed by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    var light by remember { mutableFloatStateOf(0f) }
    var back by remember { mutableStateOf(false) }
    var reached by remember { mutableStateOf(false) }
    var millis by remember { mutableLongStateOf(0L) }
    LaunchedEffect(shown) { millis = 0; while (shown) { delay(100); millis += 100 } }
    fun close() {
        light = 0f
        glow(0f)
        holding(false)
        scope.launch { grow.animateTo(0f, tween(180)); shown = false }
    }
    val scale by animateFloatAsState(if (shown || armed) HELD_SCALE else if (pressed && far == 0f) .9f else 1f, spring(dampingRatio = .45f, stiffness = 650f), label = "practice")
    val red = shown || free || armed
    LaunchedEffect(armed) { if (armed) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    val fill by animateColorAsState(if (red) Look.danger else if (night) Look.lime1 else Look.ink, label = "practiceFill")
    Box(modifier.size(58.dp), contentAlignment = Alignment.Center) {
        if (shown) RecordBubble(true, millis, grow.value, light, light, back) {
            Box(Modifier.fillMaxSize().background(if (back) Color(0xFF6F8F78) else Look.limeTint), contentAlignment = Alignment.Center) {
                Glyph(if (back) R.drawable.ic_image else R.drawable.ic_userround, null, 96, if (back) Color.White else Look.limeText)
            }
        }
        PullTrail({ lifted.value }, Modifier.matchParentSize())
        CameraDisc(fill, if (red) androidx.compose.ui.graphics.SolidColor(Color.White) else Look.limeBrush, Modifier.requiredSize(66.dp)
            // With a screen reader a hold can't be practised: activating it moves on.
            .semantics { role = Role.Button; contentDescription = "Camera button, practice"; onClick("Continue") { when (step) { TOUR_UP -> { filming(true); filming(false) }; TOUR_SIDE -> turned(); else -> { holding(true); holding(false) } }; true } }
            .tapOrHold(true, press = { pressed = it }, tap = { if (free) { free = false; filming(false) } else tapped() }, hold = hold@{
                if (step != TOUR_HOLD) { if (free) { free = false; filming(false) } else tapped(); return@hold }
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                light = 0f
                back = false
                reached = false
                shown = true
                holding(true)
                scope.launch { grow.snapTo(0f); grow.animateTo(1f, spring(dampingRatio = .72f, stiffness = 380f)) }
            }, lift = { if (shown) close() }, away = { if (shown) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); moved("Cancel"); close() } }, drag = drag@{ hand ->
                if (!shown) return@drag
                if (hand.back != back || (hand.light > 0) != (light > 0)) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                back = hand.back
                light = hand.light
                glow(light)
                if (back) moved("Back camera")
                if (light > 0) moved("Light")
                if (hand.down >= HoldDrag.LOCK_DOWN) { if (!reached) { reached = true; haptics.performHapticFeedback(HapticFeedbackType.LongPress) }; moved("Lock") }
            }, pull = if (step == TOUR_UP && !free) ({ up ->
                far = up
                armed = isArmed(armed, up)
                scope.launch { lifted.snapTo(pulledTo(up)) }
            }) else null, pulled = { up, speed ->
                val enough = armed
                armed = false
                far = 0f
                scope.launch { lifted.animateTo(0f, spring(dampingRatio = .55f, stiffness = 420f)) }
                if (!up.isNaN() && (enough || startsFilming(up, speed))) { free = true; filming(true) }
            }, swipe = if (step == TOUR_HOLD || free) null else { x, began ->
                if (step == TOUR_SIDE) {
                    if (began) turnFrom = turn.value
                    val to = (turnFrom + x / DIAL_STEP).coerceIn(goal - 1f, goal + 1f)
                    scope.launch { turn.snapTo(to) }
                }
            }, swiped = { speed ->
                if (step == TOUR_SIDE) {
                    val next = if (speed.isNaN()) goal else settleTurn(goal, turn.value, speed / DIAL_STEP)
                    if (next != goal) { goal = next; haptics.performHapticFeedback(HapticFeedbackType.LongPress); turned() }
                    scope.launch { turn.animateTo(next.toFloat(), spring(dampingRatio = .7f, stiffness = 380f)) }
                } else tapped()
            }, stretch = { HELD_SCALE })
            .graphicsLayer { scaleX = scale; scaleY = scale; translationY = -lifted.value.dp.toPx() }) {
            if (shown || free) Box(Modifier.size(20.dp).background(Color.White, RoundedCornerShape(6.dp)))
            else if (armed) Box(Modifier.size(20.dp).background(Color.White, CircleShape))
            else DialIcons({ turn.value }, if (night) Look.ink else Color.White)
        }
    }
}

/** The button's face: a dark disc inside a thin ring, with a clear gap between them. */
@Composable
internal fun CameraDisc(fill: Color, ring: androidx.compose.ui.graphics.Brush, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.requiredSize(66.dp).shadow(16.dp, CircleShape, clip = false, spotColor = Look.ink.copy(alpha = .45f))
        .background(ring, CircleShape).padding(2.5.dp).background(if (night) Night.canvas else Color.White, CircleShape).padding(2.5.dp).background(fill, CircleShape),
        contentAlignment = Alignment.Center, content = content)

/** Raises this window's brightness with the light, never below what the phone is set to, and gives it back after. */
@Composable
private fun ScreenBrightness(glow: Float) {
    val window = (LocalContext.current as? android.app.Activity)?.window ?: return
    val resolver = LocalContext.current.contentResolver
    fun set(value: Float) { if (window.attributes.screenBrightness != value) window.attributes = window.attributes.apply { screenBrightness = value } }
    val own = android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    val on = glow > .01f
    val usual = remember(on) {
        if (!on) 0f else runCatching { android.provider.Settings.System.getInt(resolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f }.getOrDefault(1f)
    }
    // In steps: every change goes through the window manager.
    val step = (glow * 10).toInt() / 10f
    LaunchedEffect(on, step) { set(if (on) maxOf(usual, .5f + .5f * step).coerceAtMost(1f) else own) }
    DisposableEffect(window) { onDispose { set(own) } }
}

/** What can be tapped once the recording is locked; null is what this phone can't do. */
internal class LockedTools(val discard: () -> Unit, val flip: (() -> Unit)?, val light: (() -> Unit)?)

/**
 * The live video: a circle that grows out of the button and stays behind it, with a lime ring counting the minute.
 * Around it, what dragging does. [glow] is how white the screen is behind; [light] is how far the finger asks for light.
 */
@Composable
internal fun BoxScope.RecordBubble(recording: Boolean, millis: Long, grow: Float, glow: Float, light: Float, back: Boolean, locked: LockedTools? = null, video: @Composable () -> Unit) {
    val screen = LocalConfiguration.current
    val size = minOf(296, (screen.screenHeightDp * .55f).toInt()).dp
    val ink = androidx.compose.ui.graphics.lerp(Color.White, Look.ink, (glow * 2.5f).coerceIn(0f, 1f))
    // Centred above the button, its lower edge tucked behind it.
    Box(Modifier.requiredSize(size).offset(y = -(size / 2 - 6.dp)).graphicsLayer {
        scaleX = grow; scaleY = grow; alpha = grow.coerceIn(0f, 1f); transformOrigin = TransformOrigin(.5f, .98f)
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().padding(9.dp).clip(CircleShape).background(viewerField), contentAlignment = Alignment.Center) {
            video()
            if (!recording) CircularProgressIndicator(Modifier.size(30.dp), color = Look.lime1, strokeWidth = 3.dp)
        }
        Canvas(Modifier.fillMaxSize().padding(3.dp)) {
            val line = Stroke(5.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(ink.copy(alpha = .22f), style = line)
            drawArc(if (glow > .4f) Look.lime2 else Look.lime1, -90f, 360f * (millis.toFloat() / MAX_CLIP_MS).coerceIn(0f, 1f), false, style = line)
        }
    }
    if (grow > .6f) {
        ClipPill(recording, millis, Modifier.requiredWidth(120.dp).offset(y = -(size + 18.dp)))
        if (locked != null) {
            HoldHint(R.drawable.ic_lock, "Locked. Tap the button to finish", ink, Modifier.requiredWidth(280.dp).offset(y = -(size + 56.dp)), on = true)
            @Composable fun Side(icon: Int, label: String, x: Int, on: Boolean = false, click: () -> Unit) =
                Tool(icon, label, true, 20, 48, if (on) Look.limeInk else ink, Modifier.requiredSize(48.dp).offset(x = x.dp).clip(CircleShape)
                    .background(if (on) Look.lime1 else if (glow > .4f) Color(0xFFE4E8E4) else Color(0xFF4A4F51)), click = click)
            Side(R.drawable.ic_trash2, "Discard the recording", -96, click = locked.discard)
            locked.flip?.let { Side(R.drawable.ic_switchcamera, if (back) "Front camera" else "Back camera", 76, click = it) }
            locked.light?.let { Side(if (back) R.drawable.ic_zap else R.drawable.ic_sun, if (light > 0) "Light off" else "Light on", 132, light > 0, it) }
            return
        }
        // Where the finger has to go for it, just under the button.
        Box(Modifier.offset(y = (HoldDrag.LOCK_DOWN * HELD_SCALE).dp).requiredSize(30.dp).background(Color(0x99000000), CircleShape), contentAlignment = Alignment.Center) {
            Glyph(R.drawable.ic_lock, null, 15, Color.White)
        }
        // And above the video, where the hand doesn't cover it.
        Row(Modifier.requiredWidth(300.dp).offset(y = -(size + 56.dp)), Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally)) {
            HoldHint(R.drawable.ic_arrowup, if (back) "Front camera" else "Back camera", ink, Modifier)
            HoldHint(R.drawable.ic_arrowdown, "Lock", ink, Modifier)
        }
        val side = ((screen.screenWidthDp / 2 - 40) / 2).coerceIn(60, 90)
        HoldHint(R.drawable.ic_arrowleft, "Cancel", ink, Modifier.requiredWidth((side * 2 - 16).dp).offset(x = -(side + 34).dp))
        HoldHint(R.drawable.ic_sun, if (back) (if (light > 0) "Flash on" else "Flash") else if (light > 0) "${(light * 100).toInt()}%" else "Light", ink,
            Modifier.requiredWidth((side * 2 - 16).dp).offset(x = (side + 34).dp), on = light > 0)
    }
}

@Composable
internal fun HoldHint(icon: Int, text: String, ink: Color, modifier: Modifier, on: Boolean = false) =
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
        Glyph(icon, size = 16, color = ink.copy(alpha = if (on) 1f else .85f))
        Text(text, color = ink.copy(alpha = if (on) 1f else .85f), style = webType.labelLarge.webLine(), maxLines = 1)
    }

@Composable
internal fun ClipPill(recording: Boolean, millis: Long, modifier: Modifier = Modifier, field: Color = Color(0xB3000000), ink: Color = Color.White) = Box(modifier, contentAlignment = Alignment.Center) {
    Row(Modifier.clip(CircleShape).background(field).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(8.dp).background(if (recording) Look.danger else ink.copy(alpha = .4f), CircleShape))
        Text(clipClock(millis), color = ink, style = webType.labelLarge.webLine())
    }
}

/** The capture screen: tap the shutter for a photo, hold it for a video, or pick one from the gallery.
 *  [effects] offers hand effects; only the main button's camera has them. */
@Composable
internal fun CameraPage(model: BlissModel, title: String = "", use: ((Shot) -> Unit)? = null, effects: Boolean = false, close: () -> Unit) {
    val (top, bottom) = systemBarSpace()
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullScreenWindow(darkIcons = false)
        val context = LocalContext.current
        val owner = LocalLifecycleOwner.current
        val haptics = LocalHapticFeedback.current
        val rig = remember { CameraRig(context) }
        var view by remember { mutableStateOf<PreviewView?>(null) }
        var front by rememberSaveable { mutableStateOf(false) }
        var flash by rememberSaveable { mutableStateOf(false) }
        var taking by remember { mutableStateOf(false) }
        var problem by remember { mutableStateOf(false) }
        var pressed by remember { mutableStateOf(false) }
        // Recording is asked for but may still be starting: letting go then must still stop it.
        var filming by remember { mutableStateOf(false) }
        // Slid down while holding: it goes on until the next tap.
        var locked by remember { mutableStateOf(false) }
        val shot by model.captured.collectAsStateWithLifecycle()
        val calling by model.callOnScreen.collectAsStateWithLifecycle()
        fun hand(result: Shot) {
            // Opened for one place (a chat, My status) it goes straight there; otherwise you pick a chat next.
            if (use != null) { use(result); close() } else model.captured.value = result
        }
        fun done(result: Shot?) {
            taking = false
            filming = false
            locked = false
            if (result != null) hand(result)
        }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) hand(Shot(null, uri, context.contentResolver.getType(uri)?.startsWith("video/") == true))
        }
        val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            context.say(if (it) "Ready. Hold the button to record." else "Allow the microphone for Bliss in Android settings.")
        }
        val wantsHands by model.handEffects.collectAsStateWithLifecycle()
        val handModel by model.handModel.state.collectAsStateWithLifecycle()
        val handsOn = effects && wantsHands && handModel == HandModel.Ready
        var choosing by remember { mutableStateOf(false) }
        // The camera is off while you choose who gets it, and back on if you return to take another.
        val finder = view
        val eyes = rig.hands
        LaunchedEffect(eyes, finder) { if (eyes != null && finder != null) eyes.watch(finder, { context.say("Hand effects couldn't start on this phone.") }) { haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) } }
        LaunchedEffect(finder, front, shot == null, calling, handsOn) {
            val target = finder ?: return@LaunchedEffect
            if (shot != null || calling) { rig.release(); return@LaunchedEffect }
            problem = !rig.bind(owner, target, front, square = false, handModel = model.handModel.file.takeIf { handsOn })
            rig.flash(flash)
        }
        DisposableEffect(owner) {
            val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) rig.stop() }
            owner.lifecycle.addObserver(watch)
            onDispose { owner.lifecycle.removeObserver(watch); rig.release() }
        }
        if (choosing) HandEffectsSheet(model) { choosing = false }
        val blink = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        Column(Modifier.fillMaxSize().background(viewerInk).padding(top = top, bottom = bottom)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundTool(R.drawable.ic_x, "Close camera", click = close)
                Text(title, Modifier.weight(1f).padding(start = 12.dp), color = Color.White, style = webType.titleMedium.webLine(),
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (effects) Tool(R.drawable.ic_sparkles, if (wantsHands) "Hand effects, on" else "Hand effects, off", !filming && !taking, 20, 44,
                    if (wantsHands) Look.limeInk else Color.White, Modifier.padding(end = 8.dp).clip(CircleShape).background(if (wantsHands) Look.lime1 else Color.White.copy(alpha = .1f))) { choosing = true }
                if (rig.hasFlash) Tool(R.drawable.ic_zap, if (flash) "Turn flash off" else "Turn flash on", !filming, 20, 44,
                    if (flash) Look.limeInk else Color.White, Modifier.clip(CircleShape).background(if (flash) Look.lime1 else Color.White.copy(alpha = .1f))) {
                    flash = !flash
                    rig.flash(flash)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(28.dp)).background(viewerField),
                contentAlignment = Alignment.Center) {
                AndroidView({ previewView(it).also { created -> view = created } }, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (!filming) front = !front }) { at -> view?.let { rig.focus(it, at.x, at.y) } } }
                    .pointerInput(Unit) { detectTransformGestures { _, _, by, _ -> if (by != 1f) rig.zoom(by) } })
                if (problem) Text("Could not open the camera. Another app may be using it.", Modifier.padding(32.dp), color = Color.White,
                    style = webType.bodyLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                else if (!rig.ready && shot == null) CircularProgressIndicator(Modifier.size(32.dp), color = Look.lime1, strokeWidth = 3.dp)
                if (filming) ClipPill(rig.recording, rig.millis, Modifier.align(Alignment.TopCenter).padding(top = 16.dp))
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = blink.value }.background(Color.White))
            }
            Text(when { locked -> "Locked. Tap the button to finish"; filming -> "Slide down to lock, left to cancel"; rig.ready && !rig.canRecord -> "Tap for a photo"; else -> "Tap for a photo, hold for a video" },
                Modifier.fillMaxWidth().padding(top = 14.dp), color = Color.White.copy(alpha = .7f), style = webType.bodySmall,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Row(Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                if (locked) CameraSide(R.drawable.ic_trash2, "Discard the recording", true) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); rig.cancel() }
                else CameraSide(R.drawable.ic_image, "Choose from gallery", !filming && !taking) {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }
                val able = rig.ready && shot == null
                val inner by animateDpAsState(if (filming) 34.dp else if (pressed) 60.dp else 66.dp, label = "shutter")
                val round by animateDpAsState(if (filming) 10.dp else 33.dp, label = "shutterround")
                val tint by animateColorAsState(if (filming) Look.danger else Look.lime1, label = "shuttertint")
                Box(Modifier.size(84.dp).border(4.dp, Color.White.copy(alpha = if (able) 1f else .4f), CircleShape)
                    .semantics {
                        role = Role.Button
                        contentDescription = if (locked) "Finish recording" else "Take photo"
                        onClick(if (locked) "Finish recording" else "Take photo") { if (locked) rig.stop() else if (able && !taking && !filming) { taking = true; rig.photo(front, ::done) }; able }
                    }
                    .tapOrHold(able, press = { pressed = it }, tap = {
                        if (locked) rig.stop()
                        else if (!taking && !filming) {
                            taking = true
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { blink.snapTo(.85f); blink.animateTo(0f, tween(260)) }
                            rig.photo(front) { if (it == null) context.say("Could not take the photo. Try again."); done(it) }
                        }
                    }, hold = {
                        if (locked) rig.stop()
                        else if (!taking && !filming && rig.canRecord) {
                            if (!context.has(Manifest.permission.RECORD_AUDIO)) microphone.launch(Manifest.permission.RECORD_AUDIO)
                            else {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                filming = rig.record { clip -> if (clip == null) rig.trouble?.let(context::say); done(clip) }
                            }
                        }
                    }, lift = { if (!locked) rig.stop() }, away = { if (filming && !locked) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); rig.cancel() } },
                        drag = { if (filming && !locked && it.down >= HoldDrag.LOCK_DOWN_PAGE) { locked = true; haptics.performHapticFeedback(HapticFeedbackType.LongPress) } }),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(inner).background(tint.copy(alpha = if (able) 1f else .4f), RoundedCornerShape(round)), contentAlignment = Alignment.Center) {
                        if (taking) CircularProgressIndicator(Modifier.size(24.dp), color = Look.limeInk, strokeWidth = 2.5.dp)
                    }
                }
                CameraSide(R.drawable.ic_switchcamera, "Flip camera", !filming && !taking) { front = !front }
            }
        }
    }
}

/** Attach › Camera in a chat: the same camera, and what you take goes into this chat's preview. */
@Composable
internal fun rememberCameraAction(chat: Chat, model: BlissModel): () -> Unit {
    val context = LocalContext.current
    var open by rememberSaveable(chat.id) { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) open = true else context.say("Allow the camera for Bliss in Android settings.")
    }
    if (asking) PermissionPrimer(R.drawable.ic_camera, "Allow camera", "So you can take photos and videos in Bliss.",
        onContinue = { asking = false; permission.launch(Manifest.permission.CAMERA) }, onLater = { asking = false })
    if (open) CameraPage(model, "To " + chat.name, { shot -> model.stageShot(chat, shot, direct = true) { context.say(it) } }) { open = false }
    return {
        when {
            model.freeClip.on -> context.say("Stop the recording first.")
            model.callOnScreen.value -> context.say("Finish your call first.")
            context.has(Manifest.permission.CAMERA) -> open = true
            else -> asking = true
        }
    }
}

@Composable
private fun CameraSide(icon: Int, label: String, enabled: Boolean, click: () -> Unit) = Tool(icon, label, enabled, 22, 52,
    Color.White.copy(alpha = if (enabled) 1f else .35f), Modifier.clip(CircleShape).background(Color.White.copy(alpha = .1f)), click)

/** After capturing: who gets it. Picking a chat opens it with the photo or video ready, to add a caption and send. */
@Composable
internal fun SendTo(shot: Shot, s: Screen, model: BlissModel, picked: () -> Unit = {}, status: () -> Unit = {}, back: () -> Unit) {
    val context = LocalContext.current
    val drafts by model.draftState.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var leaving by remember { mutableStateOf(false) }
    var going by remember(shot) { mutableStateOf(false) }
    fun leave() { if (!going) { if (shot.video && shot.file != null) leaving = true else back() } }
    val thumb by produceState<android.graphics.Bitmap?>(null, shot) {
        value = withContext(Dispatchers.IO) { runCatching { shotThumb(context, shot) }.getOrNull() }
    }
    FullPage("Send to", ::leave) {
        SettingsCard {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(72.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                    thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    if (shot.video) Box(Modifier.size(30.dp).background(Color.Black.copy(alpha = .55f), CircleShape), contentAlignment = Alignment.Center) {
                        Glyph(R.drawable.ic_play, size = 14, color = Color.White)
                    }
                }
                RowText(if (shot.video) "Video" + (if (shot.seconds > 0) " · " + clipClock(shot.seconds * 1000L) else "") else "Photo",
                    "Pick where it goes, then add a caption.", Modifier.weight(1f).padding(horizontal = 14.dp))
                if (going) CircularProgressIndicator(Modifier.padding(10.dp).size(24.dp), color = Look.lime2, strokeWidth = 2.5.dp)
                else Tool(R.drawable.ic_trash2, "Discard", size = 18, box = 44, click = ::leave)
            }
        }
        WebInput(query, "Search chats", Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), icon = R.drawable.ic_search) { query = it }
        val chats = s.chats.map { it.namedFor(s.account) }.filter { !it.blocked && !it.official && it.name.contains(query.trim(), true) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (query.isBlank()) item(key = "status") {
                Row(Modifier.fillMaxWidth().clickable(enabled = !going, onClick = status).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).background(selectedBg, CircleShape), contentAlignment = Alignment.Center) {
                        Glyph(R.drawable.ic_circledashed, size = 22, color = selectedInk)
                    }
                    RowText("My status", "Share for 24 hours", Modifier.weight(1f).padding(horizontal = 14.dp))
                }
            }
            if (chats.isEmpty()) item { EmptyState(R.drawable.ic_searchx, if (query.isBlank()) "No chats yet" else "No chats match “${query.trim()}”") }
            items(chats, key = { it.id }) { chat ->
                val occupied = drafts[chat.id]?.let { it.file != null || it.card != null } == true
                PersonRow(model, chat.name, chat.avatar, if (occupied) "Has an unsent attachment" else if (chat.self) "Your own notes" else "",
                    !going && !occupied, line = false) {
                    going = true
                    picked()
                    model.stageShot(s.chats.first { it.id == chat.id }, shot) { problem -> going = false; context.say(problem) }
                }
            }
        }
    }
    if (leaving) AlertDialog(onDismissRequest = { leaving = false }, title = { Text("Discard this video?") }, text = { Text("It hasn't been sent or saved.") },
        confirmButton = { TextButton({ leaving = false; back() }) { Text("Discard", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ leaving = false }) { Text("Keep") } })
}

private fun shotThumb(context: Context, shot: Shot): android.graphics.Bitmap? {
    if (!shot.video) return shot.file?.let { scaledPhoto(it.readBytes(), 256) }
        ?: context.contentResolver.openInputStream(checkNotNull(shot.uri))?.use { scaledPhoto(readDocument(it, null), 256) }
    val frames = android.media.MediaMetadataRetriever()
    return try {
        if (shot.file != null) frames.setDataSource(shot.file.path) else frames.setDataSource(context, shot.uri)
        if (android.os.Build.VERSION.SDK_INT >= 27) frames.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 256, 256)
        else frames.getFrameAtTime(0)
    } finally { frames.release() }
}

/** A picture of a video held in memory, [at] milliseconds in. */
internal fun clipFrame(bytes: ByteArray, size: Int, at: Long = 0): android.graphics.Bitmap? {
    if (android.os.Build.VERSION.SDK_INT < 27) return null
    val frames = android.media.MediaMetadataRetriever()
    return try {
        frames.setDataSource(MemorySource(bytes))
        frames.getScaledFrameAtTime(at * 1000, if (at > 0) android.media.MediaMetadataRetriever.OPTION_CLOSEST else android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size, size)
    } finally { frames.release() }
}
