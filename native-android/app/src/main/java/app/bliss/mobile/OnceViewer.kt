package app.bliss.mobile

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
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
    val (top, bottom) = systemBarSpace()
    val body = @Composable {
        if (!started) Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = top, bottom = bottom)) {
            PanelTitle(if (entry.once?.video == true) "View-once video" else "View-once photo", close)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(R.drawable.ic_eye, "You can open this once",
                    "After you close it, it's gone. Opening counts even if the download fails, and leaving the app closes it.")
            }
            Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { ActionButton("Open now", true, action = ::open) }
        } else Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(top = top, bottom = bottom)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IslandTool(R.drawable.ic_x, "Close", click = close)
                Column(Modifier.weight(1f).heightIn(min = 52.dp).island().padding(horizontal = 18.dp, vertical = 6.dp), verticalArrangement = Arrangement.Center) {
                    Text("View once", style = webType.titleSmall.webLine())
                    Text("Gone when you close it", style = webType.bodySmall.webLine(), color = subtle, maxLines = 1)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 12.dp), contentAlignment = Alignment.Center) {
                val photo = image
                val movie = video
                when {
                    failure != null -> Text(failure.orEmpty(), Modifier.padding(horizontal = 32.dp), style = webType.bodyLarge,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    photo != null -> Image(photo.asImageBitmap(), "View-once photo", Modifier.aspectRatio(photo.width.toFloat() / photo.height).clip(RoundedCornerShape(28.dp)))
                    movie != null -> InlinePlayer(movie, true, close, once = true, fullScreen = true)
                    else -> CircularProgressIndicator(Modifier.size(32.dp), color = Look.lime2, strokeWidth = 3.dp)
                }
            }
        }
    }
    if (LocalPagesInline.current) body()
    else Dialog(onDismissRequest = close, properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn,
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullScreenWindow(darkIcons = !night)
        body()
    }
}
