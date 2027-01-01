package app.bliss.mobile

import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Test

class CallHandsTest {
    /** A grey camera picture with padding at the end of each line, as cameras give them. */
    private class Yuv(val w: Int, val h: Int, light: Int = 126) {
        val strideY = w + 6
        val strideC = w / 2 + 3
        val y = ByteBuffer.allocateDirect(strideY * h).also { b -> repeat(b.capacity()) { b.put(it, light.toByte()) } }
        val u = ByteBuffer.allocateDirect(strideC * h / 2).also { b -> repeat(b.capacity()) { b.put(it, 128.toByte()) } }
        val v = ByteBuffer.allocateDirect(strideC * h / 2).also { b -> repeat(b.capacity()) { b.put(it, 128.toByte()) } }
        fun over(pixels: IntArray) = layOver(pixels, w, h, y, strideY, u, strideC, v, strideC)
        fun colours(turn: Int = 0) = yuvUpright(y, strideY, u, strideC, v, strideC, w, h, turn)
    }

    private fun near(want: Int, got: Int) {
        for (shift in listOf(16, 8, 0)) assertEquals("%08x is not %08x".format(got, want), (want shr shift and 255).toFloat(), (got shr shift and 255).toFloat(), 6f)
    }

    @Test fun effectsKeepTheirColoursInTheCall() {
        for (colour in listOf(0xFFF0527A.toInt(), 0xFFCFE14F.toInt(), 0xFF6FC3F7.toInt(), 0xFFFFFFFF.toInt(), 0xFF000000.toInt())) {
            val picture = Yuv(8, 6)
            picture.over(IntArray(48) { colour })
            picture.colours().forEach { near(colour, it) }
        }
    }

    @Test fun onlyWhatIsDrawnChangesThePicture() {
        val picture = Yuv(8, 6)
        val before = picture.colours()
        picture.over(IntArray(48) { if (it % 8 < 4) 0 else 0xFFFFFFFF.toInt() })
        val after = picture.colours()
        for (i in 0 until 48) if (i % 8 < 4) assertEquals(before[i], after[i]) else near(0xFFFFFF, after[i])
        // The padding beside the picture stays as it was.
        for (row in 0 until 6) assertEquals(126.toByte(), picture.y.get(row * picture.strideY + 8))
        // Half see-through white lands halfway.
        val half = Yuv(8, 6, light = 16)
        half.over(IntArray(48) { 0x80FFFFFF.toInt() })
        near(0x808080, half.colours()[0])
    }

    /** The phone is held upright but its camera lies on its side: the recogniser needs the picture turned. */
    @Test fun thePictureIsTurnedUpright() {
        assertEquals(6 to 8, upright(8, 6, 90))
        assertEquals(8 to 6, upright(8, 6, 180))
        val picture = Yuv(8, 6, light = 16)
        picture.y.put(0, 235.toByte()) // the first corner
        fun lit(turn: Int) = picture.colours(turn).indexOfFirst { it and 255 > 200 }
        assertEquals(0, lit(0))
        assertEquals("top right after a quarter turn", 5, lit(90))
        assertEquals("bottom right", 47, lit(180))
        assertEquals("bottom left", 7 * 6, lit(270))
    }
}
