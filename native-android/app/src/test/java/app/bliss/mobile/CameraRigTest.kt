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
