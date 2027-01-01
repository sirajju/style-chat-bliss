package app.bliss.mobile

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import app.bliss.prototype.design.BlissTokens.BubblePalette

/**
 * One colour theme for the whole app. Ink, white cards and the danger and presence colours stay the same everywhere;
 * a theme is the accent, the page behind the cards and your own bubbles, each in light and dark.
 */
internal class AppPaint(
    /** Stored on the phone: don't rename. */
    val name: String,
    /** The accent, from lit to shaded. */
    val bright: Color, val deep: Color,
    /** Accent-coloured words on white, words on the accent, and its faint fill. */
    val text: Color, val onAccent: Color, val tint: Color,
    /** The light page. */
    val page: Color,
    val bubble: BubblePalette, val nightBubble: BubblePalette,
) {
    private val plain = name == "Lime"
    /** A light grey of the original look, leaning the way this theme's page does. */
    fun light(grey: Color): Color = if (plain) grey else Color(
        (grey.red * page.red / LIME_PAGE.red).coerceAtMost(1f), (grey.green * page.green / LIME_PAGE.green).coerceAtMost(1f),
        (grey.blue * page.blue / LIME_PAGE.blue).coerceAtMost(1f))
    /** A dark layer of the original look with a breath of this theme's colour. */
    fun dark(layer: Color): Color = if (plain) layer else lerp(Color(layer.luminanceGrey(), layer.luminanceGrey(), layer.luminanceGrey()), deep, .07f)
    val nightTint: Color = if (plain) Color(0xFF2B3316) else lerp(Color(0xFF191D1B), deep, .28f)
    val nightOnTint: Color = if (plain) Color(0xFFDDEB8A) else lerp(bright, Color.White, .3f)
}

private val LIME_PAGE = Color(0xFFF4F6F4)
private fun Color.luminanceGrey() = (red + green + blue) / 3

private fun paint(name: String, bright: Long, deep: Long, text: Long, onAccent: Long, tint: Long, page: Long, bubble: BubblePalette, night: BubblePalette) =
    AppPaint(name, Color(bright), Color(deep), Color(text), Color(onAccent), Color(tint), Color(page), bubble, night)

/** The themes to choose from; the first is Bliss's own. */
internal val paints = listOf(
    paint("Lime", 0xFFCFE14F, 0xFF8BA033, 0xFF5F7016, 0xFF2F3A10, 0xFFEDF3C9, 0xFFF4F6F4,
        BubblePalette(bg = 0xFFE4EFB4L, fg = 0xFF15181AL, muted = 0xFF5B6445L, border = 0xFFD3E198L, wave = 0xFF8BA033L, receipt = 0xFF5B6445L, read = 0xFF1769B5L),
        Look.dusk(0xFF39431FL, 0xFF465226L, 0xFFB9C2A0L, 0xFFCFE14FL)),
    paint("Mint", 0xFF8FE3C6, 0xFF2F9A7C, 0xFF17705A, 0xFF07302A, 0xFFD9F3EA, 0xFFF0F6F3,
        Look.tint(0xFFD0EFE3L, 0xFFB7E0D0L, 0xFF48665BL, 0xFF2F9A7CL), Look.dusk(0xFF1D4238L, 0xFF285447L, 0xFFA3C6B9L, 0xFF8FE3C6L)),
    paint("Ocean", 0xFF8ECFF6, 0xFF3A86C2, 0xFF1D6296, 0xFF0B2A3F, 0xFFDCEEFA, 0xFFF1F5F8, Look.bubbles[1], Look.nightBubbles[1]),
    paint("Lilac", 0xFFCDB6F5, 0xFF8868C8, 0xFF6A47AB, 0xFF2A174C, 0xFFEDE6FA, 0xFFF6F4F9, Look.bubbles[2], Look.nightBubbles[2]),
    paint("Rose", 0xFFF8ABC0, 0xFFCC587B, 0xFFA5365A, 0xFF481022, 0xFFFBE4EA, 0xFFF9F4F5, Look.bubbles[3], Look.nightBubbles[3]),
    paint("Coral", 0xFFFBAE92, 0xFFD5623D, 0xFFA34320, 0xFF45180B, 0xFFFCE6DD, 0xFFF9F5F3,
        Look.tint(0xFFFBE0D5L, 0xFFF0CABBL, 0xFF74594FL, 0xFFD5623DL), Look.dusk(0xFF532E21L, 0xFF683C2CL, 0xFFD2B2A5L, 0xFFFBAE92L)),
    paint("Honey", 0xFFF7C76E, 0xFFBF8420, 0xFF85590D, 0xFF3D2803, 0xFFFAEDD0, 0xFFF8F5EF, Look.bubbles[4], Look.nightBubbles[4]),
    paint("Graphite", 0xFFD8DEE0, 0xFF76828A, 0xFF4B565C, 0xFF1C2327, 0xFFE5EAEC, 0xFFF4F5F5, Look.bubbles[5], Look.nightBubbles[5]))
