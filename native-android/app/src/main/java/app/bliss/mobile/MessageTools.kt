package app.bliss.mobile

import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.*
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val Entry.canExportText get() = readable && !deleted && !system && !viewOnce &&
    once == null && media?.once != true && expires == 0L && text.isNotBlank() && card == null

internal val quickReactions = listOf("❤️", "👍", "😂", "😮", "😢", "🙏")
internal val moreReactions = listOf(
    "😀", "😁", "🤣", "😊", "😍", "🥰", "😘", "😎", "🤩", "🥳", "🤔", "🤨", "😐", "🙄", "😴", "🤯",
    "😱", "😭", "😡", "🤬", "🥺", "😇", "🤗", "🤫", "👏", "🙌", "👌", "✌️", "🤞", "💪", "👎", "🫶",
    "🔥", "✨", "🎉", "💯", "✅", "❌", "⭐", "💔", "💙", "💚", "💛", "💜", "🖤", "🤍", "👀", "🙈"
)

internal fun reactionValue(reactions: List<Reaction>, choice: String) =
    if (reactions.any { it.mine && it.emoji == choice }) "" else choice

@Composable
private fun MessageOption(icon: Int, text: String, destructive: Boolean = false, click: () -> Unit) {
    val color = if (destructive) MaterialTheme.colorScheme.error else LocalContentColor.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp).clip(RoundedCornerShape(4.dp))
        .clickable(role = Role.Button, onClick = click).padding(8.dp, 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Glyph(icon, size = 16, color = color)
        Text(text, color = color, style = webType.bodyMedium.webLine())
    }
}

@Composable
internal fun MessageOptions(entry: Entry, chat: Chat, enabled: Boolean, reply: Boolean, forward: Boolean,
                            reminder: Boolean, ready: Boolean, inViewer: Boolean = false, highlight: (Boolean) -> Unit = {}, choose: (String) -> Unit) {
    var expanded by remember(entry.id) { mutableStateOf(false) }
    if (expanded && enabled) DisposableEffect(entry.id) {
        highlight(true)
        onDispose { highlight(false) }
    }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    fun pick(action: String) { expanded = false; choose(action) }
    Box {
        Tool(R.drawable.ic_ellipsisvertical, "Message actions", enabled, 16, if (inViewer) 44 else 24,
            color = if (inViewer) androidx.compose.ui.graphics.Color.White else subtle) { expanded = true }
        if (expanded && enabled) ActionMenu({ expanded = false }, 224, 6) {
            MessageOption(R.drawable.ic_squarecheck, "Select message") { pick("select") }
            if (reply) MessageOption(R.drawable.ic_reply, "Reply") { pick("reply") }
            if (forward) MessageOption(R.drawable.ic_forward, "Forward") { pick("forward") }
            if (entry.canExportText) {
                MessageOption(R.drawable.ic_copy, "Copy Text") {
                    expanded = false
                    clipboard.setText(AnnotatedString(entry.text))
                }
                MessageOption(R.drawable.ic_share2, "Share") {
                    expanded = false
                    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, entry.text)
                    context.startActivity(Intent.createChooser(intent, "Share"))
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 3.5.dp), color = edge)
            MessageOption(if (entry.pinned) R.drawable.ic_pinoff else R.drawable.ic_pin,
                if (entry.pinned) "Unpin Message" else "Pin Message") { pick("pin") }
            MessageOption(if (entry.starred) R.drawable.ic_staroff else R.drawable.ic_star,
                if (entry.starred) "Unstar" else "Star") { pick("star") }
            if (!chat.group && entry.readable && entry.expires == 0L && entry.once == null && !entry.viewOnce)
                MessageOption(R.drawable.ic_bell, if (reminder) "Change reminder" else "Remind me") { pick("remind") }
            if (entry.category != null || entry.canExportText)
                MessageOption(R.drawable.ic_download, "Save Message") { pick("save") }
            if (entry.own) {
                HorizontalDivider(Modifier.padding(vertical = 3.5.dp), color = edge)
                MessageOption(R.drawable.ic_info, "Message Info") { pick("info") }
                if (ready && entry.editable) {
                    HorizontalDivider(Modifier.padding(vertical = 3.5.dp), color = edge)
                    MessageOption(R.drawable.ic_pencil, "Edit Message") { pick("edit") }
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 3.5.dp), color = edge)
            if (!chat.self && entry.reportable) MessageOption(R.drawable.ic_flag, "Report") { pick("report") }
            MessageOption(R.drawable.ic_trash2, "Delete", true) { pick("delete") }
        }
    }
}

@Composable
private fun ReactionGrid(values: List<String>, columns: Int, cell: @Composable (String) -> Unit) {
    values.chunked(columns).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            row.forEach { value ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { cell(value) }
            }
            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
internal fun ReactionButton(entry: Entry, model: BlissModel, enabled: Boolean, react: (String) -> Unit) {
    var open by remember(entry.id) { mutableStateOf(false) }
    val density = LocalDensity.current
    var anchorTop by remember { mutableIntStateOf(0) }
    Box(Modifier.onGloballyPositioned { anchorTop = it.positionInWindow().y.toInt() }) {
        Tool(R.drawable.ic_smileplus, "React", enabled, 16, 24) { open = true }
        if (!open || !enabled) return@Box
        val width = LocalConfiguration.current.screenWidthDp
        val columns = if (width < 400) 4 else 8
        var section by remember { mutableStateOf("") }
        fun pick(value: String) { open = false; react(value) }
        val above = with(density) { anchorTop.toDp() - 12.dp }
        val top = above >= 104.dp
        val maxHeight = if (top) minOf(384.dp, above) else 384.dp
        val gap = with(density) { 4.dp.roundToPx() }
        val position = remember(top, gap, entry.own) {
            object : PopupPositionProvider {
                override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                    layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                    val x = if (entry.own) anchorBounds.right - popupContentSize.width else anchorBounds.left
                    val y = if (top) anchorBounds.top - gap - popupContentSize.height else anchorBounds.bottom + gap
                    return IntOffset(x.coerceIn(2 * gap, maxOf(2 * gap, windowSize.width - popupContentSize.width - 2 * gap)),
                        y.coerceIn(0, maxOf(0, windowSize.height - popupContentSize.height)))
                }
            }
        }
        Popup(position, { open = false }, PopupProperties(focusable = true)) {
            Surface(shape = RoundedCornerShape(12.dp), color = webPopover, shadowElevation = 6.dp,
                border = BorderStroke(1.dp, edge)) {
                Column(Modifier.width((width - 16).coerceIn(160, 352).dp).heightIn(max = maxHeight)
                    .verticalScroll(rememberScrollState()).padding(7.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val tile: @Composable (String) -> Unit = { value ->
                        val more = value == "emoji" || value == "stickers"
                        val active = if (more) section == value else entry.reactions.any { it.mine && it.emoji == value }
                        val label = when (value) {
                            "emoji" -> "More reactions"
                            "stickers" -> "React with a sticker"
                            else -> if (active) "Remove $value" else "React with $value"
                        }
                        Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(8.dp))
                            .background(when { active -> selectedBg; more -> MaterialTheme.colorScheme.surfaceVariant
                                else -> androidx.compose.ui.graphics.Color.Transparent })
                            .clickable(role = Role.Button) { if (more) section = if (active) "" else value else pick(value) }
                            .semantics { contentDescription = label; selected = active }, contentAlignment = Alignment.Center) {
                            if (more) Glyph(if (value == "emoji") R.drawable.ic_plus else R.drawable.ic_sticker, size = 16)
                            else Text(value, style = webText(24, 32))
                        }
                    }
                    ReactionGrid(quickReactions + listOf("stickers", "emoji"), columns, tile)
                    if (section.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 3.5.dp), color = edge)
                    if (section == "emoji") Column(Modifier.heightIn(max = 192.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        ReactionGrid(moreReactions, columns, tile)
                    }
                    if (section == "stickers") {
                        val api = remember { runCatching { model.callApi() }.getOrNull() }
                        var ids by remember { mutableStateOf<List<String>?>(null) }
                        var failed by remember { mutableStateOf(false) }
                        LaunchedEffect(api) {
                            ids = withContext(Dispatchers.IO) { runCatching { checkNotNull(api).stickers() }.getOrNull() }
                            failed = ids == null
                        }
                        when {
                            failed -> Text("Could not load stickers.", style = webType.bodyMedium)
                            ids == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            ids.isNullOrEmpty() -> Text("No saved stickers.", style = webType.bodyMedium)
                            else -> ReactionGrid(ids.orEmpty(), 5) { id ->
                                LibraryTile(id, "React with this sticker", { checkNotNull(api).libraryFile(id, false) }) {
                                    pick("sticker:$id")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReactionChips(entry: Entry, model: BlissModel, react: ((String) -> Unit)?) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        entry.reactions.forEach { reaction ->
            val sticker = reaction.emoji.startsWith("sticker:")
            val label = if (sticker) "Sticker" else reaction.emoji
            Row(Modifier.clip(RoundedCornerShape(16.dp)).background(if (reaction.mine) selectedBg else webCard)
                .border(1.dp, if (reaction.mine) teal else edge, RoundedCornerShape(16.dp))
                .clickable(enabled = react != null && (!sticker || reaction.mine),
                    onClickLabel = if (reaction.mine) "Remove $label" else "React with $label") { react?.invoke(reaction.emoji) }
                .padding(horizontal = 7.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (sticker) {
                    val id = reaction.emoji.removePrefix("sticker:")
                    val api = remember { runCatching { model.callApi() }.getOrNull() }
                    Box(Modifier.size(24.dp)) {
                        LibraryTile(id, label, { checkNotNull(api).reactionSticker(id) }, choose = null)
                    }
                } else Text(label, style = webType.bodyMedium)
                Text(reaction.count.toString(), Modifier.padding(start = 4.dp), style = webType.bodySmall)
            }
        }
    }
}
