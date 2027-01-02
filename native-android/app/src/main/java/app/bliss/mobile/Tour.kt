package app.bliss.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** The words on a tour card. */
internal data class TourWords(val title: String, val text: String, val next: String? = null)

internal const val TOUR_HOLD = 0
internal const val TOUR_UP = 1
internal const val TOUR_SIDE = 2
internal const val TOUR_RING = 3
internal const val TOUR_PAGES = 4
internal const val TOUR_MORE = 5

/** Everything, and what is new for someone who took the first, shorter tour. */
internal val tourWhole = (TOUR_HOLD..TOUR_MORE).toList()
internal val tourNews = listOf(TOUR_UP, TOUR_SIDE, TOUR_MORE)

/** The version of the tour finished on this phone decides what is still to show. */
internal fun tourRoute(finished: Int): List<Int> = when (finished) { 0 -> tourWhole; 1 -> tourNews; else -> emptyList() }

/** [busy]: the finger is on the button, or the hands-free recording is running. */
internal fun tourWords(step: Int, done: Boolean, busy: Boolean = false, tapped: Boolean = false): TourWords = when (step) {
    TOUR_HOLD -> when {
        busy -> TourWords("Now slide, still holding", "Left to cancel, up for the back camera, right for more light.")
        done -> TourWords("That's all of it", "When it's real, let go to send it, or slide left to throw it away.", "Next")
        tapped -> TourWords("Hold to record yourself", "A tap opens the camera. This time, keep your finger on it.")
        else -> TourWords("Hold to record yourself", "Tap this button for the camera. Press and hold it for a quick selfie video. Try it now, nothing is sent.")
    }
    TOUR_UP -> when {
        busy -> TourWords("Recording, hands-free", "Your finger is free and Bliss stays usable. Tap the button to stop.")
        done -> TourWords("Filmed without holding", "It runs for up to a minute with the front camera. Then you choose who gets it.", "Next")
        tapped -> TourWords("Swipe up to record hands-free", "Not a press this time. Slide the button up, then let go.")
        else -> TourWords("Swipe up to record hands-free", "Slide the button up and let go. Try it now, nothing is recorded.")
    }
    TOUR_SIDE -> if (done) TourWords("One button, three jobs", "Voice records a message: hold it, or swipe it up as well. New chat finds someone to write to. Swipe again to come back to the camera.", "Next")
        else TourWords("Swipe the button sideways", "It turns from the camera to Voice and New chat.")
    TOUR_RING -> if (done) TourWords("There it is", "Once you've watched it, the ring goes away.", "Next")
        else TourWords("A ring means a new update", "Tap the photo to watch it. Without a ring, the photo opens their contact details.")
    TOUR_PAGES -> if (done) TourWords("Four pages, side by side", "The bar below takes you there too.", "Next")
        else TourWords("Slide between pages", "Swipe left or right to go through Chats, Updates, Calls and You.")
    else -> TourWords("Good to know", "You can play this again from Settings.", "Start using Bliss")
}

/** What needs no practice, only knowing that it's there. */
private val goodToKnow = listOf(
    Triple(R.drawable.ic_camera, "A camera in every chat", "It sits in the message box while that's empty."),
    Triple(R.drawable.ic_sparkles, "Hand effects", "Make a heart with your hands in the main camera or a video call. The sparkles in the camera switch this off."),
    Triple(R.drawable.ic_eye, "Before you send", "Choose what glows behind it, trim a video, drop its sound, or let it be opened only once."),
    Triple(R.drawable.ic_image, "Photos and videos", "Tap for the picture alone, swipe for the next, pull down to close."),
    Triple(R.drawable.ic_palette, "Your style", "Cats, rain, space and more, or just another colour: in Settings under Appearance. A chat's theme can be shared with the other person."),
    Triple(R.drawable.ic_clock, "Send later", "Hold Send in a chat with one person and pick a time."),
    Triple(R.drawable.ic_imageplus, "On your home screen", "Ten widgets, from your chats to a countdown: in Settings under Appearance."))

/**
 * What nobody finds by themselves, tried by hand over the real home screen: the camera button's hold, swipe up and swipe
 * sideways (where it really is, at [button] in the window), a ringed photo, and swiping between the tabs. Then a short
 * list of the rest. [route] is which of them, in order. Skip is always there.
 */
@Composable
internal fun Tour(model: BlissModel, button: Offset, pager: PagerState, route: List<Int> = tourWhole, close: () -> Unit) {
    var at by rememberSaveable { mutableIntStateOf(0) }
    val step = route[at.coerceAtMost(route.lastIndex)]
    var done by rememberSaveable(step) { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    var filming by remember(step) { mutableStateOf(false) }
    var tapped by remember(step) { mutableStateOf(false) }
    val onButton = step <= TOUR_SIDE
    var glow by remember { mutableFloatStateOf(0f) }
    var tried by remember { mutableStateOf(emptySet<String>()) }
    var origin by remember { mutableStateOf(Offset.Zero) }
    val scope = rememberCoroutineScope()
    val spot = if (button == Offset.Unspecified) null else button - origin
    val tall = LocalConfiguration.current.screenHeightDp >= 700
    BackHandler(onBack = close)
    val shade by animateFloatAsState(if (step == TOUR_PAGES) .5f else .77f, label = "shade")
    Box(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInRoot() }
        // Past this box's edges too, so the strips behind the status and navigation bars dim with the rest.
        .drawBehind {
            val far = 4000f
            val path = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(-far, -far, size.width + far, size.height + far))
                if (onButton && !holding && spot != null) addOval(Rect(spot, 42.dp.toPx()))
            }
            drawPath(path, lerp(Color(0xFF0B0E0D), Color.White, glow).copy(alpha = shade + (1f - shade) * glow))
        }
        // Nothing underneath reacts meanwhile. Listening is enough: taking the events would also cancel taps on the card when a finger wobbles.
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }) {
        if (step == TOUR_PAGES && !done) Box(Modifier.fillMaxSize().pointerInput(Unit) {
            var total = 0f
            fun settle() {
                val far = abs(total) > 48.dp.toPx()
                val page = if (far && total < 0) 1 else 0
                scope.launch { pager.animateScrollToPage(page) }
                if (far) done = true
                total = 0f
            }
            detectHorizontalDragGestures(onDragStart = { total = 0f }, onDragEnd = ::settle, onDragCancel = ::settle) { change, by ->
                change.consume()
                total += by
                pager.dispatchRawDelta(-by)
            }
        })
        if (onButton && spot != null) key(step) {
            PracticeButton(step, Modifier.offset { IntOffset((spot.x - 29.dp.toPx()).roundToInt(), (spot.y - 29.dp.toPx()).roundToInt()) },
                holding = { if (holding && !it) done = true; holding = it }, tapped = { tapped = true }, glow = { glow = it }, moved = { tried = tried + it },
                filming = { filming = it; if (!it) done = true }, turned = { done = true })
            if (!holding && !filming && !done) Fingertip(Modifier.offset { IntOffset((spot.x - 22.dp.toPx()).roundToInt(), (spot.y - 22.dp.toPx()).roundToInt()) }, when (step) { TOUR_UP -> 3; TOUR_SIDE -> 2; else -> 0 })
        }
        if (step == TOUR_PAGES && !done) Fingertip(Modifier.align(BiasAlignment(0f, -.1f)), 2)
        Column(Modifier.align(when { holding -> Alignment.TopCenter; step == TOUR_PAGES -> BiasAlignment(0f, .45f); step == TOUR_MORE -> Alignment.Center; onButton -> BiasAlignment(0f, -.25f); else -> BiasAlignment(0f, -.45f) })
            .padding(horizontal = 18.dp, vertical = 12.dp).widthIn(max = 420.dp), Arrangement.spacedBy(14.dp)) {
            if (step == TOUR_RING) DemoRow(model, done) { done = true }
            val words = tourWords(step, done, holding || filming, tapped)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(webCard).border(1.dp, edge, RoundedCornerShape(26.dp))
                .animateContentSize().padding(horizontal = 20.dp, vertical = 18.dp)) {
                Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                    Text(words.title, style = webText(19, 26, FontWeight.SemiBold).webLine(), color = MaterialTheme.colorScheme.onSurface)
                    Text(words.text, Modifier.padding(top = 4.dp), style = webType.bodyLarge, color = subtle)
                }
                // With large text the list scrolls, and the button below it stays in sight.
                if (step == TOUR_MORE) Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 14.dp), Arrangement.spacedBy(14.dp)) {
                    goodToKnow.forEach { (icon, title, text) ->
                        Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Box(Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(Look.limeTint), contentAlignment = Alignment.Center) { Glyph(icon, null, 20, Look.limeText) }
                            Column(Modifier.weight(1f)) {
                                Text(title, style = webText(15, 20, FontWeight.SemiBold).webLine(), color = MaterialTheme.colorScheme.onSurface)
                                Text(text, style = webType.bodyMedium, color = subtle)
                            }
                        }
                    }
                }
                if (step == TOUR_HOLD && (holding && tall || done)) Row(Modifier.padding(top = 12.dp), Arrangement.spacedBy(6.dp)) {
                    TourChip(R.drawable.ic_arrowleft, "Cancel", "Cancel" in tried)
                    TourChip(R.drawable.ic_arrowup, "Back camera", "Back camera" in tried)
                    TourChip(R.drawable.ic_sun, "Light", "Light" in tried)
                }
                if (!holding) Row(Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    repeat(route.size) { i ->
                        Box(Modifier.padding(end = 6.dp).size(if (i == at) 20.dp else 6.dp, 6.dp).background(if (i == at) Look.lime2 else edge, CircleShape))
                    }
                    Spacer(Modifier.weight(1f))
                    if (step != TOUR_MORE) Text("Skip", Modifier.clip(CircleShape).clickable(role = Role.Button, onClick = close)
                        .padding(horizontal = 16.dp, vertical = 12.dp), style = webType.bodyLarge.webLine(), color = subtle)
                    words.next?.let { label ->
                        Text(label, Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.primary)
                            .clickable(role = Role.Button) { if (at >= route.lastIndex) close() else at++ }.padding(horizontal = 20.dp, vertical = 12.dp),
                            style = webType.labelLarge.webLine(), color = MaterialTheme.colorScheme.onPrimary)
                    }
                }
            }
        }
    }
}

/** A made-up chat row, so the step works for someone whose contacts have shared nothing. */
@Composable
private fun DemoRow(model: BlissModel, watched: Boolean, watch: () -> Unit) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(webCard).border(1.dp, edge, RoundedCornerShape(22.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.clip(CircleShape).clickable(enabled = !watched, onClickLabel = "View update", role = Role.Button, onClick = watch).padding(2.dp)) {
                RingedAvatar(model, "Friend", "", !watched)
            }
            if (!watched) Fingertip(Modifier, 1)
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text("A friend", style = webText(15, 22, FontWeight.Bold).webLine(), color = MaterialTheme.colorScheme.onSurface)
            Text(if (watched) "Update watched" else "Shared an update", style = webType.bodyMedium.webLine(), color = subtle)
        }
    }

@Composable
private fun TourChip(icon: Int, text: String, on: Boolean) {
    val ink = if (on) Look.limeInk else MaterialTheme.colorScheme.onSurface
    Row(Modifier.clip(CircleShape).background(if (on) Look.lime1 else MaterialTheme.colorScheme.surfaceContainerHigh).padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Glyph(icon, size = 14, color = ink)
        Text(text, style = webType.labelMedium.webLine(), color = ink, maxLines = 1)
    }
}

/** A fingertip showing what to do: 0 presses and stays, 1 taps, 2 swipes sideways, 3 swipes up. */
@Composable
private fun Fingertip(modifier: Modifier, kind: Int) {
    val beat by rememberInfiniteTransition(label = "finger").animateFloat(0f, 1f, infiniteRepeatable(tween(if (kind == 1) 1700 else 2500, easing = LinearEasing)), label = "beat")
    fun part(from: Float, to: Float) = ((beat - from) / (to - from)).coerceIn(0f, 1f)
    Box(modifier.requiredSize(44.dp).graphicsLayer {
        val seen = if (stillMotion) 1f else part(.08f, .24f) * (1f - part(.84f, .96f))
        val down = if (kind == 1) part(.4f, .5f) * (1f - part(.56f, .66f)) else part(.24f, .34f) * (1f - part(.78f, .84f))
        alpha = seen
        scaleX = 1.1f - .28f * down
        scaleY = scaleX
        if (kind == 2) translationX = (90 - 180 * FastOutSlowInEasing.transform(part(.34f, .76f))).dp.toPx()
        else if (kind == 3) translationY = (-96 * FastOutSlowInEasing.transform(part(.34f, .76f))).dp.toPx()
        else { translationX = (1 - part(.08f, .24f)) * 20.dp.toPx(); translationY = (1 - part(.08f, .24f)) * 24.dp.toPx() }
    }.background(Color.White.copy(alpha = .72f), CircleShape).border(2.dp, Color.White, CircleShape))
}
