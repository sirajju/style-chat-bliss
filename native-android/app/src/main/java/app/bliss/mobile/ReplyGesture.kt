package app.bliss.mobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun ReplyGesture(enabled: Boolean, reply: () -> Unit, content: @Composable () -> Unit) {
    val threshold = with(LocalDensity.current) { 64.dp.toPx() }
    val haptic = LocalHapticFeedback.current
    val latestReply by rememberUpdatedState(reply)
    var distance by remember(enabled) { mutableFloatStateOf(0f) }
    val animated by animateFloatAsState(distance, label = "Reply swipe")
    Box(Modifier.fillMaxWidth().pointerInput(enabled, threshold) {
        if (enabled) detectHorizontalDragGestures(
            onDragCancel = { distance = 0f },
            onDragEnd = {
                if (distance >= threshold) latestReply()
                distance = 0f
            }
        ) { _, delta ->
            val next = (distance + delta).coerceIn(0f, threshold * 1.4f)
            if (distance < threshold && next >= threshold) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            distance = next
        }
    }) {
        // The arrow grows with the pull and turns lime once letting go will reply.
        val pull = (maxOf(distance, animated) / threshold).coerceIn(0f, 1f)
        val armed = distance >= threshold
        val fill by animateColorAsState(if (armed) Look.lime1 else MaterialTheme.colorScheme.surface, label = "Reply fill")
        val bump by animateFloatAsState(if (armed) 1.15f else 1f, spring(dampingRatio = .45f, stiffness = 700f), label = "Reply bump")
        if (pull > .05f) Box(Modifier.align(Alignment.CenterStart).padding(start = 12.dp).graphicsLayer {
            alpha = pull; val size = (.5f + pull / 2) * bump; scaleX = size; scaleY = size
        }.size(36.dp).background(fill, CircleShape).border(1.dp, edge, CircleShape), contentAlignment = Alignment.Center) {
            Glyph(R.drawable.ic_reply, "Reply", 18, if (armed) Look.ink else MaterialTheme.colorScheme.onSurface)
        }
        Box(Modifier.offset { IntOffset((if (distance > 0f) distance else animated).roundToInt(), 0) }) { content() }
    }
}
