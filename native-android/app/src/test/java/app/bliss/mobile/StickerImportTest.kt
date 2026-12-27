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

    /** A minimal animated WebP: RIFF/WEBP, VP8X (flags, canvas), ANIM, one empty ANMF, plus [pad] filler bytes. */
    private fun webp(width: Int = 512, height: Int = 512, flags: Int = 0x12, pad: Int = 0): ByteArray {
        fun chunk(id: String, payload: ByteArray): ByteArray {
            val size = payload.size
            return id.toByteArray() + byteArrayOf(size.toByte(), (size shr 8).toByte(), (size shr 16).toByte(), (size shr 24).toByte()) +
                payload + ByteArray(size and 1)
        }
        fun u24(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte())
        val vp8x = byteArrayOf(flags.toByte(), 0, 0, 0) + u24(width - 1) + u24(height - 1)
        val body = "WEBP".toByteArray() + chunk("VP8X", vp8x) + chunk("ANIM", ByteArray(6)) + chunk("ANMF", ByteArray(16 + pad))
        val n = body.size
        return "RIFF".toByteArray() + byteArrayOf(n.toByte(), (n shr 8).toByte(), (n shr 16).toByte(), (n shr 24).toByte()) + body
    }

    @Test fun animatedWebpIsRecognisedAndKept() {
        assertEquals(512 to 300, animatedWebpSize(webp(512, 300)))
        assertTrue(isWebp(webp()))
        assertTrue(isUploadableAnimatedWebp(webp()))
        assertTrue(isUploadableAnimatedWebp(webp(64, 64)))
    }

    @Test fun stillOrOddStickersFallBackToPng() {
        assertNull("no animation flag", animatedWebpSize(webp(flags = 0x10)))
        assertNull("truncated", animatedWebpSize(webp().copyOf(40)))
        assertNull("PNG", animatedWebpSize(byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47) + ByteArray(60)))
        assertFalse(isWebp(ByteArray(4)))
        assertFalse("too wide", isUploadableAnimatedWebp(webp(width = 600)))
        assertFalse("too small", isUploadableAnimatedWebp(webp(height = 32)))
        assertFalse("over 1 MiB", isUploadableAnimatedWebp(webp(pad = 1 shl 20)))
    }

    @Test fun animatedStickersDecodeSmall() {
        assertEquals(180 to 90, stickerTargetSize(512, 256, 180))
        assertEquals(100 to 120, stickerTargetSize(100, 120, 180))
    }

    @Test fun summaryNamesEveryOutcome() {
        assertEquals("Imported 1 sticker", StickerImport(1, 0, 0, false).summary)
        assertEquals("Imported 3 stickers · 2 already saved · 1 couldn’t be read · library full (120)",
            StickerImport(3, 2, 1, true).summary)
    }
}
