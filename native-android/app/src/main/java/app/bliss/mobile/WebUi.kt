package app.bliss.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import app.bliss.prototype.design.BlissTokens

internal val night: Boolean @Composable get() = MaterialTheme.colorScheme.surface.luminance() < .5f
// Light values repointed to the redesign (Look.kt): teal retired to near-black ink, the accent is lime.
// Dark values mirror them (Night in Look.kt).
internal val sidebar: Color @Composable get() = if (night) Night.canvas else Look.canvas
internal val webPopover: Color @Composable get() = if (night) Night.raised else Color(BlissTokens.LightColors.popover)
internal val webCard: Color @Composable get() = if (night) Night.surface else Color(BlissTokens.LightColors.card)
internal val teal: Color @Composable get() = if (night) Night.text else Look.ink
internal val emerald: Color @Composable get() = Look.lime2
internal val selectedBg: Color @Composable get() = if (night) Night.limeTint else Look.limeTint
internal val selectedInk: Color @Composable get() = if (night) Night.onTint else Look.limeInk
/** Quiet marks: chevrons, empty rings, resting tabs. */
internal val faint: Color @Composable get() = if (night) Night.faint else Look.faint
/** Secondary words and icons that are still meant to be read. */
internal val soft: Color @Composable get() = if (night) Night.soft else Look.inkSoft
/** Another person's name on a quote. */
internal val quoteOther: Color @Composable get() = if (night) Color(0xffa9c8f0) else Color(0xff4b6f9c)
internal val subtle: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val edge: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
internal val actionBrush: Brush @Composable get() = Look.limeBrush

internal fun webText(size: Int, height: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontSize = size.sp, lineHeight = height.sp, fontWeight = weight, letterSpacing = 0.sp)
// CSS keeps the entire line box, including the leading on single-line text.
internal fun TextStyle.webLine() = copy(lineHeightStyle = androidx.compose.ui.text.style.LineHeightStyle(
    androidx.compose.ui.text.style.LineHeightStyle.Alignment.Center,
    androidx.compose.ui.text.style.LineHeightStyle.Trim.None
))

internal val webType = Typography(
    bodySmall = webText(12,16), bodyMedium = webText(14,20), bodyLarge = webText(16,24),
    titleSmall = webText(14,20,FontWeight.SemiBold), titleMedium = webText(16,24,FontWeight.SemiBold),
    titleLarge = webText(20,28,FontWeight.SemiBold), headlineSmall = webText(24,32,FontWeight.Bold),
    headlineMedium = webText(30,36,FontWeight.Bold), labelLarge = webText(14,20,FontWeight.Medium),
    labelMedium = webText(12,16,FontWeight.Medium), labelSmall = webText(11,16,FontWeight.Medium)
)

/** The logo: two voices, and the lighter part is where they meet. The launcher icon has the same paths (drawable/logo_front.xml). */
@Composable
internal fun BlissMark(size: Int) {
    val left = remember { PathParser().parsePathString("M40 27a19 19 0 1 1 0 38c-2 0-4-.3-5.8-.9l-9 3.6c-1.3.5-2.6-.7-2.2-2l2.1-7.3A19 19 0 0 1 40 27Z").toPath() }
    val right = remember { PathParser().parsePathString("M60 35a19 19 0 0 1 14.9 30.8l2.1 7.3c.4 1.3-.9 2.5-2.2 2l-9-3.6A19 19 0 1 1 60 35Z").toPath() }
    val both = remember { androidx.compose.ui.graphics.Path.combine(androidx.compose.ui.graphics.PathOperation.Intersect, left, right) }
    Canvas(Modifier.size(size.dp).clip(RoundedCornerShape(28)).background(Brush.linearGradient(listOf(Color(0xFF2A2F32), Color(0xFF111416))))) {
        drawContext.canvas.save()
        drawContext.canvas.scale(this.size.width / 100f, this.size.height / 100f)
        drawPath(left, Color(0xFF8BA033))
        drawPath(right, Color(0xFFCFE14F))
        drawPath(both, Color(0xFFF3F9C4))
        drawContext.canvas.restore()
    }
}

@Composable
internal fun Glyph(icon: Int, label: String? = null, size: Int = 20, color: Color = subtle) {
    Icon(painterResource(icon), label, Modifier.size(size.dp), tint = color)
}

@Composable
internal fun Tool(icon: Int, label: String, enabled: Boolean = true, size: Int = 20, box: Int = 40,
                  color: Color = subtle, modifier: Modifier = Modifier, /** What holding it does, and its name. */ hold: Pair<String, () -> Unit>? = null, click: () -> Unit) {
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    Box(modifier.size(box.dp).clip(RoundedCornerShape(10.dp))
        .then(if (hold == null) Modifier.clickable(enabled = enabled, role = Role.Button, onClick = click)
            else Modifier.combinedClickable(enabled = enabled, role = Role.Button, onLongClickLabel = hold.first, onLongClick = hold.second, onClick = click)), contentAlignment = Alignment.Center) {
        Glyph(icon, label, size, if (enabled) color else color.copy(alpha = .45f))
    }
}

@Composable
internal fun PanelTitle(title: String, back: () -> Unit, enabled: Boolean = true,
                        actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BackButton(enabled, back)
        Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = webType.titleLarge)
        actions()
    }
}

/** The round Back button on every page header. */
@Composable
internal fun BackButton(enabled: Boolean = true, back: () -> Unit) = Tool(R.drawable.ic_arrowleft, "Back", enabled, 20, 42,
    MaterialTheme.colorScheme.onSurface, Modifier.clip(androidx.compose.foundation.shape.CircleShape)
        .background(MaterialTheme.colorScheme.surface).border(1.dp, edge, androidx.compose.foundation.shape.CircleShape), click = back)

/** The keyboard opens with its shift on for the first letter of each sentence. What is typed is never changed. */
internal val sentenceKeys = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences)

/** The same for the first letter of each word, for people's names. */
internal val nameKeys = KeyboardOptions(capitalization = KeyboardCapitalization.Words)

@Composable
internal fun WebInput(value: String, placeholder: String, modifier: Modifier = Modifier,
                      enabled: Boolean = true, type: KeyboardType = KeyboardType.Text, height: Int = 44,
                      icon: Int? = null, radius: Int = 16, font: Int = 15,
                      search: (() -> Unit)? = null, caps: KeyboardCapitalization = KeyboardCapitalization.None, change: (String) -> Unit) {
    val password = type == KeyboardType.Password
    var reveal by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(radius.dp)
    Row(modifier.heightIn(min = height.dp).background(MaterialTheme.colorScheme.surface, shape)
        .border(1.dp, edge, shape).padding(start = 14.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Glyph(icon, size = 16, color = faint)
            Spacer(Modifier.width(12.dp))
        }
        val style = webText(font, if (font >= 15) 22 else 20)
        BasicTextField(value, change, Modifier.weight(1f).padding(vertical = if (height == 40) 8.dp else 10.dp), enabled = enabled,
            singleLine = true, textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
            keyboardOptions = KeyboardOptions(capitalization = caps, keyboardType = type,
                imeAction = if (search != null) ImeAction.Search else ImeAction.Default),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { search?.invoke() }),
            visualTransformation = if (password && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
            cursorBrush = SolidColor(teal), decorationBox = { input ->
                Box {
                    if (value.isEmpty()) Text(placeholder, style = style, color = subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    input()
                }
            })
        if (password) Tool(if (reveal) R.drawable.ic_eyeoff else R.drawable.ic_eye,
            if (reveal) "Hide password" else "Show password", enabled, 16, 36) { reveal = !reveal }
        if (icon == R.drawable.ic_search && value.isNotEmpty())
            Tool(R.drawable.ic_x, "Clear search", enabled, 16, 32) { change("") }
    }
}

@Composable
internal fun ActionButton(text: String, enabled: Boolean, busy: Boolean = false, action: () -> Unit) {
    Button(action, Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = enabled && !busy,
        colors = if (busy) ButtonDefaults.buttonColors(disabledContainerColor = MaterialTheme.colorScheme.primary,
            disabledContentColor = MaterialTheme.colorScheme.onPrimary) else ButtonDefaults.buttonColors()) {
        if (busy) ButtonSpinner()
        Text(text, style = webText(15, 20, FontWeight.SemiBold))
    }
}

/** A small spinner placed before a button's label while its action runs, so a tap never looks ignored. */
@Composable
internal fun ButtonSpinner(color: Color = androidx.compose.material3.LocalContentColor.current) {
    androidx.compose.material3.CircularProgressIndicator(Modifier.padding(end = 8.dp).size(16.dp), color = color, strokeWidth = 2.dp)
}

// Keep the launching screen mounted so closing a sheet restores its scroll position.
@Composable
internal fun PanelDialog(inset: Int, radius: Int, close: () -> Unit, maxWidthDp: Int = 512, content: @Composable () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = close,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.imePadding().padding(horizontal = inset.dp)) {
            Surface(Modifier.widthIn(max = maxWidthDp.dp).fillMaxWidth().heightIn(max = maxHeight * .9f),
                shape = RoundedCornerShape(radius.dp), color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, edge)) { content() }
        }
    }
}

/** A floating panel, or the same content shown in place as a tab page. */
@Composable
internal fun PanelOrPage(inline: Boolean, inset: Int, radius: Int, close: () -> Unit, content: @Composable () -> Unit) {
    if (inline) Box(Modifier.fillMaxSize()) { content() } else PanelDialog(inset, radius, close, content = content)
}

@Composable
internal fun PanelHeading(title: String, enabled: Boolean, close: () -> Unit, centered: Boolean = false) {
    Box(Modifier.fillMaxWidth()) {
        Text(title, Modifier.align(if (centered) Alignment.Center else Alignment.CenterStart)
            .padding(start = if (centered) 24.dp else 0.dp, end = 24.dp),
            style = webText(18, 20, FontWeight.Bold).webLine(), maxLines = 2, overflow = TextOverflow.Ellipsis)
        Tool(R.drawable.ic_x, "Close", enabled, 16, 32, modifier = Modifier.align(Alignment.CenterEnd)
            .offset(x = 8.dp), click = close)
    }
}

@Composable
internal fun ActionMenu(close: () -> Unit, width: Int, radius: Int, above: Boolean = false,
                        scroll: androidx.compose.foundation.ScrollState = androidx.compose.foundation.rememberScrollState(),
                        content: @Composable ColumnScope.() -> Unit) {
    if (LocalPagesInline.current) {
        Surface(Modifier.width(width.dp), RoundedCornerShape(radius.dp), webPopover, border = BorderStroke(1.dp, edge)) { Column(content = content) }
        return
    }
    DropdownMenu(true, close, Modifier.width(width.dp),
        offset = DpOffset(0.dp, if (above) 8.dp else 4.dp), scrollState = scroll,
        shape = RoundedCornerShape(radius.dp), containerColor = webPopover,
        border = BorderStroke(1.dp, edge), content = content)
}
