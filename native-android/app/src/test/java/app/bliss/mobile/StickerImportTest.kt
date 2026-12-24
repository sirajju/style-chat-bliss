package app.bliss.mobile

import org.junit.Assert.*
import org.junit.Test

class StickerImportTest {
    @Test fun stickersScaleIntoServerBounds() {
        assertEquals(512 to 512, stickerScale(512, 512))
        assertEquals(512 to 256, stickerScale(1024, 512))
        assertEquals(64 to 128, stickerScale(32, 64))
        assertEquals(200 to 300, stickerScale(200, 300))
        // Too thin to fit both limits at once.
        assertNull(stickerScale(1000, 20))
        assertNull(stickerScale(0, 100))
    }

    @Test fun onlyPictureFilesAreImported() {
        assertTrue(isStickerFile("STK-20240101-WA0001.webp", ""))
        assertTrue(isStickerFile("x", "image/webp"))
        assertTrue(isStickerFile("a.PNG", ""))
        assertFalse(isStickerFile(".nomedia", ""))
        assertFalse(isStickerFile("clip.mp4", "video/mp4"))
    }

    @Test fun summaryNamesEveryOutcome() {
        assertEquals("Imported 1 sticker", StickerImport(1, 0, 0, false).summary)
        assertEquals("Imported 3 stickers · 2 already saved · 1 couldn’t be read · library full (120)",
            StickerImport(3, 2, 1, true).summary)
    }
}
