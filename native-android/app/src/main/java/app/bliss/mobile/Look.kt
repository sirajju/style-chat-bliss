package app.bliss.mobile

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * The redesign's visual language — an Android-only light look, kept entirely separate from the
 * shared design tokens (`BlissTokens`, which still drive the web PWA and are generated, do-not-edit).
 *
 * One calm accent: a lime→olive gradient, used sparingly (send, record, unread, active tab). Primary
 * "ink" is near-black (bubbles, the camera FAB, controls); teal is retired. Dark gets its own pass later.
 */
internal object Look {
    val canvas = Color(0xFFF4F6F4)     // app background
    val surface = Color(0xFFFFFFFF)    // cards, bars, bubbles (incoming)
    val ink = Color(0xFF15181A)        // primary text / black actions
    val inkSoft = Color(0xFF3A4043)
    val muted = Color(0xFF8B9298)      // secondary text
    val faint = Color(0xFFAEB4B8)      // tertiary / timestamps
    val hair = Color(0xFFE7EAE6)       // hairline borders / dividers

    val lime1 = Color(0xFFCFE14F)      // accent gradient top
    val lime2 = Color(0xFF8BA033)      // accent gradient bottom
    val limeText = Color(0xFF5F7016)   // accent-coloured words on white or canvas
    val limeInk = Color(0xFF2F3A10)    // text/icon on lime
    val limeTint = Color(0xFFEDF3C9)   // faint lime fill (badges-at-rest, chips)

    val presence = Color(0xFF38C172)   // online dot (distinct from the accent)
    val read = Color(0xFF3B9BE8)       // blue read ticks
    val danger = Color(0xFFD1434B)

    val bubbleOut = Color(0xFF191C1D)  // outgoing bubble (charcoal, softer than pure black)
    val onBubbleOut = Color(0xFFF3F5F2)

    /** The single accent gradient. Top-start → bottom-end so round controls read as lit from above. */
    val limeBrush = Brush.linearGradient(listOf(lime1, lime2))

    /** The redesign's outgoing (own) chat bubble: charcoal, light text, a lime voice wave, blue read ticks.
     *  Incoming bubbles stay white-on-ink via the Material surface, so only "own" needs an explicit palette. */
    val redesignBubble = app.bliss.prototype.design.BlissTokens.BubblePalette(
        bg = 0xFF191C1DL, fg = 0xFFF3F5F2L, muted = 0xFFA9B0ACL,
        border = 0xFF191C1DL, wave = 0xFFCFE14FL, receipt = 0xFFA9B0ACL, read = 0xFF3B9BE8L,
    )

    /** Muted, on-theme avatar tints keyed by a name's hash, so a list has quiet variety. */
    private val avatarTints = listOf(
        Color(0xFFE6EDBE) to Color(0xFF5C6A1F), // lime-tint
        Color(0xFFDFE6EA) to Color(0xFF5B676E), // slate
        Color(0xFFE7DFE9) to Color(0xFF6D5571), // plum
        Color(0xFFE8E2D6) to Color(0xFF766343), // sand
        Color(0xFFD9E6DF) to Color(0xFF4C6A5A), // sage
        Color(0xFFDfE3EA) to Color(0xFF5A6472), // steel
    )

    /** (background, foreground) for a name's initials avatar — stable per name. */
    fun avatarTint(name: String): Pair<Color, Color> {
        val h = name.fold(0) { a, c -> a * 31 + c.code } and 0x7fffffff
        return avatarTints[h % avatarTints.size]
    }
}

/** The app's light colour scheme for the redesign. Maps the [Look] palette onto Material 3. */
internal fun redesignLight(): ColorScheme = lightColorScheme(
    primary = Look.ink, onPrimary = Color.White,
    primaryContainer = Look.ink, onPrimaryContainer = Color.White,
    secondary = Look.lime2, onSecondary = Look.limeInk,
    secondaryContainer = Look.limeTint, onSecondaryContainer = Look.limeInk,
    tertiary = Look.lime2, onTertiary = Look.limeInk,
    tertiaryContainer = Look.limeTint, onTertiaryContainer = Look.limeInk,
    background = Look.canvas, onBackground = Look.ink,
    surface = Look.surface, onSurface = Look.ink,
    surfaceVariant = Color(0xFFEFF2EE), onSurfaceVariant = Look.muted,
    surfaceTint = Look.ink,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7F9F6),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFECEFEA),
    surfaceContainerHighest = Color(0xFFE6EAE3),
    outline = Look.faint, outlineVariant = Look.hair,
    error = Look.danger, onError = Color.White,
    inverseSurface = Look.ink, inverseOnSurface = Color.White,
    scrim = Color(0x66000000),
)
