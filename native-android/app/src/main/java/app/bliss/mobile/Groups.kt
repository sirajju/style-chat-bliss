package app.bliss.mobile

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

data class Member(val id: String, val name: String, val admin: Boolean, val self: Boolean, val avatar: String)

internal fun validGroupName(name: String) = name.trim().toByteArray().size in 1..120
internal fun groupEmails(raw: String) = raw.lowercase().split(Regex("[,;\\s]+")).filter { it.isNotBlank() }.distinct()

@Composable
internal fun GroupForm(chat: Chat?, action: String, count: Int, model: BlissModel, close: () -> Unit) {
    var name by remember { mutableStateOf(chat?.name.orEmpty()) }
    var addresses by remember { mutableStateOf("") }
    val emails = groupEmails(addresses)
    val capacity = 100 - maxOf(1, count)
    val valid = (action == "add" || validGroupName(name)) &&
        (action == "rename" || emails.size in 1..capacity && emails.all { '@' in it })
    val title = when (action) {
        "rename" -> "Rename group"
        "add" -> "Add members"
        else -> "Create group"
    }
    AlertDialog(onDismissRequest = close, title = { Text(title) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (action != "add") OutlinedTextField(name, { name = it }, singleLine = true,
                label = { Text("Group name") }, isError = name.isNotEmpty() && !validGroupName(name),
                supportingText = { Text("${name.trim().toByteArray().size} / 120 bytes") })
            if (action != "rename") {
                OutlinedTextField(addresses, { addresses = it }, label = { Text("Member emails") },
                    supportingText = { Text("${emails.size} / $capacity · Separate addresses with commas or new lines") })
                Text("Members are added immediately. Everyone needs a linked device for encrypted messaging.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }, confirmButton = {
        TextButton({ model.group(chat, action, name, emails); close() }, enabled = valid) { Text(title) }
    }, dismissButton = { TextButton(close) { Text("Cancel") } })
}

@Composable
internal fun GroupInfo(chat: Chat, s: Screen, model: BlissModel, pickPhoto: () -> Unit, contact: (String) -> Unit, close: () -> Unit) {
    val me = s.members.singleOrNull { it.self } ?: return
    val onlyAdmin = me.admin && s.members.count { it.admin } == 1 && s.members.size > 1
    var action by remember(me.admin) { mutableStateOf("") }
    var target by remember { mutableStateOf<Member?>(null) }
    if (action == "add" || action == "rename") {
        GroupForm(chat, action, s.members.size, model, close)
        return
    }
    if (action.isNotEmpty()) {
        val member = target
        val title = when (action) {
            "photo" -> "Remove the group photo?"
            "leave" -> "Leave ${chat.name}?"
            "promote" -> "Make ${member?.name} an admin?"
            "demote" -> "Remove admin rights from ${member?.name}?"
            else -> "Remove ${member?.name} from this group?"
        }
        AlertDialog(onDismissRequest = { action = "" }, title = { Text(title) },
            confirmButton = {
                TextButton({
                    if (action == "photo") model.groupPhoto(chat, null)
                    else model.group(chat, action, target = member?.id.orEmpty())
                    close()
                },
                    enabled = !s.busy && if (action == "leave") !onlyAdmin else action == "photo" || member in s.members) { Text("Confirm") }
            }, dismissButton = { TextButton({ action = "" }) { Text("Cancel") } })
        return
    }
    AlertDialog(onDismissRequest = close, title = { Text(chat.name, maxLines = 2) }, text = {
        LazyColumn(Modifier.heightIn(max = 460.dp)) {
            item {
                Avatar(model, chat.name, chat.avatar, 68)
                if (me.admin) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({ close(); pickPhoto() }) { Text("Set photo") }
                        if (chat.avatar.isNotEmpty()) TextButton({ action = "photo" }) { Text("Remove photo") }
                    }
                    TextButton({ close(); model.reports() }, enabled = !s.busy) { Text("Review reports") }
                }
                Text("${s.members.size} members", style = MaterialTheme.typography.labelLarge)
                if (me.admin) Row {
                    TextButton({ action = "rename" }) { Text("Rename") }
                    TextButton({ action = "add" }, enabled = s.members.size < 100) { Text("Add members") }
                }
                if (onlyAdmin) Text("Make another member an admin before leaving.",
                    style = MaterialTheme.typography.bodySmall)
            }
            items(s.members, key = { it.id }) { person ->
                var menu by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().clickable(enabled = !person.self && !s.busy) {
                    close()
                    contact(person.id)
                }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(model, person.name, person.avatar, 36)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(if (person.self) "You" else person.name)
                        if (person.admin) Text("Admin", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    if (me.admin && !person.self) Box {
                        TextButton({ menu = true }) { Text("Manage") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem({ Text(if (person.admin) "Dismiss as admin" else "Make admin") }, {
                                target = person
                                action = if (person.admin) "demote" else "promote"
                            })
                            DropdownMenuItem({ Text("Remove member") }, { target = person; action = "remove" })
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(close) { Text("Done") } },
        dismissButton = { TextButton({ action = "leave" }, enabled = !onlyAdmin && !s.busy) { Text("Leave group") } })
}
