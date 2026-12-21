package app.bliss.mobile

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import kotlin.math.abs
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

internal fun boundPan(value: Float, content: Float, viewport: Float, zoom: Float): Float {
    val limit = ((content * zoom - viewport) / 2f).coerceAtLeast(0f)
    return value.coerceIn(-limit, limit)
}

internal fun galleryItems(rows: List<Entry>, now: Long) = rows.filter { row ->
    val file = row.media
    file != null && (file.image || file.video) && !file.once && row.once == null &&
        !row.deleted && row.readable && (row.expires == 0L || row.expires > now)
}

internal fun swipeStep(x: Float, y: Float, threshold: Float): Int = when {
    abs(x) < threshold || abs(x) <= abs(y) * 1.5f -> 0
    x < 0 -> 1
    else -> -1
}

// Observe on the initial pass so a pinch can consume its own gesture. Once a
// second pointer participates, lifting either finger cannot turn it into a page flip.
private fun Modifier.gallerySwipe(enabled: Boolean, move: (Int) -> Unit) = pointerInput(enabled, move) {
    if (enabled) awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val threshold = 72.dp.toPx()
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val point = event.changes.singleOrNull() ?: return@awaitEachGesture
            if (point.id != first.id) return@awaitEachGesture
            if (!point.pressed) {
                val delta = point.position - first.position
                val step = swipeStep(delta.x, delta.y, threshold)
                if (step != 0) move(step)
            }
        } while (point.pressed)
    }
}

@Composable
private fun ZoomPhoto(bitmap: Bitmap, name: String, move: (Int) -> Unit) = key(bitmap) {
    var scale by remember { mutableFloatStateOf(1f) }
    var translation by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val fit = minOf(width / bitmap.width, height / bitmap.height)
        fun transform(center: Offset, pan: Offset, factor: Float) {
            val next = (scale * factor).coerceIn(1f, 5f)
            val anchor = center - Offset(width / 2, height / 2)
            val moved = anchor + (translation - anchor) * (next / scale) + pan
            translation = Offset(boundPan(moved.x, bitmap.width * fit, width, next),
                boundPan(moved.y, bitmap.height * fit, height, next))
            scale = next
        }
        Image(bitmap.asImageBitmap(), name, Modifier.fillMaxSize().gallerySwipe(scale == 1f, move)
            .pointerInput(width, height) {
                detectTapGestures(onDoubleTap = { transform(it, Offset.Zero, if (scale > 1f) 1f / scale else 2.5f) })
            }
            .pointerInput(width, height) {
                detectTransformGestures { center, pan, zoom, _ -> transform(center, pan, zoom) }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = translation.x
                translationY = translation.y
            })
        if (scale > 1f) TextButton({ scale = 1f; translation = Offset.Zero },
            Modifier.align(Alignment.BottomCenter).background(Color.Black.copy(alpha = .66f), MaterialTheme.shapes.medium)) {
            Text("Reset zoom", color = Color.White)
        }
    }
}

@Composable
internal fun MediaViewer(entry: Entry, preview: Preview, gallery: List<Entry>, busy: Boolean,
                         notice: String?, open: (Entry) -> Unit, close: () -> Unit) {
    val index = gallery.indexOfFirst { it.id == entry.id }
    val currentMove by rememberUpdatedState<(Int) -> Unit> { delta ->
        if (!busy && index >= 0) gallery.getOrNull(index + delta)?.let(open)
    }
    val move = remember(entry.id) { { delta: Int -> currentMove(delta) } }
    val file = entry.media ?: return
    if (file.once || entry.once != null || entry.deleted) return
    Dialog(onDismissRequest = close, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF60DEC2))) {
            Surface(Modifier.fillMaxSize(), color = Color.Black, contentColor = Color.White) {
                Column(Modifier.safeDrawingPadding()) {
                    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(localTime(entry.timestamp), style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(close) { Text("Close") }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (notice != null) Text(notice, Modifier.padding(horizontal = 12.dp), maxLines = 2)
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (preview.bitmap != null) ZoomPhoto(preview.bitmap, file.name, move)
                        else if (preview.playback != null && file.video)
                            InlinePlayer(preview.playback, true, close, fullScreen = true,
                                modifier = Modifier.gallerySwipe(!busy, move))
                    }
                    if (entry.text.isNotBlank()) Text(entry.text, Modifier.padding(horizontal = 12.dp),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (index >= 0 && gallery.size > 1) Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ move(-1) }, enabled = !busy && index > 0) { Text("Previous") }
                        Text("${index + 1} / ${gallery.size}", style = MaterialTheme.typography.labelLarge)
                        TextButton({ move(1) }, enabled = !busy && index < gallery.lastIndex) { Text("Next") }
                    }
                }
            }
        }
    }
}
