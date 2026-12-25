package app.bliss.mobile

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Calendar

// ---------- Settings › Accounts ----------

@Composable
internal fun AccountsPage(s: Screen, model: BlissModel, back: () -> Unit) {
    BackHandler { back() }
    val accounts by model.accounts.collectAsStateWithLifecycle()
    val leaving by model.signingOut.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<SavedAccount?>(null) }
    PanelTitle("Accounts", back, !s.busy)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Text("Signed in on this phone", Modifier.padding(start = 24.dp, top = 16.dp, bottom = 4.dp),
            style = webType.titleSmall, color = subtle)
        accounts.forEach { account ->
            val active = account.slot == model.activeSlot && s.account?.id == account.id
            val unread by produceState<Int?>(null, account.slot, s.chats) { value = model.accountUnread(account) }
            val out = account.slot in leaving
            Row(Modifier.fillMaxWidth().clickable(enabled = !s.busy && !active && !out) { model.switchAccount(account.slot) }
                .padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                // Another account's photo would be fetched with this account's session: show its initials instead.
                Avatar(model, account.name.ifBlank { "?" }, if (active) account.avatar else "", 48, own = active)
                Column(Modifier.weight(1f)) {
                    Text(account.name.ifBlank { "Bliss account" }, style = webType.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(account.email.ifBlank { if (active) "On screen" else "Tap to switch" }, style = webType.bodyMedium,
                        color = subtle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (active) Text("Active", Modifier.background(selectedBg, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
                    style = webType.labelMedium, color = selectedInk)
                else unread?.takeIf { it > 0 }?.let {
                    Text(if (it > 99) "99+" else it.toString(), Modifier.background(Color(0xff00a884), CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
                        color = Color.White, style = webText(12, 16, FontWeight.Bold))
                }
                if (out) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Tool(R.drawable.ic_logout, "Sign out of ${account.name}", !s.busy, 18, 40) { confirm = account }
            }
        }
        if (accounts.isEmpty()) Text("No accounts yet.", Modifier.padding(24.dp), style = webType.bodyMedium, color = subtle)
        HorizontalDivider(color = edge)
        Row(Modifier.fillMaxWidth().clickable(enabled = !s.busy && accounts.size < MAX_ACCOUNTS) { model.addAccount() }
            .padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_userplus, size = 22, color = if (accounts.size < MAX_ACCOUNTS) teal else subtle)
            Column(Modifier.weight(1f).padding(start = 24.dp)) {
                Text("Add account", style = webType.bodyLarge)
                Text(if (accounts.size < MAX_ACCOUNTS) "Sign in to another Bliss account on this server"
                    else "You can add up to $MAX_ACCOUNTS accounts", style = webType.bodyMedium, color = subtle)
            }
            if (s.busy) ButtonSpinner()
        }
        HorizontalDivider(color = edge)
        Text("Each account keeps its own chats, encryption keys, offline history and stickers on this phone. " +
            "Notifications come only for the account on screen: when you switch, alerts move to it if they were on.",
            Modifier.padding(24.dp), style = webType.bodySmall, color = subtle)
    }
    confirm?.let { account ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Sign out of ${account.name}?") },
            text = { Text("Messages saved on this phone for this account will be removed. Your other accounts stay signed in.") },
            confirmButton = { TextButton({ confirm = null; model.signOutAccount(account.slot) }) {
                Text("Sign out", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } })
    }
}

// ---------- Settings › Account › Reset account ----------

@Composable
internal fun ResetAccountPage(s: Screen, model: BlissModel, back: () -> Unit) {
    BackHandler(!s.busy) { back() }
    var password by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    var started by remember { mutableStateOf(false) }
    val danger = Color(0xffdc2626)
    PanelTitle("Reset account", back, !s.busy)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Start fresh without making a new account. You stay signed in.", style = webType.bodyLarge)
        Text("What will be deleted", style = webType.titleSmall, color = danger)
        listOf("Your chats and messages (the other person keeps their copy)", "Status updates",
            "Saved stickers and your sticker packs", "Starred messages, pins, reminders and scheduled messages",
            "Chat settings, wallpapers, blocked contacts and call history", "Your profile photo and about",
            "Encryption key backups and the recovery key", "Everything Bliss saved on this phone for this account"
        ).forEach { Text("•  $it", style = webType.bodyMedium) }
        Text("What stays", style = webType.titleSmall, color = emerald)
        listOf("Your sign-in: name, email and password", "Passkeys", "Your recovery code", "This phone's encryption keys and linked devices")
            .forEach { Text("•  $it", style = webType.bodyMedium) }
        HorizontalDivider(color = edge)
        Text("Password", style = webType.labelLarge)
        WebInput(password, "Enter your password", Modifier.fillMaxWidth(), !s.busy, KeyboardType.Password) { password = it }
        Text("Type RESET to confirm", style = webType.labelLarge)
        WebInput(typed, "RESET", Modifier.fillMaxWidth(), !s.busy) { typed = it.take(10) }
        val notice = s.notice?.takeIf { started && !s.busy }
        if (notice != null) Text(notice, style = webType.bodyMedium, color = MaterialTheme.colorScheme.error)
        val ready = password.isNotEmpty() && typed == "RESET"
        Button({ started = true; model.resetAccount(password) }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
            enabled = ready && !s.busy, shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = danger, contentColor = Color.White)) {
            if (s.busy && started) ButtonSpinner(Color.White)
            Text("Reset account")
        }
    }
}

// ---------- Settings › Chats › Text size and Chat font ----------

@Composable
internal fun TextSizeDialog(close: () -> Unit) {
    val context = LocalContext.current
    val setting by ChatText.setting.collectAsStateWithLifecycle()
    AlertDialog(onDismissRequest = close, title = { Text("Text size and font") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            // Live preview, like a received message bubble.
            Surface(Modifier.fillMaxWidth().padding(bottom = 12.dp), shape = RoundedCornerShape(16.dp, 16.dp, 16.dp, 6.dp),
                color = webCard, border = BorderStroke(1.dp, edge)) {
                Column(Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                    Text("Hi! This is how messages will look.", style = webType.bodyMedium.webLine().forChat(setting))
                    Text("12:30", Modifier.align(Alignment.End), style = webType.labelSmall, color = subtle)
                }
            }
            Text("Text size", style = webType.titleSmall, color = subtle)
            ChatTextSize.entries.forEach { option ->
                Row(Modifier.fillMaxWidth().clickable { ChatText.save(context, setting.copy(size = option)) },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(option == setting.size, { ChatText.save(context, setting.copy(size = option)) },
                        colors = RadioButtonDefaults.colors(selectedColor = Color(0xff00a884)))
                    Text(option.label)
                }
            }
            Text("Chat font", Modifier.padding(top = 8.dp), style = webType.titleSmall, color = subtle)
            ChatFont.entries.forEach { option ->
                Row(Modifier.fillMaxWidth().clickable { ChatText.save(context, setting.copy(font = option)) },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(option == setting.font, { ChatText.save(context, setting.copy(font = option)) },
                        colors = RadioButtonDefaults.colors(selectedColor = Color(0xff00a884)))
                    Text(option.label, fontFamily = chatFontFamily(option))
                }
            }
            Text("Changes message text, quotes, captions and the message box on this phone.", Modifier.padding(top = 8.dp),
                style = webType.bodySmall, color = subtle)
        }
    }, confirmButton = { TextButton(close) { Text("Done") } })
}

// ---------- Settings › Storage and data › Photo upload quality ----------

@Composable
internal fun PhotoQualityDialog(model: BlissModel, close: () -> Unit) {
    val hd by model.photoHd.collectAsStateWithLifecycle()
    AlertDialog(onDismissRequest = close, title = { Text("Photo upload quality") }, text = {
        Column {
            listOf(false to "Standard · faster to send, smaller files", true to "HD · sharper photos, larger files").forEach { (on, label) ->
                Row(Modifier.fillMaxWidth().clickable { model.setPhotoHd(on) }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(hd == on, { model.setPhotoHd(on) }, colors = RadioButtonDefaults.colors(selectedColor = Color(0xff00a884)))
                    Text(label)
                }
            }
            Text("The photo preview has an HD switch that starts from this setting. Location and camera details are always removed.",
                Modifier.padding(top = 8.dp), style = webType.bodySmall, color = subtle)
        }
    }, confirmButton = { TextButton(close) { Text("Done") } })
}

@Composable
internal fun HdBadge(modifier: Modifier = Modifier) {
    Text("HD", modifier.background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp),
        color = Color.White, style = webText(10, 14, FontWeight.Bold))
}

// ---------- Events ----------

@Composable
internal fun EventPicker(close: () -> Unit, stage: (MessageCard) -> Unit) {
    val context = LocalContext.current
    val now = remember { Calendar.getInstance().apply { add(Calendar.HOUR_OF_DAY, 1); set(Calendar.MINUTE, 0) } }
    var title by remember { mutableStateOf("") }
    var year by remember { mutableIntStateOf(now.get(Calendar.YEAR)) }
    var month by remember { mutableIntStateOf(now.get(Calendar.MONTH) + 1) }
    var day by remember { mutableIntStateOf(now.get(Calendar.DAY_OF_MONTH)) }
    var startMinute by remember { mutableIntStateOf(now.get(Calendar.HOUR_OF_DAY) * 60) }
    var endMinute by remember { mutableStateOf<Int?>(null) }
    var allDay by remember { mutableStateOf(false) }
    var place by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    fun at(minute: Int) = Calendar.getInstance().run {
        clear(); set(year, month - 1, day, minute / 60, minute % 60, 0); timeInMillis / 1000
    }
    val card = runCatching {
        if (allDay) MessageCard.Event(title.trim(), localMidnight(year, month, day), null, true, place.trim(), note.trim())
        else MessageCard.Event(title.trim(), at(startMinute), endMinute?.let(::at), false, place.trim(), note.trim())
    }.getOrNull()
    val dateLabel = remember(year, month, day) {
        java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(localMidnight(year, month, day) * 1000))
    }
    fun timeLabel(minute: Int) = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(at(minute) * 1000))
    fun pickTime(initial: Int, done: (Int) -> Unit) = android.app.TimePickerDialog(context, { _, h, m -> done(h * 60 + m) },
        initial / 60, initial % 60, android.text.format.DateFormat.is24HourFormat(context)).show()
    AlertDialog(onDismissRequest = close, title = { Text("New event") }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(title, { title = it.take(120) }, singleLine = true, label = { Text("Title") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            OutlinedButton({
                android.app.DatePickerDialog(context, { _, y, m, d -> year = y; month = m + 1; day = d }, year, month - 1, day).show()
            }, Modifier.fillMaxWidth()) { Glyph(R.drawable.ic_calendar, size = 16); Text(dateLabel, Modifier.padding(start = 8.dp)) }
            Row(Modifier.fillMaxWidth().clickable { allDay = !allDay }, verticalAlignment = Alignment.CenterVertically) {
                Text("All day", Modifier.weight(1f))
                Switch(allDay, { allDay = it })
            }
            if (!allDay) {
                OutlinedButton({ pickTime(startMinute) { startMinute = it } }, Modifier.fillMaxWidth()) {
                    Glyph(R.drawable.ic_clock, size = 16); Text("Starts " + timeLabel(startMinute), Modifier.padding(start = 8.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton({ pickTime(endMinute ?: (startMinute + 60).coerceAtMost(23 * 60 + 59)) { endMinute = it } }, Modifier.weight(1f)) {
                        Text(endMinute?.let { "Ends " + timeLabel(it) } ?: "Add end time")
                    }
                    if (endMinute != null) Tool(R.drawable.ic_x, "Remove end time", true, 16, 36) { endMinute = null }
                }
                if (endMinute != null && endMinute!! <= startMinute)
                    Text("The end must be after the start.", color = MaterialTheme.colorScheme.error, style = webType.bodySmall)
            }
            OutlinedTextField(place, { place = it.take(200) }, singleLine = true, label = { Text("Place (optional)") })
            OutlinedTextField(note, { note = it.take(500) }, label = { Text("Note (optional)") }, minLines = 2, maxLines = 5)
        }
    }, confirmButton = {
        Button({ card?.let(stage) }, enabled = card != null) { Text("Add to message") }
    }, dismissButton = { TextButton(close) { Text("Cancel") } })
}

@Composable
internal fun EventBubble(card: MessageCard.Event, tally: RsvpTally?, enabled: Boolean, answer: ((String) -> Unit)?) {
    val context = LocalContext.current
    val ended = remember(card) { eventEnded(card, System.currentTimeMillis() / 1000) }
    var sending by remember(card) { mutableStateOf<String?>(null) }
    LaunchedEffect(tally?.mine) { sending = null }
    LaunchedEffect(sending) { if (sending != null) { kotlinx.coroutines.delay(15000); sending = null } }
    Column(Modifier.widthIn(min = 230.dp, max = 300.dp)) {
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).background(Color(0xff0f766e), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                Glyph(R.drawable.ic_calendar, size = 20, color = Color.White)
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text(card.name, style = chatStyle(webType.titleMedium), maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(eventWhen(card.start, card.end, card.allDay), style = chatStyle(webType.bodySmall),
                    color = LocalContentColor.current.copy(alpha = .8f))
            }
        }
        if (card.place.isNotEmpty()) Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_mappin, size = 14, color = LocalContentColor.current.copy(alpha = .7f))
            Text(card.place, Modifier.padding(start = 6.dp), style = chatStyle(webType.bodySmall))
        }
        if (card.note.isNotEmpty()) Text(card.note, Modifier.padding(top = 4.dp), style = chatStyle(webType.bodyMedium))
        val summary = tally?.summary.orEmpty()
        if (ended) Text("Ended", Modifier.padding(top = 6.dp), style = webType.labelMedium, color = LocalContentColor.current.copy(alpha = .7f))
        else if (summary.isNotEmpty()) Text(summary, Modifier.padding(top = 6.dp), style = webType.labelMedium,
            color = LocalContentColor.current.copy(alpha = .8f))
        if (!ended) {
            HorizontalDivider(Modifier.padding(top = 8.dp), color = LocalContentColor.current.copy(alpha = .18f))
            if (answer != null) Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                rsvpAnswers.forEach { option ->
                    val mine = tally?.mine == option
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                        .background(if (mine) Color(0xff00a884) else LocalContentColor.current.copy(alpha = .08f))
                        .clickable(enabled = enabled && sending == null && !mine) { sending = option; answer(option) }
                        .padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (sending == option) ButtonSpinner(if (mine) Color.White else LocalContentColor.current)
                            Text(rsvpLabel(option), style = webType.labelMedium, color = if (mine) Color.White else LocalContentColor.current)
                        }
                    }
                }
            }
            TextButton({
                try { context.startActivity(calendarIntent(card)) }
                catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(context, "No calendar app found.", Toast.LENGTH_SHORT).show()
                }
            }, enabled = enabled, modifier = Modifier.fillMaxWidth()) {
                Glyph(R.drawable.ic_calendarplus, size = 16, color = Color(0xff53bdeb))
                Text("Add to calendar", Modifier.padding(start = 6.dp), color = Color(0xff53bdeb))
            }
        }
    }
}

/** RSVPs are not bubbles: a small centred line, WhatsApp style ("Sam: Going"). */
@Composable
internal fun RsvpLine(name: String, card: MessageCard.Rsvp, event: String?, time: String) {
    Box(Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(10.dp), color = webCard.copy(alpha = .92f), border = BorderStroke(1.dp, edge)) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Glyph(R.drawable.ic_calendar, size = 12, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(rsvpLine(name, card, event), style = webType.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(time, style = webType.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = .7f))
            }
        }
    }
}

// ---------- Status replies ----------

/** The quote at the top of a status reply or reaction. Tapping opens the status while it still exists. */
@Composable
internal fun StatusQuote(card: MessageCard.Status, mine: Boolean, outgoing: Boolean, enabled: Boolean, open: () -> Unit) {
    val thumb = remember(card.thumb) { runCatching { card.thumbBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull() }
    val accent = if (mine) Color(0xff34d399) else Color(0xff60a5fa)
    Column {
        Row(Modifier.padding(bottom = 4.dp).widthIn(min = 180.dp).height(IntrinsicSize.Min).clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = if (outgoing) .16f else .22f))
            .clickable(enabled = enabled, onClickLabel = "Open status", onClick = open)) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(accent))
            Column(Modifier.weight(1f, false).padding(horizontal = 8.dp, vertical = 5.dp)) {
                Text(if (mine) "You · Status" else "Status", style = webType.labelMedium, fontWeight = FontWeight.SemiBold, color = accent)
                Text(card.preview.ifBlank { if (card.kind == "video") "🎥 Video" else if (card.kind == "image") "📷 Photo" else "Status" },
                    maxLines = 2, overflow = TextOverflow.Ellipsis, style = chatStyle(webType.bodySmall),
                    color = LocalContentColor.current.copy(alpha = .8f))
            }
            Box(Modifier.padding(4.dp).size(48.dp).clip(RoundedCornerShape(6.dp))
                .background(Color(statusPapers[(card.status.hashCode() and 0x7fffffff) % statusPapers.size])),
                contentAlignment = Alignment.Center) {
                if (thumb != null) Image(thumb.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Text(card.preview.take(18), Modifier.padding(2.dp), color = Color.White, style = webText(8, 10),
                    maxLines = 3, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
        if (card.emoji.isNotEmpty()) {
            Text(card.emoji, fontSize = 40.sp, modifier = Modifier.padding(vertical = 2.dp))
            Text("Reacted to status", style = webType.bodySmall, color = LocalContentColor.current.copy(alpha = .75f))
        }
    }
}
