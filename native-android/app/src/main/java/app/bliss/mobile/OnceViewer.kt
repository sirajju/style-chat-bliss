package app.bliss.mobile

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.*

/** Only this transient secure dialog owns the decrypted content. Never save or restore it. */
@Composable
internal fun OnceViewer(chat: Chat, entry: Entry, model: BlissModel, close: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var started by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var video by remember { mutableStateOf<ByteArray?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_PAUSE) close() }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            video?.fill(0)
        }
    }
    fun open() {
        if (started || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        started = true
        scope.launch {
            var plain: ByteArray? = null
            try {
                val service = model.callApi()
                val info = checkNotNull(entry.once)
                withContext(Dispatchers.IO) {
                    plain = service.consume(chat, entry)
                }
                if (entry.expires != 0L && entry.expires <= System.currentTimeMillis() / 1000)
                    throw MessagingError("Message expired.")
                if (info.video) {
                    video = plain
                    plain = null
                } else image = withContext(Dispatchers.Default) { scaledPhoto(checkNotNull(plain), 1600) }
            } catch (cancel: CancellationException) { throw cancel }
            catch (e: Exception) {
                failure = if (e is ApiFailure && e.status == 410) "Already opened or expired."
                    else "Unable to open. The server may already have counted this view."
            } finally { plain?.fill(0) }
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val photo = image
                val movie = video
                when {
                    !started -> {
                        Text("Open once?", style = MaterialTheme.typography.titleLarge)
                        Text("Opening consumes this view, even if the download fails. Leaving the app closes it.",
                            Modifier.padding(vertical = 16.dp))
                        Button(::open) { Text("Open now") }
                    }
                    failure != null -> Text(failure.orEmpty())
                    photo != null -> Image(photo.asImageBitmap(), "View-once photo", Modifier.weight(1f, fill = false))
                    movie != null -> InlinePlayer(movie, true, close, once = true)
                    else -> CircularProgressIndicator()
                }
                if (movie == null) TextButton(close) { Text(if (started) "Close" else "Cancel") }
            }
        }
    }
}
