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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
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
    // Photoless avatars show initials on a muted, per-name tint instead of one shared glyph.
    val (fill, ink) = when {
        own -> selectedBg to selectedInk
        else -> Look.avatarTint(name, night)
    }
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
        else Text(initials(name), color = ink,
            style = webText((size * 0.4f).toInt(), (size * 0.56f).toInt(), androidx.compose.ui.text.font.FontWeight.SemiBold))
    }
}

internal fun initials(name: String) = name.trim().split(Regex("\\s+")).take(2).joinToString("") {
    if (it.isEmpty()) "" else String(Character.toChars(it.codePointAt(0)))
}.uppercase().ifBlank { "?" }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileScreen(s: Screen, model: BlissModel) {
    val p = checkNotNull(s.profile)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) model.savePhoto(uri)
    }
    BackHandler { model.navigate(Page.Chats) }
    PanelTitle("Profile", { model.navigate(Page.Chats) }, !s.busy)
    // WhatsApp's profile: a big photo with a camera badge, then rows you tap to edit in a small sheet.
    var field by remember { mutableStateOf("") }
    var photoSheet by remember { mutableStateOf(false) }
    // WhatsApp's profile photo sheet offers the camera too. The capture lives in the app cache until it's read.
    val context = androidx.compose.ui.platform.LocalContext.current
    var capture by rememberSaveable { mutableStateOf<String?>(null) }
    var cameraError by remember { mutableStateOf("") }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = capture?.let { java.io.File(context.cacheDir.resolve("capture"), it) }
        capture = null
        if (file != null) {
            if (ok && file.length() > 0) model.savePhoto(androidx.core.content.FileProvider.getUriForFile(context,
                context.packageName + ".camera", file), file)
            else file.delete()
        }
    }
    fun takePhoto() {
        try {
            val directory = context.cacheDir.resolve("capture").apply { mkdirs() }
            val file = java.io.File.createTempFile("profile-", ".jpg", directory)
            capture = file.name
            camera.launch(androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".camera", file))
        } catch (_: Exception) {
            capture?.let { java.io.File(context.cacheDir.resolve("capture"), it).delete() }
            capture = null
            cameraError = "Could not open a camera on this phone."
        }
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) takePhoto() else cameraError = "Camera permission is required to take a photo."
    }
    if (cameraError.isNotEmpty()) AlertDialog(onDismissRequest = { cameraError = "" }, text = { Text(cameraError) },
        confirmButton = { TextButton({ cameraError = "" }) { Text("OK") } })
    val hasPhoto = p.photo?.isNotEmpty() ?: p.avatar.isNotEmpty()
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().padding(vertical = 24.dp), contentAlignment = Alignment.Center) {
            Box {
                Box(Modifier.clip(androidx.compose.foundation.shape.CircleShape).clickable(enabled = !s.busy) { photoSheet = true }) {
                    Avatar(model, p.name, p.avatar, 150, p.photo)
                }
                Box(Modifier.align(Alignment.BottomEnd).size(46.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    .background(teal).clickable(enabled = !s.busy, onClickLabel = "Change photo") { photoSheet = true },
                    contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_camera, size = 20, color = MaterialTheme.colorScheme.onPrimary) }
            }
        }
        SettingsCard {
        ProfileRow(R.drawable.ic_user, "Name", p.name, "This is not your username or PIN. This name will be visible to your Bliss contacts.",
            !s.busy) { field = "name" }
        ProfileRow(R.drawable.ic_info, "About", p.about.ifBlank { "Add a few words about yourself" }, null, !s.busy) { field = "about" }
        ProfileRow(R.drawable.ic_phone, "Phone", p.phone.ifBlank { "Add phone number" }, null, !s.busy) { field = "phone" }
        ProfileRow(R.drawable.ic_mappin, "Location", p.location.ifBlank { "Add location" }, null, !s.busy) { field = "location" }
        ProfileRow(R.drawable.ic_mail, "Email", p.email, "Used to sign in. Your contacts can't see it unless you share it.", null) {}
        }
        Spacer(Modifier.height(32.dp))
    }
    if (photoSheet) ModalBottomSheet({ photoSheet = false }, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 32.dp)) {
            Text("Profile photo", style = webType.titleMedium)
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                PhotoChoice(R.drawable.ic_camera, "Camera") {
                    photoSheet = false
                    if (context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) takePhoto()
                    else cameraPermission.launch(android.Manifest.permission.CAMERA)
                }
                PhotoChoice(R.drawable.ic_image, "Gallery") {
                    photoSheet = false
                    picker.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                if (hasPhoto) PhotoChoice(R.drawable.ic_trash2, "Remove") {
                    photoSheet = false
                    model.updateProfile(p.copy(photo = byteArrayOf()))
                }
            }
        }
    }
    if (field.isNotEmpty()) {
        val (title, limit, initial) = when (field) {
            "name" -> Triple("Enter your name", 120, p.name)
            "about" -> Triple("About", 500, p.about)
            "phone" -> Triple("Phone", 64, p.phone)
            else -> Triple("Location", 200, p.location)
        }
        EditSheet(title, initial, limit, when (field) {
            "phone" -> androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Phone)
            "name" -> nameKeys
            else -> sentenceKeys
        }, { field = "" }) { value ->
            val v = value.trim()
            if (v != initial.trim()) model.updateProfile(when (field) {
                "name" -> p.copy(name = v, photo = null)
                "about" -> p.copy(about = v, photo = null)
                "phone" -> p.copy(phone = v, photo = null)
                else -> p.copy(location = v, photo = null)
            })
            field = ""
        }
    }
}

@Composable
private fun ProfileRow(icon: Int, label: String, value: String, hint: String?, enabled: Boolean?, edit: () -> Unit) {
    Row(Modifier.fillMaxWidth().rowLine(66.dp).clickable(enabled = enabled == true, onClick = edit).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        IconTile(icon)
        Column(Modifier.weight(1f)) {
            Text(label, style = webText(13, 18), color = subtle)
            Text(value, style = webType.bodyLarge.webLine())
            if (hint != null) Text(hint, Modifier.padding(top = 2.dp), style = webType.bodySmall, color = subtle)
        }
        if (enabled != null) Glyph(R.drawable.ic_pencil, size = 16, color = faint)
    }
}

@Composable
private fun PhotoChoice(icon: Int, label: String, click: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(56.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, androidx.compose.foundation.shape.CircleShape)
            .clickable(onClick = click), contentAlignment = Alignment.Center) { Glyph(icon, size = 22, color = Look.lime2) }
        Text(label, Modifier.padding(top = 8.dp), style = webType.bodyMedium, color = subtle)
    }
}

/** WhatsApp's small edit sheet: a title, an underlined field with a counter, Cancel and Save. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditSheet(title: String, initial: String, limit: Int, keys: androidx.compose.foundation.text.KeyboardOptions, close: () -> Unit, save: (String) -> Unit) {
    var value by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(initial,
        androidx.compose.ui.text.TextRange(initial.length))) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val green = accentInk
    val left = limit - value.text.trim().toByteArray().size
    ModalBottomSheet(close, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).imePadding().padding(bottom = 16.dp)) {
            Text(title, style = webType.titleMedium)
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.Bottom) {
                androidx.compose.foundation.text.BasicTextField(value, { value = it },
                    Modifier.weight(1f).focusRequester(focus).padding(bottom = 6.dp), maxLines = 4,
                    keyboardOptions = keys,
                    textStyle = webType.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = androidx.compose.ui.graphics.SolidColor(green))
                if (left < 40) Text(left.toString(), Modifier.padding(start = 8.dp, bottom = 6.dp), style = webType.bodySmall,
                    color = if (left < 0) MaterialTheme.colorScheme.error else subtle)
            }
            HorizontalDivider(thickness = 2.dp, color = green)
            Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.End) {
                TextButton(close, colors = ButtonDefaults.textButtonColors(contentColor = green)) { Text("Cancel") }
                TextButton({ save(value.text) }, enabled = left >= 0 && (title != "Enter your name" || value.text.isNotBlank()),
                    colors = ButtonDefaults.textButtonColors(contentColor = green)) { Text("Save") }
            }
        }
    }
}

@Composable
internal fun PhotoActions(hasPhoto: Boolean, enabled: Boolean, pick: () -> Unit, remove: () -> Unit) {
    Row(Modifier.padding(vertical = 8.dp)) {
        OutlinedButton(pick, enabled = enabled, shape = androidx.compose.foundation.shape.CircleShape,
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

