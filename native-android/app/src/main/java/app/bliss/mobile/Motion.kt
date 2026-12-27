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

/** Going deeper slides the new page in from the right; going back slides it away, like WhatsApp. */
internal fun pageTransition(from: Int, to: Int): ContentTransform = when {
    from == 0 || to == 0 || from == to -> ContentTransform(fadeIn(tween(180)), fadeOut(tween(120)), sizeTransform = null)
    to > from -> ContentTransform(
        slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it },
        slideOutHorizontally(tween(240, easing = FastOutSlowInEasing)) { -it / 4 } + fadeOut(tween(240), targetAlpha = .5f),
        targetContentZIndex = 1f, sizeTransform = null)
    else -> ContentTransform(
        slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { -it / 4 } + fadeIn(tween(220), initialAlpha = .5f),
        slideOutHorizontally(tween(220, easing = FastOutSlowInEasing)) { it },
        targetContentZIndex = -1f, sizeTransform = null)
}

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
