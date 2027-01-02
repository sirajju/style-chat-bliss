package app.bliss.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/*
 * The page a photo or video passes through before it is sent, to a chat or as a status. Built like the chat itself:
 * the app's own background and floating islands, in light and dark, with the picture as a rounded card in the middle.
 */

/** A video being looked at and trimmed: the player's state and the two ends of the piece that is kept. */
@Stable
internal class Clip(cut: Cut) {
    var total by mutableLongStateOf(0L)
    var at by mutableLongStateOf(cut.start)
    var start by mutableLongStateOf(cut.start)
    /** 0 while the length isn't known yet. */
    var end by mutableLongStateOf(cut.end ?: 0L)
    var mute by mutableStateOf(cut.mute)
    var playing by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var drawn by mutableStateOf(false)
    var ratio by mutableFloatStateOf(0f)
    internal var player: MediaPlayer? = null
    private var seeking = false
    private var wanted: Long? = null

    val cut get() = Cut(start, end.takeIf { total > 0 && it in 1 until total }, mute)

    fun known(length: Long) {
        total = length.coerceAtLeast(1)
        if (end <= 0 || end > total) end = total
    }
    fun prepared(length: Long) {
        known(length)
        sound()
        seek(start)
    }
    fun pause() { if (playing) runCatching { player?.pause() }; playing = false }
    fun toggle() {
        if (playing) return pause()
        if (total <= 0 || failed) return
        if (at < start || at >= end - 60) seek(start)
        VoicePlayer.hush()
        runCatching { player?.start(); playing = player != null }
    }
    /** One seek at a time; while the finger moves on, only the newest place counts. */
    fun seek(to: Long) {
        at = to
        if (seeking) { wanted = to; return }
        seeking = runCatching { checkNotNull(player).seekTo(to, MediaPlayer.SEEK_CLOSEST) }.isSuccess
    }
    fun arrived() {
        seeking = false
        wanted?.let { wanted = null; seek(it) }
    }
    fun sound() { runCatching { (if (mute) 0f else 1f).let { player?.setVolume(it, it) } } }
}

/** Small pictures along the video for the trim strip, and whether it has any sound. */
internal class Film(val frames: List<Bitmap>, val sound: Boolean, val length: Long = 0)

private const val FILM_FRAMES = 8

private fun MediaMetadataRetriever.open(context: Context, bytes: ByteArray?, uri: Uri?) =
    if (bytes != null) setDataSource(MemorySource(bytes)) else setDataSource(context, checkNotNull(uri))

@Composable
private fun rememberFilm(bytes: ByteArray?, uri: Uri?, video: Boolean): Film? {
    val context = LocalContext.current
    (LocalSample.current as? Film)?.let { return it }
    return produceState<Film?>(null, bytes, uri) {
        if (!video || android.os.Build.VERSION.SDK_INT < 27) return@produceState
        withContext(Dispatchers.IO) {
            val reader = MediaMetadataRetriever()
            try {
                reader.open(context, bytes, uri)
                val length = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val sound = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null
                val frames = mutableListOf<Bitmap>()
                value = Film(emptyList(), sound, length)
                for (i in 0 until FILM_FRAMES) {
                    ensureActive()
                    reader.getScaledFrameAtTime(length * 1000 * (2 * i + 1) / (2 * FILM_FRAMES), MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 160)
                        ?.let { frames += it; value = Film(frames.toList(), sound, length) }
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { if (value == null) value = Film(emptyList(), true) }
            finally { runCatching { reader.release() } }
        }
    }.value
}

/** The page: who it goes to along the top, the photo or video in the middle, and [tools] under it. */
@Composable
internal fun MediaSendPage(title: String, detail: String, top: Dp, bottom: Dp, enabled: Boolean, close: () -> Unit,
                           avatar: @Composable () -> Unit, actions: @Composable RowScope.() -> Unit,
                           stage: @Composable () -> Unit, backdrop: Backdrop, ambient: Ambient, alive: Boolean, tools: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize()) {
    val ink = MaterialTheme.colorScheme.onSurface
    var below by remember { mutableIntStateOf(0) }
    val edge = with(LocalDensity.current) { bottom.toPx() }
    BackdropPaper(backdrop, ambient, alive, Modifier.matchParentSize()) { below + edge }
    Column(Modifier.fillMaxSize().padding(top = top, bottom = bottom)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.island(CircleShape)) { Tool(R.drawable.ic_x, "Discard", enabled, 20, 48, ink, Modifier.clip(CircleShape), click = close) }
            Row(Modifier.weight(1f).island(CircleShape).height(48.dp).padding(start = 5.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                avatar()
                Column(Modifier.padding(start = 10.dp)) {
                    Text(title, style = webType.bodyLarge.webLine(), color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(detail, style = webText(12, 15), color = subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            actions()
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) { stage() }
        Column(Modifier.fillMaxWidth().onSizeChanged { below = it.height }.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = tools)
    }
}

/** A group of round buttons on one island in the page's header. */
@Composable
internal fun IslandTools(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.island(CircleShape).height(48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, content = content)

/** The picture, as large as fits, on a softly rounded card of its own shape. */
@Composable
private fun PictureCard(ratio: Float, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) = BoxWithConstraints(contentAlignment = Alignment.Center) {
    val shape = RoundedCornerShape(24.dp)
    val shown = if (ratio > 0f) ratio.coerceIn(.3f, 3f) else .75f
    val wide = maxWidth / maxHeight > shown
    Box(Modifier.size(if (wide) maxHeight * shown else maxWidth, if (wide) maxHeight else maxWidth / shown)
        .shadow(16.dp, shape, clip = false, ambientColor = Look.ink.copy(alpha = .22f), spotColor = Look.ink.copy(alpha = .22f))
        .clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh).then(modifier), contentAlignment = Alignment.Center, content = content)
}

@Composable
internal fun PhotoStage(still: Bitmap?, name: String) = PictureCard(if (still != null) still.width.toFloat() / still.height else 0f) {
    if (still != null) Image(still.asImageBitmap(), name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else CircularProgressIndicator(Modifier.size(30.dp), color = Look.lime2, strokeWidth = 3.dp)
}

/** Plays only the piece that is kept. Tap to play or pause. */
@Composable
internal fun VideoStage(clip: Clip, bytes: ByteArray?, uri: Uri?, still: Bitmap?, enabled: Boolean, ambient: Ambient) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val live = !stillMotion
    if (live) DisposableEffect(clip) {
        val player = MediaPlayer()
        clip.player = player
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) clip.pause() }
        lifecycle.addObserver(observer)
        runCatching {
            if (bytes != null) player.setDataSource(MemorySource(bytes)) else player.setDataSource(context, checkNotNull(uri))
            player.setOnPreparedListener { if (clip.player === it) clip.prepared(it.duration.toLong()) }
            player.setOnVideoSizeChangedListener { _, w, h -> if (w > 0 && h > 0) clip.ratio = w.toFloat() / h }
            player.setOnSeekCompleteListener { clip.arrived() }
            player.setOnCompletionListener { clip.playing = false; clip.at = clip.end }
            player.setOnErrorListener { _, _, _ -> clip.playing = false; clip.failed = true; true }
            player.prepareAsync()
        }.onFailure { clip.failed = true }
        onDispose {
            lifecycle.removeObserver(observer)
            clip.playing = false
            clip.player = null
            player.release()
        }
    }
    LaunchedEffect(clip, enabled) { if (!enabled) clip.pause() }
    LaunchedEffect(clip.playing) {
        while (clip.playing) withFrameNanos {
            clip.at = runCatching { clip.player?.currentPosition?.toLong() }.getOrNull() ?: clip.at
            if (clip.at >= clip.end) { clip.pause(); clip.seek(clip.start) }
        }
    }
    val ratio = if (clip.ratio > 0f) clip.ratio else if (still != null) still.width.toFloat() / still.height else 0f
    PictureCard(ratio, Modifier.clickable(enabled = enabled && !clip.failed, onClickLabel = if (clip.playing) "Pause" else "Play") { clip.toggle() }) {
        if (live) AndroidView({ TextureView(it).apply {
            val view = this
            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                private var surface: Surface? = null
                override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                    surface = Surface(texture)
                    runCatching { clip.player?.setSurface(surface) }
                    if (clip.total > 0) clip.seek(clip.at)
                }
                override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                    clip.pause()
                    runCatching { clip.player?.setSurface(null) }
                    surface?.release()
                    surface = null
                    return true
                }
                override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
                override fun onSurfaceTextureUpdated(texture: SurfaceTexture) { clip.drawn = true; ambient.film(view) }
            }
        } }, Modifier.fillMaxSize())
        if (!clip.drawn && still != null) Image(still.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (clip.failed) Text("This phone can't play this video, but it can still be sent.", Modifier.padding(24.dp).clip(RoundedCornerShape(14.dp))
            .background(Color(0xB3000000)).padding(12.dp), color = Color.White, style = webType.bodyMedium)
        else if (!clip.playing) Box(Modifier.size(64.dp).background(Color(0x99000000), CircleShape), contentAlignment = Alignment.Center) {
            Glyph(R.drawable.ic_play, "Play", 26, Color.White)
        }
    }
}

/** The video as a row of frames with a handle at each end. Dragging a handle shows the frame it stands on; anywhere else scrubs. */
@Composable
internal fun TrimStrip(clip: Clip, film: Film?, size: Long?, enabled: Boolean, changed: () -> Unit) {
    val context = LocalContext.current
    val commit by rememberUpdatedState(changed)
    val total = clip.total
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).island(RoundedCornerShape(22.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 24.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (total <= 0) "Trim" else "${trimClock(clip.start)} – ${trimClock(clip.end)}", style = webType.labelLarge.webLine(), color = MaterialTheme.colorScheme.onSurface)
            val kept = (clip.end - clip.start).coerceAtLeast(0)
            val about = size?.takeIf { total > 0 }?.let { keptSize(it, clip.start, clip.end, total) }
            Text(listOfNotNull(if (total > 0) trimLength(kept) else null,
                about?.let { (if (clip.cut.trimmed) "about " else "") + android.text.format.Formatter.formatShortFileSize(context, it) }).joinToString(" · ", prefix = "  "),
                Modifier.weight(1f), style = webType.bodySmall.webLine(), color = subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (clip.cut.trimmed) Text("Reset", Modifier.clip(CircleShape).clickable(enabled = enabled, onClickLabel = "Keep the whole video") {
                clip.pause(); clip.start = 0; clip.end = total; clip.seek(0); commit()
            }.padding(horizontal = 10.dp, vertical = 4.dp), style = webType.labelLarge.webLine(), color = accentInk)
        }
        val shape = RoundedCornerShape(12.dp)
        Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(54.dp).systemGestureExclusion()) {
            Row(Modifier.matchParentSize().padding(horizontal = HANDLE).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                repeat(FILM_FRAMES) { i ->
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        film?.frames?.getOrNull(i)?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    }
                }
            }
            val veil = MaterialTheme.colorScheme.surface.copy(alpha = .72f)
            Canvas(Modifier.matchParentSize().clip(shape).semantics { contentDescription = "Trim" }
                .pointerInput(clip, enabled) {
                    if (!enabled) return@pointerInput
                    val edge = HANDLE.toPx()
                    val reach = 26.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val long = clip.total
                        if (long <= 0) return@awaitEachGesture
                        val track = this.size.width - 2 * edge
                        fun place(ms: Long) = edge + track * ms / long
                        fun time(x: Float) = (((x - edge) / track).coerceIn(0f, 1f) * long).toLong()
                        val left = place(clip.start) - edge / 2
                        val right = place(clip.end) + edge / 2
                        val toLeft = kotlin.math.abs(down.position.x - left)
                        val toRight = kotlin.math.abs(down.position.x - right)
                        // Both within reach on a short piece: the nearer one.
                        val first = toLeft <= reach && toLeft <= toRight
                        val last = !first && toRight <= reach
                        val grab = down.position.x - if (first) place(clip.start) else if (last) place(clip.end) else down.position.x
                        clip.pause()
                        down.consume()
                        fun move(x: Float) {
                            val to = time(x - grab)
                            if (first || last) {
                                val (a, b) = dragTrim(clip.start, clip.end, long, first, to)
                                clip.start = a
                                clip.end = b
                                // The very last moment has no frame of its own.
                                clip.seek(if (first) a else (b - 40).coerceAtLeast(a))
                            } else clip.seek(to.coerceIn(clip.start, clip.end))
                        }
                        if (!first && !last) move(down.position.x)
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            change.consume()
                            move(change.position.x)
                        }
                        if (first || last) commit()
                    }
                }) {
                val edge = HANDLE.toPx()
                val long = clip.total.coerceAtLeast(1)
                val track = this.size.width - 2 * edge
                val from = edge + track * clip.start / long
                val to = if (clip.total > 0) edge + track * clip.end / long else edge + track
                val high = this.size.height
                drawRect(veil, Offset(edge, 0f), Size((from - edge).coerceAtLeast(0f), high))
                drawRect(veil, Offset(to, 0f), Size((edge + track - to).coerceAtLeast(0f), high))
                val round = CornerRadius(9.dp.toPx())
                val line = 3.dp.toPx()
                drawRoundRect(Look.lime1, Offset(from - edge, line / 2), Size(to - from + 2 * edge, high - line), round, Stroke(line))
                for (x in listOf(from - edge, to)) {
                    drawRoundRect(Look.lime1, Offset(x, 0f), Size(edge, high), round)
                    drawRoundRect(Look.limeInk, Offset(x + edge / 2 - 1.25.dp.toPx(), high / 2 - 8.dp.toPx()), Size(2.5.dp.toPx(), 16.dp.toPx()), CornerRadius(2.dp.toPx()))
                }
                if (clip.total > 0) {
                    val x = (edge + track * clip.at.coerceIn(clip.start, clip.end) / long).coerceIn(from, to)
                    drawRoundRect(Color(0x66000000), Offset(x - 2.5.dp.toPx(), 4.dp.toPx()), Size(5.dp.toPx(), high - 8.dp.toPx()), CornerRadius(3.dp.toPx()))
                    drawRoundRect(Color.White, Offset(x - 1.5.dp.toPx(), 5.dp.toPx()), Size(3.dp.toPx(), high - 10.dp.toPx()), CornerRadius(2.dp.toPx()))
                }
            }
            // The two ends for a screen reader, which can't drag: adjustable like a slider.
            Row(Modifier.matchParentSize(), Arrangement.SpaceBetween) {
                for (first in listOf(true, false)) Box(Modifier.width(HANDLE).fillMaxHeight().semantics {
                    contentDescription = if (first) "Start of the video" else "End of the video"
                    val now = if (first) clip.start else clip.end
                    stateDescription = trimClock(now)
                    progressBarRangeInfo = ProgressBarRangeInfo(now.toFloat(), 0f..total.coerceAtLeast(1).toFloat())
                    if (enabled && total > 0) setProgress { to ->
                        val (a, b) = dragTrim(clip.start, clip.end, total, first, to.toLong())
                        clip.pause(); clip.start = a; clip.end = b; clip.seek(if (first) a else (b - 40).coerceAtLeast(a)); commit()
                        true
                    }
                })
            }
        }
    }
}

private val HANDLE = 16.dp

/** 0:07.4: tenths matter when cutting. */
internal fun trimClock(ms: Long) = "${ms / 60_000}:${(ms / 1000 % 60).toString().padStart(2, '0')}.${ms / 100 % 10}"
internal fun trimLength(ms: Long) = if (ms < 60_000) "${ms / 1000}.${ms / 100 % 10} s" else "${ms / 60_000} min ${ms / 1000 % 60} s"

/** One choice about what is sent: white when off, near-black with lime when on. */
@Composable
internal fun SendPill(label: String, on: Boolean, enabled: Boolean = true, icon: Int? = null, mark: String? = null, said: String = label, click: () -> Unit) {
    val ink = if (on) (if (night) Look.ink else Color.White) else MaterialTheme.colorScheme.onSurface
    val accent = if (on) (if (night) Look.ink else Look.lime1) else MaterialTheme.colorScheme.onSurface
    val shape = CircleShape
    Row(Modifier.alpha(if (enabled) 1f else .45f).height(42.dp).clip(shape).background(if (on) teal else MaterialTheme.colorScheme.surface)
        .border(1.dp, if (on) Color.Transparent else edge, shape).toggleable(on, enabled = enabled, role = Role.Switch) { click() }
        .semantics { contentDescription = said }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (icon != null) Glyph(icon, size = 18, color = accent)
        if (mark != null) Box(Modifier.size(19.dp).border(1.5.dp, accent, CircleShape), contentAlignment = Alignment.Center) {
            Text(mark, style = webText(11, 12, FontWeight.Bold).webLine(), color = accent)
        }
        Text(label, style = webType.labelLarge.webLine(), color = ink, maxLines = 1)
    }
}

@Composable
internal fun PillRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)

/** The caption on its island, with the send button beside it. */
@Composable
internal fun CaptionRow(text: String, hint: String, enabled: Boolean, edit: (String) -> Unit, send: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f).island().heightIn(min = 52.dp).padding(horizontal = 18.dp, vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
            BasicTextField(text, edit, Modifier.fillMaxWidth(), enabled = enabled, maxLines = 4, keyboardOptions = sentenceKeys,
                textStyle = webType.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface), cursorBrush = SolidColor(accentInk),
                decorationBox = { field -> if (text.isEmpty()) Text(hint, color = subtle, style = webType.bodyLarge); field() })
        }
        send()
    }

/** Trim strip and sound pill belong together: both are only for videos. */
internal fun mediaDetail(video: Boolean, index: Int, count: Int) = (if (video) "Video" else "Photo") + if (count > 1) " ${index + 1} of $count" else ""

/** A photo, video or a batch of them on the way into [chat]. */
@Composable
internal fun ChatMediaSend(chat: Chat, draft: Draft, busy: Boolean, model: BlissModel, notice: String?, canSend: Boolean, top: Dp, bottom: Dp,
                           close: () -> Unit, send: () -> Unit, /** Whose scene is offered as a background. */ theme: AppStyle = Look.style) {
    val context = LocalContext.current
    val items = draft.attachments
    var index by remember(chat.id) { mutableIntStateOf(0) }
    var count by remember(chat.id) { mutableIntStateOf(items.size) }
    // Newly added ones: show the first of them.
    LaunchedEffect(items.size) { if (items.size > count) index = count; count = items.size }
    val at = index.coerceIn(0, items.lastIndex)
    val current = items[at]
    val media = current.file
    val video = media.mime.startsWith("video/")
    val add = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) model.attachMedia(chat.id, uris, append = true)
    }
    val source: Any = media.bytes ?: media.uri ?: media
    val still by produceState<Bitmap?>((LocalSample.current as? Film)?.frames?.firstOrNull(), source) {
        if (value == null) value = withContext(Dispatchers.IO) { runCatching { draftStill(context, media, 960) }.getOrNull() }
    }
    val clip = remember(source) { Clip(media.cut ?: Cut()) }
    val film = if (video) rememberFilm(media.bytes, media.uri, true) else null
    remember(clip, film?.length) { if (clip.total == 0L && film != null && film.length > 0) clip.known(film.length) }
    var typing by remember { mutableStateOf(false) }
    typing = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val backed = MediaInfo.backed(media.mime, media.kind, media.once)
    val ambient = remember { Ambient() }
    remember(source, still) { ambient.still(still) }
    FullScreenWindow(media.backdrop.light(ambient, night))
    var choosing by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(true) }
    val locked = busy || draft.unconfirmed === media
    fun commit() = model.changeFile(chat.id, media, media.edited(clip.cut, media.once))
    fun move(to: Int) {
        val order = items.toMutableList()
        order.add(to, order.removeAt(at))
        index = to
        model.reviewAttachments(chat.id, draft, order)
    }
    // Kept while "View once" is on, which has no caption, and put back when it's switched off again.
    var parked by remember(chat.id) { mutableStateOf("") }
    MediaSendPage(if (chat.self) "Your own notes" else chat.name, mediaDetail(video, at, items.size), top, bottom, !busy, close,
        { Avatar(model, chat.name, chat.avatar, 38) },
        { if (items.size > 1) IslandTools {
            val ink = MaterialTheme.colorScheme.onSurface
            Tool(R.drawable.ic_arrowleft, "Move earlier", !busy && at > 0, 18, 40, ink) { move(at - 1) }
            Tool(R.drawable.ic_arrowright, "Move later", !busy && at < items.lastIndex, 18, 40, ink) { move(at + 1) }
            Tool(R.drawable.ic_trash2, "Remove this one", !busy, 18, 40, ink) {
                index = at.coerceAtMost(items.size - 2)
                model.reviewAttachments(chat.id, draft, items.filterIndexed { i, _ -> i != at })
            }
        } },
        { key(source) { if (video) VideoStage(clip, media.bytes, media.uri, still, !busy, ambient) else PhotoStage(still, media.name) } },
        media.backdrop, ambient, !video || clip.playing) {
        val warning = when {
            !notice.isNullOrBlank() -> notice
            draft.unconfirmed != null -> "Delivery uncertain for ${draft.unconfirmed.name}. Remove it before continuing."
            draft.sentCount > 0 -> "${draft.sentCount} sent · ${items.size} remaining"
            media.once -> "${chat.name.substringBefore(' ')} can open this once. Then it's gone."
            else -> null
        }
        if (warning != null) Text(warning, Modifier.align(Alignment.CenterHorizontally).onBackdrop(), style = webType.bodySmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            color = if (notice.isNullOrBlank() && draft.unconfirmed == null) subtle else MaterialTheme.colorScheme.error)
        // While a caption is typed the picture gets the room.
        if (!typing) {
            if (backed && choosing) BackdropStrip(media.backdrop, theme, still, !locked) { model.changeFile(chat.id, media, media.edited(if (video) clip.cut else null, false, it)) }
            if (video && !clip.failed) TrimStrip(clip, film, media.size ?: media.bytes?.size?.toLong(), !locked, ::commit)
            if (items.size > 1 || !media.once) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val shape = RoundedCornerShape(14.dp)
                if (items.size > 1) items.forEachIndexed { i, item ->
                    val wrong = !validCaption(item.caption)
                    Box(Modifier.size(54.dp).clip(shape).border(if (i == at || wrong) 2.5.dp else 1.dp, if (wrong) MaterialTheme.colorScheme.error else if (i == at) Look.lime2 else edge, shape)
                        .semantics { contentDescription = "Select attachment ${i + 1}: ${item.file.name}"; selected = i == at }
                        .clickable(enabled = !busy) { commitLeaving(clip, media, model, chat.id); index = i }) { DraftThumb(item.file) }
                }
                if (items.size in 2 until MAX_ATTACHMENTS) Box(Modifier.size(54.dp).clip(shape).background(MaterialTheme.colorScheme.surface).border(1.dp, edge, shape)
                    .clickable(enabled = !busy, onClickLabel = "Add photos or videos") { add.launch(arrayOf("image/*", "video/*")) },
                    contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_plus, size = 22, color = MaterialTheme.colorScheme.onSurface) }
            }
            PillRow {
                if (!chat.group && !chat.self && items.size == 1) SendPill("View once", media.once, !locked, mark = "1") {
                    val on = !media.once
                    if (on) parked = current.caption
                    val next = media.edited(clip.cut.takeIf { video }, on)
                    model.changeFile(chat.id, media, next, if (on) "" else parked)
                }
                if (backed) SendPill("Background", choosing, !locked, R.drawable.ic_palette, said = "Show the backgrounds") { choosing = !choosing }
                if (video) {
                    val silent = film?.sound == false
                    SendPill(if (silent) "No sound" else if (clip.mute) "Sound off" else "Sound on", clip.mute && !silent, !locked && !silent,
                        if (clip.mute || silent) R.drawable.ic_volumex else R.drawable.ic_volume2, said = "Send without sound") { clip.mute = !clip.mute; clip.sound(); commit() }
                }
                // N58: this batch's photos in HD or Standard; starts from Settings › Storage and data.
                if (!media.once && items.any { it.file.photo && it.file.mime.startsWith("image/") && it.file.kind == null }) {
                    val standard by model.photoHd.collectAsState()
                    val hd = draft.hd ?: standard
                    SendPill("HD", hd, !busy, R.drawable.ic_sparkles, said = "Send photos in HD") { model.setDraftHd(chat.id, !hd) }
                }
                if (items.size == 1 && !media.once) SendPill("Add more", false, !busy, R.drawable.ic_imageplus, said = "Add photos or videos") { add.launch(arrayOf("image/*", "video/*")) }
            }
        }
        val ok = !busy && canSend && draft.readyToUpload && (!media.once || draft.text.isBlank()) && validCaption(current.caption)
        CaptionRow(current.caption, if (media.once) "View once has no caption" else "Add a caption…", !locked && !media.once, { model.editCaption(chat.id, media, it) }) {
            LimeSend(if (items.size > 1) "Send ${items.size} attachments" else "Send", ok, busy, count = items.size) { clip.pause(); send() }
        }
    }
}

/** A line of text on its own island: what lies behind it can have any colour. */
@Composable
private fun Modifier.onBackdrop() = padding(horizontal = 16.dp).island(RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 8.dp)

/** The picture in front of every background, to choose from. */
@Composable
internal fun BackdropStrip(chosen: Backdrop, theme: AppStyle, still: Bitmap?, enabled: Boolean, choose: (Backdrop) -> Unit) {
    val ambient = remember(still) { Ambient().also { it.still(still) } }
    val offered = Backdrop.offered(theme, chosen)
    val shape = RoundedCornerShape(24.dp)
    androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp).island(shape).clip(shape), contentPadding = PaddingValues(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        items(offered.size) { i ->
            val backdrop = offered[i]
            val on = backdrop == chosen
            Column(Modifier.width(68.dp).clip(RoundedCornerShape(18.dp)).background(if (on) Look.lime2.copy(alpha = .28f) else Color.Transparent)
                .selectable(on, enabled = enabled, role = Role.RadioButton) { choose(backdrop) }.padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val small = RoundedCornerShape(11.dp)
                Box(Modifier.size(42.dp, 56.dp).clip(small).border(1.dp, edge, small), contentAlignment = Alignment.Center) {
                    BackdropPaper(backdrop, ambient, false, Modifier.fillMaxSize())
                    val ratio = if (still != null) (still.width.toFloat() / still.height).coerceIn(.5f, 2f) else .75f
                    Box(Modifier.size(minOf(30f, 36 * ratio).dp, minOf(36f, 30 / ratio).dp).clip(RoundedCornerShape(5.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                        if (still != null) Image(still.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
                Text(backdrop.label, Modifier.padding(top = 4.dp), style = webType.labelSmall.webLine(), maxLines = 1,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, color = if (on) MaterialTheme.colorScheme.onSurface else subtle)
            }
        }
    }
}

private fun commitLeaving(clip: Clip, media: Document, model: BlissModel, chat: String) {
    clip.pause()
    if (media.mime.startsWith("video/") && clip.total > 0 && clip.cut != (media.cut ?: Cut())) model.changeFile(chat, media, media.edited(clip.cut, media.once))
}

/** The first picture of a draft's photo or video. */
internal fun draftStill(context: Context, media: Document, size: Int): Bitmap? = when {
    media.mime.startsWith("image/") && media.bytes != null -> scaledPhoto(media.bytes, size)
    media.mime.startsWith("video/") && media.bytes != null -> clipFrame(media.bytes, size, media.cut?.start ?: 0)
    media.uri != null && media.mime.startsWith("image/") -> context.contentResolver.openInputStream(media.uri)?.use { scaledPhoto(readDocument(it, media.size), size) }
    media.uri != null && android.os.Build.VERSION.SDK_INT >= 29 -> context.contentResolver.loadThumbnail(media.uri, android.util.Size(size, size), null)
    else -> null
}

/** A photo or video on the way to becoming a status: the same page, plus who can see it. */
@Composable
internal fun StatusMediaSend(file: StatusDraft, cut: Cut, recut: (Cut) -> Unit, text: String, edit: (String) -> Unit, audience: Int, pick: () -> Unit,
                             busy: Boolean, stage: String, notice: String, cancel: (() -> Unit)?, typing: Boolean, top: Dp, bottom: Dp,
                             avatar: @Composable () -> Unit, canSend: Boolean, send: () -> Unit, close: () -> Unit) {
    val video = file.mime.startsWith("video/")
    val sample = LocalSample.current as? Film
    val still by produceState<Bitmap?>(sample?.frames?.firstOrNull(), file) {
        if (value == null) value = withContext(Dispatchers.IO) { runCatching { if (video) clipFrame(file.bytes, 960) else scaledPhoto(file.bytes, 1280) }.getOrNull() }
    }
    val clip = remember(file) { Clip(cut) }
    val film = if (video) rememberFilm(file.bytes, null, true) else null
    remember(clip, film?.length) { if (clip.total == 0L && film != null && film.length > 0) clip.known(film.length) }
    val ambient = remember { Ambient() }
    remember(file, still) { ambient.still(still) }
    MediaSendPage("My status", mediaDetail(video, 0, 1) + " · 24 hours", top, bottom, !busy, close, avatar, {},
        { key(file) { if (video) VideoStage(clip, file.bytes, null, still, !busy, ambient) else PhotoStage(still, "Status photo") } }, Backdrop.Glow, ambient, clip.playing) {
        if (notice.isNotEmpty()) Text(notice, Modifier.align(Alignment.CenterHorizontally).onBackdrop(), color = MaterialTheme.colorScheme.error, style = webType.bodySmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (busy) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).island(RoundedCornerShape(22.dp)).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 12.dp)) {
            Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stage, Modifier.weight(1f), style = webType.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                if (cancel != null) TextButton(cancel) { Text("Cancel") }
            }
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(end = 8.dp), color = Look.lime2, trackColor = MaterialTheme.colorScheme.surfaceContainerHigh)
        }
        else if (!typing) {
            if (video && !clip.failed) TrimStrip(clip, film, file.bytes.size.toLong(), true) { recut(clip.cut) }
            PillRow {
                SendPill(if (audience == 0) "Choose who can see it" else "$audience " + if (audience == 1) "contact" else "contacts", audience > 0, true, R.drawable.ic_users,
                    said = "Who can see it", click = pick)
                if (video) {
                    val silent = film?.sound == false
                    SendPill(if (silent) "No sound" else if (clip.mute) "Sound off" else "Sound on", clip.mute && !silent, !silent,
                        if (clip.mute || silent) R.drawable.ic_volumex else R.drawable.ic_volume2, said = "Share without sound") { clip.mute = !clip.mute; clip.sound(); recut(clip.cut) }
                }
            }
        }
        CaptionRow(text, "Add a caption…", !busy, edit) {
            // With nobody chosen yet, sending asks who can see it.
            LimeSend("Share status", !busy && (canSend || audience == 0), busy) { clip.pause(); if (canSend) send() else pick() }
        }
    }
}
