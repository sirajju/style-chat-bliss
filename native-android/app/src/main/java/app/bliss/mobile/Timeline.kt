package app.bliss.mobile

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import kotlinx.coroutines.launch

internal fun timelineResults(entries: List<Entry>, query: String, filter: String): List<Entry> {
    val term = query.trim()
    if (term.isEmpty() && filter.isEmpty()) return entries
    return entries.filter {
        it.matchesSearch(term) && when (filter) {
            "" -> true
            "Pinned" -> it.pinned && !it.deleted
            else -> it.category == filter
        }
    }
}

internal fun highlighted(text: String, query: String, style: SpanStyle): AnnotatedString {
    val term = query.trim()
    if (term.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        var start = text.indexOf(term, ignoreCase = true)
        while (start >= 0) {
            addStyle(style, start, start + term.length)
            start = text.indexOf(term, start + term.length, ignoreCase = true)
        }
    }
}

// Server IDs increase across chats, so count actual rows rather than subtracting IDs.
internal fun arrivalsAfter(rows: List<Entry>, seen: Long): Int {
    var count = 0
    for (row in rows.asReversed()) {
        if (row.id.toLong() <= seen) break
        if (!row.own && !row.deleted && !row.system) count++
    }
    return count
}

@Composable
internal fun LatestButton(list: LazyListState, rows: List<Entry>, enabled: Boolean, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val latest = rows.lastOrNull()?.id?.toLong() ?: return
    var seen by remember(list) { mutableLongStateOf(latest) }
    val away by remember(list) { derivedStateOf { list.canScrollBackward } }
    LaunchedEffect(away, latest) {
        if (!away) seen = latest
    }
    if (!away || !enabled) return
    val arrivals = remember(rows, seen) { arrivalsAfter(rows, seen) }
    val label = when (arrivals) {
        0 -> "Latest"
        1 -> "1 new message"
        else -> "$arrivals new messages"
    }
    FilledTonalButton(
        onClick = { scope.launch { list.animateScrollToItem(0) } },
        modifier = modifier.semantics { contentDescription = "Jump to latest messages" }
    ) { Text("↓  $label") }
}
