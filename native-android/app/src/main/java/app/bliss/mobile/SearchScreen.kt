package app.bliss.mobile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.*

@Composable
internal fun MessageSearch(s: Screen, model: BlissModel, initial: String, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    // Search terms and excerpts live only in this unlocked composition.
    var text by remember { mutableStateOf(initial.take(120)) }
    var sender by remember { mutableStateOf(SearchSender.All) }
    var period by remember { mutableStateOf(SearchPeriod.Any) }
    var archives by remember { mutableStateOf(false) }
    var author by remember { mutableStateOf("") }
    var filters by remember { mutableStateOf(false) }
    var scan by remember { mutableStateOf<SearchScan?>(null) }
    var task by remember { mutableStateOf<Job?>(null) }
    var active by remember { mutableStateOf<TransferTicket?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }

    fun stop() {
        task?.cancel()
        active?.cancel()
        task = null
        active = null
    }
    fun reset() {
        stop()
        scan = null
        error = null
    }
    fun runBatch(first: SearchScan) {
        if (active != null || s.busy) return
        focus.clearFocus()
        filters = false
        error = null
        scan = first
        val ticket = TransferTicket()
        active = ticket
        task = scope.launch {
            var current = first
            try {
                // One page per conversation per pass, including small accounts.
                repeat(minOf(SEARCH_BATCH, first.pending.size)) {
                    ensureActive()
                    current = try {
                        model.searchPage(current, ticket)
                    } catch (e: ApiFailure) {
                        if (e.status != 403 && e.status != 404) throw e
                        current.advance(null)
                    }
                    ensureActive()
                    now = System.currentTimeMillis() / 1000
                    scan = current
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                if (e is ApiFailure && e.status == 401) {
                    scan = null
                    model.refresh()
                } else error = "Search interrupted. Check your connection and try again."
            } finally {
                ticket.finish()
                if (active === ticket) active = null
            }
        }
    }
    LifecycleStartEffect(Unit) {
        onStopOrDispose { reset() }
    }
    BackHandler { if (!s.busy) { reset(); close() } }
    val running = active != null
    val result = scan
    val chats = remember(s.chats) { s.chats.associateBy { it.id } }
    val hits = result?.hits.orEmpty().filter { hit ->
        chats[hit.chat]?.let { result?.query?.includes(it) } == true && (hit.expires == 0L || hit.expires > now)
    }
    val expiry = hits.filter { it.expires > 0 }.minOfOrNull { it.expires }
    LaunchedEffect(expiry) {
        if (expiry != null) {
            delay((expiry * 1000 - System.currentTimeMillis()).coerceAtLeast(1))
            now = System.currentTimeMillis() / 1000
        }
    }
    fun start() {
        val query = MessageQuery(text, sender, period.since(), archives, author)
        if (query.valid) runBatch(SearchScan.start(query, s.chats))
    }
    PanelTitle("Search messages", { reset(); close() }, !s.busy) {
        Pill("Filters", filters, !running && !s.busy) { filters = !filters }
    }
    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        WebInput(text, "Words, captions or filenames", Modifier.weight(1f), !s.busy,
            height = 48, icon = R.drawable.ic_search, search = { start() }) { reset(); text = it.take(120) }
        if (running) OutlinedButton({ stop() }, Modifier.height(48.dp)) { Text("Stop") }
        else Button({ start() }, Modifier.height(48.dp), enabled = !s.busy && text.isNotBlank()) { Text("Search") }
    }
    if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 8.dp)) {
        if (filters) item {
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SearchSender.entries.forEach { value ->
                        Pill(value.label, sender == value) { reset(); sender = value; author = "" }
                    }
                }
                if (sender != SearchSender.Me) WebInput(author, "Sender name (optional)", Modifier.fillMaxWidth()) { reset(); author = it.take(80) }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SearchPeriod.entries.forEach { value ->
                        Pill(value.label, period == value) { reset(); period = value }
                    }
                }
                Pill("Include archived chats", archives) { reset(); archives = !archives }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                if (!filters) Text(listOfNotNull(author.ifBlank { sender.label }, period.label,
                    "Archived included".takeIf { archives }).joinToString(" · "), style = MaterialTheme.typography.labelLarge)
                if (result == null) EmptyState(R.drawable.ic_search, "Search your messages", "Matching happens on this phone. Your search words stay here.")
                else {
                    Text("${hits.size} matches · ${result.pages} pages checked", style = MaterialTheme.typography.bodyMedium)
                    Text("Up to 100 messages per page, 10 pages per chat. Showing up to $SEARCH_LIMIT results.",
                        style = MaterialTheme.typography.bodySmall)
                    if (result.skipped > 0) Text("${result.skipped} chats unavailable.")
                    if (result.limited) Text("Search limit reached. Narrow the search to see more matches.")
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (!running && result.pending.isNotEmpty()) OutlinedButton({ runBatch(result) }, enabled = !s.busy) {
                        Text(if (error != null) "Retry" else "Search more history")
                    }
                }
            }
        }
        if (result != null) {
            val names = s.chats.filter(result.query::matchesChat).take(5)
            if (names.isNotEmpty()) item {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    names.forEach { chat ->
                        Pill(chat.name, false, !running && !s.busy) { model.open(chat) }
                    }
                }
            }
            items(hits, key = { "${it.chat}|${it.id}" }) { hit ->
                val chat = chats[hit.chat] ?: return@items
                SettingsCard { PersonRow(model, chat.name, chat.avatar, "${hit.author} · ${localTime(hit.timestamp)}\n${hit.snippet}",
                    !s.busy && !running) { model.openMatch(hit, result.query) } }
            }
        }
    }
}
