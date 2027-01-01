package app.bliss.mobile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.webrtc.VideoFrame
import org.webrtc.VideoProcessor
import org.webrtc.VideoSink

/** How often a call looks for a hand, in milliseconds. */
private const val LOOK_EVERY = 130L

/** The picture as it stands upright, [turn] degrees clockwise from how the camera gives it: its width and height. */
internal fun upright(w: Int, h: Int, turn: Int) = if (turn % 180 == 0) w to h else h to w

/** A camera picture (YUV, as video has it) as upright ARGB pixels. */
internal fun yuvUpright(y: ByteBuffer, strideY: Int, u: ByteBuffer, strideU: Int, v: ByteBuffer, strideV: Int, w: Int, h: Int, turn: Int): IntArray {
    val (wide, high) = upright(w, h, turn)
    val out = IntArray(w * h)
    for (row in 0 until high) for (column in 0 until wide) {
        val sx: Int
        val sy: Int
        when ((turn % 360 + 360) % 360) {
            90 -> { sx = row; sy = h - 1 - column }
            180 -> { sx = w - 1 - column; sy = h - 1 - row }
            270 -> { sx = w - 1 - row; sy = column }
            else -> { sx = column; sy = row }
        }
        val l = 298 * ((y.get(y.position() + sy * strideY + sx).toInt() and 255) - 16)
        val cb = (u.get(u.position() + sy / 2 * strideU + sx / 2).toInt() and 255) - 128
        val cr = (v.get(v.position() + sy / 2 * strideV + sx / 2).toInt() and 255) - 128
        val r = ((l + 409 * cr + 128) shr 8).coerceIn(0, 255)
        val g = ((l - 100 * cb - 208 * cr + 128) shr 8).coerceIn(0, 255)
        val b = ((l + 516 * cb + 128) shr 8).coerceIn(0, 255)
        out[row * wide + column] = (255 shl 24) or (r shl 16) or (g shl 8) or b
    }
    return out
}

/** Lays ARGB [pixels] of the same size over a camera picture, in place. Only touches where something is drawn. */
internal fun layOver(pixels: IntArray, w: Int, h: Int, y: ByteBuffer, strideY: Int, u: ByteBuffer, strideU: Int, v: ByteBuffer, strideV: Int) {
    val line = ByteArray(w)
    val lineU = ByteArray((w + 1) / 2)
    val lineV = ByteArray((w + 1) / 2)
    fun row(plane: ByteBuffer, at: Int, bytes: ByteArray, write: Boolean) {
        val place = plane.duplicate()
        place.position(plane.position() + at)
        if (write) place.put(bytes) else place.get(bytes)
    }
    for (sy in 0 until h) {
        val from = sy * w
        if ((0 until w).none { pixels[from + it] ushr 24 != 0 }) continue
        val chroma = sy % 2 == 0
        row(y, sy * strideY, line, false)
        if (chroma) { row(u, sy / 2 * strideU, lineU, false); row(v, sy / 2 * strideV, lineV, false) }
        for (sx in 0 until w) {
            val p = pixels[from + sx]
            val a = p ushr 24
            if (a == 0) continue
            val r = p shr 16 and 255
            val g = p shr 8 and 255
            val b = p and 255
            fun mix(old: Byte, new: Int) = (((old.toInt() and 255) * (255 - a) + new * a + 127) / 255).toByte()
            line[sx] = mix(line[sx], ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16)
            if (chroma && sx % 2 == 0) {
                lineU[sx / 2] = mix(lineU[sx / 2], ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128)
                lineV[sx / 2] = mix(lineV[sx / 2], ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128)
            }
        }
        row(y, sy * strideY, line, true)
        if (chroma) { row(u, sy / 2 * strideU, lineU, true); row(v, sy / 2 * strideV, lineV, true) }
    }
}

/**
 * Hand effects in a video call. It sits between your camera and the call: your own hands are looked at on this phone and
 * what they set off is drawn into your picture, so the other person sees it too, with any app. Their hands are never looked at.
 * Frames come on the camera's thread; while nothing goes on they pass untouched.
 */
internal class CallHands(private val context: Context, private val model: File, private val failed: () -> Unit) : VideoProcessor {
    private val looking = Executors.newSingleThreadExecutor()
    private val busy = AtomicBoolean()
    private val power = context.getSystemService(PowerManager::class.java)
    @Volatile private var sink: VideoSink? = null
    @Volatile private var moment: HandMoment? = null
    @Volatile private var closed = false
    // Only on the thread that looks.
    private var eyes: HandEyes? = null
    private val gate = HandGate()
    // Only on the camera's thread.
    private var looked = 0L
    private var cooled = 0L
    private var page: Bitmap? = null
    private var pixels = IntArray(0)

    override fun setSink(next: VideoSink?) { sink = next }
    override fun onCapturerStarted(success: Boolean) = Unit
    override fun onCapturerStopped() = Unit

    override fun onFrameCaptured(frame: VideoFrame) {
        val out = sink ?: return
        if (closed) return out.onFrame(frame)
        look(frame)
        val now = moment?.takeIf { it.seconds() <= EFFECT_SECONDS }
        val drawn = now?.let { runCatching { draw(frame, it) }.onFailure { e -> Log.w("BlissHands", "call effect not drawn: ${e.message}") }.getOrNull() }
        if (drawn == null) out.onFrame(frame) else try { out.onFrame(drawn) } finally { drawn.release() }
    }

    private fun look(frame: VideoFrame) {
        val now = SystemClock.elapsedRealtime()
        if (now - looked < LOOK_EVERY || now < cooled || !busy.compareAndSet(false, true)) return
        looked = now
        // A hot phone keeps the call going without looking for hands.
        if (Build.VERSION.SDK_INT >= 29 && power.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE) { cooled = now + 3000; busy.set(false); return }
        val started = runCatching {
            val buffer = frame.buffer
            val part = (320f / minOf(buffer.width, buffer.height)).coerceAtMost(1f)
            val w = (buffer.width * part).toInt() / 2 * 2
            val h = (buffer.height * part).toInt() / 2 * 2
            val turn = frame.rotation
            val small = buffer.cropAndScale(0, 0, buffer.width, buffer.height, w, h)
            val colours = try {
                val yuv = checkNotNull(small.toI420())
                try { yuvUpright(yuv.dataY, yuv.strideY, yuv.dataU, yuv.strideU, yuv.dataV, yuv.strideV, w, h, turn) } finally { yuv.release() }
            } finally { small.release() }
            val (wide, high) = upright(w, h, turn)
            looking.execute { try { see(Bitmap.createBitmap(colours, wide, high, Bitmap.Config.ARGB_8888)) } finally { busy.set(false) } }
        }
        if (started.isFailure) busy.set(false)
    }

    private fun see(picture: Bitmap) {
        if (closed) return
        val seer = eyes ?: HandEyes(context, model).also { eyes = it }
        if (!seer.open()) { closed = true; failed(); return }
        val hands = seer.look(picture)
        val effect = gate.see(effectOf(hands), SystemClock.elapsedRealtime()) ?: return
        val all = hands.flatMap { it.points }
        moment = HandMoment(effect, (all.map { it.first }.average().toFloat() / picture.width).coerceIn(0f, 1f),
            (all.map { it.second }.average().toFloat() / picture.height).coerceIn(0f, 1f))
    }

    private fun draw(frame: VideoFrame, now: HandMoment): VideoFrame? {
        // The camera's own pictures sit on the graphics chip, so this is a copy and nobody else's picture changes.
        if (frame.buffer is VideoFrame.I420Buffer) return null
        val w = frame.buffer.width
        val h = frame.buffer.height
        val page = page?.takeIf { it.width == w && it.height == h } ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { page = it; pixels = IntArray(w * h) }
        page.eraseColor(Color.TRANSPARENT)
        val (wide, high) = upright(w, h, frame.rotation)
        Canvas(page).apply {
            translate(w / 2f, h / 2f)
            rotate(-frame.rotation.toFloat())
            translate(-wide / 2f, -high / 2f)
            drawHandEffect(now.effect, now.seconds(), wide.toFloat(), high.toFloat(), now.x, now.y)
        }
        page.getPixels(pixels, 0, w, 0, 0, w, h)
        val yuv = checkNotNull(frame.buffer.toI420())
        try { layOver(pixels, w, h, yuv.dataY, yuv.strideY, yuv.dataU, yuv.strideU, yuv.dataV, yuv.strideV) }
        catch (e: Exception) { yuv.release(); throw e }
        return VideoFrame(yuv, frame.rotation, frame.timestampNs)
    }

    fun close() {
        closed = true
        looking.execute { eyes?.close(); eyes = null }
        looking.shutdown()
    }
}
