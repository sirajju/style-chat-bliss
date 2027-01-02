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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import androidx.compose.ui.graphics.drawscope.scale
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

private val tones = listOf("Theme", "Sky", "Lilac", "Blush", "Honey", "Mist")
/** A chat background colour or blend, with the name it is announced by. */
private class Shade(val name: String, vararg val shades: Long)
// Stored on the phone as style * 6 + bubble colour: 0–4 are the patterns, then these in order. Only ever append.
private val solids = listOf(Shade("Sand", 0xffebe6dc), Shade("Mint", 0xffdcebe3), Shade("Sky", 0xffdde7f1), Shade("Lilac", 0xffe7e1ef),
    Shade("Blush", 0xfff1e1e4), Shade("Honey", 0xfff4e9cf), Shade("Mist", 0xffdbe1e3), Shade("Slate", 0xff2a3438),
    Shade("Pine", 0xff1f3a33), Shade("Navy", 0xff202c44), Shade("Plum", 0xff38273c), Shade("Charcoal", 0xff262a28))
private val gradients = listOf(Shade("Dawn", 0xffd9efea, 0xfff8e3e6), Shade("Meadow", 0xffe9f3bd, 0xffc5dfae), Shade("Lagoon", 0xffc9ecd9, 0xffc3dff0),
    Shade("Petal", 0xfff5dcea, 0xffd3def2), Shade("Sunrise", 0xfffae6bd, 0xffe6f2f0), Shade("Deep sea", 0xff14232a, 0xff1f3841, 0xff2b4e5b),
    Shade("Graphite", 0xff202423, 0xff3b413e), Shade("Dusk", 0xff33263f, 0xff5d4663))
private val papers = listOf("Plain", "Dots", "Orbit", "Weave", "Doodle") + solids.map { it.name } + gradients.map { it.name } +
    AppStyle.drawn.flatMap { listOf(it.name, it.name + " scene") }
private val firstDrawn = 5 + solids.size + gradients.size
internal val maxDesign = papers.size * tones.size - 1

/** What the message in the chat calls a design: "Cats" with or without its scene, "Deep sea". */
internal fun themeName(design: Int) = papers.getOrElse(design / tones.size) { papers[0] }.removeSuffix(" scene")

/** A message about the chat's theme. [name]: null when sharing stopped or an older Bliss didn't say which. */
internal data class ThemeNotice(val name: String?, val stopped: Boolean = false)
private val themeSet = Regex(" set the (.{1,24}) theme for everyone here\\.$")
internal fun themeNotice(text: String): ThemeNotice? = themeSet.find(text)?.let { ThemeNotice(it.groupValues[1]) }
    ?: if (text.endsWith(" set a chat style for everyone here.")) ThemeNotice(null) else if (text.endsWith(" stopped sharing a chat style.")) ThemeNotice(null, true) else null

/** One's own choice for a chat, noted on this phone only: -1 is the usual look. */
internal const val OWN_THEME = "theme-own"
internal fun ownThemeRow(saved: String?): Entry? {
    val (design, at) = saved?.split('|')?.takeIf { it.size == 2 } ?: return null
    val number = design.toIntOrNull()?.takeIf { it in -1..maxDesign } ?: return null
    return Entry(OWN_THEME, "You set a theme for yourself", true, at.toLongOrNull() ?: return null, true, notice = "$OWN_THEME:$number")
}
internal val Entry.aboutTheme get() = system && !deleted && (id == OWN_THEME || themeNotice(text) != null)

/** Says who changed the theme, with a small picture of it. */
@Composable
internal fun ThemeNote(entry: Entry, group: Boolean, change: (() -> Unit)?) {
    val own = entry.notice?.removePrefix("$OWN_THEME:")?.toIntOrNull()?.takeIf { entry.id == OWN_THEME }
    val told = themeNotice(entry.text)
    val who = if (entry.own) "You" else entry.author.ifBlank { entry.text.substringBefore(" set ").substringBefore(" stopped ") }.trim().substringBefore(' ')
    val place = if (own != null) (if (own < 0) usualDesign() else own) / tones.size else told?.name?.let { papers.indexOf(it) }?.takeIf { it >= 0 }
    val title = when {
        own == -1 -> "You set the usual look"
        own != null -> "You set the ${themeName(own)} theme"
        told?.stopped == true -> "$who stopped sharing a theme"
        told?.name != null -> "$who set the ${told.name} theme"
        else -> "$who set a theme"
    }
    val all = if (group) "For everyone here" else "For both of you"
    val detail = if (own != null) "Only you see this" else if (told?.stopped == true) "Everyone has their own again" else if (entry.own) all else "$all, or keep your own"
    Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(22.dp), color = webCard, border = androidx.compose.foundation.BorderStroke(1.dp, edge)) {
            Row(Modifier.padding(start = 8.dp, end = if (change == null) 16.dp else 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (place != null) ThemePicture(place)
                else Box(Modifier.size(42.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_palette, size = 18, color = MaterialTheme.colorScheme.onSurface) }
                Column(Modifier.weight(1f, fill = false)) {
                    Text(title, style = webType.bodyMedium.webLine(), fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, maxLines = 2)
                    Text(detail, Modifier.padding(top = 1.dp), style = webType.bodySmall.webLine(), color = subtle, maxLines = 2)
                }
                if (change != null) TextButton(change, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Change", color = accentInk) }
            }
        }
    }
}

/** A wallpaper at the size of a thumb: a cartoon one by its character. */
@Composable
private fun ThemePicture(paper: Int) {
    val dark = night
    val shape = RoundedCornerShape(14.dp)
    val drawn = if (paper >= firstDrawn) AppStyle.drawn[(paper - firstDrawn) / 2] else null
    Box(Modifier.size(42.dp).clip(shape).background(drawn?.sky(dark) ?: MaterialTheme.colorScheme.background).border(1.dp, edge, shape)) {
        if (drawn == null) Paper(paper, Color(bubble(0).wave))
        else Canvas(Modifier.fillMaxSize()) {
            val look = BuddyLook(drawn.look)
            val one = size.height * .8f / look.tall.coerceAtLeast(56f)
            translate(center.x + look.shift * one * .4f, size.height * .95f) { scale(one, one, Offset.Zero) { drawBuddy(look, Stance(), Mood.Plain, Wear.None, 0f) } }
        }
    }
}

/** What a chat without a choice of its own shows: the style's wallpaper, or nothing. */
internal fun usualDesign(style: AppStyle = Look.style, wall: StyleWall = Look.wall): Int {
    val place = AppStyle.drawn.indexOf(style)
    return if (place < 0 || wall == StyleWall.Off) 0 else (firstDrawn + place * 2 + (if (wall == StyleWall.Scene) 1 else 0)) * tones.size
}

/** Whose scene goes with a chat: that of its theme, or the app's own style. */
internal fun chatTheme(context: android.content.Context, server: String, me: String?, chat: Chat): AppStyle {
    val prefs = context.getSharedPreferences("appearance", 0)
    val key = "$server|$me|${chat.id}".digest()
    val design = sharedDesign(chat, prefs.getLong("rev.$key", 0)) ?: prefs.getInt(key, -1)
    return themeScene(design) ?: Look.style
}
internal fun themeScene(design: Int) = (design / tones.size - firstDrawn).takeIf { it >= 0 }?.let { AppStyle.drawn.getOrNull(it / 2) }

/** The style shared in [chat], or null when there is none, this Bliss doesn't know it, or its owner picked their own after it ([ownRev]). */
internal fun sharedDesign(chat: Chat, ownRev: Long): Int? = (chat.sharedStyle - 1).takeIf { it in 0..maxDesign && chat.sharedStyleRev > ownRev }

/** What the theme page needs to offer one style for everybody: whether this one is shared, and how to stop. */
internal class StyleShare(val on: Boolean, val group: Boolean, val stop: () -> Unit)

@Composable
internal fun bubble(tone: Int): BlissTokens.BubblePalette {
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    return Look.own(tone, dark)
}

/** A light background after dark: the same hue, deep enough for white text and the dark bubbles. Dark ones stay as they are. */
internal fun evening(color: Color, dark: Boolean): Color {
    if (!dark || color.luminance() < .2f) return color
    val high = maxOf(color.red, color.green, color.blue)
    val low = minOf(color.red, color.green, color.blue)
    val span = high - low
    val hue = if (span == 0f) 0f else 60 * when (high) {
        color.red -> ((color.green - color.blue) / span + 6) % 6
        color.green -> (color.blue - color.red) / span + 2
        else -> (color.red - color.green) / span + 4
    }
    return Color.hsv(hue.coerceIn(0f, 360f), (span / high * 3.2f).coerceAtMost(.42f), .27f)
}

@Composable
internal fun Paper(style: Int, tint: Color, dim: Int = 30) {
    val dark = night
    if (style >= firstDrawn) {
        StylePaper(AppStyle.drawn[(style - firstDrawn) / 2], (style - firstDrawn) % 2 == 1, dark)
        return
    }
    if (style >= 5) {
        val solid = solids.getOrNull(style - 5)?.shades?.first()
        val colors = gradients.getOrNull(style - 5 - solids.size)?.shades?.map { evening(Color(it), dark) }
        Canvas(Modifier.fillMaxSize()) {
            if (solid != null) drawRect(evening(Color(solid), dark))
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
        // Same tile and colours as the web: neutral ink on a soft grey-green (light) or the dark canvas.
        val shade = androidx.compose.ui.graphics.ColorFilter.tint(Color(if (dark) 0xffffffff else 0xff3a4043))
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            drawRect(Color(if (dark) 0xff0f1211 else 0xffeef1ec))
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

/** A chat's look: its bubble colour and background, tried live on a small chat before saving. */
@Composable
internal fun ChatThemePage(chat: String, initial: Int, initialDim: Int, close: () -> Unit, usual: Int = usualDesign(), share: StyleShare? = null, save: (Int, Int, Boolean) -> Unit) {
    var tone by rememberSaveable { mutableIntStateOf(initial % 6) }
    var style by rememberSaveable { mutableIntStateOf(initial / 6) }
    var dim by rememberSaveable { mutableIntStateOf(initialDim) }
    var everyone by rememberSaveable { mutableStateOf(share?.on == true) }
    val changed = style * 6 + tone != initial || dim != initialDim || everyone != (share?.on == true)
    val first = chat.trim().substringBefore(' ')
    val seen = if (!everyone) "Only you see it, $first keeps their own" else if (share?.group == true) "Everyone here sees this one" else "We both see this one"
    val dark = night
    FullPage("Chat theme", close, actions = {
        if (style * 6 + tone != usual) TextButton({ style = usual / 6; tone = usual % 6; dim = 30 }) { Text("Reset", color = accentInk) }
    }) {
        @Composable fun Choices(modifier: Modifier) = Column(modifier.verticalScroll(rememberScrollState()).padding(bottom = 12.dp)) {
            CardTitle("Bubble colour")
            Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                tones.forEachIndexed { i, name ->
                    val choice = bubble(i)
                    Swatch(name, tone == i, { tone = i }, CircleShape, Modifier.size(46.dp)) {
                        Box(Modifier.matchParentSize().background(Color(choice.bg)))
                    }
                }
            }
            CardTitle("Pattern")
            Papers(listOf(0, 4, 1, 2, 3), style, Color(bubble(tone).wave)) { style = it }
            CardTitle("Cartoon")
            Papers((firstDrawn..papers.lastIndex).toList(), style, Color.Transparent) { style = it }
            CardTitle("Colour")
            Papers((5 until 5 + solids.size).toList(), style, Color.Transparent) { style = it }
            CardTitle("Gradient")
            Papers((5 + solids.size until firstDrawn).toList(), style, Color.Transparent) { style = it }
            // Only the dark theme dims a background, so the slider only shows there.
            if (dark && style in 4 until firstDrawn) {
                CardTitle("Dim background · $dim%")
                Slider(dim.toFloat(), { dim = it.toInt() }, Modifier.padding(horizontal = 16.dp).semantics { contentDescription = "Dim background" },
                    valueRange = 0f..80f, colors = SliderDefaults.colors(thumbColor = Look.lime2, activeTrackColor = Look.lime2,
                        inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest))
            }
        }
        // The preview stays put while the choices scroll: above them, or beside them on a phone held sideways.
        val screen = androidx.compose.ui.platform.LocalConfiguration.current
        if (screen.screenWidthDp > screen.screenHeightDp) Row(Modifier.weight(1f).fillMaxWidth()) {
            ThemePreview(seen, style, tone, dim, screen.screenHeightDp < 480, Modifier.weight(1f).fillMaxHeight().padding(horizontal = 12.dp, vertical = 6.dp))
            Choices(Modifier.weight(1f).fillMaxHeight())
        } else {
            ThemePreview(seen, style, tone, dim, screen.screenHeightDp < 700, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                .heightIn(min = if (screen.screenHeightDp < 700) 150.dp else 212.dp))
            Choices(Modifier.weight(1f).fillMaxWidth())
        }
        HorizontalDivider(color = edge)
        if (share != null) SettingSwitch(if (share.group) "Same style for everyone" else "Same style for both of you",
            if (share.group) "All members see it in this chat" else "$first sees it too, in Bliss for Android", everyone, true) { everyone = it }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (share?.on == true) TextButton(share.stop) { Text("Stop sharing", color = accentInk) }
            Button({ save(style * 6 + tone, dim, everyone) }, Modifier.weight(1f).height(52.dp), enabled = changed) {
                Text(if (everyone) "Save for everyone" else "Save for this chat")
            }
        }
    }
}

@Composable
private fun ThemePreview(seen: String, style: Int, tone: Int, dim: Int, short: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(22.dp)
    val palette = bubble(tone)
    val fade = androidx.compose.animation.core.tween<Color>(if (stillMotion) 0 else 220)
    val fill by androidx.compose.animation.animateColorAsState(Color(palette.bg), fade, label = "bubble")
    val line by androidx.compose.animation.animateColorAsState(Color(palette.border), fade, label = "bubble edge")
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.background).border(1.dp, edge, shape), contentAlignment = Alignment.Center) {
        androidx.compose.animation.Crossfade(style, Modifier.matchParentSize(), androidx.compose.animation.core.tween(if (stillMotion) 0 else 220), label = "paper") {
            Paper(it, Color(palette.wave), dim)
        }
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable fun Sample(text: String, own: Boolean, time: String) = Surface(Modifier.align(if (own) Alignment.End else Alignment.Start).widthIn(max = 260.dp),
                shape = bubbleShape(own, false), color = if (own) fill else webCard, contentColor = if (own) Color(palette.fg) else MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, if (own) line else edge)) {
                Box(Modifier.padding(horizontal = 15.dp, vertical = 10.dp)) {
                    TimedMessage(androidx.compose.ui.text.AnnotatedString(text), time, if (own) Color(palette.muted) else subtle, if (own) "read" else "", Color(palette.read))
                }
            }
            Sample("How does this look?", false, "9:40")
            Sample("Love it, keep this one", true, "9:41")
            if (!short) Sample(seen, true, "9:41")
        }
    }
}

/** One row of backgrounds as small chats; it opens on the picked one. */
@Composable
private fun Papers(ids: List<Int>, picked: Int, tint: Color, pick: (Int) -> Unit) {
    val row = androidx.compose.foundation.lazy.rememberLazyListState((ids.indexOf(picked) - 1).coerceAtLeast(0))
    androidx.compose.foundation.lazy.LazyRow(Modifier.fillMaxWidth().selectableGroup(), row, PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(ids, key = { it }) { id ->
            Column(Modifier.width(72.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Swatch(papers[id], picked == id, { pick(id) }, RoundedCornerShape(18.dp), Modifier.fillMaxWidth().height(96.dp)) {
                    Box(Modifier.matchParentSize().background(MaterialTheme.colorScheme.background)) { Paper(id, tint, 0) }
                }
                Text(if (papers[id].endsWith(" scene")) "Scene" else papers[id], Modifier.padding(top = 6.dp).clearAndSetSemantics {}, style = webType.labelMedium.webLine(), maxLines = 1,
                    color = if (picked == id) MaterialTheme.colorScheme.onSurface else subtle)
            }
        }
    }
}

/** A choice you can see: ringed and ticked when picked, with a small press. */
@Composable
private fun Swatch(name: String, on: Boolean, pick: () -> Unit, shape: androidx.compose.ui.graphics.Shape, modifier: Modifier,
                   fill: @Composable BoxScope.() -> Unit) {
    val ring by androidx.compose.animation.animateColorAsState(if (on) teal else edge, androidx.compose.animation.core.tween(160), label = "ring")
    Box(modifier.border(if (on) 2.dp else 1.dp, ring, shape).padding(if (on) 4.dp else 1.dp).clip(shape)
        .selectable(on, role = androidx.compose.ui.semantics.Role.RadioButton, onClick = pick).semantics { contentDescription = name },
        contentAlignment = Alignment.Center) {
        fill()
        if (on) Box(Modifier.popIn()) { PickMark(true) }
    }
}

internal val stickerSymbols = "😀 😁 😂 🤣 😅 😇 😉 😍 🥰 😘 😎 🥳 🤩 🤔 🙃 😭 🥺 😴 😤 😮 🙈 ❤️ 💜 💔 🎉 🔥 ✨ 💯 👍 👎 👏 🙌 🤝 🙏 🤗 👀 🌈 🌙 ☀️ 🌸 🌻 🐈 🐶 🍕 ☕ 🎂 ⚽ 🚀".split(" ")

internal fun emojiSticker(symbol: String): ByteArray {
    require(symbol in stickerSymbols)
    val image = Bitmap.createBitmap(384, 384, Bitmap.Config.ARGB_8888)
    val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 280f; textAlign = Paint.Align.CENTER }
    android.graphics.Canvas(image).drawText(symbol, 192f, 192f - (brush.ascent() + brush.descent()) / 2, brush)
    return ByteArrayOutputStream().use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)); it.toByteArray() }
}

/** Pixels across a photo bubble (268 dp) on this screen. */
internal val bubblePixels: Int get() = (268 * android.content.res.Resources.getSystem().displayMetrics.density).toInt().coerceIn(320, 900)

/**
 * A chat photo as its bubble shows it: the centre at 1.2:1, decoded just large enough to fill 268 dp on this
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
        else -> Modifier.combinedClickable(onClickLabel = label, onLongClickLabel = "Sticker options", onLongClick = hold, onClick = choose)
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

/** How a photo or video sits in its bubble: its corners, and the time on it when no words follow. */
internal class PictureLook(val shape: androidx.compose.ui.graphics.Shape, val stamp: Stamp?)

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun mediaThumbnail(model: BlissModel, chat: Chat, entry: Entry, cache: ChatThumbnails,
                            automatic: Boolean, look: PictureLook?, interactive: Boolean,
                            open: () -> Unit, select: () -> Unit,
                            /** Fills its box (a square in a grid) instead of taking a bubble's size. [look] is only for bubbles. */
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
    val shape = look?.shape ?: androidx.compose.ui.graphics.RectangleShape
    @Composable fun Waiting(size: String?, click: (() -> Unit)?, label: String, middle: @Composable BoxScope.() -> Unit) =
        Box(Modifier.width(if (sticker) 132.dp else PICTURE_BUBBLE - 8.dp).aspectRatio(if (sticker) 1f else 1.2f).clip(shape).background(LocalBubble.current.tile)
            .then(if (click != null && interactive) Modifier.combinedClickable(onClickLabel = label, onClick = click, onLongClickLabel = "Select message", onLongClick = select) else Modifier),
            contentAlignment = Alignment.Center) {
            PictureDisc(content = middle)
            if (size != null) PictureChip(Modifier.align(Alignment.BottomStart)) { ChipText(size) }
            look?.stamp?.let { StampChip(it, Modifier.align(Alignment.BottomEnd)) }
        }
    val size = android.text.format.Formatter.formatShortFileSize(androidx.compose.ui.platform.LocalContext.current, file.size.toLong())
    if (image == null && !requested) {
        Waiting(size, { requested = true }, if (file.video) "Load video preview" else "Load photo") { Glyph(R.drawable.ic_download, "Load", 22, Color.White) }
        return true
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
                            val side = if (file.kind == null) bubblePixels else 384
                            try {
                                retriever.setDataSource(MemorySource(plain))
                                retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.let { model.clipLengths[entry.id] = it }
                                retriever.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, side, side)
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
    val width = if (sticker) 132.dp else PICTURE_BUBBLE - 8.dp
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
        if (failed) Waiting(size, { attempt++ }, "Try again") { Glyph(R.drawable.ic_refreshcw, "Try again", 22, Color.White) }
        else Waiting(size, ticket?.let { active -> { active.cancel(); requested = false } }, "Cancel") {
            ProgressRing(null, Color.White, 46.dp)
            if (ticket != null) Glyph(R.drawable.ic_x, "Cancel", 18, Color.White)
        }
        return true
    }
    val gesture = if (interactive) Modifier.combinedClickable(
        onClickLabel = if (gif) "Open GIF" else if (file.video) "Play video" else "View photo", onClick = open,
        onLongClickLabel = "Select message", onLongClick = select
    ) else Modifier
    val content: @Composable BoxScope.() -> Unit = {
        val animation = moving
        if (animation != null) AnimatedStickerView(animation, "Sticker", Modifier.fillMaxSize())
        else Image(bitmap.asImageBitmap(), if (sticker) "Sticker" else "Preview", Modifier.fillMaxSize(),
            contentScale = if (sticker) androidx.compose.ui.layout.ContentScale.Fit else androidx.compose.ui.layout.ContentScale.Crop)
        loop?.let { GifLoop(it, Modifier.fillMaxSize()) }
        // Loading the animation: a spinner over the still frame; "GIF" only if it couldn't be loaded.
        if (gif && loop == null) PictureDisc(44.dp, Modifier.align(Alignment.Center)) {
            if (loopFailed) Text("GIF", color = Color.White, style = MaterialTheme.typography.labelLarge)
            else CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.5.dp)
        }
        if (file.video && !gif) PictureDisc(if (tile) 36.dp else 54.dp, Modifier.align(Alignment.Center)) { Glyph(R.drawable.ic_play, size = if (tile) 16 else 24, color = Color.White) }
        if (look != null) {
            if (file.hd && file.image) HdBadge(Modifier.align(Alignment.TopStart))
            if (file.video && !gif) PictureChip(Modifier.align(Alignment.BottomStart)) {
                Glyph(R.drawable.ic_video, size = 15, color = Color.White)
                model.clipLengths[entry.id]?.let { ChipText(voiceClock(it)) }
            }
            look.stamp?.let { StampChip(it, Modifier.align(Alignment.BottomEnd)) }
        }
    }
    Box(frame.clip(if (sticker) androidx.compose.ui.graphics.RectangleShape else shape).then(gesture), content = content)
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
