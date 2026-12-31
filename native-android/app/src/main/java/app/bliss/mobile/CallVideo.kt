package app.bliss.mobile

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * One side's live video, drawn inside the page like any other view, so it can be round, move under a finger and shrink
 * into a corner. (A SurfaceView draws behind the window through a hole, and the chat behind showed beside the video.)
 * The picture fills the view: whatever doesn't fit its shape is cut off evenly at the edges.
 */
internal class CallVideo(context: Context) : TextureView(context), TextureView.SurfaceTextureListener, VideoSink {
    private val renderer = EglRenderer("BlissCall")
    private var open = false
    @Volatile private var ratio = 0f
    /** Hears the picture's own shape (width / height), also when the other person turns their phone. */
    var shaped: (Float) -> Unit = {}

    fun open(shared: EglBase.Context, mirror: Boolean) {
        renderer.init(shared, EglBase.CONFIG_PLAIN, GlRectDrawer())
        renderer.setMirror(mirror)
        open = true
        surfaceTextureListener = this
    }

    fun mirror(on: Boolean) = renderer.setMirror(on)

    fun close() {
        if (!open) return
        open = false
        surfaceTextureListener = null
        shaped = {}
        renderer.release()
    }

    override fun onFrame(frame: VideoFrame) {
        val shape = frame.rotatedWidth.toFloat() / frame.rotatedHeight.coerceAtLeast(1)
        if (shape != ratio) { ratio = shape; post { shaped(shape) } }
        renderer.onFrame(frame)
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        renderer.setLayoutAspectRatio(width.toFloat() / height.coerceAtLeast(1))
        renderer.createEglSurface(texture)
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) =
        renderer.setLayoutAspectRatio(width.toFloat() / height.coerceAtLeast(1))

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        // The texture goes away when this returns: wait until nothing draws into it any more.
        val done = CountDownLatch(1)
        renderer.releaseEglSurface { done.countDown() }
        runCatching { done.await(1, TimeUnit.SECONDS) }
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}

/** [mine]: your own camera, else theirs. Fills the space, or with [whole] shows all of the picture inside it. */
@Composable
internal fun CallPicture(media: CallMedia, mine: Boolean, whole: Boolean) = key(media, mine) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        var shape by remember { mutableFloatStateOf(0f) }
        val room = maxWidth / maxHeight
        AndroidView({ context -> media.show(context, mine).also { view -> view.shaped = { shape = it } } },
            if (whole && shape > 0f) Modifier.aspectRatio(shape, matchHeightConstraintsFirst = room > shape) else Modifier.fillMaxSize(),
            onRelease = media::hide)
    }
}
