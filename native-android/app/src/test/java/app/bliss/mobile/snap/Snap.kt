package app.bliss.mobile.snap

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.bliss.mobile.*
import app.cash.paparazzi.Paparazzi

/** A colour theme for the next picture; a new model otherwise starts with the stored one. */
internal var snapPaint: String? = null
/** Likewise a style, with its own colour. */
internal var snapStyle: AppStyle? = null
internal var snapWall = StyleWall.Pattern

/** A BlissModel with no server, for rendering screens in Paparazzi. */
internal fun Paparazzi.model(screen: Screen): BlissModel {
    val root = java.nio.file.Files.createTempDirectory("bliss-snap").toFile()
    val base = object : ContextWrapper(context) {
        override fun getFilesDir() = java.io.File(root, "files").apply { mkdirs() }
        override fun getNoBackupFilesDir() = java.io.File(root, "nobackup").apply { mkdirs() }
        override fun getCacheDir() = java.io.File(root, "cache").apply { mkdirs() }
        override fun getDataDir() = root
        override fun getApplicationContext(): Context = this
    }
    val app = Application()
    ContextWrapper::class.java.getDeclaredMethod("attachBaseContext", Context::class.java).apply { isAccessible = true }
        .invoke(app, base)
    return BlissModel(app).also { model -> model.preview(screen); snapStyle?.let { style -> Look.style = style; Look.wall = snapWall; Look.paint = paints.first { it.name == style.paint } }
        snapPaint?.let { name -> Look.paint = paints.first { it.name == name } } }
}

private val registry = object : androidx.activity.result.ActivityResultRegistryOwner {
    override val activityResultRegistry = object : androidx.activity.result.ActivityResultRegistry() {
        override fun <I, O> onLaunch(requestCode: Int, contract: androidx.activity.result.contract.ActivityResultContract<I, O>,
                                     input: I, options: androidx.core.app.ActivityOptionsCompat?) = Unit
    }
}

/** Set by [DarkSnapshots], which draws every page again after dark. */
internal var snapDark = false

/** [after] draws the screen that many milliseconds in, once scrolling and entrances have settled. */
internal fun Paparazzi.screen(dark: Boolean = snapDark, after: Long = 0, content: @Composable () -> Unit) {
    stillMotion = true
    if (festiveMonth == null) festiveMonth = 10
    val page: @Composable () -> Unit = {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.activity.compose.LocalActivityResultRegistryOwner provides registry) {
            BlissTheme(blissColors(dark)) { Surface(Modifier.fillMaxSize(), color = blissColors(dark).run { if (dark) background else surface }) { androidx.compose.foundation.layout.Column { content() } } }
        }
    }
    if (after == 0L) snapshot { page() }
    else snapshot(androidx.compose.ui.platform.ComposeView(context).apply { setContent(page) }, offsetMillis = after)
}

internal val me = Account("u1", "Alex Reed")
internal val sample = Profile("Alex Reed", "person@example.com", "Nothing, just building", "+1 555 010 0199", "Lisbon", "")
