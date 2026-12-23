package app.bliss.prototype

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.bliss.prototype.design.BlissTokens
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.collect

// Matches shared/design/typography.json (not yet emitted into BlissTokens.kt).
private const val EMOJI_ONLY_SCALE = 2.45f
private const val INLINE_EMOJI_SCALE = 1.5f

private val ACCENT_NAMES = listOf("Emerald", "Blue", "Violet", "Rose", "Amber", "Slate")

private fun bubblePalette(dark: Boolean, accentIndex: Int): BlissTokens.BubblePalette = when (accentIndex) {
    1 -> if (dark) BlissTokens.DarkBubbles.Blue else BlissTokens.LightBubbles.Blue
    2 -> if (dark) BlissTokens.DarkBubbles.Violet else BlissTokens.LightBubbles.Violet
    3 -> if (dark) BlissTokens.DarkBubbles.Rose else BlissTokens.LightBubbles.Rose
    4 -> if (dark) BlissTokens.DarkBubbles.Amber else BlissTokens.LightBubbles.Amber
    5 -> if (dark) BlissTokens.DarkBubbles.Slate else BlissTokens.LightBubbles.Slate
    else -> if (dark) BlissTokens.DarkBubbles.Emerald else BlissTokens.LightBubbles.Emerald
}

class MainActivity : ComponentActivity() {
    private var launchStartNanos = 0L
    private var fullyDrawnReported = false
    private var readinessFailed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        launchStartNanos = SystemClock.elapsedRealtimeNanos()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.WHITE, android.graphics.Color.parseColor("#0c1318")),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.WHITE, android.graphics.Color.parseColor("#0c1318")),
        )
        val fault = N0Fault.parse(intent.getStringExtra("n0_fault"))
        setContent {
            val systemDark = isSystemInDarkTheme()
            var dark by remember { mutableStateOf(systemDark) }
            var accentIndex by remember { mutableIntStateOf(0) }
            var emojiPack by remember { mutableStateOf(EmojiPackMode.TWEMOJI) }

            LaunchedEffect(dark) {
                val bar = if (dark) {
                    SystemBarStyle.dark(android.graphics.Color.parseColor("#0c1318"))
                } else {
                    SystemBarStyle.light(android.graphics.Color.WHITE, android.graphics.Color.WHITE)
                }
                enableEdgeToEdge(statusBarStyle = bar, navigationBarStyle = bar)
            }

            PrototypeConversationScreen(
                fault = fault,
                dark = dark,
                onToggleDark = { dark = !dark },
                accentIndex = accentIndex,
                onCycleAccent = { accentIndex = (accentIndex + 1) % ACCENT_NAMES.size },
                emojiPack = emojiPack,
                onCycleEmojiPack = {
                    val values = EmojiPackMode.entries
                    emojiPack = values[(values.indexOf(emojiPack) + 1) % values.size]
                },
                onConversationReady = { dataElapsedMs, mediaCount, glyphCount ->
                    if (!fullyDrawnReported && !readinessFailed) {
                        fullyDrawnReported = true
                        val elapsedMs = (SystemClock.elapsedRealtimeNanos() - launchStartNanos) / 1_000_000L
                        Log.i(
                            "BlissN0Bench",
                            "BLISS_TTFD_MS=$elapsedMs BLISS_TTFD_DATA_MS=$dataElapsedMs media=$mediaCount glyphs=$glyphCount",
                        )
                        reportFullyDrawn()
                    }
                },
                onConversationFailed = { reason, failedMedia, failedGlyphs ->
                    readinessFailed = true
                    Log.e(
                        "BlissN0Bench",
                        "BLISS_TTFD_FAILED reason=$reason failedMedia=$failedMedia failedGlyphs=$failedGlyphs",
                    )
                },
            )
        }
    }
}

@Composable
private fun PrototypeConversationScreen(
    fault: N0Fault,
    dark: Boolean,
    onToggleDark: () -> Unit,
    accentIndex: Int,
    onCycleAccent: () -> Unit,
    emojiPack: EmojiPackMode,
    onCycleEmojiPack: () -> Unit,
    onConversationReady: (dataElapsedMs: Long, mediaCount: Int, glyphCount: Int) -> Unit,
    onConversationFailed: (reason: String, failedMedia: Int, failedGlyphs: Int) -> Unit,
) {
    val context = LocalContext.current
    val emojiStore = remember(context) { BlissEmojiStore(context, fault) }
    val mediaStore = remember(context) { BlissMediaStore(context, fault) }
    DisposableEffect(emojiStore, mediaStore) {
        onDispose {
            emojiStore.close()
            mediaStore.close()
        }
    }

    val messages = remember { mutableStateListOf<ProtoMessage>() }
    var assetsReady by remember { mutableStateOf(false) }
    var datasetStartNanos by remember { mutableStateOf(0L) }
    val painted = remember { mutableSetOf<String>() }
    var expectedMessages by remember { mutableStateOf<List<ProtoMessage>>(emptyList()) }
    var terminal by remember { mutableStateOf(false) }
    var benchmarkReady by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        datasetStartNanos = SystemClock.elapsedRealtimeNanos()
        try {
            val loaded = withTimeout(10_000L) {
                emojiStore.ensureLoaded()
                loadBenchmarkMessages(context)
            }
            require(loaded.size == 500 && loaded.map { it.id } == (1L..500L).toList()) { "invalid dataset" }
            expectedMessages = loaded
            messages.clear()
            messages.addAll(if (fault == N0Fault.MISSING_ROW) loaded.dropLast(1) else loaded)
            assetsReady = true
        } catch (e: TimeoutCancellationException) {
            terminal = true
            onConversationFailed("dataset-timeout", 0, 0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            terminal = true
            onConversationFailed("dataset-failed", 0, 0)
        }
    }

    val bg = Color(if (dark) BlissTokens.DarkColors.background else BlissTokens.LightColors.background)
    val card = Color(if (dark) BlissTokens.DarkColors.card else BlissTokens.LightColors.card)
    val fg = Color(if (dark) BlissTokens.DarkColors.foreground else BlissTokens.LightColors.foreground)
    val mutedFg = Color(if (dark) BlissTokens.DarkColors.mutedForeground else BlissTokens.LightColors.mutedForeground)
    val border = Color(if (dark) BlissTokens.DarkColors.border else BlissTokens.LightColors.border)
    val muted = Color(if (dark) BlissTokens.DarkColors.muted else BlissTokens.LightColors.muted)
    val selected = Color(if (dark) BlissTokens.DarkColors.selected else BlissTokens.LightColors.selected)
    val selectedText = Color(if (dark) BlissTokens.DarkColors.selectedText else BlissTokens.LightColors.selectedText)
    val focus = Color(if (dark) BlissTokens.DarkColors.focus else BlissTokens.LightColors.focus)
    val palette = bubblePalette(dark, accentIndex)
    val ownBg = Color(palette.bg)
    val ownFg = Color(palette.fg)
    val ownBorder = Color(palette.border)
    val ownReceipt = Color(palette.receipt)
    val ownRead = Color(palette.read)

    var draft by remember { mutableStateOf("") }
    var composerFocused by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime
    LaunchedEffect(imeInsets, density) {
        snapshotFlow { imeInsets.getBottom(density) > 0 }.collect { shown ->
            Log.i("BlissN0Bench", "BLISS_N0_IME=" + if (shown) "shown" else "hidden")
        }
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val maxBubbleWidth = (LocalConfiguration.current.screenWidthDp * BlissTokens.BubbleGeometry.maxWidthFraction).dp

    // The LazyColumn is virtualized: validate the independent full dataset and
    // the identity of the actually composed visible keys, not all 500 views.
    LaunchedEffect(assetsReady, emojiPack) {
        if (!assetsReady || terminal) return@LaunchedEffect
        var stage = "missing-expected-rows"
        try {
            check(messages.map { it.id } == expectedMessages.map { it.id })
            val elapsed = (SystemClock.elapsedRealtimeNanos() - datasetStartNanos) / 1_000_000L
            withTimeout((10_000L - elapsed).coerceAtLeast(1L)) {
                listState.scrollToItem(messages.lastIndex)
                fun visible(): List<ProtoMessage>? {
                    val items = listState.layoutInfo.visibleItemsInfo
                    if (items.isEmpty() || items.last().index != expectedMessages.lastIndex) return null
                    return items.map { item ->
                        val msg = expectedMessages.getOrNull(item.index) ?: return null
                        if (item.key != msg.id) return null
                        msg
                    }
                }
                withFrameNanos { }
                while (true) {
                    stage = "missing-expected-rows"
                    val visibleMsgs = visible()
                    if (visibleMsgs == null || listState.canScrollForward) {
                        // Media placeholders can change LazyColumn item heights after
                        // the first jump. Readiness requires the actual bottom, not
                        // merely a partially visible final message.
                        if (listState.canScrollForward) listState.scrollToItem(messages.lastIndex)
                        withFrameNanos { }
                        continue
                    }
                    val visibleMedia = visibleMsgs.mapNotNull { it.media }.distinct()
                    val visibleGlyphs = visibleMsgs.flatMap { msg ->
                        emojiStore.tokenize(msg.text, emojiPack).filterIsInstance<TextSegment.Emoji>().map { it.spec }
                    }.distinct()
                    val required = visibleMsgs.flatMap { msg ->
                        buildList {
                            add("row:${msg.id}")
                            if (msg.media != null) add("media:${msg.id}")
                            val glyphCount = emojiStore.tokenize(msg.text, emojiPack).count { it is TextSegment.Emoji }
                            repeat(glyphCount) { add("glyph:${msg.id}:${emojiPack.name}:$it") }
                        }
                    }
                    stage = "decode-failed"
                    val (mediaResults, glyphResults) = coroutineScope {
                        val mediaJobs = visibleMedia.map { name -> async { mediaStore.load(name, targetMaxPx = 640) } }
                        val glyphJobs = visibleGlyphs.map { spec -> async { emojiStore.loadGlyph(spec) } }
                        mediaJobs.awaitAll() to glyphJobs.awaitAll()
                    }
                    val failedMedia = mediaResults.count { it == null }
                    val failedGlyphs = glyphResults.count { it == null }
                    if (failedMedia > 0 || failedGlyphs > 0) {
                        terminal = true
                        onConversationFailed("decode-failed", failedMedia, failedGlyphs)
                        return@withTimeout
                    }
                    stage = "missing-rendered-content"
                    // Effects mark actual composed rows/decoded Image nodes,
                    // not just populated caches. Wait until a subsequent frame.
                    withFrameNanos { }
                    if (!listState.canScrollForward && visible()?.map { it.id } == visibleMsgs.map { it.id } && painted.containsAll(required)) {
                        withFrameNanos { }
                        if (listState.canScrollForward || visible()?.map { it.id } != visibleMsgs.map { it.id } || !painted.containsAll(required)) continue
                        terminal = true
                        val dataElapsed = (SystemClock.elapsedRealtimeNanos() - datasetStartNanos) / 1_000_000L
                        benchmarkReady = true
                        onConversationReady(dataElapsed, visibleMedia.size, visibleGlyphs.size)
                        return@withTimeout
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            terminal = true
            onConversationFailed("$stage-timeout", 0, 0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            terminal = true
            onConversationFailed(stage, 0, 0)
        }
    }

    LaunchedEffect(benchmarkReady, messages.size, emojiPack, dark, accentIndex) {
        if (!benchmarkReady || messages.size != 500) return@LaunchedEffect
        snapshotFlow {
            val visible = listState.layoutInfo.visibleItemsInfo
            when {
                !listState.canScrollBackward && visible.firstOrNull()?.key == 1L -> "top"
                !listState.canScrollForward && visible.lastOrNull()?.key == 500L -> "bottom"
                else -> ""
            }
        }.collect { edge ->
            if (edge.isNotEmpty()) Log.i("BlissN0Bench", "BLISS_N0_SCROLL_EDGE=$edge pack=${emojiPack.name.lowercase()} theme=${if (dark) "dark" else "light"} accent=${ACCENT_NAMES[accentIndex].lowercase()}")
        }
    }

    val showLatest by remember {
        derivedStateOf {
            if (messages.isEmpty()) false
            else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: messages.lastIndex
                lastVisible < messages.lastIndex - 2
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(bg)
                .padding(horizontal = BlissTokens.Spacing.screenHorizontalPaddingDp.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(0xFF10B981), Color(0xFF0F766E)))),
                contentAlignment = Alignment.Center,
            ) {
                Text("B", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "Bliss N0 Proto",
                    color = fg,
                    fontSize = BlissTokens.Typography.headerTitleSp.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (assetsReady) "3A · ${emojiPack.label} · ${messages.size} msgs" else "Loading dataset…",
                    color = mutedFg,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = muted,
                modifier = Modifier
                    .height(34.dp)
                    .clickable(onClick = onCycleEmojiPack)
                    .semantics { contentDescription = "N0 pack ${emojiPack.name.lowercase()}" },
            ) {
                Box(modifier = Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                    Text(emojiPack.label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.width(4.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = selected,
                modifier = Modifier
                    .height(34.dp)
                    .clickable(onClick = onCycleAccent)
                    .semantics { contentDescription = "N0 accent ${ACCENT_NAMES[accentIndex].lowercase()}" },
            ) {
                Box(modifier = Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                    Text(ACCENT_NAMES[accentIndex], color = selectedText, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
            Spacer(Modifier.width(4.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = muted,
                modifier = Modifier
                    .height(34.dp)
                    .clickable(onClick = onToggleDark)
                    .semantics { contentDescription = "N0 theme ${if (dark) "dark" else "light"}" },
            ) {
                Box(modifier = Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                    Text(if (dark) "Light" else "Dark", color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(border))

        if (!assetsReady) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Loading 500-message benchmark dataset…", color = mutedFg, fontSize = 14.sp)
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    horizontal = BlissTokens.Spacing.screenHorizontalPaddingDp.dp,
                    vertical = 12.dp,
                ),
            ) {
                itemsIndexed(
                    items = messages,
                    key = { _, item -> item.id },
                ) { index, message ->
                    MarkRendered("row:${message.id}", painted)
                    val prev = messages.getOrNull(index - 1)
                    val showDay = prev == null || prev.day != message.day
                    val grouped = prev != null && !showDay && prev.isOwn == message.isOwn

                    if (showDay) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = card,
                                border = BorderStroke(1.dp, border),
                            ) {
                                Text(
                                    message.day,
                                    color = fg,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }

                    val topGap = if (grouped) BlissTokens.BubbleGeometry.groupedGapDp.dp else BlissTokens.BubbleGeometry.unGroupedGapDp.dp
                    val bubbleShape = RoundedCornerShape(
                        topStart = BlissTokens.BubbleGeometry.cornerRadiusDp.dp,
                        topEnd = BlissTokens.BubbleGeometry.cornerRadiusDp.dp,
                        bottomStart = if (message.isOwn) BlissTokens.BubbleGeometry.cornerRadiusDp.dp else BlissTokens.BubbleGeometry.tailRadiusDp.dp,
                        bottomEnd = if (message.isOwn) BlissTokens.BubbleGeometry.tailRadiusDp.dp else BlissTokens.BubbleGeometry.cornerRadiusDp.dp,
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = topGap),
                        horizontalArrangement = if (message.isOwn) Arrangement.End else Arrangement.Start,
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = maxBubbleWidth)
                                .clip(bubbleShape)
                                .background(if (message.isOwn) ownBg else card)
                                .border(1.dp, if (message.isOwn) ownBorder else border, bubbleShape)
                                .padding(
                                    horizontal = BlissTokens.Spacing.bubblePaddingHorizontalDp.dp,
                                    vertical = BlissTokens.Spacing.bubblePaddingVerticalDp.dp,
                                ),
                        ) {
                            if (message.media != null) {
                                DecodedMediaPreview(
                                    mediaName = message.media,
                                    renderedKey = "media:${message.id}",
                                    painted = painted,
                                    mediaStore = mediaStore,
                                    dark = dark,
                                    mutedFg = mutedFg,
                                )
                                Spacer(Modifier.height(6.dp))
                            }
                            BlissPackedText(
                                text = message.text,
                                messageId = message.id,
                                painted = painted,
                                fault = fault,
                                emojiPack = emojiPack,
                                emojiStore = emojiStore,
                                color = if (message.isOwn) ownFg else fg,
                            )
                            Spacer(Modifier.height(2.dp))
                            Row(
                                modifier = Modifier.align(Alignment.End),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    message.time,
                                    color = if (message.isOwn) Color(palette.muted) else mutedFg,
                                    fontSize = BlissTokens.Typography.timestampSp.sp,
                                )
                                if (message.isOwn) {
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        if (message.status == "read") "✓✓" else "✓",
                                        color = if (message.status == "read") ownRead else ownReceipt,
                                        fontSize = BlissTokens.Typography.timestampSp.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Compact right-aligned Latest messages pill
        if (showLatest) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Transparent)
                    .padding(horizontal = BlissTokens.Spacing.screenHorizontalPaddingDp.dp, vertical = 4.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = card,
                    border = BorderStroke(1.dp, border),
                    shadowElevation = 2.dp,
                    modifier = Modifier
                        .height(BlissTokens.Spacing.latestPillHeightDp.dp)
                        .clickable {
                            scope.launch { listState.animateScrollToItem(messages.lastIndex) }
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = BlissTokens.Spacing.latestPillHorizontalPaddingDp.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "↓ Latest messages",
                            color = selectedText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // Composer
        Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(border))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(bg)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(BlissTokens.Spacing.composerMinHeightDp.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(muted)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (draft.isEmpty()) {
                    Text("Message", color = mutedFg, fontSize = BlissTokens.Typography.chatTextDefaultSp.sp)
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    textStyle = TextStyle(color = fg, fontSize = BlissTokens.Typography.chatTextDefaultSp.sp),
                    cursorBrush = SolidColor(focus),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "N0 composer" }
                        .onFocusChanged { state ->
                            if (composerFocused != state.isFocused) {
                                composerFocused = state.isFocused
                                Log.i("BlissN0Bench", "BLISS_N0_FOCUS=" + if (state.isFocused) "gained" else "lost")
                            }
                        },
                )
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = CircleShape,
                color = if (draft.isBlank()) muted else focus,
                modifier = Modifier
                    .size(BlissTokens.Spacing.minTouchTargetDp.dp)
                    .semantics { contentDescription = "N0 send" }
                    .clickable(enabled = draft.isNotBlank() && assetsReady) {
                        val text = draft.trim()
                        if (text.isNotEmpty()) {
                            messages.add(
                                ProtoMessage(
                                    id = (messages.lastOrNull()?.id ?: 0L) + 1L,
                                    text = text,
                                    isOwn = true,
                                    time = "Now",
                                    day = "Today",
                                    status = "sent",
                                ),
                            )
                            draft = ""
                            scope.launch { listState.animateScrollToItem(messages.lastIndex) }
                        }
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("↑", color = if (draft.isBlank()) mutedFg else Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun DecodedMediaPreview(
    mediaName: String,
    renderedKey: String,
    painted: MutableSet<String>,
    mediaStore: BlissMediaStore,
    dark: Boolean,
    mutedFg: Color,
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = mediaStore.cached(mediaName, 640), key1 = mediaName) {
        if (value == null) value = mediaStore.load(mediaName, targetMaxPx = 640)
    }
    Box(
        modifier = Modifier
            .widthIn(min = 200.dp, max = 260.dp)
            .fillMaxWidth()
            .aspectRatio(4f / 3f)
            .clip(RoundedCornerShape(10.dp))
            .background(if (dark) Color(0xFF1F353B) else Color(0xFFE6F0EE)),
        contentAlignment = Alignment.Center,
    ) {
        val current = bitmap
        if (current != null) {
            MarkRendered(renderedKey, painted)
            Image(
                bitmap = current,
                contentDescription = "Sample photo $mediaName",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text("Decoding…", color = mutedFg, fontSize = 12.sp)
        }
    }
}

@Composable
private fun BlissPackedText(
    text: String,
    messageId: Long,
    painted: MutableSet<String>,
    fault: N0Fault,
    emojiPack: EmojiPackMode,
    emojiStore: BlissEmojiStore,
    color: Color,
) {
    // Emoji-only sizing is intentionally independent of the active display pack
    // so Twemoji, Noto, and System keep identical message geometry.
    val emojiOnly = remember(text) { emojiStore.isShortEmojiOnly(text) }
    val segments = remember(text, emojiPack) { emojiStore.tokenize(text, emojiPack) }
    val fontSize = if (emojiOnly) {
        (BlissTokens.Typography.chatTextDefaultSp * EMOJI_ONLY_SCALE).sp
    } else {
        BlissTokens.Typography.chatTextDefaultSp.sp
    }
    val lineHeight = if (emojiOnly) {
        (BlissTokens.Typography.chatTextDefaultSp * EMOJI_ONLY_SCALE * 1.1f).sp
    } else {
        (BlissTokens.Typography.chatTextDefaultSp * BlissTokens.Typography.chatLineHeightMultiplier).sp
    }
    val glyphSize = if (emojiOnly) {
        (BlissTokens.Typography.chatTextDefaultSp * EMOJI_ONLY_SCALE).sp
    } else {
        (BlissTokens.Typography.chatTextDefaultSp * INLINE_EMOJI_SCALE).sp
    }

    val inlineContent = remember(segments, glyphSize, messageId, emojiPack, fault) {
        val map = LinkedHashMap<String, InlineTextContent>()
        var idx = 0
        for (seg in segments) {
            if (seg is TextSegment.Emoji) {
                val glyphIndex = idx
                val id = "e_$idx"
                idx++
                if (fault == N0Fault.MISSING_GLYPH && glyphIndex == 0) continue
                map[id] = InlineTextContent(
                    Placeholder(
                        width = glyphSize,
                        height = glyphSize,
                        placeholderVerticalAlign = PlaceholderVerticalAlign.Center,
                    ),
                ) {
                    EmojiSpriteGlyph(seg.text, seg.spec, emojiStore, color, glyphSize, "glyph:$messageId:${emojiPack.name}:$glyphIndex", painted)
                }
            }
        }
        map
    }

    val annotated = remember(segments) {
        buildAnnotatedString {
            var idx = 0
            for (seg in segments) {
                when (seg) {
                    is TextSegment.Plain -> append(seg.text)
                    is TextSegment.Emoji -> {
                        appendInlineContent("e_$idx", seg.text)
                        idx++
                    }
                }
            }
        }
    }

    Text(
        text = annotated,
        inlineContent = inlineContent,
        color = color,
        fontSize = fontSize,
        lineHeight = lineHeight,
    )
}

@Composable
private fun EmojiSpriteGlyph(
    fallback: String,
    spec: EmojiSpec,
    emojiStore: BlissEmojiStore,
    fallbackColor: Color,
    sizeSp: androidx.compose.ui.unit.TextUnit,
    renderedKey: String,
    painted: MutableSet<String>,
) {
    val glyph by produceState<ImageBitmap?>(initialValue = emojiStore.cachedGlyph(spec), key1 = spec) {
        if (value == null) value = emojiStore.loadGlyph(spec)
    }
    val current = glyph
    if (current != null) {
        MarkRendered(renderedKey, painted)
        Image(
            bitmap = current,
            contentDescription = fallback,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        Text(text = fallback, color = fallbackColor, fontSize = sizeSp * 0.8f)
    }
}

@Composable
private fun MarkRendered(key: String, painted: MutableSet<String>) {
    DisposableEffect(key, painted) {
        painted.add(key)
        onDispose { painted.remove(key) }
    }
}
