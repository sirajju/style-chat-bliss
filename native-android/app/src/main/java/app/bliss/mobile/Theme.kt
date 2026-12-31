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
internal fun blissColors(dark: Boolean) = if (dark) redesignDark() else redesignLight()

@Composable
internal fun BlissTheme(palette: ColorScheme, content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = palette, typography = webType, shapes = Shapes(
        extraSmall = RoundedCornerShape(14.dp), small = RoundedCornerShape(12.dp),
        medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(18.dp), extraLarge = RoundedCornerShape(26.dp)), content = content)
