package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class MainButtonTest {
    @Test fun rightBringsNewChatAndLeftBringsVoice() {
        assertEquals(HomeButton.Camera, buttonAt(0f))
        assertEquals(HomeButton.New, buttonAt(1f))
        assertEquals(HomeButton.Voice, buttonAt(-1f))
        // And on round, both ways.
        assertEquals(HomeButton.Voice, buttonAt(2f))
        assertEquals(HomeButton.Camera, buttonAt(3f))
        assertEquals(HomeButton.Camera, buttonAt(-3f))
        assertEquals(HomeButton.New, buttonAt(-5f))
    }

    @Test fun everyButtonCanStartInFront() = HomeButton.entries.forEach {
        assertEquals(it, buttonAt(-it.ordinal.toFloat()))
        assertEquals(0f, stepsFrom(it.ordinal, -it.ordinal.toFloat()), 0f)
    }

    @Test fun theOthersWaitOnEitherSide() {
        assertEquals(1f, stepsFrom(HomeButton.Voice.ordinal, 0f), 0f)
        assertEquals(-1f, stepsFrom(HomeButton.New.ordinal, 0f), 0f)
        // Halfway through a swipe to the right, one leaves as far as the next still has to come.
        assertEquals(.5f, stepsFrom(HomeButton.Camera.ordinal, .5f), .001f)
        assertEquals(-.5f, stepsFrom(HomeButton.New.ordinal, .5f), .001f)
    }

    @Test fun aSwipeMovesOneButtonAtMost() {
        assertEquals(0, settleTurn(0, .2f, 0f))
        assertEquals(1, settleTurn(0, .4f, 0f))
        assertEquals(-1, settleTurn(0, -.4f, 0f))
        // A short flick is enough, a long fast one still moves one, and pulling back undoes it.
        assertEquals(1, settleTurn(0, .1f, 4f))
        assertEquals(1, settleTurn(0, 1.1f, 20f))
        assertEquals(0, settleTurn(0, .4f, -2f))
        assertEquals(4, settleTurn(5, 4.5f, 0f))
    }

    @Test fun theSoundWaveStaysInItsRoomAndCloses() {
        for (layer in 0..2) for (step in 0..200) for (loud in listOf(0f, .5f, 1f, 3f)) {
            val angle = step * .0314159f
            assertTrue(waveReach(angle, step * .7f, loud, layer) in 0f..1f)
        }
        val round = 2 * Math.PI.toFloat()
        for (layer in 0..2) assertEquals(waveReach(0f, 1.7f, .6f, layer), waveReach(round, 1.7f, .6f, layer), .001f)
        // Loud stands further out than silence, all the way round.
        for (step in 0..60) assertTrue(waveReach(step * .1f, 2f, .8f, 0) > waveReach(step * .1f, 2f, 0f, 0))
    }

    @Test fun anUnknownSavedChoiceIsTheCamera() {
        assertEquals(HomeButton.Voice, HomeButton.named("Voice"))
        assertEquals(HomeButton.Camera, HomeButton.named(null))
        assertEquals(HomeButton.Camera, HomeButton.named("Gallery"))
    }
}
