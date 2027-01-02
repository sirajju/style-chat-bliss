package app.bliss.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * A day everyone in a chat waits for. Its name and date are an ordinary encrypted event message; the server only
 * knows which message that is and the number of the character beside it.
 */
internal data class Countdown(val message: String, val name: String, val start: Long, val who: Int, val expires: Long = 0) {
    /** Only ever append to [AppStyle.drawn]: these numbers are on the server. */
    val style get() = AppStyle.drawn.getOrElse(who) { AppStyle.Garden }
    fun day(zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochSecond(start).atZone(zone).toLocalDate()
    /** Null the day after, and when the message has disappeared. */
    fun left(today: LocalDate, now: Long = System.currentTimeMillis() / 1000, zone: ZoneId = ZoneId.systemDefault()): Long? =
        ChronoUnit.DAYS.between(today, day(zone)).takeIf { it >= 0 && (expires == 0L || expires > now) }
}

/** Noon, so that it is the same day for somebody many hours away. */
internal fun countdownStart(year: Int, month: Int, day: Int, zone: java.util.TimeZone = java.util.TimeZone.getDefault()) = localMidnight(year, month, day, zone) + 12 * 3600

internal fun countdownWords(days: Long) = when (days) { 0L -> "Today!"; 1L -> "Tomorrow"; else -> "$days days" }

internal fun Entry.countdown(who: Int): Countdown? = (card as? MessageCard.Event)?.takeIf { readable && !deleted }?.let { Countdown(id, it.name, it.start, who, expires) }

private val papers = listOf(0xFFF28B82, 0xFFFFD36B, 0xFF8ECFF6, 0xFFA8D878, 0xFFCDB6F5).map(::Color)

/** The scene of its character, clear behind the words. */
private fun DrawScope.countdownScene(style: AppStyle, dark: Boolean, time: Float?) {
    val sky = style.sky(dark)
    drawRect(sky)
    val scene = style.scene(dark)?.standing
    if (scene != null) { val one = size.height / (143 - scene.head).coerceAtLeast(84f); translate(size.width - 346 * one, size.height - 140 * one) { scale(one, one, Offset.Zero) { drawArt(scene, time ?: 0f) } } }
    drawRect(Brush.horizontalGradient(0f to sky, .53f to sky, .63f to sky.copy(alpha = 0f)))
}

private fun DrawScope.fallingPaper(time: Float) = repeat(22) { i ->
    val fall = (time / (2.6f + i % 5 * .35f) + i * 37 % 22 / 22f) % 1f
    translate(size.width * ((i * 53 % 101) / 101f), size.height * (fall * 1.25f - .12f)) {
        rotate(360 * fall + i * 40, Offset.Zero) { drawRect(papers[i % 5], Offset(-3 * density, -4 * density), Size(6 * density, 8 * density), alpha = .9f) }
    }
}

/** Under the header of the chat. [small] is one line, also while typing. */
@Composable
internal fun CountdownCard(item: Countdown, days: Long, small: Boolean, modifier: Modifier = Modifier, tap: () -> Unit) {
    val dark = night
    val ink = if (dark) Night.text else Look.ink
    val shape = RoundedCornerShape(if (small) 22.dp else 26.dp)
    val time = playing(Look.moving && !small)
    val date = remember(item.start) { item.day().format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL)) }
    val said = "${item.name}, ${countdownWords(days)}, $date"
    val frame = modifier.island(shape).clip(shape).clickable(onClickLabel = "Countdown options", role = Role.Button, onClick = tap).semantics(mergeDescendants = true) { contentDescription = said }
    if (small) Row(frame.background(item.style.sky(dark)).heightIn(min = 44.dp).padding(start = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Character(item.style, Mood.Happy, Modifier.padding(top = 4.dp).size(38.dp))
        Text(item.name, Modifier.weight(1f).padding(horizontal = 10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = webType.bodyMedium, color = ink)
        Text(countdownWords(days), style = webType.titleSmall, fontWeight = FontWeight.Bold, color = ink, maxLines = 1)
    } else Box(frame.heightIn(min = 112.dp)) {
        Canvas(Modifier.matchParentSize().clipToBounds()) {
            countdownScene(item.style, dark, time.floatValue)
            if (days == 0L) fallingPaper(time.floatValue)
        }
        Column(Modifier.align(Alignment.CenterStart).fillMaxWidth(.6f).padding(start = 18.dp, top = 12.dp, bottom = 12.dp)) {
            Text(countdownWords(days), style = webText(28, 34, FontWeight.ExtraBold), color = ink, maxLines = 1)
            Text(item.name, style = webType.titleSmall, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(date, style = webType.bodySmall, color = ink.copy(alpha = .75f), maxLines = 2)
        }
    }
}

/** Today's date, also when midnight passes with the chat open. */
@Composable
internal fun rememberToday(): LocalDate = produceState(LocalDate.now()) { while (true) { value = LocalDate.now(); delay(30_000) } }.value

/** What a tap on the card offers. [canChange] is false for members of a group who aren't admins. */
@Composable
internal fun CountdownMenu(open: Boolean, small: Boolean, canChange: Boolean, close: () -> Unit, resize: () -> Unit, show: () -> Unit, change: () -> Unit, remove: () -> Unit) =
    DropdownMenu(open, close) {
        fun then(what: () -> Unit) = { close(); what() }
        MenuAction(if (small) R.drawable.ic_arrowdown else R.drawable.ic_arrowup, if (small) "Show large" else "Show small", click = then(resize))
        MenuAction(R.drawable.ic_messagecircle, "Show the message", click = then(show))
        if (canChange) {
            MenuAction(R.drawable.ic_pencil, "Change countdown", click = then(change))
            MenuAction(R.drawable.ic_trash2, "Remove countdown", danger = true, click = then(remove))
        }
    }

@Composable
internal fun CountdownForm(chat: Chat, old: Countdown?, close: () -> Unit, done: (name: String, start: Long, who: Int) -> Unit) {
    val context = LocalContext.current
    val today = remember { LocalDate.now() }
    var name by remember { mutableStateOf(old?.name.orEmpty()) }
    var day by remember { mutableStateOf(old?.day()?.takeIf { it >= today } ?: today.plusDays(14)) }
    var who by remember { mutableIntStateOf(old?.who ?: AppStyle.drawn.indexOf(Look.style).coerceAtLeast(0)) }
    val picker = pickerTheme
    val label = day.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL))
    AlertDialog(onDismissRequest = close, title = { Text(if (old == null) "New countdown" else "Change countdown") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(name, { text -> name = text.filterNot(Char::isISOControl).take(120) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("What are you waiting for?") }, keyboardOptions = sentenceKeys)
            OutlinedButton({
                android.app.DatePickerDialog(context, picker, { _, y, m, d -> day = LocalDate.of(y, m + 1, d) }, day.year, day.monthValue - 1, day.dayOfMonth)
                    .apply { datePicker.minDate = today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }.show()
            }, Modifier.fillMaxWidth()) { Glyph(R.drawable.ic_calendar, size = 16); Text(label, Modifier.padding(start = 8.dp)) }
            Text("Who counts with you?", style = webType.labelLarge)
            AppStyle.drawn.chunked(4).forEachIndexed { row, styles -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                styles.forEachIndexed { i, style ->
                    val own = row * 4 + i
                    val on = own == who
                    val shape = RoundedCornerShape(16.dp)
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(shape).background(style.sky(night)).border(BorderStroke(if (on) 3.dp else 1.dp, if (on) MaterialTheme.colorScheme.primary else edge), shape)
                        .selectable(on, role = Role.RadioButton) { who = own }.semantics { contentDescription = style.name }, contentAlignment = Alignment.BottomCenter) {
                        Character(style, if (on) Mood.Happy else Mood.Plain, Modifier.fillMaxSize().padding(6.dp))
                    }
                }
            } }
            Text((when { chat.self -> ""; chat.group -> "Everyone here sees it, and admins can change or remove it. "; else -> "${chat.name} sees it too and can change or remove it. " }) +
                "The name and date are encrypted like a message." +
                if (chat.timer > 0) " Messages here disappear after a while, and the countdown with them." else "", style = webType.bodySmall, color = subtle)
        }
    }, confirmButton = {
        Button({ done(name.trim(), countdownStart(day.year, day.monthValue, day.dayOfMonth), who) }, enabled = name.isNotBlank()) { Text(if (old == null) "Add to chat" else "Save") }
    }, dismissButton = { TextButton(close) { Text("Cancel") } })
}
