package app.bliss.mobile

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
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
    file != null && (file.image || file.video) && file.kind != "sticker" && !file.once && !row.viewOnce && row.once == null &&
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
                         feedback: @Composable () -> Unit, sender: String, actions: @Composable () -> Unit,
                         download: () -> Unit, open: (Entry) -> Unit, retry: () -> Unit, close: () -> Unit) {
    val index = gallery.indexOfFirst { it.id == entry.id }
    val currentMove by rememberUpdatedState<(Int) -> Unit> { delta ->
        if (!busy && index >= 0) gallery.getOrNull(index + delta)?.let(open)
    }
    val move = remember(entry.id) { { delta: Int -> currentMove(delta) } }
    val file = entry.media ?: return
    if (file.once || entry.once != null || entry.viewOnce || entry.deleted || !entry.readable) return
    val (top, bottom) = systemBarSpace()
    val inline = LocalPagesInline.current
    val body = @Composable {
        // Photos stay on near-black so nothing competes with them; the controls are the app's own.
        MaterialTheme(colorScheme = darkColorScheme(primary = Look.lime1, onPrimary = Look.limeInk, surface = Look.ink, background = Look.ink)) {
            Surface(Modifier.fillMaxSize(), color = viewerInk, contentColor = Color.White) {
                Column(Modifier.padding(top = top, bottom = bottom)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RoundTool(R.drawable.ic_arrowleft, "Back", click = close)
                        Column(Modifier.weight(1f)) {
                            Text(sender, style = webType.titleMedium.webLine(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(localTime(entry.timestamp), style = webType.bodySmall.webLine(),
                                color = Color.White.copy(alpha = .65f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        // The menu over the photo is the same white menu as in the chat.
                        MaterialTheme(colorScheme = redesignLight()) { actions() }
                    }
                    feedback()
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        when {
                            preview.bitmap != null -> ZoomPhoto(preview.bitmap, file.name, move)
                            preview.playback != null && file.video ->
                                InlinePlayer(preview.playback, true, close, fullScreen = true,
                                    modifier = Modifier.gallerySwipe(!busy, move))
                            preview.error != null -> Column(horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(preview.error, Modifier.padding(horizontal = 24.dp), color = Color.White)
                                RoundTool(R.drawable.ic_refreshcw, "Retry", click = retry)
                            }
                            // Still downloading: show progress instead of leaving the viewer blank.
                            else -> CircularProgressIndicator(Modifier.size(32.dp), color = Look.lime1, strokeWidth = 3.dp)
                        }
                    }
                    if (entry.text.isNotBlank()) Text(entry.text, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                        style = webType.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (index >= 0 && gallery.size > 1) {
                            RoundTool(R.drawable.ic_arrowleft, "Previous", !busy && index > 0) { move(-1) }
                            Text("${index + 1} of ${gallery.size}", style = webType.labelLarge.webLine(), color = Color.White.copy(alpha = .8f))
                            RoundTool(R.drawable.ic_arrowright, "Next", !busy && index < gallery.lastIndex) { move(1) }
                        }
                        Spacer(Modifier.weight(1f))
                        RoundTool(R.drawable.ic_download, "Download", !busy, download)
                    }
                }
            }
        }
    }
    if (inline) body() else Dialog(onDismissRequest = close, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullScreenWindow(darkIcons = false)
        body()
    }
}

/** Photos and videos anywhere in the app: near-black page, round soft-white controls, a lime send button. */
internal val viewerInk = Color(0xFF0F1112)
internal val viewerField = Color(0xFF26292B)

@Composable
internal fun LimeSend(label: String, enabled: Boolean, busy: Boolean = false, size: Int = 52, count: Int = 0, click: () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        Box(Modifier.size(size.dp).clip(CircleShape).background(Look.limeBrush, alpha = if (enabled || busy) 1f else .35f)
            .clickable(enabled = enabled && !busy, onClickLabel = label, onClick = click), contentAlignment = Alignment.Center) {
            if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Look.limeInk, strokeWidth = 2.dp)
            else Glyph(R.drawable.ic_send, label, 22, Look.limeInk)
        }
        if (count > 1 && !busy) Box(Modifier.align(Alignment.TopEnd).size(20.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
            Text("$count", style = webType.labelSmall, color = Look.ink)
        }
    }
}

@Composable
internal fun RoundTool(icon: Int, label: String, enabled: Boolean = true, click: () -> Unit) =
    Tool(icon, label, enabled, 20, 44, Color.White.copy(alpha = if (enabled) 1f else .35f),
        Modifier.clip(CircleShape).background(Color.White.copy(alpha = .1f)), click = click)
