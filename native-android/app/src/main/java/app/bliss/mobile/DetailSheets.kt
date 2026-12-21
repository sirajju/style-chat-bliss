package app.bliss.mobile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T : Any> DetailSheet(title: String, model: BlissModel, close: () -> Unit,
                                  request: (BlissApi) -> T, content: @Composable (T) -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    var details by remember(attempt) { mutableStateOf<T?>(null) }
    var failed by remember(attempt) { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        try {
            val client = model.callApi()
            details = withContext(Dispatchers.IO) { request(client) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton({ attempt++ }, enabled = failed || details != null) { Text("Refresh") }
                TextButton(close) { Text("Close") }
            }
            when {
                failed -> Text("Details unavailable. Check your connection and try again.", Modifier.padding(vertical = 16.dp))
                details == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> content(checkNotNull(details))
            }
        }
    }
}

@Composable
internal fun ContactInfo(chat: Chat, user: String?, s: Screen, model: BlissModel, close: () -> Unit) = key(chat.id, user) {
    DetailSheet("Contact info", model, close, { it.contact(chat, user) }) { person ->
        LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(model, person.name, person.avatar, 92)
                    Text(person.name, Modifier.padding(top = 10.dp), style = MaterialTheme.typography.headlineSmall)
                    if (person.blocked) Text("Blocked", color = MaterialTheme.colorScheme.error)
                    else if (person.hidden) Text("Profile details are private.", style = MaterialTheme.typography.bodySmall)
                    val direct = s.chats.find { it.id == person.direct && !it.blocked && !it.group && !it.self }
                    if (direct != null && !person.blocked) Row {
                        if (chat.group) TextButton({ close(); model.open(direct) }, enabled = !s.busy) { Text("Message") }
                        TextButton({ close(); model.callTarget.value = direct }, enabled = !s.busy) { Text("Call") }
                    }
                }
            }
            items(listOf("About" to person.about, "Email" to person.email, "Phone" to person.phone,
                "Location" to person.location).filter { it.second.isNotBlank() }) { (label, value) ->
                Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                SelectionContainer { Text(value) }
            }
            if (person.groups.isNotEmpty()) item {
                HorizontalDivider()
                Text("Groups in common", Modifier.padding(top = 14.dp), fontWeight = FontWeight.SemiBold)
            }
            items(person.groups) { group ->
                val other = s.chats.find { it.group && it.id == group.id }
                Row(Modifier.fillMaxWidth().clickable(enabled = other != null && !s.busy) {
                    close()
                    if (other != null && other.id != chat.id) model.open(other)
                }.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(model, group.name, other?.avatar.orEmpty(), 40)
                    Text(group.name, Modifier.padding(start = 12.dp))
                }
            }
        }
    }
}

@Composable
internal fun MessageInfo(chat: Chat, row: Entry, model: BlissModel, close: () -> Unit) = key(chat.id, row.id) {
    DetailSheet("Message info", model, close, { it.messageInfo(chat, row) }) { info ->
        LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Text(row.text.ifBlank { row.card?.title ?: row.media?.name ?: "Message" }, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text("Sent · " + localTime(info.sent), style = MaterialTheme.typography.bodySmall)
                HorizontalDivider(Modifier.padding(vertical = 10.dp))
                if (info.recipients.isEmpty()) Text("No other recipients.")
                else Text("${info.recipients.count { it.read }} read · ${info.recipients.count { it.delivered }} delivered",
                    color = MaterialTheme.colorScheme.primary)
            }
            items(info.recipients) { receipt ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(model, receipt.name, receipt.avatar, 40)
                    Column(Modifier.padding(start = 12.dp)) {
                        Text(receipt.name, fontWeight = FontWeight.SemiBold)
                        Text(receiptLabel("Delivered", receipt.delivered, receipt.deliveredAt),
                            style = MaterialTheme.typography.bodySmall)
                        Text(receiptLabel("Read", receipt.read, receipt.readAt),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private fun receiptLabel(label: String, confirmed: Boolean, time: Long?) = when {
    !confirmed -> "$label · Unconfirmed"
    time == null -> "$label · Confirmed"
    else -> "$label · " + localTime(time)
}

@Composable
internal fun ForwardDialog(chat: Chat, selection: List<Entry>, s: Screen, model: BlissModel, close: (Boolean) -> Unit) {
    val original = remember { selection }
    var targetId by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var reviewing by remember { mutableStateOf<Chat?>(null) }
    val targets = s.chats.filter { it.canReceiveForward(chat) && it.name.contains(query.trim(), true) }
    val target = targets.find { it.id == targetId }
    val changed = !sameSelection(original, selection)
    reviewing?.let { group ->
        DetailSheet("Forward to group", model, { reviewing = null }, { it.members(group) }) { members ->
            val valid = target?.name == group.name && target.group && members.count { it.self } == 1 && !changed
            Text(group.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${members.size} members · ${original.size} selected")
            if (!valid) Text("Group or selection changed. Choose again.", color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton({ reviewing = null }) { Text("Back") }
                Button({
                    model.forward(original, group, members)
                    close(true)
                }, enabled = valid && !s.busy) { Text("Forward") }
            }
            LazyColumn(Modifier.heightIn(max = 320.dp)) {
                items(members, key = { it.id }) { member ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Avatar(model, member.name, member.avatar, 32)
                        Text(if (member.self) "You" else member.name, Modifier.weight(1f).padding(start = 12.dp))
                        if (member.admin) Text("Admin", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        return
    }
    AlertDialog(onDismissRequest = { close(false) }, title = { Text("Forward to") },
        text = {
            Column {
                if (changed) Text("Selection changed. Select messages again.", color = MaterialTheme.colorScheme.error)
                else Text(if (original.size == 1) original.first().text.ifBlank { original.first().media?.name.orEmpty() }
                    else "${original.size} messages · ${original.count { it.media != null }} attachments",
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                OutlinedTextField(query, { query = it }, label = { Text("Find a chat") }, singleLine = true)
                if (targets.isEmpty()) Text("No matching chats or groups.")
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(targets, key = { it.id }) { other ->
                        Row(Modifier.fillMaxWidth().clickable { targetId = other.id }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Avatar(model, other.name, other.avatar, 36)
                            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                Text(other.name, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (other.group) Text("Group", style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                            RadioButton(targetId == other.id, onClick = null)
                        }
                    }
                }
            }
        },
        confirmButton = { Button({
            if (target?.group == true) reviewing = target
            else if (target != null) {
                model.forward(original, target, emptyList())
                close(true)
            }
        }, enabled = target != null && !changed && !s.busy) {
            Text(if (target?.group == true) "Review group" else "Forward")
        } },
        dismissButton = { TextButton({ close(false) }) { Text("Cancel") } })
}
