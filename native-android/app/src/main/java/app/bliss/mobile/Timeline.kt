package app.bliss.mobile

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Alignment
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
    val latest = rows.lastOrNull()?.id?.toLongOrNull() ?: return
    var seen by remember(list) { mutableLongStateOf(latest) }
    var jumping by remember(list) { mutableStateOf(false) }
    val threshold = with(androidx.compose.ui.platform.LocalDensity.current) { 96.dp.roundToPx() }
    val away by remember(list, threshold) { derivedStateOf {
        list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > threshold
    } }
    LaunchedEffect(away, latest) { if (!away) seen = latest }
    if (!away || !enabled || jumping) return
    val arrivals = remember(rows, seen) { arrivalsAfter(rows, seen) }
    Box(modifier.popIn()) {
        OutlinedIconButton(onClick = {
            jumping = true
            scope.launch {
                try {
                    // Bound the animation to a single viewport even in long histories.
                    val height = list.layoutInfo.viewportSize.height.coerceAtLeast(1)
                    if (list.firstVisibleItemIndex > 4 || list.firstVisibleItemScrollOffset > height)
                        list.scrollToItem(0, height / 2)
                    list.animateScrollToItem(0)
                } finally { jumping = false }
            }
        }, modifier = Modifier.size(44.dp).semantics { contentDescription = "Jump to latest message" },
            border = BorderStroke(1.dp, edge), shape = CircleShape,
            colors = IconButtonDefaults.outlinedIconButtonColors(containerColor = webCard, contentColor = selectedInk)) {
            Glyph(R.drawable.ic_arrowdown, color = selectedInk)
        }
        if (arrivals > 0) Badge(Modifier.align(Alignment.TopEnd), containerColor = teal) {
            Text(if (arrivals > 99) "99+" else arrivals.toString())
        }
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
            // Below the floating header, not hidden behind it.
            val edge = list.layoutInfo.run { viewportEndOffset - afterContentPadding }
            list.layoutInfo.visibleItemsInfo.asReversed().firstNotNullOfOrNull { item ->
                if (item.offset >= edge) null else entries[item.key as? String]?.timestamp
            }
        }
    }
    val time = timestamp ?: return
    Surface(modifier, shape = CircleShape, color = webCard, border = BorderStroke(1.dp, edge), shadowElevation = 4.dp) {
        Text(remember(time, today) { messageDay(time) }, Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium)
    }
}
