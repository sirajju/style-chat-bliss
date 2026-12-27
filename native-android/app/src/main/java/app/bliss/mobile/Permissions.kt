package app.bliss.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** WhatsApp's way: explain first in Bliss's own dialog, then show Android's permission prompt. */
@Composable
internal fun PermissionPrimer(icon: Int, title: String, body: String, onContinue: () -> Unit, onLater: () -> Unit) {
    AlertDialog(onDismissRequest = onLater, containerColor = webCard,
        icon = {
            Box(Modifier.size(64.dp).background(Color(0x2610b981), CircleShape), contentAlignment = Alignment.Center) {
                Glyph(icon, null, 30, Color(0xff00a884))
            }
        },
        title = { Text(title, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(body, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Tap \u201cAllow\u201d on the next screen.", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onContinue, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xff00a884))) { Text("Continue") }
        },
        dismissButton = { TextButton(onLater, Modifier.fillMaxWidth().padding(top = 4.dp)) { Text("Not now", color = Color(0xff00a884)) } })
}

private const val SNOOZE_MS = 3L * 24 * 60 * 60 * 1000

internal fun notificationsAskDue(context: android.content.Context): Boolean {
    if (android.os.Build.VERSION.SDK_INT < 33) return false
    if (context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return false
    return System.currentTimeMillis() >= context.getSharedPreferences("alerts-choice", 0).getLong("ask-after", 0)
}

internal fun snoozeNotificationsAsk(context: android.content.Context) {
    context.getSharedPreferences("alerts-choice", 0).edit().putLong("ask-after", System.currentTimeMillis() + SNOOZE_MS).apply()
}
