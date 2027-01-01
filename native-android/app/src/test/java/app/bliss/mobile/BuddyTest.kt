package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class BuddyTest {
    private val names = listOf("Garden", "Cats", "Rainy", "Space", "Snacks", "Ocean", "Forest", "Festival", "FestivalSnow", "FestivalParty")

    @Test fun everyActEndsWhereItBegan() = names.forEach { name ->
        val look = BuddyLook(name)
        Act.entries.filter { it != Act.Step }.forEach { act ->
            val end = stance(act, look, look.seconds(act))
            assertEquals("$name $act up", 0f, end.up, .01f); assertEquals("$name $act x", 0f, end.x, .01f)
            assertEquals("$name $act turn", 0f, ((end.turn % 360) + 360) % 360, .01f)
            assertEquals("$name $act wide", 1f, end.wide, .01f); assertEquals("$name $act high", 1f, end.high, .01f)
            assertEquals("$name $act hat", 0f, end.partUp, .01f); assertEquals("$name $act flame", 1f, end.partHigh, .01f)
            repeat(40) { i -> assertTrue("$name $act stays above the bar", stance(act, look, look.seconds(act) * i / 40).up >= 0) }
        }
    }

    @Test fun hopsOverTheCameraButton() {
        val look = BuddyLook("Cats")
        val start = stance(Act.Step, look, 0f, 1, 2)
        val end = stance(Act.Step, look, look.seconds(Act.Step), 1, 2)
        assertEquals(1f, start.slot, .001f); assertEquals(0f, start.up, .001f)
        assertEquals(2f, end.slot, .001f); assertEquals(36f, end.up, .001f)
        assertTrue(stance(Act.Step, look, look.seconds(Act.Step) / 2, 1, 2).up > 36)
    }

    @Test fun dressesForTheHour() {
        assertEquals(listOf(Wear.Cap, Wear.None, Wear.Sun, Wear.Sun, Wear.None, Wear.None, Wear.Cap), listOf(5, 6, 11, 14, 15, 21, 22).map(::wearAt))
    }
}
