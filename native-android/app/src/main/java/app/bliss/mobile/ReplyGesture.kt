package app.bliss.mobile

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
        if (distance > threshold / 4) Text("↩", Modifier.align(Alignment.CenterStart).padding(start = 10.dp)
            .background(if (distance >= threshold) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant, CircleShape).padding(8.dp))
        Box(Modifier.offset { IntOffset((if (distance > 0f) distance else animated).roundToInt(), 0) }) { content() }
    }
}
