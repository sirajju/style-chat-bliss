package app.bliss.mobile

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.bliss.prototype.design.BlissTokens

/** The app's colours, shared by the activity and the screenshot tests. */
internal fun blissColors(dark: Boolean) = if (dark) androidx.compose.material3.darkColorScheme(
        primary = Color(0xFF5EEAD4), onPrimary = Color(0xFF00382E),
        background = Color(BlissTokens.DarkColors.background), onBackground = Color(BlissTokens.DarkColors.foreground),
        surfaceContainerLowest = Color(0xFF080F13), surfaceContainerLow = Color(0xFF131D23),
        surfaceContainer = Color(0xFF192329), surfaceContainerHigh = Color(0xFF202B32),
        surfaceContainerHighest = Color(0xFF27353D), surfaceTint = Color(0xFF5EEAD4),
        secondary = Color(0xFF9BCCC3), onSecondary = Color(0xFF003730),
        primaryContainer = Color(0xFF0B5446), onPrimaryContainer = Color(0xFFE3FFF8),
        secondaryContainer = Color(0xFF164D46), onSecondaryContainer = Color(0xFFD1FFF3),
        outline = Color(0xFF71848C), outlineVariant = Color(0xFF283239),
        surface = Color(BlissTokens.DarkColors.background),
        onSurface = Color(BlissTokens.DarkColors.foreground),
        surfaceVariant = Color(BlissTokens.DarkColors.secondary),
        onSurfaceVariant = Color(BlissTokens.DarkColors.mutedForeground)
    ) else redesignLight() // Light is the redesign's Android-only look (see Look.kt); teal retired.

@Composable
internal fun BlissTheme(palette: ColorScheme, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = palette, typography = webType, shapes = Shapes(
        extraSmall = RoundedCornerShape(14.dp), small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(18.dp), extraLarge = RoundedCornerShape(26.dp)), content = content)
