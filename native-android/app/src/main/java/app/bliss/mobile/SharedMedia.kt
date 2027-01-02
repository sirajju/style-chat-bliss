package app.bliss.mobile

import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Months from newest to oldest, each with its items, as the media page lists them. */
internal fun <T> byMonth(items: List<T>, time: (T) -> Long, zone: ZoneId = ZoneId.systemDefault(),
                         now: YearMonth = YearMonth.now(zone)): List<Pair<String, List<T>>> =
    items.sortedByDescending(time).groupBy { YearMonth.from(Instant.ofEpochSecond(time(it)).atZone(zone)) }.map { (month, rows) ->
        val pattern = if (month.year == now.year) "LLLL" else "LLLL yyyy"
        (if (month == now) "This month" else month.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))) to rows
    }

/** Everything shared in a chat: photos and videos in a grid, then links, then files and audio. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SharedMediaPage(chat: Chat, member: String?, entries: List<Entry>, s: Screen, model: BlissModel, thumbnails: ChatThumbnails,
                             autoPhotos: Boolean, save: (Entry) -> Unit, show: (Entry) -> Unit, start: Int = 0, close: () -> Unit) {
    val context = LocalContext.current
    var tab by remember { mutableIntStateOf(start) }
    var largest by remember { mutableStateOf(false) }
    val shared = remember(entries, member) { sharedItems(entries, member) }
    val files = shared.files
    val links = remember(shared) { shared.linked.flatMap { row -> linkRanges(row.text).map { row to it.second }.distinct() } }
    FullPage("Media, links and files", close) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Media", "Links", "Files").forEachIndexed { i, label -> Pill(label, tab == i) { tab = i } }
        }
        TransferBar(s, model)
        val sized = if (tab == 0) shared.visuals else files
        if (tab != 1 && sized.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text((if (sized.size == 1) "1 item" else "${sized.size} items") + " · " +
                Formatter.formatFileSize(context, sized.sumOf { it.media?.size?.toLong() ?: 0L }),
                Modifier.weight(1f), style = webType.bodySmall, color = subtle)
            TextButton({ largest = !largest }) { Text(if (largest) "Largest first" else "Newest first", style = webType.labelLarge, color = accentInk) }
        }
        fun <T> grouped(rows: List<T>, time: (T) -> Long, size: (T) -> Int): List<Pair<String, List<T>>> =
            if (largest) listOf("" to rows.sortedByDescending(size)) else byMonth(rows, time)
        val tiles = remember(shared, largest) { grouped(shared.visuals, { it.timestamp }) { it.media?.size ?: 0 } }
        val fileRows = remember(files, largest) { grouped(files, { it.timestamp }) { it.media?.size ?: 0 } }
        val linkRows = remember(links) { byMonth(links, { it.first.timestamp }) }
        val empty = when (tab) { 0 -> shared.visuals.isEmpty(); 1 -> links.isEmpty(); else -> files.isEmpty() }
        val state = key(tab, largest) { androidx.compose.foundation.lazy.rememberLazyListState() }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state, contentPadding = PaddingValues(bottom = 28.dp)) {
            if (empty) item(key = "empty") {
                when (tab) {
                    0 -> EmptyState(R.drawable.ic_image, "No photos or videos yet", "What you share in this chat shows up here.")
                    1 -> EmptyState(R.drawable.ic_link2, "No links yet", "Links sent in this chat show up here.")
                    else -> EmptyState(R.drawable.ic_filetext, "No files yet", "Documents and audio sent in this chat show up here.")
                }
            }
            if (tab == 0 && !empty) tiles.forEach { (month, rows) ->
                if (month.isNotEmpty()) item(key = "month-$month") { MonthTitle(month) }
                items(rows.chunked(3), key = { "tiles-" + it.first().id }) { line ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        line.forEach { entry ->
                            key(entry.id) {
                                Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(14.dp))) {
                                    mediaThumbnail(model, chat, entry, thumbnails, autoPhotos && !chat.blocked, null, !s.busy,
                                        { model.openMedia(chat.id, entry.id) }, { show(entry) }, tile = true)
                                }
                            }
                        }
                        repeat(3 - line.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            if (tab == 1 && !empty) linkRows.forEach { (month, rows) ->
                item(key = "links-$month") {
                    SettingsCard(month) {
                        rows.forEach { (entry, url) ->
                            SharedRow(R.drawable.ic_link2, url.substringAfter("://").removePrefix("www.").trimEnd('/'),
                                sharedBy(entry, chat), Modifier.combinedClickable(onLongClickLabel = "Show in chat", onLongClick = { show(entry) }) { openLink(context, url) }) {
                                Tool(R.drawable.ic_messagecircle, "Show in chat", !s.busy, 18, 44) { show(entry) }
                            }
                        }
                    }
                }
            }
            if (tab == 2 && !empty) fileRows.forEach { (month, rows) ->
                item(key = "files-$month") {
                    SettingsCard(month.ifEmpty { null }) {
                        rows.forEach { entry ->
                            val file = checkNotNull(entry.media)
                            val audio = file.playable
                            val playing = audio && (VoicePlayer.now?.id == entry.id || VoicePlayer.loading == entry.id)
                            SharedRow(if (audio) R.drawable.ic_headphones else R.drawable.ic_filetext, file.name,
                                Formatter.formatFileSize(context, file.size.toLong()) + " · " + sharedBy(entry, chat),
                                Modifier.combinedClickable(enabled = !s.busy, onLongClickLabel = "Show in chat", onLongClick = { show(entry) }) {
                                    if (audio) model.openMedia(chat.id, entry.id) else save(entry)
                                }) {
                                Tool(R.drawable.ic_download, "Download ${file.name}", !s.busy, 18, 44) { save(entry) }
                            }
                            if (playing) Box(Modifier.padding(start = 66.dp, end = 14.dp, bottom = 10.dp)) {
                                VoiceNote(file, entry.id, true, accentInk, subtle, { model.openMedia(chat.id, entry.id) })
                            }
                        }
                    }
                }
            }
            if (s.older) item(key = "older") {
                Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
                    Pill("Look further back", false, !s.busy) { model.older() }
                }
            }
        }
    }
}

private fun sharedBy(entry: Entry, chat: Chat) =
    (if (entry.own) "You" else entry.author.ifBlank { chat.name }) + ", " + messageDay(entry.timestamp)

@Composable
private fun MonthTitle(month: String) = Text(month, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp),
    style = webText(13, 18, androidx.compose.ui.text.font.FontWeight.Medium), color = subtle)

@Composable
private fun SharedRow(icon: Int, title: String, detail: String, press: Modifier, trailing: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().rowLine(66.dp).then(press).padding(start = 14.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconTile(icon)
        Column(Modifier.weight(1f)) {
            Text(title, style = webType.bodyLarge.webLine(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(detail, style = webText(13, 18), color = subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}
