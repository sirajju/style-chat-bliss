package app.bliss.mobile.snap

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.view.Choreographer
import android.view.View
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import app.bliss.mobile.*
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy

/** The emoji panel adds to what is already in the message box, tap after tap. */
class EmojiInsertTest {
    @get:Rule val paparazzi = Paparazzi(deviceConfig = DeviceConfig.PIXEL_5, showSystemUi = false)

    private fun SemanticsNode.tap(label: String): Boolean {
        val click = config.getOrNull(SemanticsActions.OnClick)
        if (click?.label == label) { click.action?.invoke(); return true }
        return children.any { it.tap(label) }
    }

    /** The preview context has no storage; the panel only keeps its recent emoji there. */
    private fun withStorage(base: Context) = object : ContextWrapper(base) {
        private val kept = mutableMapOf<String, String?>()
        private val editor: SharedPreferences.Editor = stand { name, args ->
            if (name == "putString") kept[args[0] as String] = args[1] as String?
            if (name == "apply") null else editor()
        }
        private fun editor() = editor
        private val store: SharedPreferences = stand { name, args ->
            when (name) { "edit" -> editor; "getString" -> kept[args[0] as String] ?: args[1]; else -> error(name) }
        }
        override fun getSharedPreferences(name: String, mode: Int) = store
    }
    private inline fun <reified T> stand(crossinline answer: (String, Array<Any?>) -> Any?): T =
        Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { _, method, args -> answer(method.name, args ?: emptyArray()) } as T

    /** Hand effects are there from the start, but nobody's mobile data pays for them unasked. */
    @Test fun handEffectsAreOnAndWaitForWifi() {
        val model = paparazzi.model(Screen(page = Page.Chats, server = "https://example.test/", account = me))
        assertEquals(true, model.handEffects.value)
        assertEquals(false, model.handsChosen)
        assertEquals(HandModel.Missing, model.handModel.state.value)
    }

    @Test fun everyTapAddsOne() {
        val model = paparazzi.model(Screen(page = Page.Chats, server = "https://example.test/", account = me))
        val chat = Chat("c1", "Maya", "", 0, 0, false, false, false)
        val symbols = emojiCategories.first().second.take(3)
        var text by mutableStateOf("Hi ")
        var drawn = ""
        val taps = mutableListOf<Boolean>()
        stillMotion = true
        var root: RootForTest? = null
        val storage = withStorage(paparazzi.context)
        val panel = ComposeView(paparazzi.context).apply { setContent {
            // As in the conversation: the panel is handed the text of this very drawing.
            val now = text
            root = LocalView.current as RootForTest
            CompositionLocalProvider(LocalContext provides storage) { BlissTheme(blissColors(false)) {
                ExpressionPanel(chat, model, 0, 420.dp, {}, insert = { text = now + it }, backspace = {}, attached = {})
            } }
            SideEffect { drawn = now }
        } }
        // Redrawn by this test itself, step by step. Compose's own queue is shared between tests and sometimes stands still on a busy computer.
        val clock = BroadcastFrameClock()
        val drawing = CoroutineScope(Dispatchers.Unconfined + clock + Job())
        val recomposer = Recomposer(drawing.coroutineContext)
        drawing.launch { recomposer.runRecomposeAndApplyChanges() }
        panel.setParentCompositionContext(recomposer)
        var frame = 0
        val tapper = object : Choreographer.FrameCallback {
            override fun doFrame(now: Long) {
                Snapshot.sendApplyNotifications()
                clock.sendFrame(now)
                if (++frame % 5 == 0 && drawn == text && taps.size < symbols.size)
                    taps += root!!.semanticsOwner.unmergedRootSemanticsNode.tap(symbols[taps.size])
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
        panel.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Choreographer.getInstance().postFrameCallback(tapper)
            override fun onViewDetachedFromWindow(v: View) = Choreographer.getInstance().removeFrameCallback(tapper)
        })
        paparazzi.gif(panel, end = 1500, fps = 30)
        recomposer.cancel()
        drawing.cancel()
        assertEquals(listOf(true, true, true), taps)
        assertEquals("Hi " + symbols.joinToString(""), text)
    }
}
