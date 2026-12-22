package app.bliss.mobile

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.LocalDate
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import kotlinx.coroutines.launch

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
        0 -> "Latest messages"
        1 -> "1 new message"
        else -> "$arrivals new messages"
    }
    OutlinedButton(
        shape = CircleShape, border = BorderStroke(1.dp, edge),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = webCard, contentColor = selectedInk),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        onClick = { scope.launch { list.animateScrollToItem(0) } },
        modifier = modifier.heightIn(min = 44.dp).semantics { contentDescription = "Jump to latest messages" }
    ) {
        Glyph(R.drawable.ic_arrowdown, color = selectedInk)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }
}

@Composable
internal fun FloatingDate(list: LazyListState, entries: Map<String, Entry>, today: LocalDate, modifier: Modifier) {
    var visible by remember(list) { mutableStateOf(false) }
    val scrolling = list.isScrollInProgress
    LaunchedEffect(list, scrolling) {
        if (scrolling) visible = true
        else {
            delay(1800)
            visible = false
        }
    }
    if (!visible) return
    // Reverse layout puts the oldest visible message at the top. Skip the paging button.
    val timestamp by remember(list, entries) {
        derivedStateOf {
            list.layoutInfo.visibleItemsInfo.asReversed().firstNotNullOfOrNull { item ->
                entries[item.key as? String]?.timestamp
            }
        }
    }
    val time = timestamp ?: return
    Surface(modifier, shape = CircleShape, color = webCard, border = BorderStroke(1.dp, edge), shadowElevation = 4.dp) {
        Text(remember(time, today) { messageDay(time) }, Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium)
    }
}
