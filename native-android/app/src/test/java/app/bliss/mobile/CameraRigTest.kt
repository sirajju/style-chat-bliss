package app.bliss.mobile

import androidx.camera.video.VideoRecordEvent.Finalize
import org.junit.Assert.*
import org.junit.Test

class CameraRigTest {
    @Test fun aNormalClipIsKept() = assertTrue(keepClip(Finalize.ERROR_NONE, 3_000, 900_000))

    @Test fun reachingALimitOrLeavingKeepsWhatWasFilmed() {
        for (end in listOf(Finalize.ERROR_DURATION_LIMIT_REACHED, Finalize.ERROR_FILE_SIZE_LIMIT_REACHED, Finalize.ERROR_SOURCE_INACTIVE))
            assertTrue(keepClip(end, 60_000, 20_000_000))
    }

    @Test fun accidentsAndFailuresAreDropped() {
        assertFalse(keepClip(Finalize.ERROR_NONE, MIN_CLIP_MS - 1, 90_000))
        assertFalse(keepClip(Finalize.ERROR_NONE, 3_000, 0))
        for (error in listOf(Finalize.ERROR_NO_VALID_DATA, Finalize.ERROR_ENCODING_FAILED, Finalize.ERROR_INSUFFICIENT_STORAGE, Finalize.ERROR_UNKNOWN))
            assertFalse(keepClip(error, 3_000, 900_000))
    }

    private fun drag(vararg points: Pair<Int, Int>) = HoldDrag().apply { points.forEach { (x, y) -> move(x.toFloat(), y.toFloat()) } }

    @Test fun draggingLeftCancelsForGood() {
        assertFalse(drag(-90 to 0).cancelled)
        assertTrue(drag(-100 to 0).cancelled)
        val gone = drag(-100 to 0, 140 to -200)
        assertTrue(gone.cancelled)
        assertEquals(0f, gone.light)
        assertFalse(gone.back)
    }

    @Test fun theBackCamerasFlashTakesAClearMoveToTheRight() {
        // A thumb reaching up drifts to the right.
        val up = drag(20 to -50, 45 to -100, 70 to -140, 90 to -180)
        assertTrue(up.back)
        assertEquals("no flash by accident", 0f, up.light)
        up.move(112f, -180f); assertEquals(1f, up.light)
        up.move(95f, -180f); assertEquals("it doesn't flicker at the limit", 1f, up.light)
        up.move(80f, -180f); assertEquals(0f, up.light)
        // Already far right when it switched: that alone is no reason either.
        val far = drag(80 to -50, 80 to -100, 115 to -130)
        assertTrue(far.back)
        assertEquals(0f, far.light)
        far.move(132f, -130f); assertEquals(1f, far.light)
        // The front camera's light is as it was.
        assertEquals(.5f, drag(88 to 0).light, .01f)
    }

    @Test fun theLockIsDownwardsAndKeepsTheCamera() {
        val front = drag(0 to 30)
        assertTrue(front.down < HoldDrag.LOCK_DOWN)
        front.move(0f, 55f); assertTrue(front.down >= HoldDrag.LOCK_DOWN)
        assertFalse(front.back)
        // Switched to the back camera first: all the way down to the lock it stays that one.
        val back = drag(0 to -100, 0 to -150, 0 to -60, 0 to 0, 5 to 55)
        assertTrue(back.back)
        assertTrue(back.down >= HoldDrag.LOCK_DOWN)
        assertFalse(back.cancelled)
        // However far up, that is never the lock.
        assertTrue(drag(0 to -400).down < 0)
    }

    /** At the limit a slow finger moves back and forth by a hair. */
    @Test fun thePulledButtonDoesNotFlickerAtItsLimit() {
        assertFalse(isArmed(false, PULL_FULL - 1))
        assertTrue(isArmed(false, PULL_FULL))
        assertTrue(isArmed(true, PULL_FULL - 1))
        assertFalse(isArmed(true, PULL_FULL * .7f))
    }

    @Test fun reachingUpAtAnAngleIsNotACancel() {
        val up = drag(-60 to -120, -110 to -200)
        assertFalse(up.cancelled)
        assertTrue(up.back)
    }

    @Test fun theLightFollowsTheFinger() {
        assertEquals(0f, drag(30 to 0).light)
        val hand = drag(88 to 0)
        assertEquals(.5f, hand.light, .01f)
        hand.move(400f, 0f); assertEquals(1f, hand.light)
        hand.move(60f, 0f); assertTrue(hand.light in .1f..(.4f))
        hand.move(0f, 0f); assertEquals(0f, hand.light)
    }

    @Test fun goingUpSwitchesTheCameraEachTime() {
        val hand = drag(0 to -60)
        assertFalse(hand.back)
        hand.move(0f, -95f); assertTrue(hand.back)
        // Going on up, resting or trembling there changes nothing.
        hand.move(0f, -300f); hand.move(0f, -270f); hand.move(0f, -300f); assertTrue(hand.back)
        // Down a bit and up again is the other one.
        hand.move(0f, -240f); assertTrue(hand.back)
        hand.move(0f, -335f); assertFalse(hand.back)
        hand.move(0f, 0f); assertFalse(hand.back)
        hand.move(0f, -95f); assertTrue(hand.back)
    }

    @Test fun lightAndBackCameraWorkTogether() {
        val hand = drag(0 to -120, 140 to -120)
        assertTrue(hand.back)
        assertEquals(1f, hand.light)
    }

    /** A full-length clip must fit what Bliss can send. */
    @Test fun aFullMinuteFits() = assertTrue((2_400_000L + 200_000) / 8 * MAX_CLIP_MS / 1000 < MEDIA_LIMIT)

    @Test fun startingClearsOnlyUnusedShots() {
        val cache = java.nio.file.Files.createTempDirectory("shots").toFile()
        val folder = java.io.File(cache, "capture").apply { mkdirs() }
        val old = java.io.File(folder, "shot-1.mp4").apply { writeText("x") }
        val waiting = java.io.File(folder, "photo.jpg").apply { writeText("x") } // the system camera may still be filling it
        clearOldShots(cache)
        assertFalse(old.exists())
        assertTrue(waiting.exists())
        cache.deleteRecursively()
    }
}
