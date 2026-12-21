package app.bliss.mobile

import android.os.Bundle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bliss.prototype.design.BlissTokens
import androidx.compose.foundation.horizontalScroll
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model by viewModels<BlissModel>()

    private val lock by lazy { AppLock(this) }

    override fun onStop() {
        lock.background()
        super.onStop()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        model.receiveAlert(intent.action)
        model.receiveShare(intent, this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            model.receiveAlert(intent.action)
            model.receiveShare(intent, this)
        }
        lock.protect()
        enableEdgeToEdge()
        setContent {
            val theme by model.theme.collectAsStateWithLifecycle()
            val dark = theme == ThemeMode.Dark || (theme == ThemeMode.System && isSystemInDarkTheme())
            SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            val palette = if (dark) darkColorScheme(
                primary = Color(0xFF60DEC2), onPrimary = Color(0xFF00382E),
                background = Color(BlissTokens.DarkColors.background), onBackground = Color(BlissTokens.DarkColors.foreground),
                surfaceContainerLowest = Color(0xFF080F13), surfaceContainerLow = Color(0xFF131D23),
                surfaceContainer = Color(0xFF192329), surfaceContainerHigh = Color(0xFF202B32),
                surfaceContainerHighest = Color(0xFF27353D), surfaceTint = Color(0xFF60DEC2),
                secondary = Color(0xFF9BCCC3), onSecondary = Color(0xFF003730),
                primaryContainer = Color(0xFF0B5446), onPrimaryContainer = Color(0xFFE3FFF8),
                secondaryContainer = Color(0xFF164D46), onSecondaryContainer = Color(0xFFD1FFF3),
                outline = Color(0xFF71848C), outlineVariant = Color(0xFF304048),
                surface = Color(BlissTokens.DarkColors.background),
                onSurface = Color(BlissTokens.DarkColors.foreground),
                surfaceVariant = Color(BlissTokens.DarkColors.secondary),
                onSurfaceVariant = Color(BlissTokens.DarkColors.mutedForeground)
            ) else lightColorScheme(
                primary = Color(0xFF007563), onPrimary = Color.White,
                primaryContainer = Color(0xFFCDEFE5), onPrimaryContainer = Color(0xFF004637),
                secondaryContainer = Color(0xFFD4F3EA), onSecondaryContainer = Color(0xFF075C50),
                surfaceTint = Color(0xFF007563), surfaceContainer = Color(0xFFF2F6F5),
                surfaceContainerHigh = Color(0xFFEAF1EF), surfaceContainerHighest = Color(0xFFE3EBE9),
                surface = Color(BlissTokens.LightColors.background),
                onSurface = Color(BlissTokens.LightColors.foreground),
                surfaceVariant = Color(BlissTokens.LightColors.muted),
                onSurfaceVariant = Color(BlissTokens.LightColors.mutedForeground)
            )
            val screen by model.screen.collectAsStateWithLifecycle()
            val route by model.pendingAlert.collectAsStateWithLifecycle()
            LaunchedEffect(route, screen.account, screen.busy, lock.locked) {
                val pending = route ?: return@LaunchedEffect
                if (screen.account == null || screen.busy || lock.locked) return@LaunchedEffect
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.openAlert(pending) }
            }
            DisposableEffect(screen.selected?.id, screen.account, lock.locked) {
                val alerts = MessageAlerts(this@MainActivity)
                val tag = screen.selected?.takeUnless { lock.locked }?.let(model::notificationTag)
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> alerts.foreground(tag)
                        Lifecycle.Event.ON_PAUSE -> alerts.foreground(null)
                        else -> Unit
                    }
                }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer); alerts.foreground(null) }
            }
            LaunchedEffect(screen.account, screen.server, lock.locked) {
                if (lock.locked) return@LaunchedEffect
                val user = screen.account ?: return@LaunchedEffect
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    launch { model.deliveryLoop(user) }
                    model.observe(user)
                }
            }
            MaterialTheme(colorScheme = palette) {
                Surface(Modifier.fillMaxSize()) {
                    screen.account?.let { CallHost(it, model, lock) }
                    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                    if (lock.locked) {
                        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Text("Bliss is locked", style = MaterialTheme.typography.headlineSmall)
                            if (lock.error.isNotEmpty()) Text(lock.error)
                            Button({ lock.authenticate(true) }) { Text("Unlock") }
                        }
                    } else holder.SaveableStateProvider("content") {
                        SharePicker(screen, model)
                        Column(Modifier.safeDrawingPadding().imePadding()) {
                            val forwarding by model.forwardStatus.collectAsStateWithLifecycle()
                            if (forwarding.isNotEmpty()) Text(forwarding, Modifier.padding(horizontal = 16.dp),
                                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            TransferBar(screen, model)
                            if (screen.account != null && screen.page in listOf(Page.Chats, Page.History))
                                DeliveryBar(screen, model)
                            when (screen.page) {
                                Page.Chats -> ChatList(screen, model)
                                Page.Calls -> CallsScreen(screen, model)
                                Page.Offline -> OfflineScreen(screen, model)
                                Page.Stars -> StarsScreen(screen, model)
                                Page.Settings -> SettingsScreen(screen, model, lock)
                                Page.Profile -> ProfileScreen(screen, model)
                                Page.Backup -> BackupScreen(screen, model)
                                Page.Updates -> UpdatesScreen(screen, model)
                                Page.History -> key(screen.selected?.id) { History(screen, model) }
                                else -> Access(screen, model)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Access(s: Screen, model: BlissModel) {
    var address by remember { mutableStateOf(s.server) }
    var email by remember(s.server) { mutableStateOf(model.challengeEmail) }
    var name by remember(s.server) { mutableStateOf(model.challengeName) }
    // Do not put passwords or verification codes into saved instance state.
    val registering = s.page == Page.Register || s.page == Page.Verify
    var password by remember(s.server, s.page) {
        mutableStateOf("")
    }
    var code by remember(s.page) { mutableStateOf("") }
    val server = s.page == Page.Server
    val reset = s.page == Page.Reset
    val needsCode = reset || s.page == Page.Verify
    val needsPassword = !server && s.page != Page.Forgot && s.page != Page.Verify
    val title = when (s.page) {
        Page.Server -> "Connect to Bliss"
        Page.Login -> "Sign in"
        Page.Register -> "Create account"
        Page.Verify -> "Verify email"
        Page.Forgot -> "Recover account"
        else -> "Reset password"
    }
    BackHandler(!server) {
        if (s.page == Page.Login) model.leave(true) else model.navigate(Page.Login)
    }
    Column(Modifier.fillMaxWidth().wrapContentWidth().widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState())
        .padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Spacer(Modifier.height(12.dp))
        Image(painterResource(R.drawable.bliss), "Bliss", Modifier.size(68.dp))
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(if (server) "Enter the HTTPS address of your Bliss server." else s.server,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (server) {
            Field("Server address", address, !s.busy, KeyboardType.Uri) { address = it }
        } else {
            if (registering) Field("Display name", name, !s.busy && !needsCode) { name = it }
            Field("Email", email, !s.busy && (!needsCode || model.challengeEmail.isEmpty()), KeyboardType.Email) { email = it }
            if (needsCode) Field(if (reset) "Email or recovery code" else "Email code", code, !s.busy) { code = it }
            if (needsPassword) {
                Field(if (reset) "New password" else "Password", password, !s.busy, KeyboardType.Password) { password = it }
                if (reset || registering) Text("Password length: 8–72 bytes", style = MaterialTheme.typography.bodySmall)
            }
        }
        val valid = if (server) address.isNotBlank() else email.isNotBlank() &&
            (!registering || name.isNotBlank()) && (!needsCode || code.isNotBlank()) &&
            (!needsPassword || password.isNotEmpty()) &&
            (!(s.page == Page.Register || reset) || password.toByteArray().size in 8..72)
        Button(onClick = {
            if (server) model.connect(address) else model.submit(Form(email, password, name, code))
        }, enabled = !s.busy && valid, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
            Text(when (s.page) {
                Page.Server -> "Connect"
                Page.Forgot -> "Send email code"
                else -> title
            })
        }
        if (s.page == Page.Login) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ model.navigate(Page.Register) }, enabled = !s.busy) { Text("Create account") }
                TextButton({ model.navigate(Page.Forgot) }, enabled = !s.busy) { Text("Forgot password?") }
            }
            TextButton({ model.leave(true) }, enabled = !s.busy) { Text("Change server") }
        } else if (!server) {
            if (s.page == Page.Forgot) TextButton({ model.navigate(Page.Reset) },
                enabled = !s.busy && email.isNotBlank()) { Text("Use saved recovery code") }
            TextButton({ model.navigate(Page.Login) }, enabled = !s.busy) { Text("Back to sign in") }
        }
    }
}

@Composable
internal fun Field(label: String, value: String, enabled: Boolean, type: KeyboardType = KeyboardType.Text,
                  change: (String) -> Unit) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), enabled = enabled,
        label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(14.dp),
        keyboardOptions = KeyboardOptions(keyboardType = type),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation() else VisualTransformation.None)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatList(s: Screen, model: BlissModel) {
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    if (searching) {
        MessageSearch(s, model, query) { searching = false }
        return
    }
    var panel by remember { mutableStateOf("") }
    if (panel.isNotEmpty()) DeliveryPanel(s, model, panel) { panel = "" }
    var managing by remember { mutableStateOf<String?>(null) }
    val managed = s.chats.find { it.id == managing }
    if (managed != null) ChatControls(managed, model, true) { managing = null }
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(s.chats) {
        while (true) {
            now = System.currentTimeMillis() / 1000
            val end = s.chats.map { it.mutedUntil }.filter { it > now }.minOrNull() ?: break
            kotlinx.coroutines.delay((end - now) * 1000)
        }
    }
    val drafts by model.draftState.collectAsStateWithLifecycle()
    var filter by remember { mutableStateOf("All") }
    val chats = s.chats.filter {
        it.name.contains(query.trim(), ignoreCase = true) && when (filter) {
            "Archived" -> it.archived
            "Unread" -> !it.archived && (it.unread > 0 || it.marked)
            "Groups" -> !it.archived && it.group
            else -> !it.archived
        }
    }
    val colors = MaterialTheme.colorScheme
    BackHandler(filter != "All") { filter = "All" }
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Bliss", color = colors.primary, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(s.account?.name.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        NewChat(s, model)
        TextButton(model::profile, enabled = !s.busy && s.account != null) { Text("Profile") }
        var more by remember { mutableStateOf(false) }
        Box {
            TextButton({ more = true }, enabled = !s.busy) { Text("More") }
            DropdownMenu(more, { more = false }) {
                DropdownMenuItem({ Text("Search messages") }, { more = false; searching = true }, enabled = !s.busy)
                DropdownMenuItem({ Text("Status updates") }, { more = false; model.navigate(Page.Updates) }, enabled = s.account != null)
                DropdownMenuItem({ Text("Reminders") }, { more = false; panel = "reminders" })
                DropdownMenuItem({ Text("Outbox") }, { more = false; panel = "outbox" })
                DropdownMenuItem({ Text("Call history") }, { more = false; model.calls() }, enabled = s.account != null)
                DropdownMenuItem({ Text("Chat backup") }, { more = false; model.backup() }, enabled = s.account != null)
                DropdownMenuItem({ Text("Offline history") }, { more = false; model.offlineHistory() })
                DropdownMenuItem({ Text("Starred messages") }, { more = false; model.stars() }, enabled = s.account != null)
                DropdownMenuItem({ Text("Privacy & devices") }, { more = false; model.preferences() }, enabled = s.account != null)
                DropdownMenuItem({ Text("Refresh") }, { more = false; model.refresh() })
                DropdownMenuItem({ Text("Sign out") }, { more = false; model.leave(false) })
            }
        }
    }
    OutlinedTextField(query, { query = it }, Modifier.padding(horizontal = 16.dp).fillMaxWidth(),
        placeholder = { Text("Search chats") }, singleLine = true, shape = CircleShape,
        trailingIcon = { TextButton({ searching = true }, enabled = !s.busy) { Text("Messages") } })
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("All", "Unread", "Groups", "Archived").forEach { label ->
            FilterChip(filter == label, { filter = label }, shape = CircleShape, label = { Text(label) })
        }
    }
    if (chats.isEmpty()) Text(if (query.isBlank()) "No chats here yet." else "No matching chats.",
        Modifier.padding(24.dp), color = colors.onSurfaceVariant)
    LazyColumn {
        items(chats, key = { it.id }) { chat ->
            Row(Modifier.fillMaxWidth()
                .background(if (chat.id == managing) colors.secondaryContainer else Color.Transparent)
                .combinedClickable(enabled = !s.busy, onClick = { model.open(chat) },
                    onLongClickLabel = "Manage chat", onLongClick = { managing = chat.id })
                .padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(model, chat.name, chat.avatar, 48)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(chat.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    val draft = drafts[chat.id]?.takeIf { it != Draft() }
                    val preview = if (draft == null) chat.preview else
                        "Draft · " + draft.text.ifBlank { draft.card?.title ?: draft.file?.name ?: "Reply" }
                    Text((if (chat.timer > 0) "◷ " else "") + preview, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (draft == null) colors.onSurfaceVariant else colors.primary)
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (chat.timestamp > 0) Text(chatTime(chat.timestamp),
                        color = if (chat.unread > 0 || chat.marked) colors.primary else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall)
                    if (chat.unread > 0 || chat.marked) {
                        Text(if (chat.unread > 0) chat.unread.toString() else "Unread",
                            Modifier.background(colors.primary, CircleShape).padding(horizontal = 7.dp, vertical = 2.dp),
                            color = colors.onPrimary, style = MaterialTheme.typography.labelSmall)
                    }
                    if (chat.pinned || chat.muted(now)) Text(
                        listOfNotNull("Pinned".takeIf { chat.pinned }, "Muted".takeIf { chat.muted(now) }).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun TransferBar(screen: Screen, model: BlissModel) {
    val progress by model.transfer.collectAsStateWithLifecycle()
    val active by model.transfers.active.collectAsStateWithLifecycle()
    val retry by model.retry.collectAsStateWithLifecycle()
    val ticket = active
    val request = retry
    if (screen.busy) {
        val (label, percent) = progress
        if (ticket != null || label.isNotBlank()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (label.isBlank()) "Transferring…" else "$label · $percent%", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium)
                if (ticket != null) TextButton(ticket::cancel) { Text("Cancel") }
            }
        }
        if (label.isEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth())
        else LinearProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth())
    } else screen.notice?.let { notice ->
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(notice, Modifier.weight(1f).padding(vertical = 12.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (request != null && screen.page == Page.History && screen.selected?.id == request.chat)
                TextButton({ model.retryTransfer(request) }) {
                    Text(if (request.draft == null) "Retry download" else "Retry send")
                }
        }
    }
}
