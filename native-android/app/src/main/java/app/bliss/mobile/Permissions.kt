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
internal fun PermissionPrimer(icon: Int, title: String, body: String, onContinue: () -> Unit, onLater: () -> Unit,
                               action: String = "Continue", hint: String? = "Tap \u201cAllow\u201d on the next screen.") {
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
                if (hint != null) Text(hint, Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(onContinue, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xff00a884))) { Text(action) }
        },
        dismissButton = { TextButton(onLater, Modifier.fillMaxWidth().padding(top = 4.dp)) { Text("Not now", color = Color(0xff00a884)) } })
}

/** Coming back after this long away counts as opening Bliss again. */
internal const val ASK_AGAIN_AFTER_MS = 10L * 60 * 1000

/**
 * Notifications are on by default, like WhatsApp: Bliss asks each time it opens while Android won't show them,
 * unless the person switched alerts off in Settings. "Not now" lasts until the next open.
 */
internal fun notificationsAskDue(context: android.content.Context): Boolean =
    !Alerts.allowed(context) && !context.getSharedPreferences("alerts-choice", 0).getBoolean("off", false)

/** Android's own prompt can still help: 13+ and the permission itself is missing (not just switched off in settings). */
internal fun notificationPromptPossible(context: android.content.Context): Boolean =
    android.os.Build.VERSION.SDK_INT >= 33 &&
        context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED

/** Whether a return to Bliss counts as opening it: first time on screen in this process, or away long enough. */
internal fun openedAgain(stoppedAt: Long, now: Long): Boolean = stoppedAt < 0 || (stoppedAt > 0 && now - stoppedAt >= ASK_AGAIN_AFTER_MS)

/** Android's own notification settings for Bliss: the only way back once its prompt won't show any more. */
internal fun openNotificationSettings(context: android.content.Context) {
    val intent = android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(intent) }.onFailure {
        runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.fromParts("package", context.packageName, null))) }
    }
}

/** Android 14+ lets people switch off full-screen call screens; without it a call only shows as a notification. */
internal fun fullScreenCallsAllowed(context: android.content.Context): Boolean =
    android.os.Build.VERSION.SDK_INT < 34 ||
        context.getSystemService(android.app.NotificationManager::class.java)?.canUseFullScreenIntent() != false

internal fun openFullScreenCallSettings(context: android.content.Context) {
    if (android.os.Build.VERSION.SDK_INT < 34) return
    runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
        android.net.Uri.fromParts("package", context.packageName, null))) }.onFailure { openNotificationSettings(context) }
}
