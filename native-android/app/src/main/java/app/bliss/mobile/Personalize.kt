package app.bliss.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bliss.prototype.design.BlissTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayOutputStream
import java.text.DateFormat
import java.util.Date

data class RecentCall(val id: String, val chat: String, val name: String, val video: Boolean,
                      val started: Long, val outcome: String, val outgoing: Boolean)
data class GifChoice(val id: String, val title: String, val preview: String)

@Composable
internal fun CallsScreen(s: Screen, model: BlissModel) {
    var missed by remember { mutableStateOf(false) }
    BackHandler { model.navigate(Page.Chats) }
    PanelTitle("Calls", { model.navigate(Page.Chats) }, !s.busy) {
        Tool(R.drawable.ic_refreshcw, "Refresh", !s.busy, 16, click = model::calls)
    }
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!missed, { missed = false }, label = { Text("All") })
        FilterChip(missed, { missed = true }, label = { Text("Missed") })
    }
    val rows = s.calls.filter { !missed || it.outcome == "missed" && !it.outgoing }
    if (rows.isEmpty()) Text(if (missed) "No missed calls" else "No recent calls", Modifier.padding(24.dp))
    LazyColumn {
        items(rows, key = { it.id }) { call ->
            val chat = s.chats.find { it.id == call.chat }
            val incoming = !call.outgoing
            val label = when {
                call.outcome == "missed" && call.outgoing -> "No answer"
                else -> call.outcome.replaceFirstChar { it.uppercase() }
            }
            Row(Modifier.fillMaxWidth().clickable(enabled = chat != null && !s.busy) { chat?.let(model::open) }
                .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(model, call.name, chat?.avatar.orEmpty(), 44)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(call.name, color = if (incoming && call.outcome == "missed") MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
                    Text((if (incoming) "↙ " else "↗ ") + label + if (call.video) " · Video" else " · Voice",
                        style = MaterialTheme.typography.bodyMedium)
                    Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(call.started * 1000)),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (chat != null && !chat.blocked && !chat.group && !chat.self && call.outcome != "ringing")
                    Tool(R.drawable.ic_phone, "Call", !s.busy, 16) { model.requestCall(chat) }
            }
        }
    }
}

private val tones = listOf("Emerald", "Blue", "Violet", "Rose", "Amber", "Slate")
private val papers = listOf("Plain", "Dots", "Orbit", "Weave")

@Composable
internal fun bubble(tone: Int): BlissTokens.BubblePalette {
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    return if (dark) with(BlissTokens.DarkBubbles) { listOf(Emerald, Blue, Violet, Rose, Amber, Slate)[tone] }
        else with(BlissTokens.LightBubbles) { listOf(Emerald, Blue, Violet, Rose, Amber, Slate)[tone] }
}

@Composable
internal fun Paper(style: Int, tint: Color) {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(tint.copy(alpha = .045f))
        if (style == 0) return@Canvas
        val step = if (style == 1) 22.dp.toPx() else 58.dp.toPx()
        val ink = tint.copy(alpha = .105f)
        for (i in 0..(size.width / step).toInt() + 1) for (j in 0..(size.height / step).toInt() + 1) {
            val point = Offset((i - .5f * (j % 2)) * step, j * step)
            when (style) {
                1 -> drawCircle(ink, 1.35.dp.toPx(), point)
                2 -> {
                    drawCircle(ink, step * .27f, point, style = Stroke(1.dp.toPx()))
                    drawCircle(ink, 3.dp.toPx(), point + Offset(step * .27f, 0f))
                }
                3 -> {
                    val delta = Offset(step * .22f, step * (if ((i + j) % 2 == 0) .22f else -.22f))
                    drawLine(ink, point - delta, point + delta, 3.dp.toPx())
                }
            }
        }
    }
}

@Composable
internal fun StyleDialog(initial: Int, close: () -> Unit, save: (Int) -> Unit) {
    var tone by remember { mutableIntStateOf(initial % 6) }
    var style by remember { mutableIntStateOf(initial / 6) }
    val palette = bubble(tone)
    AlertDialog(onDismissRequest = close, title = { Text("Chat appearance") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.fillMaxWidth().height(126.dp).background(MaterialTheme.colorScheme.surface)) {
                    Paper(style, Color(palette.wave))
                    Text("How does this look?", Modifier.align(Alignment.TopStart).padding(10.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp)).padding(10.dp))
                    Text("Just right", Modifier.align(Alignment.BottomEnd).padding(10.dp)
                        .background(Color(palette.bg), RoundedCornerShape(14.dp)).padding(10.dp), color = Color(palette.fg))
                }
                Text("Bubble color · " + tones[tone])
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tones.forEachIndexed { i, name ->
                        val choice = bubble(i)
                        Box(Modifier.size(40.dp).background(Color(choice.bg), CircleShape)
                            .clickable(onClickLabel = name) { tone = i }, contentAlignment = Alignment.Center) {
                            if (i == tone) Text("✓", color = Color(choice.fg))
                        }
                    }
                }
                Text("Wallpaper on this phone")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    papers.forEachIndexed { i, name -> FilterChip(style == i, { style = i }, label = { Text(name) }) }
                }
            }
        }, confirmButton = { Button({ save(style * 6 + tone) }) { Text("Apply") } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

private val symbols = "😀 😁 😂 🤣 😅 😇 😉 😍 🥰 😘 😎 🥳 🤩 🤔 🙃 😭 🥺 😴 😤 😮 🙈 ❤️ 💜 💔 🎉 🔥 ✨ 💯 👍 👎 👏 🙌 🤝 🙏 🤗 👀 🌈 🌙 ☀️ 🌸 🌻 🐈 🐶 🍕 ☕ 🎂 ⚽ 🚀".split(" ")

internal fun emojiSticker(symbol: String): ByteArray {
    require(symbol in symbols)
    val image = Bitmap.createBitmap(384, 384, Bitmap.Config.ARGB_8888)
    val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 280f; textAlign = Paint.Align.CENTER }
    android.graphics.Canvas(image).drawText(symbol, 192f, 192f - (brush.ascent() + brush.descent()) / 2, brush)
    return ByteArrayOutputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)); it.toByteArray() }
}

internal fun scaledPhoto(bytes: ByteArray, dimension: Int): Bitmap {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    require(opts.outWidth > 0 && opts.outHeight > 0)
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > dimension) opts.inSampleSize *= 2
    opts.inJustDecodeBounds = false
    return checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts))
}

@Composable
private fun LibraryTile(key: String, label: String, fetch: () -> ByteArray, choose: () -> Unit) {
    var bitmap by remember(key) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(key) {
        bitmap = withContext(Dispatchers.IO) { runCatching { scaledPhoto(fetch(), 180) }.getOrNull() }
    }
    Box(Modifier.aspectRatio(1f).clickable(onClickLabel = label, onClick = choose), contentAlignment = Alignment.Center) {
        val value = bitmap
        if (value != null) Image(value.asImageBitmap(), label, Modifier.fillMaxSize().padding(3.dp))
        else Text(label, maxLines = 2, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun ExpressionPicker(chat: Chat, draft: Draft, model: BlissModel, close: () -> Unit) {
    val api = remember { runCatching { model.callApi() }.getOrNull() }
    if (api == null) { LaunchedEffect(Unit) { close() }; return }
    var tab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(emptyList<String>()) }
    var gifs by remember { mutableStateOf(emptyList<GifChoice>()) }
    var notice by remember { mutableStateOf("") }
    LaunchedEffect(tab, submitted) {
        notice = ""
        if (tab == 1) saved = withContext(Dispatchers.IO) { runCatching { api.stickers() }.getOrDefault(emptyList()) }
        if (tab == 2 && submitted != null) {
            notice = "Searching…"
            gifs = emptyList()
            try {
                gifs = withContext(Dispatchers.IO) { api.gifs(submitted.orEmpty()) }
                notice = if (gifs.isEmpty()) "No results" else ""
            } catch (e: MessagingError) { notice = e.detail }
            catch (e: ApiFailure) { notice = if (e.status == 404) "GIFs are disabled on this server." else "GIFs unavailable." }
            catch (_: java.io.IOException) { notice = "Could not reach the GIF provider." }
        }
    }
    AlertDialog(onDismissRequest = close, title = {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Emoji", "Stickers", "GIFs").forEachIndexed { i, name ->
                FilterChip(tab == i, { tab = i }, label = { Text(name) })
            }
        }
    }, text = {
        Column {
            if (tab == 2) {
                Text("Your search goes to the server and its GIF provider.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Search GIFs") })
                TextButton({ submitted = query.trim() }) { Text(if (query.isBlank()) "Trending" else "Search") }
                if (notice.isNotEmpty()) Text(notice)
            }
            LazyVerticalGrid(GridCells.Adaptive(if (tab == 0) 46.dp else 76.dp), Modifier.heightIn(max = 320.dp)) {
                if (tab == 1) items(saved) { id ->
                    LibraryTile(id, "Sticker", { api.libraryFile(id, false) }) {
                        close(); model.attachLibrary(chat, "sticker", id)
                    }
                }
                if (tab == 2) items(gifs) { gif ->
                    LibraryTile(gif.id, gif.title.ifBlank { "GIF" }, { api.gifPreview(gif.preview) }) {
                        close(); model.attachLibrary(chat, "gif", gif.id)
                    }
                } else items(symbols) { symbol ->
                    Box(Modifier.aspectRatio(1f).clickable {
                        close()
                        if (tab == 0) model.editDraft(draft.text + symbol, draft.reply)
                        else model.attachLibrary(chat, "sticker", symbol, true)
                    }, contentAlignment = Alignment.Center) {
                        Text(symbol, fontSize = if (tab == 0) 25.sp else 43.sp)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(close) { Text("Close") } })
}

internal class ChatThumbnails : android.util.LruCache<String, Bitmap>(6 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}

private val previewSlots = Semaphore(2)

internal fun Entry.autoPreview(enabled: Boolean): Boolean {
    val file = media ?: return false
    return category == "Photos" && file.size <= 512 * 1024 && (file.kind == "sticker" || enabled)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun mediaThumbnail(model: BlissModel, chat: Chat, entry: Entry, cache: ChatThumbnails,
                            automatic: Boolean, timestamp: String, interactive: Boolean,
                            open: () -> Unit, select: () -> Unit): Boolean {
    val file = entry.media ?: return false
    if (entry.category !in listOf("Photos", "Videos") || file.video && android.os.Build.VERSION.SDK_INT < 27)
        return false
    val sticker = file.kind == "sticker"
    var requested by remember(chat.id, entry.id, automatic) { mutableStateOf(entry.autoPreview(automatic)) }
    var image by remember(cache, entry.id) { mutableStateOf(cache.get(entry.id)) }
    var failed by remember(chat.id, entry.id) { mutableStateOf(false) }
    var attempt by remember(chat.id, entry.id) { mutableIntStateOf(0) }
    if (image == null && !requested) {
        TextButton({ requested = true }, enabled = interactive) { Text("Load thumbnail") }
        return false
    }
    val control = remember(chat.id, entry.id) { TransferControl() }
    val ticket by control.active.collectAsState()
    DisposableEffect(control) { onDispose { control.active.value?.cancel() } }
    LaunchedEffect(cache, entry.id, attempt) {
        failed = false
        if (image != null) return@LaunchedEffect
        image = previewSlots.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    val plain = model.callApi().also { it.control = control }.download(chat, entry.id, file)
                    try {
                        if (file.image) scaledPhoto(plain, 384)
                        else if (android.os.Build.VERSION.SDK_INT < 27) null
                        else {
                            val retriever = android.media.MediaMetadataRetriever()
                            try {
                                retriever.setDataSource(MemorySource(plain))
                                retriever.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 384, 384)
                            } finally { retriever.release() }
                        }
                    } finally { plain.fill(0) }
                }.getOrNull()
            }
        }
        image?.let { cache.put(entry.id, it) }
        failed = image == null
    }
    val bitmap = image
    if (bitmap == null) {
        if (failed) TextButton({ attempt++ }) { Text("Retry thumbnail") }
        else Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(24.dp))
            ticket?.let { active -> TextButton({ active.cancel(); requested = false }) { Text("Cancel") } }
        }
        return false
    }
    val width = if (sticker) 132.dp else 220.dp
    val gesture = if (interactive) Modifier.combinedClickable(
        onClickLabel = if (file.video) "Play video" else "View photo", onClick = open,
        onLongClickLabel = "Select message", onLongClick = select
    ) else Modifier
    Box(Modifier.width(width).aspectRatio((bitmap.width.toFloat() / bitmap.height).coerceIn(.8f, 1.8f))
        .then(gesture)) {
        Image(bitmap.asImageBitmap(), if (sticker) "Sticker" else "Preview", Modifier.fillMaxSize(),
            contentScale = if (sticker) androidx.compose.ui.layout.ContentScale.Fit else androidx.compose.ui.layout.ContentScale.Crop)
        if (file.video) Text("▶", Modifier.align(Alignment.Center)
            .background(Color.Black.copy(alpha = .6f), CircleShape).padding(14.dp), color = Color.White)
        if (timestamp.isNotEmpty()) Text(timestamp, Modifier.align(Alignment.BottomEnd)
            .padding(4.dp).background(Color.Black.copy(alpha = .64f), CircleShape)
            .padding(horizontal = 7.dp, vertical = 2.dp), color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
    return true
}
