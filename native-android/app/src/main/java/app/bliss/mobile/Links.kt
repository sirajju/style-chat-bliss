package app.bliss.mobile

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale

// Same rules as linkify / hasLink in src/lib/media.ts: only http(s) links, trailing punctuation dropped.
private val LINK = Regex("https?://[^\\s<>\"'`]+", RegexOption.IGNORE_CASE)
private val HAS_LINK = Regex("https?://[^\\s<>\"'`]", RegexOption.IGNORE_CASE)
private val TRAILING = Regex("[.,!?:;'\"\\]}>]$")

internal fun hasLink(text: String) = HAS_LINK.containsMatchIn(text)

/** Where each web link sits in [text], and the address it opens. */
internal fun linkRanges(text: String): List<Pair<IntRange, String>> = LINK.findAll(text).mapNotNull { match ->
    var url = match.value
    while (TRAILING.containsMatchIn(url) || url.endsWith(")") && url.count { it == '(' } < url.count { it == ')' }) url = url.dropLast(1)
    val href = safeLink(url) ?: return@mapNotNull null
    match.range.first until match.range.first + url.length to href
}.toList()

/** An http(s) address with its scheme in lower case (so browsers match it), or null for anything else. */
internal fun safeLink(url: String): String? {
    val colon = url.indexOf("://")
    if (colon <= 0) return null
    val scheme = url.substring(0, colon).lowercase(Locale.ROOT)
    if (scheme != "http" && scheme != "https") return null
    val rest = url.substring(colon + 3)
    if (rest.isEmpty() || rest.any { it.isWhitespace() || it.code < 0x20 }) return null
    return "$scheme://$rest"
}

/** Opens a link in the browser or the app that handles it, like a tap on a link in WhatsApp. */
internal fun openLink(context: Context, url: String) {
    val href = safeLink(url) ?: return
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(href)).addCategory(Intent.CATEGORY_BROWSABLE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try { context.startActivity(intent) } catch (_: ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No app can open this link.", android.widget.Toast.LENGTH_SHORT).show()
    } catch (_: SecurityException) {}
}

/** Underlines the links in an already-built message text, which starts at [offset] of [builder]. */
internal fun AnnotatedString.Builder.addLinks(text: String, offset: Int, color: Color, open: (String) -> Unit) {
    val style = TextLinkStyles(SpanStyle(color = color, textDecoration = TextDecoration.Underline))
    for ((range, href) in linkRanges(text)) {
        addLink(LinkAnnotation.Clickable(href, style) { open(href) }, offset + range.first, offset + range.last + 1)
    }
}

internal data class LinkPreview(val url: String, val title: String, val description: String, val site: String, val image: String)

internal fun linkPreviewFrom(json: JSONObject): LinkPreview? {
    val url = safeLink(json.optString("url")) ?: return null
    val image = json.optString("image").takeIf { it.startsWith("data:image/jpeg;base64,") }.orEmpty()
    return LinkPreview(url, json.optString("title").take(300), json.optString("description").take(500),
        json.optString("site").take(100), image).takeIf { it.title.isNotBlank() || it.description.isNotBlank() || it.image.isNotEmpty() }
}

/** One request per message per app run, like the web's cache; null means no preview. */
private object PreviewCache {
    class Slot(val value: LinkPreview?)
    private val rows = android.util.LruCache<String, Slot>(200)
    fun get(key: String): Slot? = rows.get(key)
    fun put(key: String, value: LinkPreview?) { rows.put(key, Slot(value)) }
}

/** Whether a message gets a link preview: the server can only read plain (not end-to-end encrypted) text, as on the web. */
internal fun wantsPreview(entry: Entry) = !entry.encrypted && !entry.system && !entry.deleted && entry.readable &&
    entry.card == null && entry.media == null && entry.once == null && entry.id.toLongOrNull()?.let { it > 0 } == true && hasLink(entry.text)

/** Title, description and image of the first link in a plain text message, fetched by the server once shown. */
@Composable
internal fun LinkPreviewCard(model: BlissModel, chat: String, entry: Entry, outgoing: Boolean, enabled: Boolean) {
    val key = "$chat/${entry.id}"
    var preview by remember(key) { mutableStateOf(PreviewCache.get(key)?.value) }
    LaunchedEffect(key) {
        if (PreviewCache.get(key) != null) return@LaunchedEffect
        var again = false
        val read = withContext(Dispatchers.IO) {
            try { model.callApi().linkPreview(chat, entry.id) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: ApiFailure) { again = e.status == 429; null }
            catch (_: Exception) { again = true; null }
        }
        // A busy server or a dropped connection: try again next time it's shown.
        if (again) return@LaunchedEffect
        PreviewCache.put(key, read)
        preview = read
    }
    val shown = preview ?: return
    val image by produceState<ImageBitmap?>(null, shown.image) {
        if (shown.image.isEmpty()) return@produceState
        value = withContext(Dispatchers.Default) {
            runCatching {
                val bytes = android.util.Base64.decode(shown.image.substringAfter(','), android.util.Base64.DEFAULT)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    LinkCard(shown, image, enabled)
}

/** The page's picture along the bubble's edge with its title under it, or a small tile when it has none. */
@Composable
internal fun LinkCard(shown: LinkPreview, picture: ImageBitmap?, enabled: Boolean) {
    val tone = LocalBubble.current
    val context = LocalContext.current
    val open = Modifier.clickable(enabled = enabled, onClickLabel = "Open link") { openLink(context, shown.url) }
    @Composable fun Words(modifier: Modifier) = Column(modifier) {
        if (shown.title.isNotBlank()) Text(shown.title, style = webType.bodyLarge.webLine(), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (shown.description.isNotBlank()) Text(shown.description, style = webType.bodySmall.webLine(), color = tone.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (shown.site.isNotBlank()) Text(shown.site, style = webType.bodySmall.webLine(), color = tone.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    if (picture != null) Column(Modifier.fillMaxWidth().then(open)) {
        Image(picture, null, Modifier.pictureEdge(false).fillMaxWidth().aspectRatio(1.9f).clip(pictureShape(false)), contentScale = ContentScale.Crop)
        Words(Modifier.padding(top = 9.dp, bottom = 5.dp))
    } else Row(Modifier.fillMaxWidth().then(open).padding(bottom = 7.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CardTile { Glyph(R.drawable.ic_link2, size = 20, color = tone.accent) }
        Words(Modifier.weight(1f))
    }
}
