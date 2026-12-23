package app.bliss.mobile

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
    DetailSheet("Share contact", model, close, { api ->
        if (selected == null) api.profile().let { Fields(it.name, it.phone, it.email) }
        else api.contact(selected, null).let { Fields(it.name, it.phone, it.email) }
    }) { person ->
        // Like WhatsApp, every visible detail is included by default; tap one to leave it out.
        var phone by remember(person) { mutableStateOf(person.phone.isNotBlank()) }
        var email by remember(person) { mutableStateOf(person.email.isNotBlank()) }
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(person.name, style = MaterialTheme.typography.titleMedium)
            if (person.phone.isBlank() && person.email.isBlank()) Text("No visible phone or email to share.")
            else Text("Choose which details to include.")
            if (person.phone.isNotBlank()) FilterChip(phone, { phone = !phone }, { Text(person.phone) })
            if (person.email.isNotBlank()) FilterChip(email, { email = !email }, { Text(person.email) })
            val card = runCatching { MessageCard.Contact(person.name.trim(),
                if (phone) person.phone.trim() else "", if (email) person.email.trim() else "") }.getOrNull()
            if ((phone || email) && card == null) Text("Check the selected details.", color = MaterialTheme.colorScheme.error)
            Button({ card?.let(stage) }, enabled = card != null) { Text("Add to message") }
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
            OutlinedTextField(label, { label = it.take(200) }, singleLine = true, label = { Text("Place name (optional)") })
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
                        query: String, matchStyle: androidx.compose.ui.text.SpanStyle) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    if (card is MessageCard.Contact) {
        // WhatsApp's contact card: avatar and name, then full-width actions under a divider.
        Column(Modifier.widthIn(min = 230.dp)) {
            Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).background(Color(0xff64748b), CircleShape), contentAlignment = Alignment.Center) {
                    Text(card.name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }.ifEmpty { "?" },
                        color = Color.White, style = MaterialTheme.typography.titleMedium)
                }
                Column(Modifier.padding(start = 12.dp)) {
                    Text(highlighted(card.name, query, matchStyle), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(highlighted(card.details, query, matchStyle), style = MaterialTheme.typography.bodySmall,
                        color = LocalContentColor.current.copy(alpha = .75f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            HorizontalDivider(color = LocalContentColor.current.copy(alpha = .18f))
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                val ink = Color(0xff53bdeb)
                if (card.email.isNotEmpty()) {
                    Box(Modifier.weight(1f).clickable(enabled = enabled) { message(card.email) }.padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center) { Text("Message", color = ink, style = MaterialTheme.typography.labelLarge) }
                    VerticalDivider(color = LocalContentColor.current.copy(alpha = .18f))
                }
                Box(Modifier.weight(1f).clickable(enabled = enabled) {
                    clipboard.setText(AnnotatedString(card.name + "\n" + card.details))
                    if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) { Text("Copy", color = ink, style = MaterialTheme.typography.labelLarge) }
            }
        }
        return
    }
    Column(Modifier.background(LocalContentColor.current.copy(alpha = .08f), RoundedCornerShape(12.dp)).padding(10.dp)) {
        if (card is MessageCard.Place) LocationTile()
        Text(highlighted(card.title, query, matchStyle), style = MaterialTheme.typography.titleMedium)
        Text(highlighted(card.details, query, matchStyle), style = MaterialTheme.typography.bodyMedium)
        val actions = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            when (card) {
                is MessageCard.Contact -> if (card.email.isNotEmpty())
                    TextButton({ message(card.email) }, enabled = enabled, colors = actions) { Text("Message") }
                is MessageCard.Place -> TextButton({
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(card.mapsUrl)))
                    } catch (_: android.content.ActivityNotFoundException) {
                        Toast.makeText(context, "No browser available.", Toast.LENGTH_SHORT).show()
                    }
                }, enabled = enabled, colors = actions) { Text("Open in Maps") }
            }
            TextButton({
                val value = when (card) {
                    is MessageCard.Contact -> card.name + "\n" + card.details
                    is MessageCard.Place -> card.coordinates
                }
                clipboard.setText(AnnotatedString(value))
                if (android.os.Build.VERSION.SDK_INT < 33)
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
            }, enabled = enabled, colors = actions) { Text("Copy") }
        }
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

// Decorative only, matching the web tile without fetching map imagery.
@Composable
private fun LocationTile() {
    val ink = LocalContentColor.current
    Canvas(Modifier.width(240.dp).height(100.dp)) {
        val grid = ink.copy(alpha = .12f)
        val step = 24.dp.toPx()
        for (x in 0..(size.width / step).toInt())
            drawLine(grid, Offset(x * step, 0f), Offset(x * step, size.height))
        for (y in 0..(size.height / step).toInt())
            drawLine(grid, Offset(0f, y * step), Offset(size.width, y * step))
        val w = size.width
        val h = size.height
        val roads = Path().apply {
            moveTo(0f, h * .74f)
            cubicTo(w * .35f, h * .42f, w * .5f, h, w, h * .4f)
            moveTo(w * .37f, 0f)
            cubicTo(w * .46f, h * .5f, w * .3f, h * .6f, w * .48f, h)
        }
        drawPath(roads, ink.copy(alpha = .18f), style = Stroke(6.dp.toPx()))
        val r = 15.dp.toPx()
        val x = center.x
        val y = center.y - r * .5f
        val pin = Path().apply {
            moveTo(x, y + 1.7f * r)
            cubicTo(x - 2*r, y - .5f*r, x - .5f*r, y - r, x, y - r)
            cubicTo(x + .5f*r, y - r, x + 2*r, y - .5f*r, x, y + 1.7f*r)
        }
        drawPath(pin, Color(0xFFEF4444))
        drawPath(pin, Color.White, style = Stroke(2.dp.toPx()))
        drawCircle(Color.White, r / 3, Offset(x, y))
    }
}
