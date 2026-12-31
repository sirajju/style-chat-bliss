package app.bliss.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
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

/** A call event as the server stores it ("video call · missed"), parsed for display. */
internal data class CallEvent(val video: Boolean, val outcome: String)

internal fun callEvent(text: String): CallEvent? =
    Regex("^(audio|video) call · (\\w+)$").find(text.trim())?.let { CallEvent(it.groupValues[1] == "video", it.groupValues[2]) }

/**
 * WhatsApp's wording for a call event. [own] is whether you placed the call; null when unknown (chat list
 * previews), which keeps the wording neutral rather than guessing who missed it.
 */
internal fun callSummary(text: String, own: Boolean?): String? {
    val call = callEvent(text) ?: return null
    val kind = if (call.video) "video call" else "voice call"
    val Kind = kind.replaceFirstChar { it.uppercase() }
    return when (call.outcome) {
        "missed" -> when (own) { true -> "$Kind · No answer"; false -> "Missed $kind"; null -> "$Kind · Missed" }
        "declined" -> when (own) { true -> "$Kind · Declined"; false -> "Declined $kind"; null -> "$Kind · Declined" }
        "answered" -> when (own) { true -> "Outgoing $kind"; false -> "Incoming $kind"; null -> Kind }
        "ringing" -> if (own == true) "$Kind · Calling…" else "Incoming $kind"
        else -> Kind
    }
}

internal fun RecentCall.displayOutcome() = if (outgoing && outcome == "missed") "unanswered" else outcome

@Composable
internal fun CallsScreen(s: Screen, model: BlissModel, inline: Boolean = false) {
    var missed by remember { mutableStateOf(false) }
    fun close() { if (!s.busy) model.navigate(Page.Chats) }
    // As a tab, Back is handled by the home screen: this page stays composed while another tab shows.
    PanelOrPage(inline, 12, 16, ::close) {
        // Cached calls for instant display while sliding in; refreshed into s.calls on settle.
        val cached = remember { model.cachedCalls() }
        LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 104.dp)) {
            item {
                if (inline) Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(false to "All", true to "Missed").forEach { (id, label) -> Pill(label, missed == id) { missed = id } }
                } else Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (missed) "Missed calls" else "Call history", Modifier.weight(1f), style = webType.titleLarge)
                    Box {
                        var showMenu by remember { mutableStateOf(false) }
                        Tool(R.drawable.ic_ellipsisvertical, "Call history options", !s.busy, 16, 32) { showMenu = true }
                        DropdownMenu(showMenu, { showMenu = false }) {
                            DropdownMenuItem({ Text(if (missed) "All calls" else "Missed") },
                                { showMenu = false; missed = !missed })
                            DropdownMenuItem({ Text("Refresh") }, { showMenu = false; model.calls() }, enabled = !s.busy)
                        }
                    }
                    Tool(R.drawable.ic_x, "Close", !s.busy, 16, 32, click = ::close)
                }
            }
            // Show cached calls instantly (so sliding here is never empty); s.calls replaces them on refresh.
            val rows = (if (s.calls.isEmpty()) cached else s.calls).filter { !missed || it.outcome == "missed" && !it.outgoing }
            if (rows.isEmpty()) item {
                EmptyState(R.drawable.ic_phone, if (missed) "No missed calls" else "No recent calls", modifier = Modifier.padding(top = 48.dp))
            }
            items(rows, key = { it.id }) { call ->
                // WhatsApp's call log row: photo, name (red for a call you missed), an arrow for the direction, then the time.
                val chat = s.chats.find { it.id == call.chat }
                val missedIn = !call.outgoing && call.outcome in setOf("missed", "declined")
                val failed = call.outcome in setOf("missed", "declined")
                Row(Modifier.animateItem().fillMaxWidth().clickable(enabled = chat != null && !s.busy) { chat?.let(model::open) }
                    .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Avatar(model, call.name, chat?.avatar.orEmpty(), 48)
                    Column(Modifier.weight(1f)) {
                        Text(call.name.replace(Regex("\\s+"), " "), style = webType.bodyLarge.webLine(), maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            color = if (missedIn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                        Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Glyph(if (call.outgoing) R.drawable.ic_arrowupright else R.drawable.ic_arrowdownleft, size = 16,
                                color = if (failed) MaterialTheme.colorScheme.error else Look.lime2)
                            Text(callTime(call.started), Modifier.padding(start = 6.dp), style = webType.bodyMedium.webLine(), color = subtle)
                        }
                    }
                    if (chat != null && !chat.blocked && !chat.group && !chat.self && call.outcome != "ringing")
                        Tool(if (call.video) R.drawable.ic_video else R.drawable.ic_phone,
                            (if (call.video) "Video call " else "Voice call ") + call.name, !s.busy, 22, 48,
                            color = MaterialTheme.colorScheme.onSurface) {
                            model.requestCall(chat, call.video)
                        }
                }
            }
        }
    }
}

private val tones = listOf("Emerald", "Blue", "Violet", "Rose", "Amber", "Slate")
// Preserve stored IDs 0–4. The web solids and gradients follow in palette order.
private val solids = listOf(0xffe9e4dc, 0xffd7e9e4, 0xffdbe6f4, 0xffe8e0f3, 0xfff4dfe4, 0xfff6e7cf,
    0xffcfd8dc, 0xff1f2c33, 0xff0f3d3e, 0xff1b2a4a, 0xff3b1f3f, 0xff2b2b2b)
private val gradients = listOf(
    listOf(0xffa8edea, 0xfffed6e3), listOf(0xffd4fc79, 0xff96e6a1), listOf(0xff84fab0, 0xff8fd3f4),
    listOf(0xfffbc2eb, 0xffa6c1ee), listOf(0xfffddb92, 0xffd1fdff), listOf(0xff0f2027, 0xff203a43, 0xff2c5364),
    listOf(0xff232526, 0xff414345), listOf(0xff42275a, 0xff734b6d))
private val papers = listOf("None", "Dots", "Orbit", "Weave", "Doodle") +
    solids.map { "Colour #" + it.toString(16).takeLast(6) } + gradients.indices.map { "Gradient " + (it + 1) }
internal val maxDesign = papers.size * tones.size - 1

@Composable
internal fun bubble(tone: Int): BlissTokens.BubblePalette {
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    // Redesign: light uses one pale-lime outgoing bubble (tone personalization returns in a later pass).
    if (!dark) return Look.redesignBubble
    return with(BlissTokens.DarkBubbles) { listOf(Emerald, Blue, Violet, Rose, Amber, Slate)[tone] }
}

@Composable
internal fun Paper(style: Int, tint: Color, dim: Int = 30) {
    val dark = night
    if (style >= 5) {
        val solid = solids.getOrNull(style - 5)
        val colors = gradients.getOrNull(style - 5 - solids.size)?.map { Color(it) }
        Canvas(Modifier.fillMaxSize()) {
            if (solid != null) drawRect(Color(solid))
            if (colors != null) {
                // CSS 160 degrees, with the endpoints projected from the rectangle corners.
                val direction = Offset(.34202015f, .9396926f)
                val extent = direction * (center.x * direction.x + center.y * direction.y)
                drawRect(Brush.linearGradient(colors, center - extent, center + extent))
            }
            if (dark) drawRect(Color.Black.copy(alpha = dim / 100f))
        }
        return
    }
    if (style == 4) {
        val tile = androidx.compose.ui.res.painterResource(R.drawable.chat_doodle)
        // Same tile and colours as the web: neutral ink on warm beige (light) or deep blue-grey (dark).
        val shade = androidx.compose.ui.graphics.ColorFilter.tint(Color(if (dark) 0xffffffff else 0xff54402c))
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            drawRect(Color(if (dark) 0xff0b141a else 0xffefeae2))
            val step = 360.dp.toPx()
            for (x in 0..(size.width / step).toInt()) for (y in 0..(size.height / step).toInt()) {
                translate(x * step, y * step) {
                    with(tile) { draw(androidx.compose.ui.geometry.Size(step, step), if (dark) .075f else .09f, shade) }
                }
            }
            if (dark) drawRect(Color.Black.copy(alpha = dim / 100f))
        }
        return
    }
    Canvas(Modifier.fillMaxSize().clipToBounds()) {
        if (style == 0) return@Canvas
        drawRect(tint.copy(alpha = .045f))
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
internal fun StyleDialog(initial: Int, initialDim: Int, close: () -> Unit, save: (Int, Int) -> Unit) {
    var tone by remember { mutableIntStateOf(initial % 6) }
    var style by remember { mutableIntStateOf(initial / 6) }
    var dim by remember { mutableIntStateOf(initialDim) }
    val palette = bubble(tone)
    val rounded = RoundedCornerShape(12.dp)
    AlertDialog(onDismissRequest = close, title = { Text("Wallpaper", style = webType.titleLarge) },
        shape = RoundedCornerShape(16.dp), containerColor = webCard, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).background(selectedBg, CircleShape), contentAlignment = Alignment.Center) {
                        Text("B", color = selectedInk)
                    }
                    Text("Live preview", Modifier.weight(1f).padding(start = 10.dp), style = webType.titleSmall)
                    Text("Chat", style = webType.bodySmall, color = subtle)
                }
                Box(Modifier.fillMaxWidth().height(128.dp).clip(rounded).background(MaterialTheme.colorScheme.background)) {
                    Paper(style, Color(palette.wave), dim)
                    Text("How does this look?", Modifier.align(Alignment.TopStart).padding(12.dp)
                        .background(webCard, RoundedCornerShape(16.dp,16.dp,16.dp,6.dp)).padding(12.dp,8.dp))
                    Text("Love it! ✨", Modifier.align(Alignment.BottomEnd).padding(12.dp)
                        .background(Color(palette.bg), RoundedCornerShape(16.dp,16.dp,6.dp,16.dp)).padding(12.dp,8.dp),
                        color = Color(palette.fg))
                }
                TextButton({ style = 4; dim = 30 }) { Text("Use default wallpaper") }
                val order = listOf(4, 0) + (5..papers.lastIndex) + (1..3)
                order.chunked(5).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { i ->
                            Box(Modifier.weight(1f).aspectRatio(4f/3f).clip(rounded)
                                .border(if (style == i) 2.dp else 1.dp, if (style == i) teal else edge, rounded)
                                .clickable(onClickLabel = papers[i]) { style = i }, contentAlignment = Alignment.Center) {
                                Paper(i, Color(palette.wave), 0)
                                if (i == 0) Text("None", style = webText(11,16))
                                if (style == i && i != 0) Box(Modifier.background(webCard, CircleShape).padding(2.dp)) {
                                    Glyph(R.drawable.ic_check, size = 14, color = teal)
                                }
                            }
                        }
                    }
                }
                if (style >= 4) {
                    Text("Dim in dark mode · $dim%", style = webType.bodyMedium)
                    Slider(dim.toFloat(), { dim = it.toInt() }, valueRange = 0f..80f, steps = 15)
                }
                HorizontalDivider()
                Text("Bubble colour", style = webType.titleSmall)
                Text("Saved for this chat on this device.", style = webType.bodySmall, color = subtle)
                tones.indices.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { i ->
                            val choice = bubble(i)
                            Column(Modifier.weight(1f).border(1.dp, if (tone == i) teal else edge, rounded)
                                .clickable { tone = i }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(40.dp,32.dp).background(Color(choice.bg), RoundedCornerShape(12.dp,12.dp,2.dp,12.dp)),
                                    contentAlignment = Alignment.Center) {
                                    if (i == tone) Glyph(R.drawable.ic_check, size = 16, color = Color(choice.fg))
                                    else Box(Modifier.size(20.dp,6.dp).background(Color(choice.fg).copy(alpha = .3f), CircleShape))
                                }
                                Text(tones[i], style = webType.bodySmall)
                            }
                        }
                    }
                }
            }
        }, confirmButton = { Button({ save(style * 6 + tone, dim) }) { Text("Apply") } },
        dismissButton = { TextButton(close) { Text("Cancel") } })
}

internal val stickerSymbols = "😀 😁 😂 🤣 😅 😇 😉 😍 🥰 😘 😎 🥳 🤩 🤔 🙃 😭 🥺 😴 😤 😮 🙈 ❤️ 💜 💔 🎉 🔥 ✨ 💯 👍 👎 👏 🙌 🤝 🙏 🤗 👀 🌈 🌙 ☀️ 🌸 🌻 🐈 🐶 🍕 ☕ 🎂 ⚽ 🚀".split(" ")

internal fun emojiSticker(symbol: String): ByteArray {
    require(symbol in stickerSymbols)
    val image = Bitmap.createBitmap(384, 384, Bitmap.Config.ARGB_8888)
    val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 280f; textAlign = Paint.Align.CENTER }
    android.graphics.Canvas(image).drawText(symbol, 192f, 192f - (brush.ascent() + brush.descent()) / 2, brush)
    return ByteArrayOutputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)); it.toByteArray() }
}

/** Pixels across a photo bubble (220 dp) on this screen. */
internal val bubblePixels: Int get() = (220 * android.content.res.Resources.getSystem().displayMetrics.density).toInt().coerceIn(320, 900)

/**
 * A chat photo as its bubble shows it: the centre at 1.2:1, decoded just large enough to fill 220 dp on this
 * screen. Decoding the whole photo at a fixed small size left tall screenshots blocky once stretched to the bubble.
 */
internal fun bubblePhoto(bytes: ByteArray, ratio: Float = 1.2f): Bitmap {
    val width = bubblePixels
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val w = bounds.outWidth
    val h = bounds.outHeight
    require(w > 0 && h > 0)
    val (cw, ch) = if (w.toFloat() / h > ratio) (h * ratio).toInt() to h else w to (w / ratio).toInt()
    val region = android.graphics.Rect((w - cw) / 2, (h - ch) / 2, (w - cw) / 2 + cw, (h - ch) / 2 + ch)
    val opts = BitmapFactory.Options().apply { inSampleSize = 1 }
    while (cw / (opts.inSampleSize * 2) >= width) opts.inSampleSize *= 2
    val cropped = runCatching {
        @Suppress("DEPRECATION")
        val decoder = android.graphics.BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        try { decoder?.decodeRegion(region, opts) } finally { decoder?.recycle() }
    }.getOrNull() ?: return scaledPhoto(bytes, maxOf(width, (width * maxOf(w, h).toFloat() / minOf(w, h)).toInt()))
    if (cropped.width <= width) return cropped
    return Bitmap.createScaledBitmap(cropped, width, (width / ratio).toInt(), true).also { if (it !== cropped) cropped.recycle() }
}

internal fun scaledPhoto(bytes: ByteArray, dimension: Int): Bitmap {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    require(opts.outWidth > 0 && opts.outHeight > 0)
    while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > dimension) opts.inSampleSize *= 2
    opts.inJustDecodeBounds = false
    return checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)).let { if (opts.outMimeType == "image/jpeg") it.upright(bytes) else it }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun LibraryTile(key: String, label: String, fetch: () -> ByteArray, hold: (() -> Unit)? = null, choose: (() -> Unit)?) {
    var bitmap by remember(key) { mutableStateOf<Bitmap?>(null) }
    var moving by remember(key) { mutableStateOf<android.graphics.drawable.Drawable?>(null) }
    LaunchedEffect(key) {
        withContext(Dispatchers.IO) {
            val bytes = runCatching { fetch() }.getOrNull() ?: return@withContext
            // Animated WebP stickers play (Android 9+); everything else is a small still.
            moving = animatedStickerDrawable(bytes, 180)
            if (moving == null) bitmap = runCatching { scaledPhoto(bytes, 180) }.getOrNull()
        }
    }
    Box(Modifier.aspectRatio(1f).then(when {
        choose == null -> Modifier
        hold == null -> Modifier.clickable(onClickLabel = label, onClick = choose)
        else -> Modifier.combinedClickable(onClickLabel = label, onLongClickLabel = "Remove", onLongClick = hold, onClick = choose)
    }), contentAlignment = Alignment.Center) {
        val value = bitmap
        val animation = moving
        if (animation != null) AnimatedStickerView(animation, label, Modifier.fillMaxSize().padding(3.dp))
        else if (value != null) Image(value.asImageBitmap(), label, Modifier.fillMaxSize().padding(3.dp))
        else Box(Modifier.fillMaxSize().padding(6.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .semantics { contentDescription = label })
    }
}

@Composable
internal fun ExpressionPicker(chat: Chat, draft: Draft, model: BlissModel, initialTab: Int, close: () -> Unit) {
    val api = remember { runCatching { model.callApi() }.getOrNull() }
    if (api == null) { LaunchedEffect(Unit) { close() }; return }
    var tab by remember { mutableIntStateOf(initialTab) }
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
        PickerTabs(listOf("Emoji", "Stickers", "GIFs"), tab) { tab = it }
    }, text = {
        Column {
            if (tab == 2) {
                Text("Your search goes to the server and its GIF provider.", style = MaterialTheme.typography.bodySmall)
                WebInput(query, "Search GIFs", Modifier.fillMaxWidth(), icon = R.drawable.ic_search, search = { submitted = query.trim() }) { query = it }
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
                } else items(stickerSymbols) { symbol ->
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

internal class ChatThumbnails : android.util.LruCache<String, Bitmap>(16 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
}

internal val previewSlots = Semaphore(2)

/** Remembers whether a sticker message is animated: its bytes go to the small GIF cache, still ones to a set. */
private fun noteSticker(model: BlissModel, id: String, plain: ByteArray) {
    if (android.os.Build.VERSION.SDK_INT < 28) return
    if (animatedWebpSize(plain) != null) model.gifCache.put("sticker:$id", plain.copyOf()) else model.stillStickers += id
}

internal fun Entry.autoPreview(enabled: Boolean): Boolean {
    val file = media ?: return false
    // Stickers, GIFs and your own photos always show, like WhatsApp; others follow the auto-download setting.
    return category in listOf("Photos", "Videos") && (file.kind == "sticker" || file.kind == "gif" || own || enabled)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun mediaThumbnail(model: BlissModel, chat: Chat, entry: Entry, cache: ChatThumbnails,
                            automatic: Boolean, timestamp: String, interactive: Boolean,
                            open: () -> Unit, select: () -> Unit,
                            /** Fills its box (a square in a grid) instead of taking a bubble's size. */
                            tile: Boolean = false): Boolean {
    val file = entry.media ?: return false
    if (entry.category !in listOf("Photos", "Videos") || file.video && android.os.Build.VERSION.SDK_INT < 27)
        return false
    val sticker = file.kind == "sticker"
    var requested by remember(chat.id, entry.id, automatic) { mutableStateOf(entry.autoPreview(automatic)) }
    var image by remember(cache, entry.id) { mutableStateOf(cache.get(entry.id) ?: model.sentThumbs[entry.id]?.also { cache.put(entry.id, it) }) }
    var failed by remember(chat.id, entry.id) { mutableStateOf(false) }
    var attempt by remember(chat.id, entry.id) { mutableIntStateOf(0) }
    if (image == null && !requested && tile) {
        TileNote(R.drawable.ic_download, if (file.video) "Load video preview" else "Load photo", interactive) { requested = true }
        return false
    }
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
                    val plain = model.mediaBytes(model.callApi().also { it.control = control }, chat, entry)
                    try {
                        if (sticker) noteSticker(model, entry.id, plain)
                        if (file.image) (if (file.kind != null) scaledPhoto(plain, 384) else bubblePhoto(plain))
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
    // GIFs play on their own while visible, like WhatsApp: decrypt once the still frame is in.
    val gif = file.kind == "gif" && file.video
    var loop by remember(chat.id, entry.id) { mutableStateOf(if (gif) model.gifCache.get(entry.id) else null) }
    var loopFailed by remember(chat.id, entry.id) { mutableStateOf(false) }
    if (gif && bitmap != null) LaunchedEffect(chat.id, entry.id) {
        if (loop != null) return@LaunchedEffect
        loop = previewSlots.withPermit {
            withContext(Dispatchers.IO) {
                runCatching { model.mediaBytes(model.callApi(), chat, entry) }.getOrNull()
            }
        }?.also { model.gifCache.put(entry.id, it) }
        loopFailed = loop == null
    }
    // Animated WebP stickers play on Android 9+ (the still frame stays on older phones).
    var moving by remember(chat.id, entry.id) { mutableStateOf<android.graphics.drawable.Drawable?>(null) }
    if (sticker && bitmap != null && android.os.Build.VERSION.SDK_INT >= 28) LaunchedEffect(chat.id, entry.id) {
        if (moving != null || entry.id in model.stillStickers) return@LaunchedEffect
        val key = "sticker:${entry.id}"
        moving = withContext(Dispatchers.IO) {
            if (model.gifCache.get(key) == null) {
                previewSlots.withPermit { runCatching { model.mediaBytes(model.callApi(), chat, entry) }.getOrNull() }
                    ?.let { plain -> try { noteSticker(model, entry.id, plain) } finally { plain.fill(0) } }
            }
            model.gifCache.get(key)?.let { animatedStickerDrawable(it, 384) }
        }
    }
    val width = if (sticker) 132.dp else 220.dp
    val ratio = when {
        sticker -> 1f
        gif && bitmap != null && bitmap.height > 0 -> (bitmap.width.toFloat() / bitmap.height).coerceIn(.6f, 1.8f)
        else -> 1.2f
    }
    val frame = if (tile) Modifier.fillMaxSize() else Modifier.width(width).aspectRatio(ratio)
    if (bitmap == null && tile) {
        if (failed) TileNote(R.drawable.ic_refreshcw, "Try again", interactive) { attempt++ }
        else TileNote(null, "Loading", false) {}
        return !failed
    }
    if (bitmap == null) {
        if (failed) TextButton({ attempt++ }) { Text("Retry thumbnail") }
        else Row(frame.clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = .06f)), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center) {
            CircularProgressIndicator(Modifier.size(28.dp), color = emerald, strokeWidth = 2.5.dp)
            ticket?.let { active -> TextButton({ active.cancel(); requested = false }) { Text("Cancel") } }
        }
        return !failed
    }
    val gesture = if (interactive) Modifier.combinedClickable(
        onClickLabel = if (gif) "Open GIF" else if (file.video) "Play video" else "View photo", onClick = open,
        onLongClickLabel = "Select message", onLongClick = select
    ) else Modifier
    Box(frame.then(gesture)) {
        val animation = moving
        if (animation != null) AnimatedStickerView(animation, "Sticker", Modifier.fillMaxSize())
        else Image(bitmap.asImageBitmap(), if (sticker) "Sticker" else "Preview", Modifier.fillMaxSize(),
            contentScale = if (sticker) androidx.compose.ui.layout.ContentScale.Fit else androidx.compose.ui.layout.ContentScale.Crop)
        loop?.let { GifLoop(it, Modifier.fillMaxSize()) }
        // Loading the animation: a spinner over the still frame; "GIF" only if it couldn't be loaded.
        if (gif && loop == null) Box(Modifier.align(Alignment.Center).size(44.dp).background(Color.Black.copy(alpha = .5f), CircleShape),
            contentAlignment = Alignment.Center) {
            if (loopFailed) Text("GIF", color = Color.White, style = MaterialTheme.typography.labelLarge)
            else CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
        }
        if (file.video && !gif) Box(Modifier.align(Alignment.Center).size(if (tile) 36.dp else 52.dp)
            .background(Color.Black.copy(alpha = .55f), CircleShape), contentAlignment = Alignment.Center) {
            Glyph(R.drawable.ic_play, size = if (tile) 16 else 22, color = Color.White)
        }
        // Read ticks turn blue on the photo too; sent and delivered stay white.
        val stamp = if (entry.status == "read" && timestamp.endsWith("✓✓")) androidx.compose.ui.text.buildAnnotatedString {
            append(timestamp.dropLast(2))
            pushStyle(androidx.compose.ui.text.SpanStyle(color = Color(0xFF53BDEB))); append("✓✓"); pop()
        } else androidx.compose.ui.text.AnnotatedString(timestamp)
        if (timestamp.isNotEmpty()) Text(stamp, Modifier.align(Alignment.BottomEnd)
            .padding(4.dp).background(Color.Black.copy(alpha = .64f), CircleShape)
            .padding(horizontal = 7.dp, vertical = 2.dp), color = Color.White, style = MaterialTheme.typography.labelSmall)
    }
    return true
}

/** A photo tile with nothing to show yet: a soft square, with what a tap does. */
@Composable
private fun TileNote(icon: Int?, label: String, enabled: Boolean, click: () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .clickable(enabled = enabled, onClickLabel = label, onClick = click), contentAlignment = Alignment.Center) {
        if (icon != null) Glyph(icon, label, 20, subtle)
    }
}

@Composable
private fun PickerTabs(names: List<String>, selected: Int, choose: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().background(subtle.copy(alpha = .09f), RoundedCornerShape(12.dp)).padding(4.dp)) {
        names.forEachIndexed { i, label ->
            Surface(onClick = { choose(i) }, modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(9.dp), color = if (i == selected) webCard else Color.Transparent,
                shadowElevation = if (i == selected) 1.dp else 0.dp) {
                Box(Modifier.heightIn(min = 36.dp), contentAlignment = Alignment.Center) {
                    Text(label, style = webType.labelLarge, color = if (i == selected) teal else subtle)
                }
            }
        }
    }
}
