package app.bliss.mobile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** Why the app can't be used right now: the account is "pending" or "banned", or the server is in "maintenance". */
internal data class Gate(val kind: String, val message: String, val until: Long)

internal object PlatformGate {
    val state = MutableStateFlow<Gate?>(null)

    fun from(status: Int, code: String, body: JSONObject?): Gate? = when {
        status == 403 && code == "ACCOUNT_PENDING" -> Gate("pending", "", 0)
        status == 403 && code == "ACCOUNT_BANNED" -> Gate("banned", body?.optString("reason").orEmpty().take(300), 0)
        status == 503 && code == "MAINTENANCE" -> Gate("maintenance", body?.optString("message").orEmpty().take(500), body?.optLong("until") ?: 0)
        else -> null
    }
}

internal fun gateTitle(kind: String) = when (kind) {
    "pending" -> "Waiting for approval"
    "banned" -> "This account is banned"
    else -> "Bliss is under maintenance"
}

internal fun gateBody(gate: Gate, now: Long = System.currentTimeMillis() / 1000): String = when (gate.kind) {
    "pending" -> "The owner of this Bliss server reviews new accounts. You can sign in as soon as yours is approved."
    "banned" -> if (gate.message.isBlank()) "The owner of this Bliss server has banned this account." else "Reason: " + gate.message
    else -> listOfNotNull(gate.message.ifBlank { "We’re working on the server. Your chats are safe." },
        if (gate.until > now) "Expected back in about " + maxOf(1, (gate.until - now + 59) / 60) + " min." else null).joinToString("\n")
}

/** One full page for a waiting or banned account, or a server in maintenance, instead of a string of errors. */
@Composable
internal fun GatePage(gate: Gate, signedIn: Boolean, retry: () -> Unit, leave: () -> Unit) {
    // Maintenance ends on its own: look again quietly.
    if (gate.kind == "maintenance") LaunchedEffect(gate) { while (true) { delay(20000); retry() } }
    val tint = when (gate.kind) { "banned" -> MaterialTheme.colorScheme.error; "pending" -> Color(0xfff59e0b); else -> Color(0xff00a884) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(88.dp).clip(CircleShape).background(tint.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
            Glyph(when (gate.kind) { "banned" -> R.drawable.ic_x; "pending" -> R.drawable.ic_clock; else -> R.drawable.ic_refreshcw }, size = 36, color = tint)
        }
        Text(gateTitle(gate.kind), Modifier.padding(top = 24.dp), style = webType.titleLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(gateBody(gate), Modifier.padding(top = 10.dp), style = webType.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp))
        if (gate.kind != "banned") Button(retry, colors = ButtonDefaults.buttonColors(containerColor = Color(0xff00a884))) {
            Text(if (gate.kind == "pending") "Check again" else "Try again")
        }
        if (gate.kind != "maintenance" || !signedIn) TextButton(leave) { Text(if (signedIn) "Sign out" else "Back to sign in") }
    }
}

/**
 * A message from Bliss in its read-only chat. The owner's account requests carry Approve and Decline;
 * the recovery tip carries Set up.
 */
@Composable
internal fun BlissNote(entry: Entry, kind: String, busy: Boolean, decide: (String, Boolean) -> Unit, setup: () -> Unit = {}) {
    val lines = entry.text.trim().lines()
    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), contentAlignment = Alignment.CenterStart) {
        Surface(shape = RoundedCornerShape(14.dp), color = webCard, border = BorderStroke(1.dp, edge)) {
            Column(Modifier.widthIn(max = 320.dp).padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(lines.firstOrNull().orEmpty(), style = webType.titleSmall, fontWeight = FontWeight.Bold)
                lines.drop(1).filter { it.isNotBlank() }.forEach {
                    Text(it, style = webType.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (kind.startsWith("approval:")) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val user = kind.removePrefix("approval:")
                    Button({ decide(user, true) }, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = Color(0xff00a884))) { Text("Approve") }
                    OutlinedButton({ decide(user, false) }, enabled = !busy) { Text("Decline", color = MaterialTheme.colorScheme.error) }
                }
                if (kind == "recovery-tip") Button(setup, Modifier.padding(top = 6.dp), enabled = !busy,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xff00a884))) { Text("Set up") }
            }
        }
    }
}
