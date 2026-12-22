package app.bliss.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

data class Member(val id: String, val name: String, val admin: Boolean, val self: Boolean, val avatar: String)

internal fun validGroupName(name: String) = name.trim().toByteArray().size in 1..120
internal fun groupEmails(raw: String) = raw.lowercase().split(Regex("[,;\\s]+")).filter { it.isNotBlank() }.distinct()

internal fun validInvites(emails: List<String>, count: Int) =
    emails.size in 1..(100 - count) && emails.all { email ->
        val parts = email.split('@')
        parts.size == 2 && parts.all { it.isNotBlank() }
    }

internal fun canLeaveGroup(members: List<Member>): Boolean {
    val me = members.singleOrNull { it.self } ?: return false
    return !me.admin || members.size == 1 || members.any { !it.self && it.admin }
}

internal fun roleAction(member: Member) = if (member.admin) "demote" else "promote"

internal fun canManage(members: List<Member>, member: Member?, action: String): Boolean {
    if (members.singleOrNull { it.self }?.admin != true) return false
    if (member == null || member.self || member !in members) return false
    return action == "remove" || action == roleAction(member)
}

@Composable
private fun GroupDialog(title: String, busy: Boolean, close: () -> Unit, content: LazyListScope.() -> Unit) {
    Dialog({ if (!busy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.imePadding().padding(horizontal = 12.dp)) {
            Surface(Modifier.widthIn(max = 512.dp).fillMaxWidth().heightIn(max = maxHeight * .9f),
                shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, edge)) {
                LazyColumn(Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(title, Modifier.weight(1f), style = webType.titleLarge)
                            Tool(R.drawable.ic_x, "Close", !busy, 16, 32, click = close)
                        }
                    }
                    content()
                }
            }
        }
    }
}

@Composable
internal fun NewGroup(s: Screen, model: BlissModel, close: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var addresses by remember { mutableStateOf("") }
    val emails = groupEmails(addresses)
    GroupDialog("New Group", s.busy, close) {
        item { WebInput(name, "Group name", Modifier.fillMaxWidth(), !s.busy, height = 40, radius = 6) { name = it } }
        item {
            WebInput(addresses, "Registered emails, comma separated", Modifier.fillMaxWidth(),
                !s.busy, KeyboardType.Email, 40, radius = 6) { addresses = it }
            Text("Add up to 99 other registered users. You will be the first admin.",
                Modifier.padding(top = 8.dp), style = webType.bodySmall, color = subtle)
        }
        item {
            if (!validGroupName(name) && name.isNotBlank()) NameLimit()
            if (addresses.isNotBlank() && !validInvites(emails, 1)) InviteError(99)
            Button({ model.group(null, "create", name, emails); close() },
                enabled = !s.busy && validGroupName(name) && validInvites(emails, 1),
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xff10b981), contentColor = Color.White)) {
                Text("Create")
            }
        }
    }
}

@Composable
private fun NameLimit() {
    Text("Group names can use up to 120 bytes.", color = MaterialTheme.colorScheme.error, style = webType.bodySmall)
}

@Composable
private fun InviteError(remaining: Int) {
    Text(if (remaining == 0) "This group has reached 100 members." else "Enter valid addresses for up to $remaining people.",
        color = MaterialTheme.colorScheme.error, style = webType.bodySmall)
}

private data class GroupChange(val action: String, val member: Member? = null, val report: Report? = null)

@Composable
internal fun GroupInfo(chat: Chat, s: Screen, model: BlissModel, pickPhoto: () -> Unit, contact: (String) -> Unit, close: () -> Unit) {
    val me = s.members.singleOrNull { it.self }
    if (me == null) {
        AlertDialog(onDismissRequest = close, text = { Text("Unable to load group members. Refresh the conversation.") },
            confirmButton = { TextButton(close) { Text("Close") } })
        return
    }
    val canLeave = canLeaveGroup(s.members)
    var pending by remember(chat.id, me.admin) { mutableStateOf<GroupChange?>(null) }
    var name by remember(chat.name, me.admin) { mutableStateOf(chat.name) }
    var addresses by remember(me.admin, s.members.size) { mutableStateOf("") }
    val emails = groupEmails(addresses)
    val count = s.members.size
    val reports = s.reports.orEmpty()
    LaunchedEffect(chat.id, me.admin) {
        if (me.admin && s.reports == null && !s.busy) model.reports()
    }
    GroupDialog(chat.name, s.busy, close) {
        if (s.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        s.notice?.let { message -> item { Text(message, color = MaterialTheme.colorScheme.error, style = webType.bodyMedium) } }
        if (me.admin) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (chat.avatar.isEmpty()) {
                        Box(Modifier.size(136.dp).background(selectedBg, CircleShape)
                            .border(4.dp, edge, CircleShape), contentAlignment = Alignment.Center) {
                            Glyph(R.drawable.ic_user, size = 64, color = selectedInk)
                        }
                    } else Avatar(model, chat.name, chat.avatar, 136)
                    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(pickPhoto, enabled = !s.busy, shape = RoundedCornerShape(6.dp)) {
                            Glyph(R.drawable.ic_camera, size = 16)
                            Text(if (chat.avatar.isEmpty()) "Add photo" else "Change photo", Modifier.padding(start = 8.dp))
                        }
                        if (chat.avatar.isNotEmpty()) TextButton({ pending = GroupChange("photo") },
                            enabled = !s.busy) { Text("Remove") }
                    }
                    Text("JPG, PNG or WebP · Up to 25 MiB", Modifier.padding(bottom = 12.dp),
                        color = subtle, style = webType.bodySmall)
                }
                HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Glyph(R.drawable.ic_flag, size = 16)
                    val total = if (s.reports == null) "" else " (${reports.size}${if (reports.size == 50) "+" else ""})"
                    Text("Reports$total", Modifier.weight(1f).padding(start = 8.dp), style = webType.titleMedium)
                    TextButton(model::reports, enabled = !s.busy) { Text("Refresh") }
                }
                if (reports.isNotEmpty()) Text("Encrypted excerpts are supplied by the reporter. Verify the context before removing a message.",
                    style = webType.bodySmall, color = subtle)
            }
            items(reports, key = { "report-" + it.id }) { report ->
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                    .padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${report.reason} · ${report.author}", style = webType.titleSmall)
                    if (report.created > 0) Text(localTime(report.created), color = subtle, style = webType.bodySmall)
                    Text(report.text, Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()), style = webType.bodyMedium)
                    GroupActions {
                        OutlinedButton({ model.moderate(report, false) }, enabled = !s.busy, shape = RoundedCornerShape(6.dp)) { Text("Dismiss") }
                        Button({ pending = GroupChange("moderate", report = report) }, enabled = !s.busy,
                            shape = RoundedCornerShape(6.dp), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                            Text("Remove message")
                        }
                    }
                }
            }
            item {
                HorizontalDivider()
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WebInput(name, "Group name", Modifier.weight(1f), !s.busy, height = 40, radius = 6) { name = it }
                    Button({ model.group(chat, "rename", name) }, shape = RoundedCornerShape(6.dp),
                        enabled = !s.busy && validGroupName(name) && name.trim() != chat.name) { Text("Rename") }
                }
                if (name.isNotBlank() && !validGroupName(name)) NameLimit()
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WebInput(addresses, "Registered emails", Modifier.weight(1f), !s.busy && count < 100,
                        KeyboardType.Email, 40, radius = 6) { addresses = it }
                    Button({ model.group(chat, "add", emails = emails) },
                        enabled = !s.busy && validInvites(emails, count), shape = RoundedCornerShape(6.dp)) { Text("Add") }
                }
                if (count >= 100 || addresses.isNotBlank() && !validInvites(emails, count)) InviteError(100 - count)
                Text("Separate addresses with commas. New members need a linked device. They can only decrypt messages sent to their keys.",
                    Modifier.padding(top = 8.dp), style = webType.bodySmall, color = subtle)
            }
        }
        item { Text("$count members", style = webType.titleMedium) }
        items(s.members, key = { "member-" + it.id }) { person ->
            GroupActions {
                Row(Modifier.clickable(enabled = !person.self && !s.busy) { close(); contact(person.id) },
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(model, person.name, person.avatar, 32)
                    Text(person.name + (if (person.self) " (you)" else "") + (if (person.admin) " · Admin" else ""))
                }
                if (me.admin && !person.self) Row {
                    OutlinedButton({ pending = GroupChange(roleAction(person), person) },
                        enabled = !s.busy, shape = RoundedCornerShape(6.dp)) { Text(if (person.admin) "Demote" else "Promote") }
                    TextButton({ pending = GroupChange("remove", person) }, enabled = !s.busy) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            HorizontalDivider()
        }
        item {
            if (!canLeave) Text("Promote another admin first.", style = webType.bodySmall, color = subtle)
            Button({ pending = GroupChange("leave") }, Modifier.fillMaxWidth(), enabled = canLeave && !s.busy,
                shape = RoundedCornerShape(6.dp), colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                Text("Leave group")
            }
        }
    }
    pending?.let { change ->
        val member = change.member
        val allowed = when (change.action) {
            "photo" -> me.admin && chat.avatar.isNotEmpty()
            "leave" -> canLeave
            "moderate" -> me.admin && change.report in reports
            else -> canManage(s.members, member, change.action)
        }
        val title = when (change.action) {
            "photo" -> "Remove the group photo?"
            "leave" -> "Leave this group? You will lose access to its history."
            "moderate" -> "Remove message for everyone?"
            "promote" -> "Make ${member?.name} an admin?"
            "demote" -> "Revoke administrator access for ${member?.name}?"
            else -> "Remove ${member?.name} from this group?"
        }
        AlertDialog(onDismissRequest = { pending = null }, title = { Text(title) },
            text = {
                if (!allowed) Text("Group details changed. Review the group again.")
                else change.report?.let { Text(it.text, maxLines = 5) }
            },
            confirmButton = {
                TextButton({
                    pending = null
                    when (change.action) {
                        "photo" -> model.groupPhoto(chat, null)
                        "moderate" -> model.moderate(checkNotNull(change.report), true)
                        else -> model.group(chat, change.action, target = member?.id.orEmpty())
                    }
                }, enabled = !s.busy && allowed) { Text("Confirm") }
            }, dismissButton = { TextButton({ pending = null }) { Text("Cancel") } })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupActions(content: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.Start),
        verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}
