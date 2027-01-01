package app.bliss.mobile

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class PaintsTest {
    @After fun back() { Look.paint = paints.first(); Look.pureBlack = false }

    private fun contrast(a: Color, b: Color): Float {
        val (high, low) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (high + .05f) / (low + .05f)
    }

    @Test fun everyThemeIsReadable() = paints.forEach { paint ->
        Look.paint = paint
        fun readable(what: String, words: Color, behind: Color, least: Float = 4.5f) =
            assertTrue("${paint.name}: $what ${contrast(words, behind)}", contrast(words, behind) >= least)
        readable("accent words on a card", Look.limeText, Color.White)
        readable("accent words on the page", Look.limeText, Look.canvas)
        readable("words on the accent", Look.limeInk, Look.lime1)
        readable("icons on its deep end", Look.limeInk, Look.lime2, 3f)
        readable("words on its tint", Look.limeInk, Look.limeTint)
        readable("accent words at night", Night.lime, Night.surface)
        readable("tinted words at night", Night.onTint, Night.limeTint)
        readable("words on a card at night", Night.text, Night.surface)
        for (dark in listOf(false, true)) Look.own(0, dark).let {
            readable("bubble, dark $dark", Color(it.fg), Color(it.bg))
            readable("time in a bubble, dark $dark", Color(it.muted), Color(it.bg))
        }
    }

    @Test fun limeStillLooksAsItDid() {
        assertEquals(Color(0xFFF4F6F4), Look.canvas)
        assertEquals(Color(0xFFE7EAE6), Look.hair)
        assertEquals(Color(0xFF191D1B), Night.surface)
        assertEquals(Color(0xFF0F1211), Night.canvas)
        Look.pureBlack = true
        assertEquals(Color.Black, Night.canvas)
        assertEquals(paints.size, paints.map { it.name }.toSet().size)
    }

    /** However hard the swipe, only the button it goes to may come to the front. */
    @Test fun aHardSwipeDoesNotRunPastItsButton() {
        for (from in listOf(0f, .3f, .9f)) for (speed in listOf(0f, 5f, 20f, 60f)) {
            val way = TargetBasedAnimation(dialSpring, Float.VectorConverter, from, 1f, speed.coerceIn(-DIAL_SPEED, DIAL_SPEED))
            val furthest = (0..1500).maxOf { way.getValueFromNanos(it * 1_000_000L) }
            // The next icon starts to show from .14 of a step past.
            assertTrue("from $from at $speed: $furthest", furthest < 1.14f)
        }
    }
}
