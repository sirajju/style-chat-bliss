package app.bliss.mobile

import androidx.lifecycle.lifecycleScope
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import android.os.Bundle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.bliss.prototype.design.BlissTokens
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Process-wide, so turning the phone neither asks again nor drops the dialog. */
internal object NotifyAsk {
    val showing = androidx.compose.runtime.mutableStateOf(false)
    val fullScreen = androidx.compose.runtime.mutableStateOf(false)
    @Volatile var stoppedAt = -1L // -1: not on screen yet in this process (a fresh open)
    @Volatile var promptAt = 0L
}

class MainActivity : ComponentActivity() {
    private val model by viewModels<BlissModel>()

    private val lock by lazy { AppLock(this) }

    override fun onPause() {
        super.onPause()
        AppUpdater.paused(applicationContext)
    }
    override fun onStop() {
        lock.background()
        if (!isChangingConfigurations) NotifyAsk.stoppedAt = System.currentTimeMillis()
        super.onStop()
    }

    override fun onStart() {
        super.onStart()
        lock.foreground()
        // Notifications are on by default: ask each time Bliss opens until Android shows them (not on rotation,
        // nor when coming back from a photo picker a moment later).
        val opened = openedAgain(NotifyAsk.stoppedAt, System.currentTimeMillis())
        NotifyAsk.stoppedAt = 0
        if (Alerts.allowed(this)) {
            NotifyAsk.showing.value = false
            model.alertsAllowed() // e.g. just allowed in Android settings
            // Calls ring full screen on a locked phone only with this Android 14+ permission.
            NotifyAsk.fullScreen.value = opened && !fullScreenCallsAllowed(this) && notificationsAskDue(this).not() &&
                !getSharedPreferences("alerts-choice", 0).getBoolean("off", false)
        } else if (opened && notificationsAskDue(this)) NotifyAsk.showing.value = true
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        receiveCall(intent)
        if (intent.action == RETURN) model.callReturns.value++
        model.receiveAlert(intent.action)
        model.receiveShare(intent, this)
    }

    private val canFloat by lazy { packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE) }

    /** The small window of [call]: upright like a phone, entered by itself when Bliss is left (Android 12 and newer). */
    private fun window(call: Pair<String, Boolean>?) = android.app.PictureInPictureParams.Builder().setAspectRatio(android.util.Rational(9, 14))
        .setActions(call?.let { OngoingCall.floating(this, it.first, it.second) }.orEmpty())
        .apply { if (android.os.Build.VERSION.SDK_INT >= 31) setAutoEnterEnabled(call != null) }.build()

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val call = model.callFloats.value
        if (canFloat && call != null && android.os.Build.VERSION.SDK_INT < 31) runCatching { enterPictureInPictureMode(window(call)) }
    }

    /** Back during a call that was started from the home screen: there again, with a video call in its small window. */
    internal fun leaveCall(video: Boolean) {
        val small = video && canFloat && runCatching { enterPictureInPictureMode(window(model.callFloats.value)) }.getOrDefault(false)
        if (!small) moveTaskToBack(true)
    }

    override fun onPictureInPictureModeChanged(floating: Boolean, config: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(floating, config)
        model.floating.value = floating
    }

    private var callOverLock: kotlinx.coroutines.Job? = null

    /** Opened from an incoming call: show over the lock screen and wake it, like a phone call; Answer answers at once. */
    private fun receiveCall(intent: android.content.Intent?) {
        val action = intent?.action
        if (action != IncomingCallService.ACTION_SHOW && action != IncomingCallService.ACTION_ANSWER) return
        val call = Ringing.from(intent)
        intent.action = null // a later rotation or recreation must not answer again
        // Bliss was closed or in the background: opened just for this call, so it steps away again when the call ends.
        val openedForCall = NotifyAsk.stoppedAt != 0L
        overLockScreen(true)
        if (action == IncomingCallService.ACTION_ANSWER && call != null) {
            IncomingCallService.stop(this)
            model.answerCall.value = call.id
        }
        // The lock-screen exception lasts as long as the call: until it has been on screen and is gone again
        // (or never shows up, if the caller already hung up).
        callOverLock?.cancel()
        callOverLock = lifecycleScope.launch {
            val shown = kotlinx.coroutines.withTimeoutOrNull(20_000) { model.callOnScreen.first { it } }
            if (shown != null) model.callOnScreen.first { !it }
            overLockScreen(false)
            // Like WhatsApp: back to wherever the person was (lock screen, home, another app), not Bliss's chats.
            if (shown != null && openedForCall) moveTaskToBack(true)
        }
    }

    private fun overLockScreen(on: Boolean) {
        if (android.os.Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(on); setTurnScreenOn(on) }
        else @Suppress("DEPRECATION") {
            val flags = android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            if (on) window.addFlags(flags) else window.clearFlags(flags)
        }
    }

    private val askAlerts by lazy {
        activityResultRegistry.register("bliss.alerts-permission", this,
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) model.alertsAllowed()
            // Android answered at once without showing anything: it won't ask any more, so only its settings can help.
            else if (System.currentTimeMillis() - NotifyAsk.promptAt < 600) openNotificationSettings(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        receiveCall(intent)
        if (savedInstanceState == null) {
            model.receiveAlert(intent.action)
            model.receiveShare(intent, this)
        }
        lock.protect()
        HistorySyncJob.schedule(applicationContext)
        Widgets.showcase(applicationContext)
        // Like a store: look for a newer Bliss each time the app comes to the front (at most every 30 minutes).
        // The download itself runs outside this screen, so leaving Bliss doesn't cancel it.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                AppUpdater.opened(applicationContext)
                model.resumed() // a push may have saved new messages while Bliss was away
                AppUpdater.start(applicationContext, origin(applicationContext))
                try { kotlinx.coroutines.awaitCancellation() } finally { AppUpdater.left(applicationContext) }
            }
        }
        askAlerts
        if (canFloat) {
            lifecycleScope.launch { model.callFloats.collect { call -> runCatching { setPictureInPictureParams(window(call)) } } }
            // The call ended in its small window: that closes, instead of showing the chats in it.
            lifecycleScope.launch {
                kotlinx.coroutines.flow.combine(model.floating, model.callOnScreen) { small, call -> small && !call }.collect { if (it) moveTaskToBack(true) }
            }
        }
        enableEdgeToEdge()
        setContent {
            val theme by model.theme.collectAsStateWithLifecycle()
            val dark = theme == ThemeMode.Dark || (theme == ThemeMode.System && isSystemInDarkTheme())
            SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
                // Behind the page, for the moments it isn't drawn: the theme picked in Bliss, not the phone's.
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(if (dark) Night.canvas.toArgb() else android.graphics.Color.WHITE))
            }
            // Android draws the launch window itself. From Android 12 it can be told which theme Bliss uses (Auto follows the phone).
            LaunchedEffect(theme) {
                if (android.os.Build.VERSION.SDK_INT >= 31) getSystemService(android.app.UiModeManager::class.java)?.setApplicationNightMode(
                    when (theme) {
                        ThemeMode.Dark -> android.app.UiModeManager.MODE_NIGHT_YES
                        ThemeMode.Light -> android.app.UiModeManager.MODE_NIGHT_NO
                        ThemeMode.System -> android.app.UiModeManager.MODE_NIGHT_AUTO
                    })
            }
            val palette = blissColors(dark)
            val screen by model.screen.collectAsStateWithLifecycle()
            val route by model.pendingAlert.collectAsStateWithLifecycle()
            LaunchedEffect(route, screen.account, screen.busy, lock.locked) {
                val pending = route ?: return@LaunchedEffect
                if (screen.account == null || screen.busy || lock.locked) return@LaunchedEffect
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.openAlert(pending) }
            }
            val jump by model.pendingJump.collectAsStateWithLifecycle()
            LaunchedEffect(jump, screen.account, screen.busy, screen.starting, lock.locked) {
                val pending = jump ?: return@LaunchedEffect
                if (screen.account == null || screen.busy || screen.starting || lock.locked) return@LaunchedEffect
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { model.openJump(pending) }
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
            val syncEpoch by model.syncEpoch.collectAsStateWithLifecycle()
            LaunchedEffect(screen.account, screen.server, lock.locked, screen.cacheEnabled, syncEpoch) {
                val user = screen.account ?: return@LaunchedEffect
                if (!lock.locked && screen.cacheEnabled) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    model.synchronize(user)
                }
            }
            LaunchedEffect(screen.account, screen.server, lock.locked) {
                if (lock.locked) return@LaunchedEffect
                val user = screen.account ?: return@LaunchedEffect
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    launch { model.deliveryLoop(user) }
                    model.observe(user)
                }
            }
            BlissTheme(palette) {
                Surface(Modifier.fillMaxSize()) {
                    screen.account?.let { CallHost(it, model, lock) }
                    val floating by model.floating.collectAsStateWithLifecycle()
                    if (floating) Box(Modifier.zIndex(2f).fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) { BlissMark(48) }
                    if (screen.account != null && !lock.locked) RecoverySetupHost(model)
                    val holder = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
                    val gate by PlatformGate.state.collectAsStateWithLifecycle()
                    val gated = gate
                    if (gated != null && !lock.locked) GatePage(gated, screen.account != null, model::gateRetry, model::gateLeave)
                    else if (lock.locked) {
                        // Ask straight away, like WhatsApp; the button retries after a cancel.
                        LaunchedEffect(Unit) { lock.authenticate(true) }
                        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            BlissMark(72)
                            Spacer(Modifier.height(24.dp))
                            Text("Bliss is locked", style = webText(22, 30, FontWeight.Bold))
                            Text("Use your fingerprint, face or screen lock to open your chats.",
                                Modifier.padding(top = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = webType.bodyMedium)
                            Spacer(Modifier.height(40.dp))
                            Box(Modifier.size(76.dp).clip(CircleShape).background(emerald)
                                .clickable(onClickLabel = "Unlock Bliss") { lock.authenticate(true) },
                                contentAlignment = Alignment.Center) {
                                Glyph(R.drawable.ic_lock, size = 30, color = Color.White)
                            }
                            Text("Tap to unlock", Modifier.padding(top = 12.dp), style = webType.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (lock.error.isNotEmpty()) Text(lock.error, Modifier.padding(top = 16.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                color = MaterialTheme.colorScheme.error, style = webType.bodySmall)
                        }
                    } else holder.SaveableStateProvider("content") {
                        SharePicker(screen, model)
                        if (NotifyAsk.fullScreen.value && !NotifyAsk.showing.value && screen.account != null && !screen.starting)
                            PermissionPrimer(R.drawable.ic_phone, "Show calls on the lock screen",
                                "So incoming calls ring full screen like a phone call, even when your phone is locked. Turn on \u201cAllow full screen notifications\u201d for Bliss.",
                                onContinue = { NotifyAsk.fullScreen.value = false; openFullScreenCallSettings(this@MainActivity) },
                                onLater = { NotifyAsk.fullScreen.value = false }, action = "Open settings", hint = null)
                        if (NotifyAsk.showing.value && screen.account != null && !screen.starting) {
                            val prompt = notificationPromptPossible(this@MainActivity)
                            PermissionPrimer(R.drawable.ic_bell, "Turn on notifications",
                                if (prompt) "Get alerts for new messages and calls, even when Bliss is closed."
                                else "Notifications are off for Bliss, so you'll miss messages and calls while it's closed. Turn them on in Android settings.",
                                onContinue = {
                                    NotifyAsk.showing.value = false
                                    if (prompt) { NotifyAsk.promptAt = System.currentTimeMillis(); askAlerts.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
                                    else openNotificationSettings(this@MainActivity)
                                },
                                onLater = { NotifyAsk.showing.value = false },
                                action = if (prompt) "Continue" else "Open settings",
                                hint = if (prompt) "Tap \u201cAllow\u201d on the next screen." else null)
                        }
                        Box(Modifier.safeDrawingPadding().imePadding()) {
                        Column {
                            val forwarding by model.forwardStatus.collectAsStateWithLifecycle()
                            if (forwarding.isNotEmpty()) Text(forwarding, Modifier.padding(horizontal = 16.dp),
                                style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            UpdateBar()
                            TransferBar(screen, model)
                            androidx.compose.animation.AnimatedContent(screen, Modifier.weight(1f).fillMaxWidth(),
                                transitionSpec = { pageTransition(pageDepth(initialState.page), pageDepth(targetState.page)) },
                                contentKey = ::pageKey, label = "page") { s ->
                                // An opaque page, so the one sliding out doesn't show through.
                                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                                    if (s.starting) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        BlissMark(72)
                                        // Taking a while (no network yet): a quiet spinner, it keeps trying by itself.
                                        var slow by remember { mutableStateOf(false) }
                                        LaunchedEffect(Unit) { kotlinx.coroutines.delay(2_500); slow = true }
                                        if (slow) CircularProgressIndicator(Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp).size(22.dp),
                                            color = emerald, strokeWidth = 2.dp)
                                    }
                                    else when (s.page) {
                                        Page.Chats, Page.Calls, Page.Updates ->
                                            holder.SaveableStateProvider("list-" + s.account?.id.orEmpty()) { ChatList(s, model) }
                                        Page.Offline -> OfflineScreen(s, model)
                                        Page.Stars -> StarsScreen(s, model)
                                        Page.Settings -> SettingsScreen(s, model, lock)
                                        Page.Profile -> ProfileScreen(s, model)
                                        Page.Backup -> BackupScreen(s, model)
                                        Page.History -> History(s, model)
                                        else -> Access(s, model)
                                    }
                                }
                            }
                        }
                        NoticeSnackbar(screen, model, Modifier.align(Alignment.BottomCenter))
                        }
                        Box(Modifier.fillMaxSize()) { FreeClipHost(screen, model) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Access(s: Screen, model: BlissModel) {
    var address by remember { mutableStateOf(s.server.ifBlank { BuildConfig.DEFAULT_SERVER }) }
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
    var surname by remember(s.server) { mutableStateOf("") }
    var confirmation by remember(s.page) { mutableStateOf("") }
    val login = server || s.page == Page.Login
    val title = when (s.page) {
        Page.Server, Page.Login -> "Welcome back"
        Page.Register -> "Create Account"
        Page.Verify -> "Verify Your Email"
        else -> "Recover your account"
    }
    val subtitle = when (s.page) {
        Page.Register -> "It takes a minute. Your chats stay on this server."
        Page.Verify -> "Enter the 6-digit code sent to your email"
        Page.Forgot -> "Use your email or a saved recovery code."
        Page.Reset -> "Enter your email or recovery code and a new password."
        else -> "Sign in to pick up your conversations"
    }
    // N58: other accounts stay signed in; Back from this sign-in page returns to one of them.
    val saved by model.accounts.collectAsStateWithLifecycle()
    val others = saved.filter { it.slot != model.activeSlot }
    BackHandler(!server) {
        if (s.page == Page.Login && others.isNotEmpty()) model.cancelAddAccount()
        else if (s.page == Page.Login) model.leave(true) else model.navigate(Page.Login)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BlissMark(44)
            Text("Bliss", style = webText(26, 34, FontWeight.Bold))
        }
        Spacer(Modifier.height(24.dp))
        Text(title, style = webType.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(subtitle, Modifier.padding(top = 8.dp, bottom = 28.dp), style = webType.bodyMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = subtle)
        Column(Modifier.widthIn(max = 440.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            if (s.page == Page.Register) Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Column(Modifier.weight(1f)) { AuthField("First Name", name, "John", !s.busy, caps = KeyboardCapitalization.Words) { name = it } }
                Column(Modifier.weight(1f)) { AuthField("Last Name", surname, "Doe", !s.busy, caps = KeyboardCapitalization.Words) { surname = it } }
            }
            if (s.page == Page.Verify) Text(email, Modifier.align(Alignment.CenterHorizontally), fontWeight = FontWeight.Medium)
            else AuthField("Email Address", email, if (registering) "john.doe@example.com" else "Enter your email",
                !server && !s.busy && (!needsCode || model.challengeEmail.isEmpty()), KeyboardType.Email) { email = it }
            if (needsCode) AuthField(if (reset) "Email or recovery code" else "Email code", code,
                "Enter your code", !s.busy) { code = it }
            if (needsPassword || server) {
                AuthField(if (reset) "New password" else "Password", password,
                    if (registering) "Create a strong password" else "Enter your password", !server && !s.busy, KeyboardType.Password) { password = it }
                if (registering || reset) AuthField("Confirm Password", confirmation, "Confirm your password",
                    !s.busy, KeyboardType.Password) { confirmation = it }
            }
            if (login) Text("Forgot password?", Modifier.align(Alignment.End)
                .clickable(enabled = !s.busy && !server) { model.navigate(Page.Forgot) }, color = accentInk, style = webType.labelLarge)
            val valid = !server && email.isNotBlank() && (s.page != Page.Register || name.isNotBlank() && surname.isNotBlank()) &&
                (!needsCode || code.isNotBlank()) && (!needsPassword || password.isNotEmpty()) &&
                (!(s.page == Page.Register || reset) || (password.toByteArray().size in 8..72 && confirmation == password))
            ActionButton(when (s.page) {
                Page.Register, Page.Verify -> "Create Account"
                Page.Forgot -> "Send email code"
                Page.Reset -> "Reset password"
                else -> "Sign In"
            }, !s.busy && valid, busy = s.busy && valid) {
                model.submit(Form(email, password, name, code, surname))
            }
            if (login && !server) {
                val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
                androidx.compose.material3.OutlinedButton({ activity?.let(model::passkeySignIn) },
                    Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = !s.busy && activity != null, border = androidx.compose.foundation.BorderStroke(1.dp, edge)) {
                    Glyph(R.drawable.ic_keyround, size = 18, color = MaterialTheme.colorScheme.onBackground)
                    Text("Sign in with a passkey", Modifier.padding(start = 10.dp), color = MaterialTheme.colorScheme.onBackground, style = webType.labelLarge)
                }
            }
            if (s.page == Page.Login && others.isNotEmpty()) Column(Modifier.fillMaxWidth()) {
                if (model.canCancelAdd) TextButton(model::cancelAddAccount, Modifier.align(Alignment.CenterHorizontally), enabled = !s.busy) {
                    Text("Cancel adding an account")
                } else others.forEach { other ->
                    TextButton({ model.switchAccount(other.slot) }, Modifier.align(Alignment.CenterHorizontally), enabled = !s.busy) {
                        Text("Continue as ${other.name.ifBlank { other.email }}")
                    }
                }
            }
            if (login || s.page == Page.Register) {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.Center) {
                    Text(if (login) "Don't have an account? " else "Already have an account? ", color = subtle)
                    Text(if (login) "Sign up" else "Sign in", Modifier.clickable(enabled = !server && !s.busy) {
                        model.navigate(if (login) Page.Register else Page.Login)
                    }, color = accentInk, fontWeight = FontWeight.SemiBold)
                }
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(18.dp))
                    .border(1.dp, edge, RoundedCornerShape(18.dp)).padding(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Glyph(R.drawable.ic_server, size = 16)
                        Text("Server: " + if (server) "not set" else s.server.removePrefix("https://").trimEnd('/'),
                            Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = webType.bodySmall)
                        if (!server && others.isEmpty()) Text("Change", Modifier.clickable(enabled = !s.busy) { model.leave(true) }.padding(8.dp),
                            style = webType.labelMedium)
                    }
                    if (server) {
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            WebInput(address, "https://bliss.example.ts.net", Modifier.weight(1f), !s.busy,
                                KeyboardType.Uri, 48, font = 14) { address = it }
                            Button({ model.connect(address) }, Modifier.height(48.dp), enabled = !s.busy && address.isNotBlank()) { if (s.busy) ButtonSpinner(); Text("Save") }
                        }
                        Text("Save your HTTPS server before signing in.", Modifier.padding(top = 6.dp), style = webType.bodySmall, color = subtle)
                    }
                }
            } else {
                if (s.page == Page.Forgot) TextButton({ model.navigate(Page.Reset) },
                    enabled = !s.busy && email.isNotBlank()) { Text("Use saved recovery code") }
                TextButton({ model.navigate(Page.Login) }, Modifier.align(Alignment.CenterHorizontally), enabled = !s.busy) { Text("Back to sign in") }
            }
        }
        Row(Modifier.padding(top = 24.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(R.drawable.ic_lock, size = 14)
            Text("Private messaging on a server you trust.", style = webType.bodySmall, color = subtle)
        }
    }
}

@Composable
private fun AuthField(label: String, value: String, hint: String, enabled: Boolean,
                      type: KeyboardType = KeyboardType.Text, caps: KeyboardCapitalization = KeyboardCapitalization.None, change: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = webType.labelLarge, color = soft)
        WebInput(value, hint, Modifier.fillMaxWidth(), enabled, type, 52, font = 16, caps = caps, change = change)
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

@Composable
internal fun TransferBar(screen: Screen, model: BlissModel) {
    val progress by model.transfer.collectAsStateWithLifecycle()
    val active by model.transfers.active.collectAsStateWithLifecycle()
    val retry by model.retry.collectAsStateWithLifecycle()
    val ticket = active
    val request = retry
    if (screen.busy) {
        val sending by model.sendingMedia.collectAsStateWithLifecycle()
        if (screen.opening || sending) return
        val (label, percent) = progress
        if (screen.page == Page.History && ticket == null && label.isBlank()) return
        if (ticket != null || label.isNotBlank()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (label.isBlank()) "Transferring…" else "$label · $percent%", Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium)
                if (ticket != null) TextButton(ticket::cancel) { Text("Cancel") }
            }
        }
        // A plain wait shows its bar only if it lasts: quick requests finish without a flash of loader.
        if (label.isEmpty()) SlowLoader(Modifier.fillMaxWidth(), reserve = false)
        else LinearProgressIndicator({ percent / 100f }, Modifier.fillMaxWidth())
    }
}

/** Notices float like WhatsApp's snackbar instead of pushing the page down, and hide after a few seconds. */
@Composable
internal fun NoticeSnackbar(screen: Screen, model: BlissModel, modifier: Modifier = Modifier) {
    val retry by model.retry.collectAsStateWithLifecycle()
    val request = retry?.takeIf { screen.page == Page.History && screen.selected?.id == it.chat }
    val notice = screen.notice?.takeIf { !screen.busy }
    var shown by remember { mutableStateOf(notice) }
    LaunchedEffect(notice, request != null) {
        shown = notice
        if (notice != null) {
            kotlinx.coroutines.delay(if (request != null) 8_000L else 4_000L)
            shown = null
        }
    }
    val lift = when (screen.page) { Page.History -> 76.dp; Page.Chats, Page.Calls, Page.Updates -> 88.dp; else -> 16.dp }
    // On the Chats tab, leave the new-chat button uncovered.
    val end = if (screen.page == Page.Chats) 88.dp else 12.dp
    androidx.compose.animation.AnimatedVisibility(shown != null, modifier.padding(start = 12.dp, end = end, bottom = lift),
        enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it / 2 },
        exit = androidx.compose.animation.fadeOut()) {
        var last by remember { mutableStateOf("") }
        shown?.let { last = it }
        Row(Modifier.widthIn(max = 560.dp).fillMaxWidth().shadow(6.dp, RoundedCornerShape(8.dp))
            .background(if (MaterialTheme.colorScheme.background.luminance() < .5f) Night.text else Color(0xff323739), RoundedCornerShape(8.dp))
            .clickable { shown = null }.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(last, Modifier.weight(1f).padding(vertical = 14.dp), style = webType.bodyMedium,
                color = if (MaterialTheme.colorScheme.background.luminance() < .5f) Color(0xff111b21) else Color.White)
            if (request != null) TextButton({ shown = null; model.retryTransfer(request) }) {
                Text(if (request.draft == null) "Retry" else "Retry send", color = accentInk)
            }
        }
    }
}

@Composable
private fun DownloadProgress(model: BlissModel) {
    val sync by model.syncProgress.collectAsStateWithLifecycle()
    sync?.let {
        Text("Saving chats offline · ${it.completed}/${it.total} chats · ${it.messages} messages",
            Modifier.padding(12.dp), style = webType.labelMedium)
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}
