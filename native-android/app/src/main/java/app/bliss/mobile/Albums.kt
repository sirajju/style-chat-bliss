package app.bliss.mobile

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bliss.prototype.design.BlissTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import java.text.DateFormat
import java.util.Date

/** A photo or video that can sit in an album: no caption, reply, reactions, view once, sticker or GIF. */
private fun Entry.albumable(): Boolean {
    val file = media ?: return false
    return !system && !deleted && readable && once == null && !viewOnce && file.kind == null && !file.once &&
        (file.image || file.video) && text.isBlank() && reply == null && reactions.isEmpty() && card == null
}

/**
 * Photos and videos one sender sent within a minute of each other on the same day form an album, like WhatsApp
 * and the web app. [rows] is in display order (newest first). Returns each album by its oldest message id, with the
 * messages oldest first. Albums need at least two items.
 */
internal fun albumGroups(rows: List<Entry>, excluded: Set<String> = emptySet()): Map<String, List<Entry>> {
    val albums = mutableMapOf<String, List<Entry>>()
    var run = mutableListOf<Entry>()
    fun close() {
        if (run.size >= 2) { val oldestFirst = run.asReversed().toList(); albums[oldestFirst.first().id] = oldestFirst }
        run = mutableListOf()
    }
    for (row in rows) {
        val previous = run.lastOrNull()
        val fits = row.albumable() && row.id !in excluded && previous != null && previous.own == row.own &&
            previous.authorId == row.authorId && previous.author == row.author &&
            messageDay(previous.timestamp) == messageDay(row.timestamp) && kotlin.math.abs(previous.timestamp - row.timestamp) <= 60
        if (fits) run += row
        else {
            close()
            if (row.albumable() && row.id !in excluded) run += row
        }
    }
    close()
    return albums
}

/** The rows to show: each album once, at its oldest message, the rest folded into it. */
internal fun foldAlbums(rows: List<Entry>, albums: Map<String, List<Entry>>): List<Entry> {
    if (albums.isEmpty()) return rows
    val folded = albums.values.flatMap { it.drop(1) }.mapTo(HashSet()) { it.id }
    return rows.filterNot { it.id in folded }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun AlbumBubble(items: List<Entry>, model: BlissModel, chat: Chat, cache: ChatThumbnails, automatic: Boolean,
                         palette: BlissTokens.BubblePalette, interactive: Boolean, open: (Entry) -> Unit, select: (Entry) -> Unit) {
    val last = items.last()
    val own = last.own
    val shown = items.take(4)
    val extra = items.size - shown.size
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 1.dp), contentAlignment = if (own) Alignment.CenterEnd else Alignment.CenterStart) {
        Surface(shape = RoundedCornerShape(12.dp), color = if (own) Color(palette.bg) else webCard,
            border = androidx.compose.foundation.BorderStroke(1.dp, if (own) Color(palette.border) else edge)) {
            Column(Modifier.width(264.dp).padding(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (!own && chat.group && last.author.isNotBlank())
                    Text(last.author, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), color = accentInk, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                val rows = if (shown.size == 3) listOf(shown.take(1), shown.drop(1)) else shown.chunked(2)
                rows.forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        row.forEach { entry ->
                            val index = shown.indexOf(entry)
                            val wide = row.size == 1
                            AlbumTile(entry, model, chat, cache, automatic, Modifier.weight(1f).aspectRatio(if (wide) 1.6f else 1f), interactive,
                                plus = if (index == 3 && extra > 0) extra else 0, stamp = if (index == shown.lastIndex) last else null,
                                open = { open(entry) }, select = { select(entry) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun AlbumTile(entry: Entry, model: BlissModel, chat: Chat, cache: ChatThumbnails, automatic: Boolean, modifier: Modifier,
                      interactive: Boolean, plus: Int, stamp: Entry?, open: () -> Unit, select: () -> Unit) {
    val file = checkNotNull(entry.media)
    var image by remember(cache, entry.id) { mutableStateOf<Bitmap?>(cache.get(entry.id) ?: model.sentThumbs[entry.id]) }
    var wanted by remember(entry.id, automatic) { mutableStateOf(entry.autoPreview(automatic)) }
    if (image == null && wanted) LaunchedEffect(entry.id) {
        image = previewSlots.withPermit {
            withContext(Dispatchers.IO) {
                runCatching {
                    val plain = model.mediaBytes(model.callApi(), chat, entry)
                    try {
                        if (file.image) bubblePhoto(plain)
                        else if (android.os.Build.VERSION.SDK_INT < 27) null
                        else {
                            val retriever = android.media.MediaMetadataRetriever()
                            try {
                                retriever.setDataSource(MemorySource(plain))
                                retriever.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, bubblePixels, bubblePixels)
                            } finally { retriever.release() }
                        }
                    } finally { plain.fill(0) }
                }.getOrNull()
            }
        }?.also { cache.put(entry.id, it) }
    }
    Box(modifier.clip(RoundedCornerShape(9.dp)).background(Color.Black.copy(alpha = .12f))
        .combinedClickable(enabled = interactive, onClickLabel = if (file.video) "Play video" else "View photo",
            onClick = { if (image == null && !wanted) wanted = true else open() },
            onLongClickLabel = "Select message", onLongClick = select), contentAlignment = Alignment.Center) {
        val bitmap = image
        if (bitmap != null) Image(bitmap.asImageBitmap(), if (file.video) "Video" else "Photo", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (wanted) CircularProgressIndicator(Modifier.size(24.dp), color = emerald, strokeWidth = 2.5.dp)
        else Glyph(R.drawable.ic_download, "Load photo", 22, Color.White)
        if (file.video && bitmap != null) Box(Modifier.size(38.dp).background(Color.Black.copy(alpha = .5f), CircleShape), contentAlignment = Alignment.Center) {
            Text("▶", color = Color.White, fontSize = 16.sp)
        }
        if (plus > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .5f)), contentAlignment = Alignment.Center) {
            Text("+$plus", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        }
        if (stamp != null) {
            val time = remember(stamp.timestamp) { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(stamp.timestamp * 1000)) }
            val ticks = when {
                !stamp.own -> ""
                stamp.status == "sent" -> " ✓"
                stamp.status == "delivered" || stamp.status == "read" -> " ✓✓"
                else -> ""
            }
            Text(time + ticks, Modifier.align(Alignment.BottomEnd).padding(5.dp).background(Color(0x99000000), RoundedCornerShape(9.dp))
                .padding(horizontal = 6.dp, vertical = 1.dp), color = if (stamp.status == "read") Look.read else Color.White, fontSize = 11.sp)
        }
    }
}
