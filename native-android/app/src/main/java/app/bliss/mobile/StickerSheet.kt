package app.bliss.mobile

import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What you can do with a sticker. [still] is the picture already on screen, so it opens at once; [fetch] gets the sticker itself
 * (from this phone when it is there) for keeping it or sending it on. [more] adds rows, and is given a way to close the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StickerSheet(model: BlissModel, key: String, still: Bitmap?, fetch: () -> ByteArray, send: ((String?, ByteArray) -> Unit)?,
                          sendLabel: String = "Send again", close: () -> Unit, more: @Composable (() -> Unit) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved by model.savedStickers.collectAsState()
    var plain by remember(key) { mutableStateOf<ByteArray?>(null) }
    var picture by remember(key) { mutableStateOf(still) }
    var moving by remember(key) { mutableStateOf<Drawable?>(null) }
    var id by remember(key) { mutableStateOf<String?>(null) }
    var failed by remember(key) { mutableStateOf(false) }
    var working by remember(key) { mutableStateOf("") }
    LaunchedEffect(key) {
        withContext(Dispatchers.IO) {
            val bytes = try { fetch() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            if (bytes == null) { failed = true; return@withContext }
            model.screen.value.account?.let { model.cachedStickerIds(it.id) }
            id = key.removePrefix("saved:").takeIf { it != key } ?: model.savedSticker(bytes)
            moving = animatedStickerDrawable(bytes, 480)
            if (picture == null && moving == null) picture = runCatching { scaledPhoto(bytes, 480) }.getOrNull()
            plain = bytes
        }
    }
    val favourite = id != null && id in saved.orEmpty()
    /** Runs one change; what the person reads afterwards, or why it didn't work. */
    fun change(name: String, done: String, block: (ByteArray) -> Unit) {
        val bytes = plain ?: return
        if (working.isNotEmpty()) return
        working = name
        scope.launch {
            val trouble = withContext(Dispatchers.IO) {
                try { block(bytes); null }
                catch (e: CancellationException) { throw e }
                catch (e: ApiFailure) { if (e.status == 409) "You can keep up to 120 stickers." else "Couldn’t do that. Try again." }
                catch (_: Exception) { "Couldn’t reach the server. Try again." }
            }
            working = ""
            context.say(trouble ?: done)
        }
    }
    ModalBottomSheet(close, containerColor = MaterialTheme.colorScheme.background) {
        StickerChoices(picture, moving, favourite, favourite && saved?.firstOrNull() == id, plain != null && working.isEmpty(), failed, working,
            favour = {
                if (favourite) change("favourite", "Removed from favourites") { model.dropSticker(checkNotNull(id)) }
                else change("favourite", "Added to favourites") { id = model.saveSticker(it) }
            },
            top = { change("top", "Moved to the top of your favourites") { bytes -> model.stickerToTop((id?.takeIf { favourite } ?: model.saveSticker(bytes)).also { id = it }) } },
            send = send?.let { go -> { plain?.let { go(id.takeIf { favourite }, it) }; close() } }, sendLabel) { more(close) }
    }
}

/** The sheet's contents, apart from its window so it can be drawn in tests. */
@Composable
internal fun StickerChoices(picture: Bitmap?, moving: Drawable?, favourite: Boolean, first: Boolean, ready: Boolean, failed: Boolean, working: String,
                            favour: () -> Unit, top: () -> Unit, send: (() -> Unit)?, sendLabel: String = "Send again", more: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(176.dp), contentAlignment = Alignment.Center) {
            if (moving != null) AnimatedStickerView(moving, "Sticker", Modifier.fillMaxSize())
            else if (picture != null) Image(picture.asImageBitmap(), "Sticker", Modifier.fillMaxSize())
            else Glyph(R.drawable.ic_sticker, size = 48, color = faint)
        }
        if (failed) Text("This sticker couldn’t be fetched. Check your connection and open it again.", Modifier.padding(top = 10.dp),
            style = webType.bodySmall, color = subtle, textAlign = TextAlign.Center)
        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StickerAction(if (favourite) R.drawable.heart_filled else R.drawable.ic_heart, if (favourite) "Favourite" else "Add to favourites",
                ready, working == "favourite", Modifier.weight(1f), favourite, favour)
            StickerAction(R.drawable.ic_arrowuptoline, if (first) "At the top" else "Move to top", ready && !first, working == "top", Modifier.weight(1f), false, top)
            if (send != null) StickerAction(R.drawable.ic_send, sendLabel, ready, false, Modifier.weight(1f), false, send)
        }
        more()
    }
}

@Composable
private fun StickerAction(icon: Int, label: String, enabled: Boolean, busy: Boolean, modifier: Modifier, on: Boolean, click: () -> Unit) {
    val ink = if (on) selectedInk else MaterialTheme.colorScheme.onSurface
    val shape = RoundedCornerShape(20.dp)
    Column(modifier.heightIn(min = 88.dp).clip(shape).background(if (on) selectedBg else MaterialTheme.colorScheme.surface)
        .clickable(enabled = enabled, role = Role.Button, onClick = click).padding(horizontal = 6.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = accentInk, strokeWidth = 2.dp)
            else Glyph(icon, size = 22, color = if (enabled || on) ink else faint)
        }
        Text(label, style = webType.labelMedium.webLine(), color = if (enabled || on) ink else subtle, textAlign = TextAlign.Center)
    }
}
