package app.bliss.mobile

import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.border
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.Animatable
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
import androidx.compose.ui.draw.shadow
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

/** Down, clearly and far enough: closes the viewer. */
internal fun pulledAway(x: Float, y: Float, threshold: Float) = y > threshold && y > abs(x) * 1.5f

// Observe on the initial pass so a pinch can consume its own gesture. Once a
// second pointer participates, lifting either finger cannot turn it into a page flip.
private fun Modifier.gallerySwipe(enabled: () -> Boolean, drag: (Offset) -> Unit, end: (Offset) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (!enabled()) return@awaitEachGesture
        var delta = Offset.Zero
        var whole = false
        try {
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val point = event.changes.singleOrNull() ?: return@awaitEachGesture
                if (point.id != first.id) return@awaitEachGesture
                delta = point.position - first.position
                if (!point.pressed) whole = true else if (delta.getDistance() > viewConfiguration.touchSlop) drag(delta)
            } while (point.pressed)
        } finally { end(if (whole) delta else Offset.Zero) }
    }
}

/** Where the picture lies: between the floating pieces, or over the whole screen once they are gone. [full] is how far that is. */
private class Stage(val size: Size, val top: Float, val bottom: Float, val side: Float, val full: Float) {
    fun fit(ratio: Float): Size {
        val w = size.width - 2 * side * (1 - full)
        val h = (size.height - (top + bottom) * (1 - full)).coerceAtLeast(1f)
        return if (w / h > ratio) Size(h * ratio, h) else Size(w, w / ratio)
    }
    val middle get() = (top - bottom) / 2 * (1 - full)
}

@Composable
private fun StageCard(stage: Stage, ratio: Float, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val fit = stage.fit(ratio)
    val density = LocalDensity.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(28.dp * (1 - stage.full))
        Box(Modifier.offset { IntOffset(0, stage.middle.toInt()) }.then(modifier).size(with(density) { fit.width.toDp() }, with(density) { fit.height.toDp() })
            .shadow(14.dp * (1 - stage.full), shape, clip = false, ambientColor = Look.ink.copy(alpha = .22f), spotColor = Look.ink.copy(alpha = .22f)).clip(shape), contentAlignment = Alignment.Center, content = content)
    }
}

@Composable
private fun ZoomPhoto(bitmap: Bitmap, name: String, stage: Stage, pull: () -> Offset, tap: () -> Unit, zoomed: (Boolean) -> Unit) = key(bitmap) {
    var scale by remember { mutableFloatStateOf(1f) }
    var translation by remember { mutableStateOf(Offset.Zero) }
    val ratio = bitmap.width.toFloat() / bitmap.height
    val now by rememberUpdatedState(stage)
    val onTap by rememberUpdatedState(tap)
    val onZoom by rememberUpdatedState(zoomed)
    fun transform(center: Offset, pan: Offset, factor: Float) {
        val next = (scale * factor).coerceIn(1f, 5f)
        val anchor = center - Offset(now.size.width / 2, now.size.height / 2 + now.middle)
        val moved = anchor + (translation - anchor) * (next / scale) + pan
        val fit = now.fit(ratio)
        translation = Offset(boundPan(moved.x, fit.width, now.size.width, next), boundPan(moved.y, fit.height, now.size.height, next))
        if ((next > 1f) != (scale > 1f)) onZoom(next > 1f)
        scale = next
    }
    Box(Modifier.fillMaxSize()
        .pointerInput(Unit) { detectTapGestures(onTap = { onTap() }, onDoubleTap = { transform(it, Offset.Zero, if (scale > 1f) 1f / scale else 2.5f) }) }
        .pointerInput(Unit) { detectTransformGestures { center, pan, zoom, _ -> if (scale > 1f || zoom != 1f) transform(center, pan, zoom) } }) {
        StageCard(stage, ratio, Modifier.graphicsLayer {
            val away = pull()
            scaleX = scale
            scaleY = scale
            translationX = translation.x + away.x
            translationY = translation.y + away.y
        }) { Image(bitmap.asImageBitmap(), name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

@Composable
internal fun MediaViewer(entry: Entry, preview: Preview, gallery: List<Entry>, busy: Boolean,
                         feedback: @Composable () -> Unit, sender: String, actions: (@Composable () -> Unit)?,
                         download: () -> Unit, open: (Entry) -> Unit, retry: () -> Unit,
                         thumb: (Entry) -> Bitmap? = { null }, bare: Boolean = false, close: () -> Unit) {
    val index = gallery.indexOfFirst { it.id == entry.id }
    val file = entry.media ?: return
    if (file.once || entry.once != null || entry.viewOnce || entry.deleted || !entry.readable) return
    val (top, bottom) = systemBarSpace()
    val inline = LocalPagesInline.current
    // A tap takes everything but the picture away; zooming does too.
    var alone by remember { mutableStateOf(bare) }
    var zoomed by remember(entry.id) { mutableStateOf(false) }
    val full by animateFloatAsState(if (alone || zoomed) 1f else 0f, if (stillMotion) snap() else tween(260), label = "alone")
    val ambient = remember { Ambient() }
    remember(entry.id, preview.bitmap) { ambient.still(preview.bitmap ?: thumb(entry)) }
    val body = @Composable {
        val density = LocalDensity.current
        val scope = rememberCoroutineScope()
        val pull = remember(entry.id) { Animatable(Offset.Zero, Offset.VectorConverter) }
        var below by remember { mutableIntStateOf(0) }
        val going by rememberUpdatedState<(Int) -> Boolean> { step ->
            val next = if (busy || index < 0) null else gallery.getOrNull(index + step)
            if (next != null) open(next)
            next != null
        }
        val leave by rememberUpdatedState(close)
        val free by rememberUpdatedState(!zoomed)
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val film = preview.playback?.takeIf { file.video && preview.bitmap == null }
            val playing = film?.let { rememberPlaying(it) }
            // Around something that can't be shown there is nothing to light up.
            val around = if (preview.error != null || playing?.failed == true) Backdrop.Plain else file.backdrop
            BackdropPaper(around, ambient, playing?.on != false, Modifier.fillMaxSize(),
                if (around == Backdrop.Plain) lerp(MaterialTheme.colorScheme.background, viewerInk, full) else MaterialTheme.colorScheme.background) { below * (1 - full) }
            // Only the picture listens: a finger on the time line or the strip of pictures means those.
            val swipes = Modifier.fillMaxSize().gallerySwipe({ free },
            drag = { far -> scope.launch { pull.snapTo(if (abs(far.x) > abs(far.y)) Offset(far.x, 0f) else Offset(0f, far.y.coerceAtLeast(0f))) } },
            end = { far ->
                val step = swipeStep(far.x, far.y, 72.dp.value * density.density)
                if (pulledAway(far.x, far.y, 110.dp.value * density.density)) leave()
                else if (step == 0 || !going(step)) scope.launch { pull.animateTo(Offset.Zero, spring(dampingRatio = .8f, stiffness = 500f)) }
            })
            val stage = with(density) { Stage(Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()), (top + 76.dp).toPx(), below + 10.dp.toPx(), 14.dp.toPx(), full) }
            // Once it plays, the controls step aside by themselves.
            LaunchedEffect(playing?.on, alone) { if (playing?.on == true && !alone) { delay(3200); alone = true } }
            Box(swipes) { when {
                preview.bitmap != null -> ZoomPhoto(preview.bitmap, file.name, stage, { pull.value }, { if (zoomed) Unit else alone = !alone }) { zoomed = it }
                playing != null && !playing.failed -> Box(Modifier.fillMaxSize().pointerInput(playing) {
                    detectTapGestures(onTap = { alone = !alone }, onDoubleTap = { playing.seek(playing.position + if (it.x < size.width / 2) -10_000 else 10_000) })
                }) {
                    StageCard(stage, playing.ratio, Modifier.graphicsLayer { translationX = pull.value.x; translationY = pull.value.y }) {
                        Box(Modifier.fillMaxSize().background(viewerField))
                        Picture(playing, Modifier.fillMaxSize(), ambient::film)
                        if (!playing.ready) CircularProgressIndicator(Modifier.size(32.dp), color = Look.lime1, strokeWidth = 3.dp)
                        else if (!playing.on) PlayMark(playing::toggle)
                    }
                }
                playing?.failed == true || preview.error != null -> Column(Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(preview.error ?: "Cannot play this format on this phone.", textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        style = webType.bodyLarge, color = if (full > .5f) Color.White else MaterialTheme.colorScheme.onBackground)
                    if (preview.error != null) IslandTool(R.drawable.ic_refreshcw, "Retry", click = retry)
                }
                // Still downloading: show progress instead of leaving the viewer blank.
                else -> CircularProgressIndicator(Modifier.align(Alignment.Center).size(32.dp), color = Look.lime2, strokeWidth = 3.dp)
            } }
            if (full < 1f) {
                Column(Modifier.align(Alignment.TopCenter).graphicsLayer { alpha = 1 - full; translationY = -40.dp.toPx() * full }.padding(top = top)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IslandTool(R.drawable.ic_arrowleft, "Back", click = close)
                        Column(Modifier.weight(1f).heightIn(min = 52.dp).island().padding(horizontal = 18.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
                            Text(sender, style = webType.titleSmall.webLine(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(localTime(entry.timestamp) + if (index >= 0 && gallery.size > 1) " · ${index + 1} of ${gallery.size}" else "",
                                style = webType.bodySmall.webLine(), color = subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (actions != null) Box(Modifier.island(CircleShape).heightIn(min = 52.dp), contentAlignment = Alignment.Center) { actions() }
                    }
                    feedback()
                }
                Column(Modifier.align(Alignment.BottomCenter).onSizeChanged { below = it.height }.graphicsLayer { alpha = 1 - full; translationY = 40.dp.toPx() * full }
                    .padding(start = 12.dp, end = 12.dp, bottom = bottom + 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (entry.text.isNotBlank()) Text(entry.text, Modifier.island().padding(horizontal = 18.dp, vertical = 12.dp),
                        style = webType.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (playing?.ready == true && !playing.failed) PlayerIsland(playing.on, playing.position, playing.duration, playing::toggle, playing::seek)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (index >= 0 && gallery.size > 1) PictureStrip(gallery, index, !busy, thumb, open, Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
                        IslandTool(R.drawable.ic_download, "Download", !busy, click = download)
                    }
                }
            }
        }
    }
    if (inline) body() else Dialog(onDismissRequest = close, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullScreenWindow(darkIcons = if (file.backdrop == Backdrop.Plain || preview.error != null) !night && full < .5f else file.backdrop.light(ambient, night))
        body()
    }
}

@Composable
internal fun IslandTool(icon: Int, label: String, enabled: Boolean = true, click: () -> Unit) =
    Tool(icon, label, enabled, 20, 52, MaterialTheme.colorScheme.onSurface, Modifier.island(CircleShape).clip(CircleShape), click = click)

/** The round mark over a video that stands still. */
@Composable
private fun PlayMark(click: () -> Unit) = Box(Modifier.size(68.dp).clip(CircleShape).background(Color(0xB3261F1F)).clickable(onClick = click), contentAlignment = Alignment.Center) {
    Glyph(R.drawable.ic_play, "Play", 28, Color.White)
}

/** The chat's photos and videos in a row; the one on screen has the lime ring. */
@Composable
private fun PictureStrip(gallery: List<Entry>, index: Int, enabled: Boolean, thumb: (Entry) -> Bitmap?, open: (Entry) -> Unit, modifier: Modifier) {
    val list = rememberLazyListState((index - 2).coerceAtLeast(0))
    LaunchedEffect(index) { if (!stillMotion) list.animateScrollToItem((index - 2).coerceAtLeast(0)) }
    LazyRow(modifier.height(52.dp).island().clip(RoundedCornerShape(26.dp)), list, contentPadding = PaddingValues(6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        itemsIndexed(gallery, key = { _, row -> row.id }) { i, row ->
            val here = i == index
            val picture = thumb(row)
            val shape = RoundedCornerShape(if (i == 0 || i == gallery.lastIndex) 18.dp else 12.dp)
            Box(Modifier.size(40.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(if (here) Modifier.border(3.dp, Look.lime1, shape) else Modifier)
                .semantics { contentDescription = (if (row.media?.video == true) "Video " else "Photo ") + "${i + 1} of ${gallery.size}"; selected = here }
                .clickable(enabled = enabled && !here) { open(row) }, contentAlignment = Alignment.Center) {
                if (picture != null) Image(picture.asImageBitmap(), null, Modifier.fillMaxSize().padding(if (here) 3.dp else 0.dp).clip(shape), contentScale = ContentScale.Crop)
                if (picture == null || row.media?.video == true) Glyph(if (row.media?.video == true) R.drawable.ic_play else R.drawable.ic_image, null, 14, if (picture == null) subtle else Color.White)
            }
        }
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
