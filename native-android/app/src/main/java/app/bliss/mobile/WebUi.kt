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
internal val sidebar: Color @Composable get() = Color(if (night) BlissTokens.DarkColors.sidebarBackground else BlissTokens.LightColors.sidebarBackground)
internal val webPopover: Color @Composable get() = Color(if (night) BlissTokens.DarkColors.popover else BlissTokens.LightColors.popover)
internal val webCard: Color @Composable get() = Color(if (night) BlissTokens.DarkColors.card else BlissTokens.LightColors.card)
internal val teal: Color @Composable get() = Color(if (night) 0xff5eead4 else 0xff0f766e)
internal val emerald: Color @Composable get() = Color(if (night) 0xff34d399 else 0xff059669)
internal val selectedBg: Color @Composable get() = Color(if (night) 0xff203f3d else 0xffe1f2ed)
internal val selectedInk: Color @Composable get() = Color(if (night) 0xffb7eee1 else 0xff075c50)
internal val subtle: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val edge: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
internal val actionBrush get() = Brush.horizontalGradient(listOf(Color(0xff10b981), Color(0xff14b8a6)))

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

// Original 32-unit paths from src/components/BlissLogo.tsx.
@Composable
internal fun BlissMark(size: Int) {
    val start = teal
    val end = if (night) Color(0xff2dd4bf) else Color(0xff115e59)
    val ink = if (night) Color(0xff042f2e) else Color.White
    val bubble = remember { PathParser().parsePathString("M16 7.5c-5.1 0-9 3.4-9 7.8 0 2.3 1.1 4.3 2.9 5.7l-.8 3.4 3.8-1.9c1 .3 2 .5 3.1.5 5.1 0 9-3.4 9-7.7S21.1 7.5 16 7.5Z").toPath() }
    val spark = remember { PathParser().parsePathString("M16 11.2l1 2.6 2.6 1-2.6 1-1 2.6-1-2.6-2.6-1 2.6-1Z").toPath() }
    Canvas(Modifier.size(size.dp).clip(RoundedCornerShape(28)).background(Brush.linearGradient(listOf(start,end)))) {
        drawContext.canvas.save()
        drawContext.canvas.scale(this.size.width / 32f, this.size.height / 32f)
        drawPath(bubble, ink)
        drawPath(spark, start)
        drawContext.canvas.restore()
    }
}

@Composable
internal fun Glyph(icon: Int, label: String? = null, size: Int = 20, color: Color = subtle) {
    Icon(painterResource(icon), label, Modifier.size(size.dp), tint = color)
}

@Composable
internal fun Tool(icon: Int, label: String, enabled: Boolean = true, size: Int = 20, box: Int = 40,
                  color: Color = subtle, modifier: Modifier = Modifier, click: () -> Unit) {
    Box(modifier.size(box.dp).clip(RoundedCornerShape(10.dp))
        .clickable(enabled = enabled, role = Role.Button, onClick = click), contentAlignment = Alignment.Center) {
        Glyph(icon, label, size, if (enabled) color else color.copy(alpha = .45f))
    }
}

@Composable
internal fun PanelTitle(title: String, back: () -> Unit, enabled: Boolean = true,
                        actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tool(R.drawable.ic_arrowleft, "Back", enabled, 18, click = back)
        Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = webType.titleLarge)
        actions()
    }
    HorizontalDivider()
}

@Composable
internal fun WebInput(value: String, placeholder: String, modifier: Modifier = Modifier,
                      enabled: Boolean = true, type: KeyboardType = KeyboardType.Text, height: Int = 44,
                      icon: Int? = null, radius: Int = 12, font: Int = 14,
                      search: (() -> Unit)? = null, change: (String) -> Unit) {
    val password = type == KeyboardType.Password
    var reveal by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(radius.dp)
    Row(modifier.heightIn(min = height.dp).background(MaterialTheme.colorScheme.surface, shape)
        .border(1.dp, edge, shape).padding(start = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Glyph(icon, size = 16, color = Color(0xff9ca3af))
            Spacer(Modifier.width(12.dp))
        }
        val style = webText(font, if (font == 16) 24 else 20)
        BasicTextField(value, change, Modifier.weight(1f).padding(vertical = if (height == 40) 8.dp else 10.dp), enabled = enabled,
            singleLine = true, textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
            keyboardOptions = KeyboardOptions(keyboardType = type,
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
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).background(actionBrush)
        .clickable(enabled = enabled && !busy, role = Role.Button, onClick = action), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (busy) ButtonSpinner(Color.White)
            Text(text, color = Color.White, style = webType.labelLarge)
        }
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
                        content: @Composable ColumnScope.() -> Unit) {
    DropdownMenu(true, close, Modifier.width(width.dp),
        offset = DpOffset(0.dp, if (above) 8.dp else 4.dp),
        shape = RoundedCornerShape(radius.dp), containerColor = webPopover,
        border = BorderStroke(1.dp, edge), content = content)
}
