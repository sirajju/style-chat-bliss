package app.bliss.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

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
internal fun NewGroup(s: Screen, model: BlissModel, close: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var addresses by remember { mutableStateOf("") }
    val emails = groupEmails(addresses)
    FullPage("New group", { if (!s.busy) close() }) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            CardTitle("Name")
            Column(Modifier.padding(horizontal = 12.dp)) {
                WebInput(name, "Group name", Modifier.fillMaxWidth(), !s.busy, height = 52, caps = KeyboardCapitalization.Sentences) { name = it }
            }
            if (!validGroupName(name) && name.isNotBlank()) NameLimit()
            CardTitle("People")
            Column(Modifier.padding(horizontal = 12.dp)) {
                WebInput(addresses, "Registered emails, comma separated", Modifier.fillMaxWidth(), !s.busy, KeyboardType.Email, 52) { addresses = it }
            }
            if (addresses.isNotBlank() && !validInvites(emails, 1)) InviteError(99)
            CardNote("Add up to 99 other registered users. You will be the first admin.")
        }
        Box(Modifier.padding(12.dp)) {
            ActionButton("Create group", !s.busy && validGroupName(name) && validInvites(emails, 1)) { model.group(null, "create", name, emails); close() }
        }
    }
}

@Composable
private fun NameLimit() {
    CardNote("Group names can use up to 120 bytes.", MaterialTheme.colorScheme.error)
}

@Composable
private fun InviteError(remaining: Int) {
    CardNote(if (remaining == 0) "This group has reached 100 members." else "Enter valid addresses for up to $remaining people.",
        MaterialTheme.colorScheme.error)
}

private data class GroupChange(val action: String, val member: Member? = null, val report: Report? = null)

@Composable
internal fun GroupInfo(chat: Chat, s: Screen, model: BlissModel, pickPhoto: () -> Unit, contact: (String) -> Unit,
                       /** Set when shown over the chat list: admins go into the group to change it. */
                       manage: (() -> Unit)? = null, failed: Boolean = false, close: () -> Unit) {
    // Over the chat list the page opens at once and the members follow.
    val me = s.members.singleOrNull { it.self } ?: if (manage != null) Member("", "", false, true, "") else null
    if (me == null) {
        AlertDialog(onDismissRequest = close, text = { Text("Unable to load group members. Refresh the conversation.") },
            confirmButton = { TextButton(close) { Text("Close") } })
        return
    }
    val canLeave = canLeaveGroup(s.members)
    val admin = me.admin && manage == null
    var pending by remember(chat.id, me.admin) { mutableStateOf<GroupChange?>(null) }
    var name by remember(chat.name, me.admin) { mutableStateOf(chat.name) }
    var addresses by remember(me.admin, s.members.size) { mutableStateOf("") }
    val emails = groupEmails(addresses)
    val count = s.members.size
    val reports = s.reports.orEmpty()
    LaunchedEffect(chat.id, me.admin) {
        if (admin && s.reports == null && !s.busy) model.reports()
    }
    var managing by remember { mutableStateOf<Member?>(null) }
    FullPage("Group info", { if (!s.busy) close() }) {
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(model, chat.name, chat.avatar, 112)
                    Text(chat.name, Modifier.padding(top = 14.dp, start = 24.dp, end = 24.dp), style = webType.headlineSmall,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    if (count > 0) Text(if (count == 1) "1 member" else "$count members", style = webType.bodyMedium, color = subtle)
                    if (admin) PhotoActions(chat.avatar.isNotEmpty(), !s.busy, pickPhoto) { pending = GroupChange("photo") }
                }
                if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                s.notice?.let { CardNote(it, MaterialTheme.colorScheme.error) }
            }
            if (me.admin && manage != null) item {
                SettingsCard { SettingLink(R.drawable.ic_settings, "Manage group", "Name, photo, people and reports", !s.busy) { close(); manage() } }
            }
            if (admin) {
                item {
                    CardTitle("Name")
                    Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        WebInput(name, "Group name", Modifier.weight(1f), !s.busy, height = 48, caps = KeyboardCapitalization.Sentences) { name = it }
                        Button({ model.group(chat, "rename", name) }, Modifier.height(48.dp),
                            enabled = !s.busy && validGroupName(name) && name.trim() != chat.name) { Text("Rename") }
                    }
                    if (name.isNotBlank() && !validGroupName(name)) NameLimit()
                    CardTitle("Add people")
                    Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        WebInput(addresses, "Registered emails", Modifier.weight(1f), !s.busy && count < 100, KeyboardType.Email, 48) { addresses = it }
                        Button({ model.group(chat, "add", emails = emails) }, Modifier.height(48.dp),
                            enabled = !s.busy && validInvites(emails, count)) { Text("Add") }
                    }
                    if (count >= 100 || addresses.isNotBlank() && !validInvites(emails, count)) InviteError(100 - count)
                    CardNote("Separate addresses with commas. New members need a linked device. They can only decrypt messages sent to their keys.")
                }
                item {
                    val total = if (s.reports == null) "" else if (reports.isEmpty()) "None" else "${reports.size}${if (reports.size == 50) "+" else ""} to review"
                    SettingsCard { SettingLink(R.drawable.ic_flag, "Reports", total, !s.busy,
                        trailing = { Glyph(R.drawable.ic_refreshcw, "Refresh", 16) }, onClick = model::reports) }
                    if (reports.isNotEmpty()) CardNote("Encrypted excerpts are supplied by the reporter. Verify the context before removing a message.")
                }
                items(reports, key = { "report-" + it.id }) { report ->
                    SettingsCard { Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${report.reason} · ${report.author}", style = webType.titleSmall)
                        if (report.created > 0) Text(localTime(report.created), color = subtle, style = webType.bodySmall)
                        Text(report.text, Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState()), style = webType.bodyMedium)
                        GroupActions {
                            OutlinedButton({ model.moderate(report, false) }, enabled = !s.busy) { Text("Dismiss") }
                            Button({ pending = GroupChange("moderate", report = report) }, enabled = !s.busy,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) { Text("Remove message") }
                        }
                    } }
                }
            }
            if (count == 0) item {
                if (failed) CardNote("Couldn't load the members. Check your connection and try again.") else SlowLoader(Modifier.fillMaxWidth())
            } else item {
                SettingsCard(if (count == 1) "1 member" else "$count members") {
                    s.members.forEach { person ->
                        PersonRow(model, person.name + if (person.self) " (you)" else "", person.avatar, enabled = !person.self && !s.busy, trailing = {
                            if (person.admin) Text("Admin", Modifier.background(selectedBg, CircleShape).padding(horizontal = 10.dp, vertical = 3.dp),
                                style = webType.labelMedium, color = selectedInk)
                            if (admin && !person.self) Box {
                                Tool(R.drawable.ic_ellipsisvertical, "Manage ${person.name}", !s.busy, 18, 40) { managing = person }
                                DropdownMenu(managing?.id == person.id, { managing = null }) {
                                    DropdownMenuItem({ Text(if (person.admin) "Remove as admin" else "Make admin") },
                                        { managing = null; pending = GroupChange(roleAction(person), person) })
                                    DropdownMenuItem({ Text("Remove from group", color = MaterialTheme.colorScheme.error) },
                                        { managing = null; pending = GroupChange("remove", person) })
                                }
                            }
                        }) { close(); contact(person.id) }
                    }
                }
                SettingsCard { SettingLink(R.drawable.ic_logout, "Leave group", if (canLeave) "" else "Promote another admin first.",
                    canLeave && !s.busy, danger = true) { pending = GroupChange("leave") } }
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
