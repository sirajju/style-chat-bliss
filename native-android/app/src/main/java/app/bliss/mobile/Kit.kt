package app.bliss.mobile

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

/*
 * The redesign's shared pieces: every settings, info and list screen is built from these, so they look and behave alike.
 * White rounded cards on the canvas, rows with a hairline between them, near-black actions, lime only for "on".
 */

/** Accent-coloured words. The lime itself is too light to read as text on white. */
internal val accentInk: Color @Composable get() = if (night) Night.lime else Look.limeText
/** What sits on a fill of [accentInk]. */
internal val onAccent: Color @Composable get() = if (night) Look.limeInk else Color.White

/** The panel inside a message bubble (quote, file, place, link): soft white on your own lime bubble, faint grey on a white one. */
@Composable
internal fun panel(own: Boolean): Color = when {
    night -> Color.White.copy(alpha = if (own) .1f else .06f)
    own -> Color.White.copy(alpha = .55f)
    else -> Look.ink.copy(alpha = .06f)
}

private val cardShape = RoundedCornerShape(18.dp)

/** A titled card of rows. Each row draws its own hairline underneath; the card crops the last one. */
@Composable
internal fun SettingsCard(title: String? = null, inset: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    if (title != null) CardTitle(title, inset)
    Box(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = if (title != null) 0.dp else 6.dp)
        .clip(cardShape).background(MaterialTheme.colorScheme.surface).border(1.dp, edge, cardShape)) {
        Column(Modifier.fillMaxWidth().layout { measurable, constraints ->
            val card = measurable.measure(constraints)
            layout(card.width, (card.height - 1.dp.roundToPx()).coerceAtLeast(0)) { card.place(0, 0) }
        }, content = content)
    }
}

@Composable
internal fun CardTitle(title: String, inset: Dp = 12.dp) =
    Text(title, Modifier.padding(start = inset + 14.dp, end = inset + 14.dp, top = 18.dp, bottom = 8.dp),
        style = webText(13, 18, FontWeight.SemiBold), color = subtle)

/** Small print under a card. */
@Composable
internal fun CardNote(text: String, color: Color = subtle, inset: Dp = 12.dp) =
    Text(text, Modifier.padding(horizontal = inset + 14.dp, vertical = 10.dp), style = webType.bodySmall, color = color)

@Composable
internal fun Modifier.rowLine(start: Dp = 14.dp): Modifier {
    val line = edge
    return drawBehind { drawLine(line, Offset(start.toPx(), size.height - .5.dp.toPx()), Offset(size.width, size.height - .5.dp.toPx()), 1.dp.toPx()) }
}

/** The soft square behind a row's icon. */
@Composable
internal fun IconTile(icon: Int, danger: Boolean = false, tint: Color? = null) =
    Box(Modifier.size(38.dp).clip(RoundedCornerShape(11.dp)).background(if (danger) MaterialTheme.colorScheme.error.copy(alpha = .1f)
        else MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        Glyph(icon, size = 20, color = tint ?: if (danger) MaterialTheme.colorScheme.error else soft)
    }

/** One row in a card. [trailing] replaces the chevron; the whole row stays the touch target. */
@Composable
internal fun SettingLink(icon: Int?, label: String, detail: String, enabled: Boolean, danger: Boolean = false,
                         trailing: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowLine(if (icon == null) 14.dp else 66.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (icon != null) IconTile(icon, danger)
        RowText(label, detail, Modifier.weight(1f), if (danger) MaterialTheme.colorScheme.error else null)
        if (trailing != null) trailing() else if (!danger) Glyph(R.drawable.ic_chevronright, size = 18, color = faint)
    }
}

@Composable
internal fun RowText(label: String, detail: String, modifier: Modifier = Modifier, color: Color? = null) = Column(modifier) {
    Text(label, style = webType.bodyLarge.webLine(), color = color ?: MaterialTheme.colorScheme.onSurface)
    if (detail.isNotBlank()) Text(detail, Modifier.padding(top = 1.dp), style = webText(13, 18), color = subtle)
}

/** A row with a switch: tapping anywhere on it flips the switch. */
@Composable
internal fun SettingSwitch(label: String, detail: String, checked: Boolean, enabled: Boolean, icon: Int? = null, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().rowLine(if (icon == null) 14.dp else 66.dp).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change)
        .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (icon != null) IconTile(icon)
        RowText(label, detail, Modifier.weight(1f))
        Switch(checked, null, enabled = enabled, colors = switchColors())
    }
}

@Composable
internal fun switchColors() = SwitchDefaults.colors(
    checkedTrackColor = Look.lime2, checkedThumbColor = Color.White, checkedBorderColor = Look.lime2,
    uncheckedTrackColor = if (night) Night.high else Color(0xffe3e7e1), uncheckedThumbColor = if (night) Night.muted else Color.White,
    uncheckedBorderColor = if (night) Night.high else Color(0xffe3e7e1),
    disabledCheckedTrackColor = Look.lime2.copy(alpha = .4f), disabledCheckedThumbColor = Color.White,
    disabledUncheckedTrackColor = if (night) Night.raised else Color(0xffeceeea), disabledUncheckedThumbColor = if (night) Night.faint else Color.White, disabledUncheckedBorderColor = Color.Transparent)

/** The round mark for "picked": a dark disc with a lime tick, or an empty ring. */
@Composable
internal fun PickMark(on: Boolean, size: Int = 22) {
    val fill by animateColorAsState(if (on) teal else Color.Transparent, tween(140), label = "pick")
    Box(Modifier.size(size.dp).clip(CircleShape).background(fill).border(if (on) 0.dp else 1.5.dp, if (on) Color.Transparent else faint, CircleShape),
        contentAlignment = Alignment.Center) { if (on) Box(Modifier.popIn()) { Glyph(R.drawable.ic_check, size = size * 6 / 10, color = if (night) Look.ink else Look.lime1) } }
}

/** One of several choices: a label and the round mark. Used in cards and in dialogs ([side] is the inner padding). */
@Composable
internal fun Choice(label: String, selected: Boolean, enabled: Boolean = true, detail: String = "", side: Dp = 14.dp,
                    font: androidx.compose.ui.text.font.FontFamily? = null, pick: () -> Unit) {
    Row(Modifier.fillMaxWidth().then(if (side > 0.dp) Modifier.rowLine(side) else Modifier.clip(RoundedCornerShape(12.dp)))
        .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = pick)
        .heightIn(min = 48.dp).padding(horizontal = side, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = webType.bodyLarge.webLine(), fontFamily = font, color = MaterialTheme.colorScheme.onSurface)
            if (detail.isNotBlank()) Text(detail, style = webText(13, 18), color = subtle)
        }
        PickMark(selected)
    }
}

/** Filter pills: the picked one is near-black, as in the chat list. */
@Composable
internal fun Pill(label: String, on: Boolean, enabled: Boolean = true, click: () -> Unit) {
    val fill by animateColorAsState(if (on) teal else MaterialTheme.colorScheme.surface, tween(160), label = "pill")
    Text(label, Modifier.clip(CircleShape).background(fill).border(1.dp, if (on) Color.Transparent else edge, CircleShape)
        .selectable(on, enabled = enabled, role = Role.Tab, onClick = click).padding(horizontal = 14.dp, vertical = 8.dp),
        style = webType.labelLarge.webLine(), color = if (on) MaterialTheme.colorScheme.onPrimary else subtle)
}

/** What a list shows when it has nothing: a soft disc, a short title and what to do next. */
@Composable
internal fun EmptyState(icon: Int, title: String, detail: String = "", modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.riseIn().fillMaxWidth().padding(horizontal = 32.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(selectedBg), contentAlignment = Alignment.Center) {
            Glyph(icon, size = 28, color = selectedInk)
        }
        Text(title, Modifier.padding(top = 16.dp), style = webType.titleMedium, textAlign = TextAlign.Center)
        if (detail.isNotBlank()) Text(detail, Modifier.padding(top = 4.dp), style = webType.bodyMedium, color = subtle, textAlign = TextAlign.Center)
        if (action != null) Box(Modifier.padding(top = 16.dp)) { action() }
    }
}

/** A person or chat in a card or picker. */
@Composable
internal fun PersonRow(model: BlissModel, name: String, avatar: String, detail: String = "", enabled: Boolean = true, size: Int = 44,
                       line: Boolean = true, trailing: @Composable RowScope.() -> Unit = {}, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().then(if (line) Modifier.rowLine((28 + size).dp) else Modifier).clickable(enabled = enabled, onClick = click)
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(model, name, avatar, size)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(name, style = webType.bodyLarge.webLine(), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
            if (detail.isNotBlank()) Text(detail, style = webText(13, 18), color = subtle, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

/** The theme for the system's own date and time pickers. */
internal val pickerTheme: Int @Composable get() = if (night) R.style.BlissPickerDark else R.style.BlissPickerLight

/**
 * Bliss's dialog. It has Material's name on purpose: a declaration in this package wins over the star import, so every
 * dialog in the app gets the same white, softly rounded card without repeating its colours at each call.
 */
@Composable
internal fun AlertDialog(onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit, modifier: Modifier = Modifier,
                         dismissButton: @Composable (() -> Unit)? = null, icon: @Composable (() -> Unit)? = null,
                         title: @Composable (() -> Unit)? = null, text: @Composable (() -> Unit)? = null,
                         containerColor: Color = MaterialTheme.colorScheme.surface) =
    if (LocalPagesInline.current) Surface(Modifier.padding(24.dp), RoundedCornerShape(26.dp), containerColor, MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            icon?.invoke()
            title?.let { ProvideTextStyle(webType.titleLarge, it) }
            text?.let { CompositionLocalProvider(LocalContentColor provides if (night) MaterialTheme.colorScheme.onSurfaceVariant else Look.inkSoft, content = it) }
            Column(Modifier.align(Alignment.End), horizontalAlignment = Alignment.End) { dismissButton?.invoke(); confirmButton() }
        }
    } else androidx.compose.material3.AlertDialog(onDismissRequest, confirmButton, modifier, dismissButton, icon,
        title?.let { { ProvideTextStyle(webType.titleLarge, it) } }, text, RoundedCornerShape(26.dp), containerColor,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = soft, tonalElevation = 0.dp)
