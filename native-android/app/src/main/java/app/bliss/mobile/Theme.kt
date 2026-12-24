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
    ) else androidx.compose.material3.lightColorScheme(
        primary = Color(0xFF0F766E), onPrimary = Color.White,
        background = Color.White, onBackground = Color(BlissTokens.LightColors.foreground),
        outlineVariant = Color(BlissTokens.LightColors.border), outline = Color(0xff849a97),
        primaryContainer = Color(0xFFCDEFE5), onPrimaryContainer = Color(0xFF004637),
        secondaryContainer = Color(0xFFD4F3EA), onSecondaryContainer = Color(0xFF075C50),
        surfaceTint = Color(0xFF0F766E), surfaceContainer = Color(0xFFF2F6F5),
        surfaceContainerHigh = Color(0xFFEAF1EF), surfaceContainerHighest = Color(0xFFE3EBE9),
        surface = Color(BlissTokens.LightColors.background),
        onSurface = Color(BlissTokens.LightColors.foreground),
        surfaceVariant = Color(BlissTokens.LightColors.muted),
        onSurfaceVariant = Color(BlissTokens.LightColors.mutedForeground)
    )

@Composable
internal fun BlissTheme(palette: ColorScheme, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = palette, typography = webType, shapes = Shapes(
        extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(8.dp),
        medium = RoundedCornerShape(12.dp), large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(16.dp)), content = content)
