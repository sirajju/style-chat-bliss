package app.bliss.mobile

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * The redesign's visual language — an Android-only light look, kept entirely separate from the
 * shared design tokens (`BlissTokens`, which still drive the web PWA and are generated, do-not-edit).
 *
 * One calm accent: a lime→olive gradient, used sparingly (send, record, unread, active tab). Primary
 * "ink" is near-black (text, the camera FAB, controls); teal is retired. Dark gets its own pass later.
 */
internal object Look {
    /** The chosen colour theme. Everything below that depends on it is read live, so a change shows at once on every screen. */
    private val chosen = mutableStateOf<AppPaint?>(null)
    var paint: AppPaint
        get() = chosen.value ?: paints.first()
        set(value) { chosen.value = value }
    /** In the dark look: a black page, for screens that switch black pixels off. */
    var pureBlack by mutableStateOf(false)

    /** The drawings of the whole app, and how many of them: see [AppStyle]. */
    var style by mutableStateOf(AppStyle.Classic)
    /** The scene and the faint drawings on the chat list. */
    var scenery by mutableStateOf(true)
    /** The characters move now and then. */
    var moving by mutableStateOf(true)
    var wall by mutableStateOf(StyleWall.Pattern)

    val canvas get() = paint.page          // app background
    val surface = Color(0xFFFFFFFF)    // cards, bars, bubbles (incoming)
    val ink = Color(0xFF15181A)        // primary text / black actions
    val inkSoft = Color(0xFF3A4043)
    val muted = Color(0xFF8B9298)      // secondary text
    val faint = Color(0xFFAEB4B8)      // tertiary / timestamps
    val hair get() = paint.light(Color(0xFFE7EAE6)) // hairline borders / dividers

    val lime1 get() = paint.bright // accent gradient top
    val lime2 get() = paint.deep // accent gradient bottom
    val limeText get() = paint.text // accent-coloured words on white or canvas
    val limeInk get() = paint.onAccent // text/icon on lime
    val limeTint get() = paint.tint // faint lime fill (badges-at-rest, chips)

    val presence = Color(0xFF38C172)   // online dot (distinct from the accent)
    val read = Color(0xFF3B9BE8)       // blue read ticks
    val danger = Color(0xFFD1434B)

    /** The single accent gradient. Top-start → bottom-end so round controls read as lit from above. */
    val limeBrush get() = Brush.linearGradient(listOf(lime1, lime2))

    /** The redesign's outgoing (own) chat bubble: pale lime, ink text, blue read ticks.
     *  Incoming bubbles stay white-on-ink via the Material surface, so only "own" needs an explicit palette. */
    val redesignBubble get() = paint.bubble

    /** The bubble colours you can pick for a chat, in stored order; the first is the app's theme (see [own]). */
    val bubbles = listOf(tint(0xFFE4EFB4L, 0xFFD3E198L, 0xFF5B6445L, 0xFF8BA033L), // Theme: replaced by [own]
        tint(0xFFDCEBFBL, 0xFFC4DAF2L, 0xFF52657AL, 0xFF3B7DC4L),  // Sky
        tint(0xFFE9E1F8L, 0xFFD6CAEEL, 0xFF625975L, 0xFF7E5BC4L),  // Lilac
        tint(0xFFFBE0E6L, 0xFFF0C8D2L, 0xFF735860L, 0xFFC4486AL),  // Blush
        tint(0xFFFBEBC8L, 0xFFEBD7A4L, 0xFF6B5F40L, 0xFFB57A12L),  // Honey
        tint(0xFFE4E9ECL, 0xFFD0D8DCL, 0xFF566268L, 0xFF55646DL))  // Mist

    /** The palette behind a chat's stored bubble colour. */
    fun own(tone: Int, dark: Boolean) = when {
        tone == 0 -> if (dark) paint.nightBubble else paint.bubble
        dark -> nightBubbles[tone]
        else -> bubbles[tone]
    }

    fun tint(bg: Long, border: Long, muted: Long, wave: Long) = app.bliss.prototype.design.BlissTokens.BubblePalette(
        bg = bg, fg = 0xFF15181AL, muted = muted, border = border, wave = wave, receipt = muted, read = 0xFF1769B5L)

    /** The same six after dark: deep, quiet fills with soft light text. The first is the dark theme's own olive. */
    val nightBubbles = listOf(
        dusk(0xFF39431FL, 0xFF465226L, 0xFFB9C2A0L, 0xFFCFE14FL),  // Lime
        dusk(0xFF1F3A52L, 0xFF2A4A67L, 0xFFA3B8CBL, 0xFF8FC1EEL),  // Sky
        dusk(0xFF3A3054L, 0xFF4A3E69L, 0xFFB9AFD0L, 0xFFC3A9F2L),  // Lilac
        dusk(0xFF502C38L, 0xFF643946L, 0xFFCFAEB8L, 0xFFF0A3B8L),  // Blush
        dusk(0xFF4B3A17L, 0xFF5E4A20L, 0xFFCBBB94L, 0xFFF0C766L),  // Honey
        dusk(0xFF2F383CL, 0xFF3C474CL, 0xFFABB6BAL, 0xFFBFD0D8L))  // Mist
    val nightBubble get() = paint.nightBubble

    fun dusk(bg: Long, border: Long, muted: Long, wave: Long) = app.bliss.prototype.design.BlissTokens.BubblePalette(
        bg = bg, fg = 0xFFF3F5F0L, muted = muted, border = border, wave = wave, receipt = muted, read = 0xFF7CC4F5L)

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
    fun avatarTint(name: String, dark: Boolean = false): Pair<Color, Color> {
        val h = name.fold(0) { a, c -> a * 31 + c.code } and 0x7fffffff
        val (fill, ink) = avatarTints[h % avatarTints.size]
        // After dark the pair swaps places: the deep tone behind, the pale one in front.
        return if (dark) androidx.compose.ui.graphics.lerp(ink, Night.canvas, .45f) to fill else fill to ink
    }
}

/** The same look after dark: neutral near-black layers, off-white where light uses ink, the same lime accent. */
internal object Night {
    val canvas get() = if (Look.pureBlack) Color.Black else Look.paint.dark(Color(0xFF0F1211))     // app background
    val surface get() = Look.paint.dark(Color(0xFF191D1B))    // cards, bars, incoming bubbles
    val raised get() = Look.paint.dark(Color(0xFF232826))     // fields, menus, plain buttons
    val high get() = Look.paint.dark(Color(0xFF2D3330))
    val hair get() = Look.paint.dark(Color(0xFF2B312E))
    val text = Color(0xFFEFF3EE)
    val soft = Color(0xFFC9D0CA)
    val muted = Color(0xFF97A09A)
    val faint get() = Look.paint.dark(Color(0xFF69726C))
    val lime get() = Look.paint.bright
    val limeTint get() = Look.paint.nightTint
    val onTint get() = Look.paint.nightOnTint
    val danger = Color(0xFFFF8A8F)
}

internal fun redesignDark(): ColorScheme = androidx.compose.material3.darkColorScheme(
    primary = Night.text, onPrimary = Look.ink,
    primaryContainer = Night.high, onPrimaryContainer = Night.text,
    secondary = Look.lime2, onSecondary = Look.limeInk,
    secondaryContainer = Night.limeTint, onSecondaryContainer = Night.onTint,
    tertiary = Look.lime2, onTertiary = Look.limeInk,
    tertiaryContainer = Night.limeTint, onTertiaryContainer = Night.onTint,
    background = Night.canvas, onBackground = Night.text,
    surface = Night.surface, onSurface = Night.text,
    surfaceVariant = Night.high, onSurfaceVariant = Night.muted, // not `raised`: menus use that, and would take the muted text
    surfaceTint = Night.text,
    surfaceContainerLowest = Night.canvas, surfaceContainerLow = Night.surface,
    surfaceContainer = Night.surface, surfaceContainerHigh = Night.raised,
    surfaceContainerHighest = Night.high,
    outline = Night.faint, outlineVariant = Night.hair,
    error = Night.danger, onError = Color(0xFF3B0A0D),
    errorContainer = Color(0xFF4A2023), onErrorContainer = Color(0xFFFFD9DA),
    inverseSurface = Night.text, inverseOnSurface = Look.ink,
    scrim = Color(0x99000000),
)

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
    surfaceVariant = Look.paint.light(Color(0xFFEFF2EE)), onSurfaceVariant = Look.muted,
    surfaceTint = Look.ink,
    surfaceContainerLowest = Color.White, surfaceContainerLow = Look.paint.light(Color(0xFFF7F9F6)),
    surfaceContainer = Color.White, surfaceContainerHigh = Look.paint.light(Color(0xFFECEFEA)),
    surfaceContainerHighest = Look.paint.light(Color(0xFFE6EAE3)),
    outline = Look.faint, outlineVariant = Look.hair,
    error = Look.danger, onError = Color.White,
    inverseSurface = Look.ink, inverseOnSurface = Color.White,
    scrim = Color(0x66000000),
)
