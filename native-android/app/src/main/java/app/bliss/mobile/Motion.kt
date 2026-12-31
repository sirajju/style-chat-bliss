package app.bliss.mobile

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** How deep a page sits: lists, then a chat or settings, then pages opened from those. Sign-in pages are 0. */
internal fun pageDepth(page: Page) = when (page) {
    Page.Chats, Page.Calls, Page.Updates -> 1
    Page.History, Page.Settings, Page.Stars, Page.Offline -> 2
    Page.Profile, Page.Backup -> 3
    else -> 0
}

/** Pages that share a key swap without a transition (the three tabs; the sign-in steps). */
internal fun pageKey(s: Screen) = if (s.starting) "starting" else when (s.page) {
    Page.Chats, Page.Calls, Page.Updates -> "list"
    Page.History -> "chat:" + s.selected?.id
    Page.Offline, Page.Stars, Page.Settings, Page.Profile, Page.Backup -> s.page.name
    else -> "access"
}

/**
 * The one way a full screen opens or closes, for pages, settings screens and their sub-pages alike: the deeper
 * screen slides in from the right over the current one, and slides back out to the right.
 * The covered screen is held by an invisible fade (ExitTransition.None would drop it at once and leave a blank),
 * and the size never animates (the default SizeTransform grows the screen from nothing).
 */
internal fun slideOver(from: Int, to: Int): ContentTransform = if (to > from) ContentTransform(
        slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { it }, fadeOut(tween(260), targetAlpha = .99f),
        targetContentZIndex = to.toFloat(), sizeTransform = null)
    else ContentTransform(EnterTransition.None, slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { it },
        targetContentZIndex = to.toFloat(), sizeTransform = null)

internal fun pageTransition(from: Int, to: Int): ContentTransform =
    if (from == 0 || to == 0 || from == to) ContentTransform(fadeIn(tween(180)), fadeOut(tween(120)), sizeTransform = null)
    else slideOver(from, to)

/** A small scale-and-fade entrance for a control that replaces another (the send button taking the mic's place). */
internal fun Modifier.popIn(): Modifier = composed {
    val shown = remember { Animatable(.6f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(140, easing = FastOutSlowInEasing)) }
    graphicsLayer { scaleX = shown.value; scaleY = shown.value; alpha = (shown.value - .6f) / .4f }
}

/**
 * A progress bar that appears only when the wait lasts longer than [after] ms, so fast loads never flash a loader.
 * With [reserve] it keeps the bar's height from the start, so nothing shifts when it appears.
 */
@Composable
internal fun SlowLoader(modifier: Modifier = Modifier, after: Long = 450, reserve: Boolean = true) {
    var late by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(after); late = true }
    if (late) androidx.compose.material3.LinearProgressIndicator(modifier)
    else if (reserve) androidx.compose.foundation.layout.Spacer(modifier.then(Modifier.height(4.dp)))
}
