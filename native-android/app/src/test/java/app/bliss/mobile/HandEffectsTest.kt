package app.bliss.mobile

import java.io.File
import java.security.MessageDigest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class HandEffectsTest {
    private fun hand(points: String, shape: String = "None") =
        HandPose(shape, points.split(",").map { it.split(" ").let { (x, y) -> x.toFloat() to y.toFloat() } })

    // What the recogniser saw in photos of four poses; only the points are kept.
    private val hearts = listOf(
        hand("328 183,312 183,300 183,288 189,278 195,299 156,285 151,278 154,277 159,299 153,282 144,274 148,272 155,299 151,281 145,273 152,271 159,299 151,282 150,276 156,275 163") to
            hand("216 198,232 199,247 195,259 198,268 204,245 170,256 162,265 166,269 172,243 166,255 153,265 159,269 170,239 163,252 148,263 154,269 165,235 163,249 154,259 158,266 166"),
        hand("287 164,268 170,255 173,244 182,236 188,251 139,230 140,226 148,229 157,251 136,226 136,225 147,230 158,252 137,227 137,225 149,231 159,252 140,231 141,227 150,229 159") to
            hand("180 192,193 191,209 186,221 187,231 193,207 162,217 147,223 153,226 161,202 159,213 141,221 148,223 157,196 158,207 140,217 148,219 157,190 160,202 151,210 156,214 163"),
        hand("219 271,229 277,240 278,249 279,255 281,246 267,256 261,262 260,267 259,245 263,254 257,260 257,264 257,243 261,251 255,256 255,260 256,240 260,247 255,250 254,253 254") to
            hand("290 278,281 278,272 277,264 278,259 280,271 261,266 250,262 250,261 254,275 259,270 247,266 248,265 253,280 259,275 249,270 250,268 254,287 259,284 251,281 252,279 256"),
        hand("292 237,281 237,270 236,261 237,256 241,268 222,260 213,258 217,259 221,271 219,263 210,261 215,262 220,275 218,266 209,263 216,265 223,280 217,272 214,267 218,265 222") to
            hand("246 225,257 231,264 232,269 231,269 231,268 223,277 220,275 225,271 230,264 218,274 213,273 219,269 224,258 215,267 209,267 216,264 223,253 214,259 211,262 217,261 224")
    )
    private val flat = HandPose("None", List(21) { 0f to 0f })

    /** An open hand pointing up from ([x], 100), fingertips 40 above the knuckles, thumb tip half way. */
    private fun upright(x: Float, shape: String = "None") = HandPose(shape, List(21) { i ->
        when (i) { 0 -> x to 100f; 4 -> x to 40f; 6 -> x to 20f; 8 -> x to 0f; 9 -> x to 55f; else -> x to 50f } })

    @Test fun `hearts from real hands are recognised, either hand first and mirrored`() {
        hearts.forEachIndexed { i, (a, b) ->
            assertEquals("heart $i", HandEffect.Hearts, effectOf(listOf(a, b)))
            assertEquals("heart $i, other order", HandEffect.Hearts, effectOf(listOf(b, a)))
            fun flip(hand: HandPose) = HandPose(hand.shape, hand.points.map { -it.first to it.second })
            assertEquals("heart $i, mirrored", HandEffect.Hearts, effectOf(listOf(flip(a), flip(b))))
        }
    }

    @Test fun `other ways of bringing hands together are no heart`() {
        assertFalse("praying", isHeart(upright(100f), upright(112f)))
        assertFalse("apart", isHeart(upright(100f), upright(300f)))
        val (a, b) = hearts[0]
        fun turned(hand: HandPose) = HandPose(hand.shape, hand.points.map { it.first to -it.second })
        assertFalse("upside down", isHeart(turned(a), turned(b)))
        assertFalse("one hand near, one far", isHeart(a, HandPose("None", b.points.map { it.first * .4f + 165f to it.second * .4f + 110f })))
        assertFalse(isHeart(flat, flat))
        assertFalse(isHeart(HandPose("None", emptyList()), a))
    }

    @Test fun `named shapes, one hand and two`() {
        fun seen(vararg shapes: String) = effectOf(shapes.mapIndexed { i, shape -> upright(100f + 200 * i, shape) })
        assertEquals(HandEffect.Like, seen("Thumb_Up"))
        assertEquals(HandEffect.Fireworks, seen("Thumb_Up", "Thumb_Up"))
        assertEquals(HandEffect.Dislike, seen("None", "Thumb_Down"))
        assertEquals(HandEffect.Rain, seen("Thumb_Down", "Thumb_Down"))
        assertEquals(HandEffect.Balloons, seen("Victory"))
        assertEquals(HandEffect.Confetti, seen("Victory", "Victory"))
        assertEquals(HandEffect.Lasers, seen("ILoveYou"))
        assertNull(seen("Thumb_Up", "Thumb_Down"))
        assertNull(seen("Open_Palm", "Closed_Fist"))
        assertNull(seen())
    }

    @Test fun `a shape is held, works once, and effects keep their distance`() {
        val gate = HandGate()
        assertNull(gate.see(HandEffect.Like, 0))
        assertNull("too short", gate.see(HandEffect.Like, 300))
        assertNull("one missed look", gate.see(null, 400))
        assertEquals(HandEffect.Like, gate.see(HandEffect.Like, 500))
        for (at in 600L..9000L step 110) assertNull("still held", gate.see(HandEffect.Like, at))
        assertNull(gate.see(null, 9500))
        assertNull(gate.see(HandEffect.Like, 9600))
        assertEquals("again after letting go", HandEffect.Like, gate.see(HandEffect.Like, 10_100))
        assertNull(gate.see(HandEffect.Rain, 10_200))
        assertNull("too soon after the last", gate.see(HandEffect.Rain, 11_000))
        assertEquals("held on until it may", HandEffect.Rain, gate.see(HandEffect.Rain, 13_700))
    }

    @Test fun `a second thumb in time means fireworks, not a like`() {
        val gate = HandGate()
        gate.see(HandEffect.Like, 0)
        assertNull(gate.see(HandEffect.Fireworks, 300))
        assertNull(gate.see(HandEffect.Fireworks, 600))
        assertEquals(HandEffect.Fireworks, gate.see(HandEffect.Fireworks, 760))
    }

    @Test fun `only the expected recogniser file is kept`() {
        val good = ByteArray(200_000) { (it * 31).toByte() }
        val sum = MessageDigest.getInstance("SHA-256").digest(good).joinToString("") { "%02x".format(it) }
        val dir = kotlin.io.path.createTempDirectory().toFile()
        MockWebServer().use { server ->
            fun answer(bytes: ByteArray, code: Int = 200) = server.enqueue(MockResponse().setResponseCode(code).setBody(Buffer().write(bytes)))
            fun store() = HandModelStore(dir, server.url("/m").toString(), sum, good.size.toLong()) { OkHttpClient() }
            val store = store()
            assertEquals(HandModel.Missing, store.state.value)
            answer(good.copyOf().also { it[7] = 0 }); store.fetch()
            assertEquals("changed on the way", HandModel.Failed, store.state.value)
            answer(good + 1); store.fetch()
            assertEquals("too long", HandModel.Failed, store.state.value)
            answer(ByteArray(0), 404); store.fetch()
            assertEquals(HandModel.Failed, store.state.value)
            assertEquals("nothing left behind", 0, dir.listFiles()!!.size)
            answer(good); store.fetch()
            assertEquals(HandModel.Ready, store.state.value)
            assertArrayEquals(good, store.file.readBytes())
            store.fetch()
            assertEquals("not fetched twice", 4, server.requestCount)
            assertEquals("there after a restart", HandModel.Ready, store().state.value)
        }
        dir.deleteRecursively()
    }

    @Test fun `the recogniser's statistics stay cut out of the build`() {
        val build = File("build.gradle.kts").readText()
        assertTrue(build.contains("transformClassesWith(SilentMediaPipe::class.java"))
        // The rewrite is made for this version's classes: look at them again before changing it.
        assertTrue(build.contains("com.google.mediapipe:tasks-vision:0.10.29"))
        // 1.0.35 shipped without this, and there the recogniser never started.
        assertTrue(File("proguard-rules.pro").readText().contains("-keep class com.google.common.flogger.** { *; }"))
    }

    @Test fun `pulling the main button up starts filming, a nudge doesn't`() {
        assertTrue(startsFilming(PULL_FULL, 0f))
        assertTrue("a quick flick", startsFilming(30f, 1200f))
        assertFalse("pulled and brought back", startsFilming(15f, -300f))
        assertFalse(startsFilming(40f, 100f))
        assertFalse(startsFilming(12f, 2000f))
    }
}
