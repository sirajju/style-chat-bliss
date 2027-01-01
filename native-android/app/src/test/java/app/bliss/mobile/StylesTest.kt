package app.bliss.mobile

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import org.junit.Assert.*
import org.junit.Test

class StylesTest {
    /** Every drawing a style asks for is there, and every line of it can be read. */
    @Test fun everyDrawingIsComplete() {
        val names = AppStyle.drawn.map { it.name } + (1..12).map { "Festival" + festivity(it) }.distinct()
        for (name in names) for (part in listOf("Day", "Night", "Tile", "Friend")) {
            val text = checkNotNull(StyleMarks.of(name + part)) { name + part }
            text.lines().forEach { line ->
                val parts = line.split("|")
                assertEquals(line, 7, parts.size)
                assertEquals(line, 6, parts[1].split(",").map(String::toFloat).size)
                for (colour in parts.subList(2, 4)) assertTrue(line, colour.isEmpty() || colour == "*" || colour == "@" || Regex("[0-9a-f]{6}").matches(colour))
                assertTrue(line, parts[2].isNotEmpty() || parts[3].isNotEmpty())
                assertTrue(line, parts[4].toFloat() >= 0 && parts[5].toFloat() in 0f..1f)
            }
        }
        for (style in AppStyle.drawn) assertTrue(paints.any { it.name == style.paint })
        assertEquals("a wallpaper is stored by this order", listOf("Garden", "Cats", "Rainy", "Space", "Snacks", "Ocean", "Forest", "Festival"), AppStyle.drawn.map { it.name })
        for (style in AppStyle.drawn) assertNotNull(style.name, StyleMarks.of(style.name + "Under") ?: StyleMarks.of(style.name + "Over"))
    }

    @Test fun theStyleDecidesOnlyWhereNothingWasChosen() {
        assertEquals(0, usualDesign(AppStyle.Classic, StyleWall.Pattern))
        assertEquals(0, usualDesign(AppStyle.Cats, StyleWall.Off))
        // 5 patterns, 12 colours and 8 gradients came first and keep their numbers.
        assertEquals(25 * 6, usualDesign(AppStyle.Garden, StyleWall.Pattern))
        assertEquals(34 * 6, usualDesign(AppStyle.Snacks, StyleWall.Scene))
        assertEquals(36 * 6, usualDesign(AppStyle.Ocean, StyleWall.Scene))
        assertEquals(41 * 6 - 1, maxDesign)
    }

    /** They start and end in their resting place, so nothing jumps. */
    @Test fun movementBeginsAndEndsAtRest() {
        for (t in listOf(0f, PLAY_SECONDS)) {
            assertEquals(0f, wagAt(t), .01f)
            assertEquals(0f, bobAt(t), .01f)
            assertEquals(1f, blinkAt(t), .01f)
            assertEquals(0f, rainAt(t) % 28, .05f)
        }
    }

    @Test fun theSceneFoldsBeforeTheListScrolls() {
        val fold = SceneFold(100f, 0f)
        fun down(y: Float) = fold.onPreScroll(Offset(0f, -y), NestedScrollSource.UserInput).y
        fun up(y: Float) = fold.onPostScroll(Offset.Zero, Offset(0f, y), NestedScrollSource.UserInput).y
        assertEquals(-60f, down(60f))
        assertEquals("only what is left of it", -40f, down(60f))
        assertEquals(1f, fold.part)
        assertEquals("then the list moves", 0f, down(60f))
        assertEquals(100f, up(150f))
        assertEquals(0f, fold.part)
        fold.long = { false }
        assertEquals("a short list keeps it", 0f, down(30f))
    }
}
