package app.bliss.mobile

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import app.bliss.prototype.design.BlissTokens

/*
 * What every message card is built from, so that they all look alike. The bubble itself is the card: nothing is boxed
 * inside it again. Pictures and maps run to its edge, everything else sits on one kind of tile with one kind of button.
 */

/** The bubble a card stands in: its colours, its padding and which corner has the tail. */
@Immutable
internal class BubbleTone(val own: Boolean, val tile: Color, val accent: Color, val muted: Color, val padX: Dp = 15.dp, val padY: Dp = 10.dp,
                          /** Something stands above the card: a name, a quote. */ val headed: Boolean = false, val tail: Boolean = true)

internal val LocalBubble = compositionLocalOf { BubbleTone(false, Color.Unspecified, Color.Unspecified, Color.Unspecified) }

@Composable
internal fun bubbleTone(own: Boolean, palette: BlissTokens.BubblePalette, padX: Dp = 15.dp, padY: Dp = 10.dp, headed: Boolean = false, tail: Boolean = true) =
    BubbleTone(own, panel(own), if (!own) accentInk else if (night) Color(palette.wave) else lerp(Color(palette.wave), Color.Black, .35f),
        if (own) Color(palette.muted) else subtle, padX, padY, headed, tail)

/** The width of a picture bubble, and of what is inside a card's padding. */
internal val PICTURE_BUBBLE = 276.dp
internal val CARD_WIDTH = 256.dp
private val INSET = 4.dp

/** Draws past the bubble's padding: [x] to both sides, [top] and [bottom] up and down. */
internal fun Modifier.bleed(x: Dp, top: Dp = 0.dp, bottom: Dp = 0.dp) = layout { measurable, constraints ->
    val dx = x.roundToPx()
    val up = top.roundToPx()
    val down = bottom.roundToPx()
    val child = measurable.measure(constraints.offset(2 * dx, up + down))
    layout(constraints.constrainWidth(child.width - 2 * dx), constraints.constrainHeight(child.height - up - down)) { child.place(-dx, -up) }
}

/** Lays a picture along the bubble's edge, with the same thin rim on every free side. [foot]: nothing comes under it. */
@Composable
internal fun Modifier.pictureEdge(foot: Boolean): Modifier {
    val tone = LocalBubble.current
    return bleed(tone.padX - INSET, if (tone.headed) 0.dp else tone.padY - INSET, if (foot) tone.padY - INSET else 0.dp)
}

/** The bubble's own corners, seen from inside the rim. */
@Composable
internal fun pictureShape(foot: Boolean): Shape {
    val tone = LocalBubble.current
    val tail = if (foot && tone.tail) 4.dp else 18.dp
    return RoundedCornerShape(18.dp, 18.dp, if (tone.own) tail else 18.dp, if (tone.own) 18.dp else tail)
}

/** When a message was sent, how far it got, and its small marks (timer, pin, star). */
internal class Stamp(val time: String, val status: String = "", val marks: List<Int> = emptyList())

/** The stamp on its own at the end of a card's last line. */
@Composable
internal fun StampLine(stamp: Stamp, modifier: Modifier = Modifier) =
    TimedMessage(AnnotatedString(""), stamp.time, LocalBubble.current.muted, stamp.status, Color.Unspecified, stamp.marks, modifier)

/** A small dark label on a picture. */
@Composable
internal fun PictureChip(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.padding(8.dp).height(24.dp).background(Color(0xB80F1211), CircleShape).padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)

@Composable
internal fun ChipText(text: String) = Text(text, color = Color.White, style = webText(12, 16).webLine(), maxLines = 1)

@Composable
internal fun StampChip(stamp: Stamp, modifier: Modifier = Modifier) = PictureChip(modifier) {
    stamp.marks.forEach { Glyph(it, size = 12, color = Color.White) }
    ChipText(stamp.time)
    receiptIcon(stamp.status)?.let { Glyph(it, stamp.status, 15, if (stamp.status == "read") Color(0xFF8CCBFA) else Color.White) }
}

/** The round dark button in the middle of a picture: play, load, try again. */
@Composable
internal fun PictureDisc(size: Dp = 54.dp, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.size(size).background(Color(0xB80F1211), CircleShape), contentAlignment = Alignment.Center, content = content)

/** The leading square of a card: a file's type, an event's day, a symbol. */
@Composable
internal fun CardTile(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.size(46.dp).background(LocalBubble.current.tile, RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center, content = content)

/** A card's main action, or one of its answers. [on] is the answer that was given. */
@Composable
internal fun CardButton(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, on: Boolean = false, busy: Boolean = false, click: () -> Unit) {
    val ink = if (on) onTeal else LocalContentColor.current
    Row(modifier.height(42.dp).clip(CircleShape).background(if (on) teal else LocalBubble.current.tile)
        .clickable(enabled = enabled, role = Role.Button, onClick = click).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        if (busy) ButtonSpinner(ink)
        Text(label, style = webType.labelLarge.webLine(), fontWeight = FontWeight.SemiBold, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** What sits on a fill of [teal]. */
internal val onTeal: Color @Composable get() = if (night) Look.ink else Color.White

/** A card's round button. [strong] for playing, quiet for copying, saving, adding. */
@Composable
internal fun CardRound(label: String, enabled: Boolean = true, strong: Boolean = false, click: () -> Unit, content: @Composable BoxScope.(Color) -> Unit) =
    Box(Modifier.size(42.dp).clip(CircleShape).background(if (strong) teal else LocalBubble.current.tile)
        .clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = click).semantics { contentDescription = label },
        contentAlignment = Alignment.Center) { content(if (strong) onTeal else LocalContentColor.current) }

/** A turning or filling ring with what a tap does in the middle. [percent] null or 0: it only turns. */
@Composable
internal fun BoxScope.ProgressRing(percent: Int?, color: Color, size: Dp = 36.dp) {
    if (percent != null && percent in 1..99) CircularProgressIndicator({ percent / 100f }, Modifier.size(size).align(Alignment.Center), color = color,
        strokeWidth = 2.5.dp, trackColor = color.copy(alpha = .2f))
    else CircularProgressIndicator(Modifier.size(size).align(Alignment.Center), color = color, strokeWidth = 2.5.dp)
}

/** A file: its type on the tile, its name, and its size on one line with the time. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun FileCard(name: AnnotatedString, detail: String, enabled: Boolean, stamp: (@Composable () -> Unit)?, click: (() -> Unit)?, hold: (() -> Unit)?,
                      action: (@Composable () -> Unit)? = null) {
    val ext = name.text.substringAfterLast('.', "").uppercase().take(4)
    Row(Modifier.width(CARD_WIDTH).then(if (click == null) Modifier else Modifier.combinedClickable(enabled = enabled, onClickLabel = "Save ${name.text}",
        onLongClick = hold, onClick = click)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CardTile {
            if (ext.isEmpty() || ext.any { !it.isLetterOrDigit() }) Glyph(R.drawable.ic_filetext, size = 20, color = LocalBubble.current.accent)
            // The tile keeps its size, so its letters do too, whatever the text size of the phone.
            else Text(ext, color = LocalBubble.current.accent, style = webText(12, 16, FontWeight.Bold).webLine(), maxLines = 1,
                fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { 12.dp.toSp() })
        }
        CardWords(name, detail, stamp, Modifier.weight(1f))
        action?.invoke()
    }
}

/** A card's name with one quiet line under it, which the time shares. */
@Composable
internal fun CardWords(title: AnnotatedString, detail: String, stamp: (@Composable () -> Unit)?, modifier: Modifier = Modifier, lines: Int = 2) = Column(modifier) {
    Text(title, maxLines = lines, overflow = TextOverflow.Ellipsis, style = webType.bodyLarge.webLine(), fontWeight = FontWeight.SemiBold)
    @Composable fun Detail(modifier: Modifier) = Text(detail, modifier, maxLines = 1, overflow = TextOverflow.Ellipsis, style = webType.bodySmall.webLine(), color = LocalBubble.current.muted)
    if (largeText) {
        Detail(Modifier)
        if (stamp != null) Box(Modifier.align(Alignment.End)) { stamp() }
    } else Row(verticalAlignment = Alignment.CenterVertically) {
        Detail(Modifier.weight(1f))
        stamp?.invoke()
    }
}

/** The phone's text size is set so large that side by side no longer fits. */
internal val largeText: Boolean @Composable get() = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f

/** The mark of a view-once photo or video, as on the send page. */
@Composable
internal fun OnceMark(color: Color) = Box(Modifier.size(22.dp).border(2.dp, color, CircleShape), contentAlignment = Alignment.Center) {
    Text("1", style = webText(12, 14, FontWeight.Bold).webLine(), color = color)
}

/** What a view-once row says: the name of what it is, then what happened to it. Null for every other message. */
internal fun onceWords(entry: Entry): Pair<String, String>? = when {
    entry.deleted || entry.system || entry.readable || entry.media != null || entry.card != null -> null
    entry.once != null -> (if (entry.once.video) "Video" else "Photo") to "View once"
    entry.text == "View once · Video" -> "Video" to "View once"
    entry.text == "View once · Photo" -> "Photo" to "View once"
    entry.text == "Opened · Video" -> "Video" to "Opened"
    entry.text == "Opened · Photo" -> "Photo" to "Opened"
    entry.text == "Opened" -> "View once" to "Opened"
    else -> null
}

/** A view-once message in the chat list and in notifications. Null for every other message. */
internal fun oncePreview(entry: Entry): String? = onceWords(entry)?.let { (what, _) -> if (what == "Video") "🎥 View once video" else "📷 View once photo" }

/** Every message that shows what it is can get a reaction; a view-once one can, before and after it is opened. */
internal val Entry.canReact get() = !deleted && !system && (readable || onceWords(this) != null)

/** A quoted message in one line: a small symbol for what isn't text, and its words. */
internal fun quoteWords(entry: Entry): Pair<Int?, String> {
    val file = entry.media
    val card = entry.card
    onceWords(entry)?.let { return R.drawable.ic_eye to "View once" }
    return when {
        file == null && card == null -> null to entry.text.ifBlank { "Message" }
        file != null -> when {
            file.kind == "sticker" -> R.drawable.ic_sticker to "Sticker"
            file.kind == "gif" -> R.drawable.ic_image to "GIF"
            file.image -> R.drawable.ic_image to "Photo"
            file.video -> R.drawable.ic_video to "Video"
            file.playable && file.voiceNote -> R.drawable.ic_mic to "Voice message"
            file.playable -> R.drawable.ic_headphones to file.name
            else -> R.drawable.ic_filetext to file.name
        }
        card is MessageCard.Contact -> R.drawable.ic_user to card.name
        card is MessageCard.Place -> R.drawable.ic_mappin to card.label.ifBlank { "Location" }
        card is MessageCard.Event -> R.drawable.ic_calendar to card.name
        else -> null to checkNotNull(card).title
    }.let { (icon, words) -> icon to entry.text.ifBlank { words } }
}

/** A message being answered: who wrote it, its words, and its picture when there is one. */
@Composable
internal fun QuoteBlock(author: String?, icon: Int?, words: String, modifier: Modifier = Modifier, lines: Int = 2, radius: Dp = 14.dp,
                        picture: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    val tone = LocalBubble.current
    Row(modifier.clip(RoundedCornerShape(radius)).background(tone.tile).heightIn(min = 44.dp).padding(start = 12.dp, end = if (trailing != null) 2.dp else 8.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f, fill = trailing != null)) {
            if (author != null) Text(author, style = webType.labelMedium.webLine(), fontWeight = FontWeight.SemiBold, color = tone.accent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (icon != null) Glyph(icon, size = 14, color = tone.muted)
                Text(words, maxLines = lines, overflow = TextOverflow.Ellipsis, style = chatStyle(webType.bodySmall.webLine()), color = tone.muted)
            }
        }
        if (picture != null) Box(Modifier.padding(start = 10.dp).size(40.dp).clip(RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) { picture() }
        trailing?.invoke()
    }
}

@Composable
internal fun SmallPicture(bitmap: Bitmap) = Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)

/** A line of news between the messages (a call, an answer, a changed setting): a small centred pill like the day above it. */
@Composable
internal fun ChatNote(icon: Int?, text: String, time: String? = null, tint: Color = subtle, quiet: Boolean = false) =
    Box(Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(18.dp), color = webCard, border = androidx.compose.foundation.BorderStroke(1.dp, edge)) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (icon != null) Glyph(icon, size = 15, color = tint)
                Text(text, Modifier.weight(1f, fill = false), style = webType.labelMedium.webLine(), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    color = if (quiet) subtle else MaterialTheme.colorScheme.onSurface)
                if (time != null) Text(time, style = webType.labelMedium.webLine(), color = subtle)
            }
        }
    }
