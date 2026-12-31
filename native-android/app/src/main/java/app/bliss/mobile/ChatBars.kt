package app.bliss.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** How much of the chat its floating pieces cover, in pixels: the header above, the message box below. */
@Stable
internal class ChatBars {
    var top by mutableIntStateOf(0)
    var bottom by mutableIntStateOf(0)
}

/** Room for the floating pieces around the messages. Read while measuring, so a growing message box doesn't recompose the chat. */
internal class BarPadding(private val bars: ChatBars, private val density: Density, private val gap: Dp = 12.dp) : PaddingValues {
    override fun calculateTopPadding() = with(density) { bars.top.toDp() } + gap
    override fun calculateBottomPadding() = with(density) { bars.bottom.toDp() } + gap
    override fun calculateLeftPadding(layoutDirection: LayoutDirection) = 0.dp
    override fun calculateRightPadding(layoutDirection: LayoutDirection) = 0.dp
}

/** Marks the child of a [ChatStack] that fills it and runs underneath the others. */
internal fun Modifier.underBars() = layoutId("under")

/**
 * The child marked [underBars] fills the space; every other one floats over it, stacked from the top, or standing on
 * the bottom. The bars are measured first and leave their height in [bars], so the messages always clear them.
 */
@Composable
internal fun ChatStack(bars: ChatBars, bottom: Boolean, content: @Composable () -> Unit) = Layout(content) { measurables, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    var used = 0
    // The message box never climbs over the header, however tall an attachment is.
    val room = if (bottom) (height - bars.top).coerceAtLeast(0) else height
    val floating = measurables.filter { it.layoutId != "under" }.map {
        it.measure(constraints.copy(minWidth = 0, minHeight = 0, maxHeight = (room - used).coerceAtLeast(0))).also { bar -> used += bar.height }
    }
    if (bottom) bars.bottom = used else bars.top = used
    val under = measurables.filter { it.layoutId == "under" }.map { it.measure(constraints.copy(minWidth = width, minHeight = height)) }
    layout(width, height) {
        under.forEach { it.place(0, 0) }
        var y = if (bottom) height - used else 0
        floating.forEach { it.place(0, y, 1f); y += it.height }
    }
}

/** The home bar's own look: a raised, softly rounded surface with a hairline. */
@Composable
internal fun Modifier.island(shape: Shape = RoundedCornerShape(26.dp)): Modifier = shadow(14.dp, shape, clip = false,
    ambientColor = Look.ink.copy(alpha = .18f), spotColor = Look.ink.copy(alpha = .18f))
    .background(MaterialTheme.colorScheme.surface, shape).border(1.dp, edge, shape)

/** Messages fade away behind the floating pieces instead of showing through the gaps between them. Any wallpaper stays whole. */
internal fun Modifier.fadeUnder(bars: ChatBars) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val soft = 64.dp.toPx()
    val top = bars.top.toFloat()
    val bottom = size.height - bars.bottom
    if (top > 0) drawRect(Brush.verticalGradient(0f to Color.Transparent, .45f to Color.Black.copy(alpha = .12f), 1f to Color.Black,
        startY = (top - soft).coerceAtLeast(0f), endY = top), size = size.copy(height = top), blendMode = BlendMode.DstIn)
    if (bars.bottom > 0) drawRect(Brush.verticalGradient(0f to Color.Black, .55f to Color.Black.copy(alpha = .12f), 1f to Color.Transparent,
        startY = bottom, endY = minOf(size.height, bottom + soft)), topLeft = androidx.compose.ui.geometry.Offset(0f, bottom),
        size = size.copy(height = bars.bottom.toFloat()), blendMode = BlendMode.DstIn)
}
