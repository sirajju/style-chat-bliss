package app.bliss.mobile

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.graphics.Matrix
import android.media.ThumbnailUtils
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.Base64

enum class ThemeMode { System, Light, Dark }

data class Profile(val name: String, val email: String, val about: String, val phone: String,
                   val location: String, val avatar: String, val photo: ByteArray? = null) {
    internal fun body(): JSONObject {
        val fields = listOf(name.trim(), about.trim(), phone.trim(), location.trim())
        if (fields.first().isBlank() || fields.zip(listOf(120, 500, 64, 200)).any { (v, n) -> v.toByteArray().size > n })
            throw MessagingError("Enter a name and check the length of your profile fields.")
        val json = JSONObject().put("name", fields[0]).put("about", fields[1])
            .put("phone", fields[2]).put("location", fields[3])
        // Omission keeps the old avatar. An explicit empty string removes it.
        if (photo != null) json.put("photo", Base64.getEncoder().encodeToString(photo))
        if (json.toString().toByteArray().size > 65536) throw MessagingError("Choose a smaller photo.")
        return json
    }
}

internal fun profileJpeg(bytes: ByteArray): ByteArray {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    require(options.outHeight > 0 && options.outWidth > 0)
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 1600) options.inSampleSize *= 2
    options.inJustDecodeBounds = false
    val decoded = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
    val square = ThumbnailUtils.extractThumbnail(decoded, 256, 256)
    val orientation = runCatching {
        ExifInterface(bytes.inputStream()).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
    }.getOrDefault(1)
    val transform = Matrix().apply {
        when (orientation) {
            2 -> setScale(-1f, 1f)
            3 -> setRotate(180f)
            4 -> setScale(1f, -1f)
            5, 6, 7, 8 -> {
                setRotate(if (orientation == 5 || orientation == 6) 90f else -90f)
                if (orientation == 5 || orientation == 7) postScale(-1f, 1f)
            }
        }
    }
    val cropped = Bitmap.createBitmap(square, 0, 0, 256, 256, transform, true)
    for (quality in 90 downTo 30 step 10) {
        val out = ByteArrayOutputStream()
        check(cropped.compress(Bitmap.CompressFormat.JPEG, quality, out))
        if (out.size() <= 42000) return out.toByteArray()
    }
    throw MessagingError("Choose a different photo.")
}

@Composable
internal fun Avatar(model: BlissModel, name: String, path: String, size: Int, pending: ByteArray? = null) {
    val colors = MaterialTheme.colorScheme
    var image by remember(path, pending) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(path, pending) {
        image = when {
            pending != null -> BitmapFactory.decodeByteArray(pending, 0, pending.size)
            path.isNotEmpty() -> model.avatar(path)
            else -> null
        }
    }
    Box(Modifier.size(size.dp).clip(CircleShape).background(colors.primary.copy(alpha = .13f)),
        contentAlignment = Alignment.Center) {
        val photo = image
        if (photo != null) Image(photo.asImageBitmap(), null, Modifier.fillMaxSize())
        else Text(name.trim().take(1).uppercase().ifBlank { "?" }, color = colors.primary,
            style = if (size > 60) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun ProfileScreen(s: Screen, model: BlissModel) {
    val p = checkNotNull(s.profile)
    val mode by model.theme.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.pickPhoto(uri)
    }
    fun close() = model.navigate(Page.Chats)
    BackHandler { close() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(::close, enabled = !s.busy) { Text("Chats") }
        Text("Profile", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton(model::saveProfile, enabled = !s.busy && p.name.isNotBlank()) { Text("Save") }
    }
    Column(Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = 520.dp).fillMaxWidth()
        .verticalScroll(rememberScrollState()).padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Avatar(model, p.name, p.avatar, 112, p.photo)
        Text(p.email, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row {
            TextButton({ picker.launch(arrayOf("image/*")) }, enabled = !s.busy) { Text("Change photo") }
            if (p.photo?.isNotEmpty() ?: p.avatar.isNotEmpty())
                TextButton({ model.editProfile(p.copy(photo = byteArrayOf())) }, enabled = !s.busy) { Text("Remove") }
        }
        Field("Name", p.name, !s.busy) { model.editProfile(p.copy(name = it)) }
        Field("About", p.about, !s.busy) { model.editProfile(p.copy(about = it)) }
        Field("Phone", p.phone, !s.busy, KeyboardType.Phone) { model.editProfile(p.copy(phone = it)) }
        Field("Location", p.location, !s.busy) { model.editProfile(p.copy(location = it)) }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text("Appearance on this phone", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { choice ->
                FilterChip(mode == choice, { model.setTheme(choice) }, label = { Text(choice.name) })
            }
        }
        TextButton({ model.leave(false) }, enabled = !s.busy) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
    }
}
