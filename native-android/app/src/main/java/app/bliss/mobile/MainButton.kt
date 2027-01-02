package app.bliss.mobile

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the raised centre button does. They sit round a dial in this order: Voice comes in from the right, New chat from the left. */
internal enum class HomeButton(val label: String, val icon: Int, val detail: String) {
    Camera("Camera", R.drawable.ic_camera, "Tap to open, hold or swipe up for a video"),
    Voice("Voice", R.drawable.ic_mic, "Hold or swipe up to record, then choose who gets it"),
    New("New chat", R.drawable.ic_messagesquareplus, "Someone new, or someone you know");

    companion object { fun named(name: String?) = entries.find { it.name == name } ?: Camera }
}

/** The dial counts in steps, one per button; turning it to the right (+1) brings in the button before. */
internal fun buttonAt(turn: Float) = HomeButton.entries[(-turn.roundToInt()).mod(HomeButton.entries.size)]

/** How far the button at [index] is from the front: 0 is in front, -1 waits on the left, 1 on the right. */
internal fun stepsFrom(index: Int, turn: Float): Float {
    val all = HomeButton.entries.size
    val away = (index + turn).mod(all.toFloat())
    return if (away > all / 2f) away - all else away
}

/** Where a swipe that began at [from] comes to rest: the next button once it went far or fast enough, never further. */
internal fun settleTurn(from: Int, turn: Float, speed: Float): Int {
    val reach = turn - from + speed * .14f
    return if (reach > .3f) from + 1 else if (reach < -.3f) from - 1 else from
}

/**
 * The dial coming to rest. A hard swipe used to hand over all its speed: the dial ran most of a button too far and sprang
 * back, which looked like a flicker of two icons. Firm enough, and never faster than [DIAL_SPEED], it just arrives.
 */
internal val dialSpring = spring<Float>(dampingRatio = .86f, stiffness = 190f)
/** In buttons a second. */
internal const val DIAL_SPEED = 6f

/** The icons inside the button: they roll past along a circle while the button itself stays where it is. */
@Composable
internal fun BoxScope.DialIcons(turn: () -> Float, color: Color) =
    Box(Modifier.matchParentSize().clip(CircleShape), contentAlignment = Alignment.Center) {
        HomeButton.entries.forEachIndexed { i, button ->
            Box(Modifier.graphicsLayer {
                val away = stepsFrom(i, turn())
                val angle = away * PI.toFloat() / 2
                val reach = 42.dp.toPx()
                alpha = if (abs(away) < 1f) 1f else 0f
                translationX = reach * sin(angle)
                translationY = reach * (1f - cos(angle))
                rotationZ = away * 90f
            }) { Glyph(button.icon, null, 24, color) }
        }
    }

/** Three dots under the button: which one is in front, and that there are more. */
@Composable
internal fun DialDots(now: HomeButton, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
    listOf(HomeButton.New, HomeButton.Camera, HomeButton.Voice).forEach { button ->
        val on = button == now
        val width by animateDpAsState(if (on) 12.dp else 5.dp, label = "dialdot")
        Box(Modifier.size(width, 5.dp).background(if (on) Look.lime2 else faint.copy(alpha = .45f), CircleShape))
    }
}

/** The name of the button in front, shown above it while the dial turns. */
@Composable
internal fun DialName(shown: Boolean, name: String, modifier: Modifier = Modifier) {
    val seen by animateFloatAsState(if (shown) 1f else 0f, tween(160), label = "dialname")
    if (seen > 0f) Text(name, modifier.wrapContentSize(unbounded = true).graphicsLayer { alpha = seen }
        .background(MaterialTheme.colorScheme.primary, CircleShape).padding(horizontal = 15.dp, vertical = 7.dp),
        color = MaterialTheme.colorScheme.onPrimary, style = webType.labelLarge.webLine(), maxLines = 1)
}

/** The voice recorder behind the main button. [taken] gets what was recorded, [say] tells why there is nothing. */
internal class MicRig(private val context: Context, private val say: (String) -> Unit, private val taken: (VoiceClip) -> Unit) {
    var capture by mutableStateOf<VoiceCapture?>(null)
        private set
    /** Goes on without a finger on the button. */
    var free by mutableStateOf(false)
        private set
    /** Begun by swiping the button up: nothing covers the screen, only the wave round the button shows it, and it goes on while you use Bliss. */
    var quick by mutableStateOf(false)
        private set
    val quickly get() = recording && quick
    var millis by mutableLongStateOf(0L)
        private set
    val levels = mutableStateListOf<Float>()
    val recording get() = capture != null

    fun start(handsFree: Boolean, quick: Boolean = false): Boolean {
        if (recording) return false
        this.quick = quick
        millis = 0
        levels.clear()
        free = handsFree
        capture = try { VoiceCapture.start(context) } catch (_: Exception) { say("Microphone unavailable."); null }
        running = quickly
        return recording
    }

    fun letGo() { if (recording) free = true }

    fun tick() {
        val active = capture ?: return
        millis = active.elapsed
        levels.add(active.level())
        if (millis >= VOICE_LIMIT_MS) end(true)
    }

    /** Stops; [keep] hands the recording on. [quiet] when nobody is waiting for an answer, such as on leaving Bliss. */
    fun end(keep: Boolean, quiet: Boolean = false) {
        val active = capture ?: return
        val length = active.elapsed
        capture = null
        running = false
        if (!keep) { active.cancel(); return }
        if (length < VOICE_MIN_MS) {
            active.cancel()
            if (!quiet) say(if (free) "That was too short." else "Keep holding to record.")
            return
        }
        try { taken(VoiceClip(active.finish(), length.coerceAtMost(VOICE_LIMIT_MS.toLong()).toInt(), encodeWaveform(levels.toList()))) }
        catch (_: Exception) { say("Could not finish the recording.") }
    }

    companion object {
        /** A quick recording goes on, also where its button is out of sight: a chat must not start a second one. */
        var running = false
            private set
    }
}

/** Recording with the main button, over the whole home screen; [button] is that button's middle in the window. */
@Composable
internal fun VoiceOverlay(mic: MicRig, button: Offset) {
    var shown by remember { mutableStateOf(false) }
    // How it was being recorded stays on screen while it shrinks away.
    var free by remember { mutableStateOf(false) }
    val grow = remember { Animatable(0f) }
    val seen = mic.recording && !mic.quick
    LaunchedEffect(seen) {
        if (seen) { shown = true; grow.animateTo(1f, spring(dampingRatio = .72f, stiffness = 380f)) }
        else if (shown) { grow.animateTo(0f, tween(180)); shown = false }
    }
    LaunchedEffect(mic.capture) { while (mic.recording && !mic.quick) { mic.tick(); delay(100) } }
    LaunchedEffect(seen, mic.free) { if (seen) free = mic.free }
    if (!shown || button == Offset.Unspecified) return
    KeepScreenOn()
    // Back keeps what was said: the next screen asks before throwing it away.
    BackHandler(seen && mic.free) { mic.end(true) }
    VoiceScene(mic.levels, mic.millis, seen, free, { grow.value }, button, { mic.end(false) }) { mic.end(true) }
}

/**
 * How far out the sound wave stands at [angle], from 0 (on the circle) to 1. Loud sound pushes it out and makes it livelier,
 * silence leaves a slow ripple. Whole numbers of waves, so the ends always meet; each [layer] moves its own way.
 */
internal fun waveReach(angle: Float, phase: Float, loud: Float, layer: Int): Float {
    val way = if (layer % 2 == 0) 1f else -1f
    val ripple = .5f + .3f * sin((3 + layer) * angle + way * phase) + .2f * sin((5 + layer) * angle - way * phase * 1.3f)
    return (.08f + .92f * loud.coerceIn(0f, 1f)) * (.3f + .7f * ripple.coerceIn(0f, 1f)) * (1f - .18f * layer)
}

/** The live wave round the voice circle. It follows the microphone by redrawing only itself, so the rest of the screen stays still. */
@Composable
private fun SoundWave(levels: SnapshotStateList<Float>, recording: Boolean, modifier: Modifier, around: Dp = WAVE_ROOM) {
    val loud = remember { mutableFloatStateOf(if (stillMotion) levels.lastOrNull() ?: 0f else 0f) }
    val phase = remember { mutableFloatStateOf(0f) }
    val path = remember { Path() }
    if (!stillMotion) LaunchedEffect(recording) {
        var last = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            val step = ((now - last) / 1e9f).coerceIn(0f, .05f)
            last = now
            val heard = if (recording) levels.lastOrNull() ?: 0f else 0f
            // Up fast with a word, down slowly after it.
            loud.floatValue += (heard - loud.floatValue) * (1f - exp(-step * if (heard > loud.floatValue) 16f else 5f))
            phase.floatValue += step * (1.2f + 4f * loud.floatValue)
        }
    }
    Canvas(modifier) {
        val room = around.toPx()
        val inner = size.minDimension / 2 - room
        for (layer in 2 downTo 0) {
            path.rewind()
            for (i in 0 until 90) {
                val angle = i * 2 * PI.toFloat() / 90
                val reach = inner + room * waveReach(angle, phase.floatValue, loud.floatValue, layer)
                val x = center.x + reach * cos(angle)
                val y = center.y + reach * sin(angle)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, if (layer == 0) Look.lime1 else Look.lime2, alpha = .55f - .15f * layer)
        }
    }
}

/** Space round the voice circle for its wave. */
private val WAVE_ROOM = 26.dp

/** The same wave close round a button of [size], while a quick recording runs. It grows out of the button and sinks back into it. */
@Composable
internal fun VoiceRing(levels: SnapshotStateList<Float>, on: Boolean, size: Dp, modifier: Modifier = Modifier) {
    val out by animateFloatAsState(if (on) 1f else 0f, if (stillMotion) androidx.compose.animation.core.snap() else spring(dampingRatio = .6f, stiffness = 300f), label = "voicering")
    // Stands a little out of the button's edge, so silence shows too.
    if (out > 0f) SoundWave(levels, on, modifier.requiredSize(size + 42.dp).graphicsLayer { scaleX = .6f + .4f * out; scaleY = scaleX; alpha = out.coerceIn(0f, 1f) }, 18.dp)
}

@Composable
internal fun VoiceScene(levels: SnapshotStateList<Float>, millis: Long, recording: Boolean, free: Boolean, grow: () -> Float, button: Offset,
                        drop: () -> Unit, done: () -> Unit) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val spot = button - origin
    val open by remember(grow) { derivedStateOf { grow() > .6f } }
    // Unlike the camera there is no picture to set off, so this follows the theme.
    val dark = night
    val ink = if (dark) Color.White else Look.ink
    val veil = if (dark) Color(0xFF0F1112).copy(alpha = .8f) else Look.canvas.copy(alpha = .92f)
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }
        // Past this box's edges too, so the strips behind the system bars dim with the rest.
        .drawBehind { drawRect(veil.copy(alpha = veil.alpha * grow().coerceIn(0f, 1f)), Offset(-4000f, -4000f), Size(size.width + 8000f, size.height + 8000f)) }
        // Hands-free, nothing underneath reacts. Held, the finger still belongs to the button below.
        .then(if (free) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } } else Modifier)) {
        if (free && open) Row(Modifier.fillMaxWidth().offset { IntOffset(0, (spot.y - 26.dp.toPx()).roundToInt()) }.padding(horizontal = 20.dp),
            Arrangement.SpaceBetween, Alignment.CenterVertically) {
            VoiceChoice(R.drawable.ic_trash2, "Delete", recording, drop)
            VoiceChoice(R.drawable.ic_check, "Done", recording, done)
        }
        Box(Modifier.offset { IntOffset((spot.x - 29.dp.toPx()).roundToInt(), (spot.y - 29.dp.toPx()).roundToInt()) }.size(58.dp),
            contentAlignment = Alignment.Center) {
            val screen = LocalConfiguration.current
            val size = minOf(296, (screen.screenHeightDp * .55f).toInt()).dp
            Box(Modifier.requiredSize(size).offset(y = -(size / 2 - 6.dp)).graphicsLayer {
                scaleX = grow(); scaleY = grow(); alpha = grow().coerceIn(0f, 1f); transformOrigin = TransformOrigin(.5f, .98f)
            }, contentAlignment = Alignment.Center) {
                SoundWave(levels, recording, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().padding(WAVE_ROOM).clip(CircleShape).background(if (dark) viewerField else Color.White), contentAlignment = Alignment.Center) {
                    LiveWave(levels, Modifier.size(size * .64f, size * .3f), if (dark) Look.lime1 else Look.limeText)
                }
            }
            if (open) {
                ClipPill(recording, millis, Modifier.requiredWidth(120.dp).offset(y = -(size + 18.dp)), if (dark) Color(0xB3000000) else Color.White, ink)
                if (!free) {
                    HoldHint(R.drawable.ic_lock, "Slide up for hands-free", ink, Modifier.requiredWidth(260.dp).offset(y = -(size + 56.dp)))
                    val side = ((screen.screenWidthDp / 2 - 40) / 2).coerceIn(60, 90)
                    HoldHint(R.drawable.ic_arrowleft, "Cancel", ink, Modifier.requiredWidth((side * 2 - 16).dp).offset(x = -(side + 34).dp))
                }
            }
            CameraDisc(Look.danger, SolidColor(Color.White), Modifier.graphicsLayer {
                scaleX = 1f + .12f * grow(); scaleY = scaleX; alpha = grow().coerceIn(0f, 1f)
            }.then(if (free) Modifier.semantics { contentDescription = "Finish recording" }
                // No clip: the disc is a little larger than its place and would lose its ring.
                .clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, enabled = recording,
                    role = Role.Button, onClick = done) else Modifier)) {
                Box(Modifier.size(20.dp).background(Color.White, RoundedCornerShape(6.dp)))
            }
        }
    }
}

@Composable
private fun VoiceChoice(icon: Int, text: String, enabled: Boolean, click: () -> Unit) =
    Row(Modifier.height(52.dp).clip(CircleShape).background(if (night) Color(0xFF2B3134) else Color.White).clickable(enabled = enabled, role = Role.Button, onClick = click).padding(horizontal = 18.dp),
        Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val ink = if (night) Color.White else Look.ink
        Glyph(icon, size = 18, color = ink)
        Text(text, color = ink, style = webType.labelLarge.webLine())
    }

private const val UNSENT = "unsent"

/** After recording with the main button: listen, tick one or more chats, send. */
@Composable
internal fun SendVoiceTo(clip: VoiceClip, s: Screen, model: BlissModel, back: () -> Unit) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var picked by remember(clip) { mutableStateOf(emptyList<String>()) }
    var leaving by remember { mutableStateOf(false) }
    // Listening to it ends with this page, or when Bliss leaves the screen.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(clip, lifecycle) {
        fun mine() = VoicePlayer.now?.id == UNSENT
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event -> if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE && mine()) VoicePlayer.pause() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); if (mine()) VoicePlayer.stop() }
    }
    val people = s.chats.filter { !it.blocked && !it.official }.map { it.namedFor(s.account) }
    val chosen = picked.mapNotNull { id -> people.find { it.id == id } }
    FullPage("Send voice to", { leaving = true }) {
        SettingsCard {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // Only describes the sound for the player (length and bars); the real one is sealed when it is sent.
                val about = remember(clip) { MediaInfo.seal("voice-preview.m4a", "audio/mp4", ByteArray(1), duration = clip.duration, waveform = clip.waveform).first }
                Box(Modifier.weight(1f)) {
                    VoiceNote(about, UNSENT, true, accentInk, subtle, { VoicePlayer.begin(context, Tune(UNSENT, "", "You", "Voice message", clip.duration), clip.bytes.copyOf()) })
                }
                Tool(R.drawable.ic_trash2, "Discard", size = 18, box = 44) { leaving = true }
            }
        }
        WebInput(query, "Search chats", Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), icon = R.drawable.ic_search) { query = it }
        val rows = people.filter { it.name.contains(query.trim(), true) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
            if (rows.isEmpty()) item { EmptyState(R.drawable.ic_searchx, if (query.isBlank()) "No chats yet" else "No chats match “${query.trim()}”") }
            items(rows, key = { it.id }) { chat ->
                val on = chat.id in picked
                PersonRow(model, chat.name, chat.avatar, if (chat.self) "Your own notes" else "", line = false,
                    trailing = { Box(Modifier.semantics { if (on) contentDescription = "Chosen" }) { PickMark(on) } }) {
                    picked = if (on) picked - chat.id else picked + chat.id
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(webCard).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
            Text(if (chosen.isEmpty()) "Choose one or more chats" else chosen.joinToString { it.name }, Modifier.weight(1f),
                style = webType.bodyMedium, color = if (chosen.isEmpty()) subtle else MaterialTheme.colorScheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
            LimeSend("Send voice message", chosen.isNotEmpty()) {
                model.voiceTaken.value = null
                model.sendVoiceTo(chosen.map { it.id }, clip)
                context.say(if (chosen.size == 1) "Sending to ${chosen[0].name}" else "Sending to ${chosen.size} chats")
            }
        }
    }
    if (leaving) AlertDialog(onDismissRequest = { leaving = false }, title = { Text("Discard this voice message?") }, text = { Text("It hasn't been sent or saved.") },
        confirmButton = { TextButton({ leaving = false; back() }) { Text("Discard", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ leaving = false }) { Text("Keep") } })
}
