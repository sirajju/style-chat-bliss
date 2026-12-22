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
import androidx.compose.ui.graphics.Color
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
internal fun Avatar(model: BlissModel, name: String, path: String, size: Int, pending: ByteArray? = null, own: Boolean = false) {
    val fill = if (own) selectedBg else Color(if (night) 0xff042f2e else 0xffccfbf1)
    val ink = if (own) selectedInk else Color(if (night) 0xff99f6e4 else 0xff115e59)
    var image by remember(path, pending) { mutableStateOf(if (pending == null) model.cachedAvatar(path) else null) }
    LaunchedEffect(path, pending) {
        image = when {
            pending != null -> BitmapFactory.decodeByteArray(pending, 0, pending.size)
            path.isNotEmpty() -> model.avatar(path)
            else -> null
        }
    }
    Box(Modifier.size(size.dp).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
        val photo = image
        if (photo != null) Image(photo.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else Glyph(R.drawable.ic_userround, name, size / 2, ink)
    }
}

internal fun initials(name: String) = name.trim().split(Regex("\\s+")).take(2).joinToString("") {
    if (it.isEmpty()) "" else String(Character.toChars(it.codePointAt(0)))
}.uppercase().ifBlank { "?" }

@Composable
internal fun ProfileScreen(s: Screen, model: BlissModel) {
    val p = checkNotNull(s.profile)
    val editing = s.originalProfile != null
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.pickPhoto(uri)
    }
    fun close() {
            if (!editing) model.navigate(Page.Chats) else model.profileEditing(false)
        }
        BackHandler { close() }
        PanelTitle("Profile", ::close, !s.busy)
        Column(Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = 768.dp).fillMaxWidth()
            .padding(horizontal = 20.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(top = 20.dp)) {
            if (!editing) Row(Modifier.fillMaxWidth().padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Avatar(model, p.name, p.avatar, 112, p.photo)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(p.name, style = webText(24,32,FontWeight.Bold).webLine())
                    OutlinedButton({ model.profileEditing(true) }, enabled = !s.busy, shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, edge), colors = ButtonDefaults.outlinedButtonColors(contentColor = LocalContentColor.current),
                        contentPadding = PaddingValues(16.dp, 8.dp)) {
                        Glyph(R.drawable.ic_pencil, size = 16, color = LocalContentColor.current)
                        Text("Edit profile", Modifier.padding(start = 8.dp))
                    }
                }
            } else Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(model, p.name, p.avatar, 112, p.photo)
                PhotoActions(p.photo?.isNotEmpty() ?: p.avatar.isNotEmpty(), !s.busy,
                    { picker.launch(arrayOf("image/*")) }) { model.editProfile(p.copy(photo = byteArrayOf())) }
            }
            HorizontalDivider(color = edge)
            Spacer(Modifier.height(16.dp))
            if (editing) ProfileValue(R.drawable.ic_user, "Display name", p.name, true, s.busy) { model.editProfile(p.copy(name = it)) }
            ProfileValue(R.drawable.ic_alignleft, "About", p.about, editing, s.busy) { model.editProfile(p.copy(about = it)) }
            ProfileValue(R.drawable.ic_phone, "Phone", p.phone, editing, s.busy) { model.editProfile(p.copy(phone = it)) }
            ProfileValue(R.drawable.ic_mappin, "Location", p.location, editing, s.busy) { model.editProfile(p.copy(location = it)) }
            ProfileValue(R.drawable.ic_mail, "Sign-in email", p.email, false, s.busy) {}
            Text("Chat contacts see your name and photo. Your other details are private.",
                Modifier.padding(vertical = 16.dp), style = webType.bodyMedium, color = subtle)
        }
        if (editing) {
            HorizontalDivider(color = edge)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                OutlinedButton(::close, enabled = !s.busy, border = BorderStroke(1.dp, edge),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp)) { Text("Cancel") }
                Button(model::saveProfile, enabled = !s.busy && p.name.isNotBlank(),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp)) { Text("Save changes") }
            }
        }
    }
}

@Composable
internal fun PhotoActions(hasPhoto: Boolean, enabled: Boolean, pick: () -> Unit, remove: () -> Unit) {
    Row(Modifier.padding(vertical = 8.dp)) {
        OutlinedButton(pick, enabled = enabled, shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp),
            border = BorderStroke(1.dp, edge), contentPadding = PaddingValues(16.dp, 8.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = LocalContentColor.current)) {
            Glyph(R.drawable.ic_camera, size = 16, color = LocalContentColor.current)
            Text(if (hasPhoto) "Change photo" else "Add photo", Modifier.padding(start = 8.dp))
        }
        if (hasPhoto) TextButton(remove, enabled = enabled) { Text("Remove") }
    }
    Text("JPG, PNG or WebP · Up to 25 MiB", Modifier.padding(bottom = 16.dp),
        color = subtle, style = webType.bodySmall.webLine())
}

@Composable
private fun ProfileValue(icon: Int, label: String, text: String, edit: Boolean, busy: Boolean, update: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Glyph(icon, size = 18, color = teal)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = webType.bodyMedium.webLine(), color = subtle)
            if (edit && label == "About") OutlinedTextField(text, update,
                Modifier.fillMaxWidth().heightIn(min = 90.dp), enabled = !busy, maxLines = 5,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(6.dp))
            else if (edit) WebInput(text, label, Modifier.fillMaxWidth(), !busy,
                if (label == "Phone") KeyboardType.Phone else KeyboardType.Text, height = 40, radius = 6, font = 16, change = update)
            else Text(text.ifBlank { "Not set" }, style = webType.bodyLarge.webLine())
        }
    }
    if (icon != R.drawable.ic_mail) HorizontalDivider(color = edge)
}
