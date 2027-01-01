package app.bliss.mobile

import androidx.compose.ui.draw.clip
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.LocationManager
import android.net.Uri
import android.os.CancellationSignal
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.delay

private data class Fields(val name: String, val phone: String, val email: String)

@Composable
internal fun ContactPicker(s: Screen, model: BlissModel, close: () -> Unit, stage: (MessageCard) -> Unit) {
    var source by remember { mutableStateOf<Chat?>(null) }
    var own by remember { mutableStateOf(false) }
    val selected = source
    if (selected == null && !own) {
        var search by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = close, title = { Text("Share contact") }, text = {
            Column {
                OutlinedTextField(search, { search = it }, singleLine = true, label = { Text("Find a chat") })
                TextButton({ own = true }) { Text("My contact card") }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(s.chats.filter { !it.group && !it.self && !it.blocked && it.name.contains(search.trim(), true) },
                        key = { it.id }) { chat ->
                        Text(chat.name, Modifier.fillMaxWidth().clickable { source = chat }.padding(vertical = 14.dp))
                    }
                }
            }
        }, confirmButton = { TextButton(close) { Text("Cancel") } })
        return
    }
    DetailSheet("Send contact", model, close, { api ->
        if (selected == null) api.profile().let { Fields(it.name, it.phone, it.email) }
        else api.contact(selected, null).let { Fields(it.name, it.phone, it.email) }
    }, full = true) { person ->
        // WhatsApp's "Send contact" page: the person, then each detail with a check; all are included by default.
        var phone by remember(person) { mutableStateOf(person.phone.isNotBlank()) }
        var email by remember(person) { mutableStateOf(person.email.isNotBlank()) }
        val card = runCatching { MessageCard.Contact(person.name.trim(),
            if (phone) person.phone.trim() else "", if (email) person.email.trim() else "") }.getOrNull()
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(model, person.name, "", 96)
                    Text(person.name, Modifier.padding(top = 12.dp), style = webType.titleLarge)
                }
                HorizontalDivider(color = edge)
                if (person.phone.isBlank() && person.email.isBlank())
                    Text("No visible phone or email to share. The card will show the name only.", Modifier.padding(vertical = 20.dp),
                        style = webType.bodyMedium, color = subtle)
                @Composable fun Detail(icon: Int, label: String, value: String, on: Boolean, flip: () -> Unit) =
                    Row(Modifier.fillMaxWidth().clickable(onClick = flip).padding(horizontal = 4.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Glyph(icon, size = 20, color = subtle)
                        Column(Modifier.weight(1f).padding(start = 20.dp)) {
                            Text(value, style = webType.bodyLarge)
                            Text(label, style = webType.bodySmall, color = subtle)
                        }
                        Checkbox(on, { flip() }, colors = CheckboxDefaults.colors(checkedColor = emerald))
                    }
                if (person.phone.isNotBlank()) Detail(R.drawable.ic_phone, "Phone", person.phone, phone) { phone = !phone }
                if (person.email.isNotBlank()) Detail(R.drawable.ic_mail, "Email", person.email, email) { email = !email }
                if ((phone || email) && card == null) Text("Check the selected details.", Modifier.padding(20.dp),
                    color = MaterialTheme.colorScheme.error)
            }
            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.CenterEnd) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(if (card != null) emerald else subtle)
                    .clickable(enabled = card != null, onClickLabel = "Add to message") { card?.let(stage) },
                    contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_send, size = 22, color = Color.White) }
            }
        }
    }
}

@Composable
internal fun LocationPicker(close: () -> Unit, stage: (MessageCard) -> Unit) {
    val context = LocalContext.current
    var locating by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var fix by remember { mutableStateOf<MessageCard.Place?>(null) }
    var label by remember { mutableStateOf("") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (it.values.any { allowed -> allowed }) locating = true
        else error = "Location permission denied. You can cancel or try again."
    }
    if (locating) {
        DisposableEffect(context) {
            val signal = CancellationSignal()
            try {
                val manager = checkNotNull(context.getSystemService(LocationManager::class.java))
                val fine = context.checkSelfPermission(ACCESS_FINE_LOCATION) == PERMISSION_GRANTED
                check(fine || context.checkSelfPermission(ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED)
                val provider = when {
                    manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
                    fine && manager.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
                    else -> error("Location unavailable")
                }
                LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) { point ->
                    if (!signal.isCanceled) {
                        locating = false
                        fix = point?.let { runCatching {
                            MessageCard.Place(it.latitude, it.longitude, it.accuracy.toDouble())
                        }.getOrNull() }
                        if (fix == null) error = "No fix available. Try again."
                    }
                }
            } catch (_: Exception) {
                locating = false
                error = "Check location services and permissions, then try again."
            }
            onDispose { signal.cancel() }
        }
        LaunchedEffect(Unit) {
            delay(30000)
            locating = false
            error = "Location timed out. Try again."
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text("Share location") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Share one location with this chat. No live tracking.")
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            if (locating) LinearProgressIndicator(Modifier.fillMaxWidth())
            fix?.let { Text(it.details) }
            OutlinedTextField(label, { label = it.take(200) }, singleLine = true, keyboardOptions = sentenceKeys, label = { Text("Place name (optional)") })
        }
    }, confirmButton = {
        Button({
            val point = fix
            if (point != null) stage(point.copy(label = label.trim()))
            else {
                error = ""
                permission.launch(arrayOf(ACCESS_COARSE_LOCATION, ACCESS_FINE_LOCATION))
            }
        }, enabled = !locating && label.none(Char::isISOControl)) {
            Text(if (fix == null) "Get location" else "Add to message")
        }
    }, dismissButton = { TextButton(close) { Text("Cancel") } })
}

@Composable
internal fun CardBubble(card: MessageCard, enabled: Boolean, message: (String) -> Unit,
                        query: String, matchStyle: androidx.compose.ui.text.SpanStyle, own: Boolean = false) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val tone = LocalBubble.current
    fun copy(value: String) {
        clipboard.setText(AnnotatedString(value))
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
    when (card) {
        is MessageCard.Contact -> Column(Modifier.width(CARD_WIDTH), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val (avatarBg, avatarInk) = Look.avatarTint(card.name, night)
                Box(Modifier.size(46.dp).background(if (own) tone.tile else avatarBg, CircleShape), contentAlignment = Alignment.Center) {
                    Text(card.name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "?" },
                        color = if (own) tone.accent else avatarInk, style = MaterialTheme.typography.titleMedium)
                }
                Column(Modifier.padding(start = 12.dp)) {
                    Text(highlighted(card.name, query, matchStyle), style = webType.bodyLarge.webLine(), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(highlighted(card.details, query, matchStyle), style = webType.bodySmall.webLine(), color = tone.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fun copyAll() = copy(card.name + "\n" + card.details)
                if (card.email.isNotEmpty()) {
                    CardButton("Message", Modifier.weight(1f), enabled) { message(card.email) }
                    CardRound("Copy contact", enabled, click = { copyAll() }) { Glyph(R.drawable.ic_copy, size = 18, color = it) }
                } else CardButton("Copy", Modifier.weight(1f), enabled) { copyAll() }
            }
        }
        is MessageCard.Place -> Column(Modifier.fillMaxWidth()) {
            fun maps() = try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(card.mapsUrl)))
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(context, "No browser available.", Toast.LENGTH_SHORT).show()
            }
            MapPicture(Modifier.pictureEdge(false).fillMaxWidth().aspectRatio(1.84f).clip(pictureShape(false))
                .clickable(enabled = enabled, onClickLabel = "Open in Maps") { maps() })
            Text(highlighted(card.label.ifBlank { "Location" }, query, matchStyle), Modifier.padding(top = 9.dp), style = webType.bodyLarge.webLine(),
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(highlighted(card.coordinates + if (card.acc > 0) " · within ${kotlin.math.ceil(card.acc).toInt()} m" else "", query, matchStyle),
                style = webType.bodySmall.webLine(), color = tone.muted)
            Row(Modifier.padding(top = 10.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CardButton("Open in Maps", Modifier.weight(1f), enabled) { maps() }
                CardRound("Copy place", enabled, click = { copy(card.coordinates) }) { Glyph(R.drawable.ic_copy, size = 18, color = it) }
            }
        }
        else -> Unit // events, answers and statuses have cards of their own
    }
}

@Composable
internal fun CardDraft(card: MessageCard, busy: Boolean, remove: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.weight(1f)) {
            Text(card.title, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.primary)
            Text(card.details, style = MaterialTheme.typography.bodySmall)
        }
        TextButton(remove, enabled = !busy) { Text("Remove") }
    }
}

/** A drawn map, not the real one: fetching map pictures would tell a stranger's server where you are talking about. */
@Composable
private fun MapPicture(modifier: Modifier) {
    val dark = night
    val road = if (dark) Color(0xFF3D4641) else Color.White
    val rim = MaterialTheme.colorScheme.surface
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            drawRect(if (dark) Color(0xFF262C29) else Color(0xFFE9EDE6))
            drawPath(Path().apply { moveTo(0f, h * .69f); quadraticTo(w * .22f, h * .56f, w * .35f, h * .75f); quadraticTo(w * .5f, h * .96f, w * .69f, h); lineTo(0f, h); close() },
                if (dark) Color(0xFF2F3E2C) else Color(0xFFCFDFC0))
            drawPath(Path().apply { moveTo(w * .75f, 0f); quadraticTo(w * .71f, h * .33f, w * .86f, h * .5f); quadraticTo(w * .94f, h * .58f, w, h * .67f); lineTo(w, 0f); close() },
                if (dark) Color(0xFF223640) else Color(0xFFC5DDE6))
            val wide = Path().apply { moveTo(-8f, h * .4f); cubicTo(w * .25f, h * .58f, w * .4f, h * .46f, w * .54f, h * .41f); cubicTo(w * .76f, h * .34f, w * .88f, h * .64f, w + 8f, h * .85f) }
            drawPath(wide, road, style = Stroke(10.dp.toPx()))
            val thin = Path().apply {
                moveTo(w * .38f, -8f); quadraticTo(w * .33f, h * .4f, w * .51f, h + 8f)
                moveTo(w * .11f, -8f); lineTo(w * .17f, h + 8f)
                moveTo(w * .69f, h + 8f); lineTo(w * .64f, -8f)
            }
            drawPath(thin, road, style = Stroke(5.dp.toPx()))
        }
        Box(Modifier.size(48.dp).background(rim, CircleShape), contentAlignment = Alignment.Center) {
            Box(Modifier.size(40.dp).background(teal, CircleShape), contentAlignment = Alignment.Center) { Glyph(R.drawable.ic_mappin, size = 20, color = onTeal) }
        }
    }
}
