package app.bliss.mobile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun Context.has(permission: String) = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
private fun Context.say(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
private fun clipClock(millis: Long) = "${millis / 60_000}:${(millis / 1000 % 60).toString().padStart(2, '0')}"

/** One press, two meanings: a tap, or a hold that lasts until the finger lifts or slides [away] to the left. */
@Composable
private fun Modifier.tapOrHold(enabled: Boolean, press: (Boolean) -> Unit, tap: () -> Unit, hold: () -> Unit,
                               lift: () -> Unit, away: () -> Unit): Modifier {
    val onPress by rememberUpdatedState(press)
    val onTap by rememberUpdatedState(tap)
    val onHold by rememberUpdatedState(hold)
    val onLift by rememberUpdatedState(lift)
    val onAway by rememberUpdatedState(away)
    return if (!enabled) this else pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown().also { it.consume() }
            onPress(true)
            try {
                var held = false
                val up = try { withTimeout(320) { waitForUpOrCancellation() } }
                catch (_: PointerEventTimeoutCancellationException) { held = true; null }
                if (up != null) { up.consume(); onTap() }
                else if (held) {
                    onHold()
                    var gone = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        change.consume()
                        if (!gone && change.position.x - down.position.x < -96.dp.toPx()) { gone = true; onAway() }
                        if (!change.pressed) break
                    }
                    if (!gone) onLift()
                }
            } finally { onPress(false) }
        }
    }
}

private fun previewView(context: Context) = PreviewView(context).apply {
    // Drawn like any other view, so it can be round, grow and slide with the page.
    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
    scaleType = PreviewView.ScaleType.FILL_CENTER
    keepScreenOn = true
}

/** The raised centre button: tap for the camera, hold to record a selfie video that shows live behind it. */
@Composable
internal fun CameraButton(model: BlissModel, enabled: Boolean, modifier: Modifier = Modifier, status: Boolean = false, openCamera: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val rig = remember { CameraRig(context) }
    // Decided when the hold starts, whatever tab shows by the time it ends.
    var forStatus by remember { mutableStateOf(false) }
    var pressed by remember { mutableStateOf(false) }
    // The bubble is on screen from the hold until it has shrunk away; the finger decides [holding].
    var shown by remember { mutableStateOf(false) }
    var holding by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf<PreviewView?>(null) }
    val grow = remember { Animatable(0f) }
    var asking by remember { mutableStateOf<List<String>>(emptyList()) }
    var thenOpen by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
        if (answers.isEmpty()) return@rememberLauncherForActivityResult
        if (answers.values.all { it }) { if (thenOpen) openCamera() else context.say("Ready. Hold the button to record.") }
        else context.say("Allow the ${if (answers[Manifest.permission.CAMERA] == false) "camera" else "microphone"} for Bliss in Android settings.")
    }
    fun missing(vararg names: String) = names.filterNot(context::has)

    fun close() {
        holding = false
        scope.launch {
            grow.animateTo(0f, tween(180))
            rig.release()
            shown = false
            view = null
        }
    }
    fun finished(shot: Shot?) {
        if (shot != null) { if (forStatus) model.statusShot.value = shot else model.captured.value = shot } else rig.trouble?.let(context::say)
        if (shown) close()
    }
    fun lift() {
        if (!holding) return
        holding = false
        // Let go before the camera was even running: nothing to keep.
        if (rig.recording) rig.stop() else { rig.cancel(); context.say("Keep holding to record."); close() }
    }
    val bubble = view
    LaunchedEffect(bubble) {
        val target = bubble ?: return@LaunchedEffect
        if (!rig.bind(owner, target, front = true, square = true)) { context.say("Could not open the camera."); close(); return@LaunchedEffect }
        if (holding) rig.record(::finished) else rig.release()
    }
    LaunchedEffect(rig.recording) { if (rig.recording) haptics.performHapticFeedback(HapticFeedbackType.LongPress) }
    // Leaving Bliss or an incoming call ends the recording; what was filmed is kept.
    val calling by model.callOnScreen.collectAsStateWithLifecycle()
    LaunchedEffect(calling) { if (calling) lift() }
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) lift() }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch); rig.release() }
    }
    if (asking.isNotEmpty()) PermissionPrimer(R.drawable.ic_camera, if (thenOpen) "Allow camera" else "Allow camera and microphone",
        if (thenOpen) "So you can take photos and videos in Bliss." else "So you can hold the button to record a video of yourself.",
        onContinue = { val names = asking.toTypedArray(); asking = emptyList(); permission.launch(names) }, onLater = { asking = emptyList() })

    val scale by animateFloatAsState(if (shown) 1.12f else if (pressed) .9f else 1f, spring(dampingRatio = .45f, stiffness = 650f), label = "camfab")
    val fill by animateColorAsState(if (shown) Look.danger else if (night) Look.lime1 else Look.ink, label = "camfill")
    Box(modifier.size(58.dp), contentAlignment = Alignment.Center) {
        if (shown) {
            // Everything else steps back while you film.
            Box(Modifier.matchParentSize().drawBehind {
                drawRect(Color(0xFF0F1112).copy(alpha = .72f * grow.value), Offset(-6000f, -6000f), Size(12000f, 12000f))
            })
            RecordBubble(rig, grow.value) { view = it }
        }
        CameraDisc(fill, if (shown) androidx.compose.ui.graphics.SolidColor(Color.White) else Look.limeBrush, Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            .semantics {
                role = Role.Button
                contentDescription = if (status) "Camera for my status" else "Camera"
                onClick("Open camera") { if (enabled) openCamera(); enabled }
            }
            .tapOrHold(enabled, press = { pressed = it; if (it) rig.warm() }, tap = {
                when {
                    shown -> Unit
                    model.callOnScreen.value -> context.say("Finish your call first.")
                    missing(Manifest.permission.CAMERA).isEmpty() -> openCamera()
                    else -> { thenOpen = true; asking = missing(Manifest.permission.CAMERA) }
                }
            }, hold = {
                val need = missing(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                when {
                    shown -> Unit
                    model.callOnScreen.value -> context.say("Finish your call first.")
                    need.isNotEmpty() -> { thenOpen = false; asking = need }
                    else -> {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        forStatus = status
                        holding = true
                        shown = true
                        scope.launch { grow.snapTo(0f); grow.animateTo(1f, spring(dampingRatio = .72f, stiffness = 380f)) }
                    }
                }
            }, lift = ::lift, away = {
                if (holding) {
                    holding = false
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    rig.cancel()
                    close()
                }
            })) {
            if (shown) Box(Modifier.size(20.dp).background(Color.White, RoundedCornerShape(6.dp)))
            else Glyph(R.drawable.ic_camera, null, 24, if (night) Look.ink else Color.White)
        }
    }
}

/** The button's face: a dark disc inside a thin ring, with a clear gap between them. */
@Composable
internal fun CameraDisc(fill: Color, ring: androidx.compose.ui.graphics.Brush, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.requiredSize(66.dp).shadow(16.dp, CircleShape, clip = false, spotColor = Look.ink.copy(alpha = .45f))
        .background(ring, CircleShape).padding(2.5.dp).background(if (night) Night.canvas else Color.White, CircleShape).padding(2.5.dp).background(fill, CircleShape),
        contentAlignment = Alignment.Center, content = content)

/** The live selfie: a circle that grows out of the button and stays behind it, with a lime ring counting the minute. */
@Composable
private fun BoxScope.RecordBubble(rig: CameraRig, grow: Float, attach: (PreviewView) -> Unit) {
    val size = minOf(296, (LocalConfiguration.current.screenHeightDp * .55f).toInt()).dp
    // Centred above the button, its lower edge tucked behind it.
    Box(Modifier.requiredSize(size).offset(y = -(size / 2 - 6.dp)).graphicsLayer {
        scaleX = grow; scaleY = grow; alpha = grow.coerceIn(0f, 1f); transformOrigin = TransformOrigin(.5f, .98f)
    }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().padding(9.dp).clip(CircleShape).background(viewerField), contentAlignment = Alignment.Center) {
            AndroidView({ context -> previewView(context).also(attach) }, Modifier.fillMaxSize())
            if (!rig.recording) CircularProgressIndicator(Modifier.size(30.dp), color = Look.lime1, strokeWidth = 3.dp)
        }
        Canvas(Modifier.fillMaxSize().padding(3.dp)) {
            val line = Stroke(5.dp.toPx(), cap = StrokeCap.Round)
            drawCircle(Color.White.copy(alpha = .22f), style = line)
            drawArc(Look.lime1, -90f, 360f * (rig.millis.toFloat() / MAX_CLIP_MS).coerceIn(0f, 1f), false, style = line)
        }
    }
    if (grow > .6f) {
        ClipPill(rig, Modifier.requiredWidth(120.dp).offset(y = -(size + 18.dp)))
        Row(Modifier.requiredWidth(130.dp).offset(x = (-108).dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
            Glyph(R.drawable.ic_arrowleft, size = 14, color = Color.White.copy(alpha = .8f))
            Text("Slide to cancel", color = Color.White.copy(alpha = .8f), style = webType.labelLarge.webLine(), maxLines = 1)
        }
    }
}

@Composable
private fun ClipPill(rig: CameraRig, modifier: Modifier = Modifier) = Box(modifier, contentAlignment = Alignment.Center) {
    Row(Modifier.clip(CircleShape).background(Color(0xB3000000)).padding(horizontal = 14.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(8.dp).background(if (rig.recording) Look.danger else Color.White.copy(alpha = .4f), CircleShape))
        Text(clipClock(rig.millis), color = Color.White, style = webType.labelLarge.webLine())
    }
}

/** The capture screen: tap the shutter for a photo, hold it for a video, or pick one from the gallery. */
@Composable
internal fun CameraPage(model: BlissModel, title: String = "", use: ((Shot) -> Unit)? = null, close: () -> Unit) {
    val (top, bottom) = systemBarSpace()
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        FullScreenWindow(darkIcons = false)
        val context = LocalContext.current
        val owner = LocalLifecycleOwner.current
        val haptics = LocalHapticFeedback.current
        val rig = remember { CameraRig(context) }
        var view by remember { mutableStateOf<PreviewView?>(null) }
        var front by rememberSaveable { mutableStateOf(false) }
        var flash by rememberSaveable { mutableStateOf(false) }
        var taking by remember { mutableStateOf(false) }
        var problem by remember { mutableStateOf(false) }
        var pressed by remember { mutableStateOf(false) }
        // Recording is asked for but may still be starting: letting go then must still stop it.
        var filming by remember { mutableStateOf(false) }
        val shot by model.captured.collectAsStateWithLifecycle()
        val calling by model.callOnScreen.collectAsStateWithLifecycle()
        fun hand(result: Shot) {
            // Opened for one place (a chat, My status) it goes straight there; otherwise you pick a chat next.
            if (use != null) { use(result); close() } else model.captured.value = result
        }
        fun done(result: Shot?) {
            taking = false
            filming = false
            if (result != null) hand(result)
        }
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            if (uri != null) hand(Shot(null, uri, context.contentResolver.getType(uri)?.startsWith("video/") == true))
        }
        val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            context.say(if (it) "Ready. Hold the button to record." else "Allow the microphone for Bliss in Android settings.")
        }
        // The camera is off while you choose who gets it, and back on if you return to take another.
        val finder = view
        LaunchedEffect(finder, front, shot == null, calling) {
            val target = finder ?: return@LaunchedEffect
            if (shot != null || calling) { rig.release(); return@LaunchedEffect }
            problem = !rig.bind(owner, target, front, square = false)
            rig.flash(flash)
        }
        DisposableEffect(owner) {
            val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) rig.stop() }
            owner.lifecycle.addObserver(watch)
            onDispose { owner.lifecycle.removeObserver(watch); rig.release() }
        }
        val blink = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        Column(Modifier.fillMaxSize().background(viewerInk).padding(top = top, bottom = bottom)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundTool(R.drawable.ic_x, "Close camera", click = close)
                Text(title, Modifier.weight(1f).padding(start = 12.dp), color = Color.White, style = webType.titleMedium.webLine(),
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (rig.hasFlash) Tool(R.drawable.ic_zap, if (flash) "Turn flash off" else "Turn flash on", !filming, 20, 44,
                    if (flash) Look.limeInk else Color.White, Modifier.clip(CircleShape).background(if (flash) Look.lime1 else Color.White.copy(alpha = .1f))) {
                    flash = !flash
                    rig.flash(flash)
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).clip(RoundedCornerShape(28.dp)).background(viewerField),
                contentAlignment = Alignment.Center) {
                AndroidView({ previewView(it).also { created -> view = created } }, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures(onDoubleTap = { if (!filming) front = !front }) { at -> view?.let { rig.focus(it, at.x, at.y) } } }
                    .pointerInput(Unit) { detectTransformGestures { _, _, by, _ -> if (by != 1f) rig.zoom(by) } })
                if (problem) Text("Could not open the camera. Another app may be using it.", Modifier.padding(32.dp), color = Color.White,
                    style = webType.bodyLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                else if (!rig.ready && shot == null) CircularProgressIndicator(Modifier.size(32.dp), color = Look.lime1, strokeWidth = 3.dp)
                if (filming) ClipPill(rig, Modifier.align(Alignment.TopCenter).padding(top = 16.dp))
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = blink.value }.background(Color.White))
            }
            Text(when { filming -> "Slide left to cancel"; rig.ready && !rig.canRecord -> "Tap for a photo"; else -> "Tap for a photo, hold for a video" },
                Modifier.fillMaxWidth().padding(top = 14.dp), color = Color.White.copy(alpha = .7f), style = webType.bodySmall,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Row(Modifier.fillMaxWidth().padding(horizontal = 36.dp, vertical = 16.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                CameraSide(R.drawable.ic_image, "Choose from gallery", !filming && !taking) {
                    pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }
                val able = rig.ready && shot == null
                val inner by animateDpAsState(if (filming) 34.dp else if (pressed) 60.dp else 66.dp, label = "shutter")
                val round by animateDpAsState(if (filming) 10.dp else 33.dp, label = "shutterround")
                val tint by animateColorAsState(if (filming) Look.danger else Look.lime1, label = "shuttertint")
                Box(Modifier.size(84.dp).border(4.dp, Color.White.copy(alpha = if (able) 1f else .4f), CircleShape)
                    .semantics {
                        role = Role.Button
                        contentDescription = "Take photo"
                        onClick("Take photo") { if (able && !taking) { taking = true; rig.photo(front, ::done) }; able }
                    }
                    .tapOrHold(able, press = { pressed = it }, tap = {
                        if (!taking && !filming) {
                            taking = true
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            scope.launch { blink.snapTo(.85f); blink.animateTo(0f, tween(260)) }
                            rig.photo(front) { if (it == null) context.say("Could not take the photo. Try again."); done(it) }
                        }
                    }, hold = {
                        if (!taking && rig.canRecord) {
                            if (!context.has(Manifest.permission.RECORD_AUDIO)) microphone.launch(Manifest.permission.RECORD_AUDIO)
                            else {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                filming = rig.record { clip -> if (clip == null) rig.trouble?.let(context::say); done(clip) }
                            }
                        }
                    }, lift = { rig.stop() }, away = { if (filming) { haptics.performHapticFeedback(HapticFeedbackType.LongPress); rig.cancel() } }),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(inner).background(tint.copy(alpha = if (able) 1f else .4f), RoundedCornerShape(round)), contentAlignment = Alignment.Center) {
                        if (taking) CircularProgressIndicator(Modifier.size(24.dp), color = Look.limeInk, strokeWidth = 2.5.dp)
                    }
                }
                CameraSide(R.drawable.ic_switchcamera, "Flip camera", !filming && !taking) { front = !front }
            }
        }
    }
}

/** Attach › Camera in a chat: the same camera, and what you take goes into this chat's preview. */
@Composable
internal fun rememberCameraAction(chat: Chat, model: BlissModel): () -> Unit {
    val context = LocalContext.current
    var open by rememberSaveable(chat.id) { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) open = true else context.say("Allow the camera for Bliss in Android settings.")
    }
    if (asking) PermissionPrimer(R.drawable.ic_camera, "Allow camera", "So you can take photos and videos in Bliss.",
        onContinue = { asking = false; permission.launch(Manifest.permission.CAMERA) }, onLater = { asking = false })
    if (open) CameraPage(model, "To " + chat.name, { shot -> model.stageShot(chat, shot, direct = true) { context.say(it) } }) { open = false }
    return {
        when {
            model.callOnScreen.value -> context.say("Finish your call first.")
            context.has(Manifest.permission.CAMERA) -> open = true
            else -> asking = true
        }
    }
}

@Composable
private fun CameraSide(icon: Int, label: String, enabled: Boolean, click: () -> Unit) = Tool(icon, label, enabled, 22, 52,
    Color.White.copy(alpha = if (enabled) 1f else .35f), Modifier.clip(CircleShape).background(Color.White.copy(alpha = .1f)), click)

/** After capturing: who gets it. Picking a chat opens it with the photo or video ready, to add a caption and send. */
@Composable
internal fun SendTo(shot: Shot, s: Screen, model: BlissModel, picked: () -> Unit = {}, status: () -> Unit = {}, back: () -> Unit) {
    val context = LocalContext.current
    val drafts by model.draftState.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var leaving by remember { mutableStateOf(false) }
    var going by remember(shot) { mutableStateOf(false) }
    fun leave() { if (!going) { if (shot.video && shot.file != null) leaving = true else back() } }
    val thumb by produceState<android.graphics.Bitmap?>(null, shot) {
        value = withContext(Dispatchers.IO) { runCatching { shotThumb(context, shot) }.getOrNull() }
    }
    FullPage("Send to", ::leave) {
        SettingsCard {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(72.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                    thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                    if (shot.video) Box(Modifier.size(30.dp).background(Color.Black.copy(alpha = .55f), CircleShape), contentAlignment = Alignment.Center) {
                        Glyph(R.drawable.ic_play, size = 14, color = Color.White)
                    }
                }
                RowText(if (shot.video) "Video" + (if (shot.seconds > 0) " · " + clipClock(shot.seconds * 1000L) else "") else "Photo",
                    "Pick where it goes, then add a caption.", Modifier.weight(1f).padding(horizontal = 14.dp))
                if (going) CircularProgressIndicator(Modifier.padding(10.dp).size(24.dp), color = Look.lime2, strokeWidth = 2.5.dp)
                else Tool(R.drawable.ic_trash2, "Discard", size = 18, box = 44, click = ::leave)
            }
        }
        WebInput(query, "Search chats", Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), icon = R.drawable.ic_search) { query = it }
        val chats = s.chats.map { it.namedFor(s.account) }.filter { !it.blocked && !it.official && it.name.contains(query.trim(), true) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (query.isBlank()) item(key = "status") {
                Row(Modifier.fillMaxWidth().clickable(enabled = !going, onClick = status).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).background(selectedBg, CircleShape), contentAlignment = Alignment.Center) {
                        Glyph(R.drawable.ic_circledashed, size = 22, color = selectedInk)
                    }
                    RowText("My status", "Share for 24 hours", Modifier.weight(1f).padding(horizontal = 14.dp))
                }
            }
            if (chats.isEmpty()) item { EmptyState(R.drawable.ic_searchx, if (query.isBlank()) "No chats yet" else "No chats match “${query.trim()}”") }
            items(chats, key = { it.id }) { chat ->
                val occupied = drafts[chat.id]?.let { it.file != null || it.card != null } == true
                PersonRow(model, chat.name, chat.avatar, if (occupied) "Has an unsent attachment" else if (chat.self) "Your own notes" else "",
                    !going && !occupied, line = false) {
                    going = true
                    picked()
                    model.stageShot(s.chats.first { it.id == chat.id }, shot) { problem -> going = false; context.say(problem) }
                }
            }
        }
    }
    if (leaving) AlertDialog(onDismissRequest = { leaving = false }, title = { Text("Discard this video?") }, text = { Text("It hasn't been sent or saved.") },
        confirmButton = { TextButton({ leaving = false; back() }) { Text("Discard", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ leaving = false }) { Text("Keep") } })
}

private fun shotThumb(context: Context, shot: Shot): android.graphics.Bitmap? {
    if (!shot.video) return shot.file?.let { scaledPhoto(it.readBytes(), 256) }
        ?: context.contentResolver.openInputStream(checkNotNull(shot.uri))?.use { scaledPhoto(readDocument(it, null), 256) }
    val frames = android.media.MediaMetadataRetriever()
    return try {
        if (shot.file != null) frames.setDataSource(shot.file.path) else frames.setDataSource(context, shot.uri)
        if (android.os.Build.VERSION.SDK_INT >= 27) frames.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 256, 256)
        else frames.getFrameAtTime(0)
    } finally { frames.release() }
}

/** The first picture of a video held in memory. */
internal fun clipFrame(bytes: ByteArray, size: Int): android.graphics.Bitmap? {
    if (android.os.Build.VERSION.SDK_INT < 27) return null
    val frames = android.media.MediaMetadataRetriever()
    return try {
        frames.setDataSource(MemorySource(bytes))
        frames.getScaledFrameAtTime(0, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size, size)
    } finally { frames.release() }
}
