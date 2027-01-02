package app.bliss.mobile

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun openNote(context: Context): PendingIntent = PendingIntent.getActivity(context, 0,
    Intent(context, NoteActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK), PendingIntent.FLAG_IMMUTABLE)

/** A line to yourself over the home screen. It only writes: it shows nothing of Bliss, so it asks for no app lock. */
class NoteActivity : ComponentActivity() {
    /** The chat with yourself, as the sending job finds it, and whose it is. */
    private fun place(): Pair<String, String>? = runCatching {
        val session = backgroundSession(applicationContext)?.first?.sessionTag() ?: return null
        val offline = OfflineCache(applicationContext, slotSpace(AccountStore(applicationContext).active))
        try { offline.get(session, "home", LocalHome::class.java)?.chats?.find { it.self }?.let { messageTag(session, it.id) to session } } finally { offline.close() }
    }.getOrNull()

    private var sending = false
    private fun send(text: String) {
        if (sending) return
        if (!validEdit(text)) { say("That is too long for one message."); return }
        sending = true
        lifecycleScope.launch {
            val sent = withContext(Dispatchers.IO) { place()?.let { (tag, session) -> BackgroundJob.reply(applicationContext, tag, session, text) } }
            when (sent) {
                null -> { sending = false; say("Open Bliss once first, then try again.") }
                false -> { sending = false; say("Couldn't send it. Try again.") }
                else -> { say("On its way to your notes"); finish() }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val look = WidgetContent.sample(this)
        Look.style = look.style
        Look.paint = look.paint
        setContent { BlissTheme(blissColors(look.dark)) { NoteBox(::finish, ::send) } }
    }
}

@Composable
internal fun NoteBox(close: () -> Unit, send: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = close).safeDrawingPadding().imePadding(), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.padding(12.dp).widthIn(max = 560.dp).fillMaxWidth().background(MaterialTheme.colorScheme.background, RoundedCornerShape(30.dp))
            .clickable(remember { MutableInteractionSource() }, null) {}.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Note to self", Modifier.weight(1f).padding(start = 8.dp), style = webType.titleMedium.webLine(), color = MaterialTheme.colorScheme.onSurface)
                Tool(R.drawable.ic_x, "Close", size = 18, box = 40, click = close)
            }
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).heightIn(min = 52.dp).island(RoundedCornerShape(26.dp)).padding(horizontal = 18.dp, vertical = 14.dp), contentAlignment = Alignment.CenterStart) {
                    if (text.isEmpty()) Text("Write something down", style = webType.bodyLarge, color = subtle)
                    BasicTextField(text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus), textStyle = webType.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.onSurface), maxLines = 6,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                }
                LimeSend("Send to your notes", text.isNotBlank()) { send(text.trim()) }
            }
        }
    }
}
