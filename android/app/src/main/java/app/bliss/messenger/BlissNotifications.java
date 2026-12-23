package app.bliss.messenger;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

/** Local consent and notification presentation. No auth tokens or plaintext chat data. */
final class BlissNotifications {
    static volatile boolean foreground = false;
    private static final String PREFS = "bliss_native_push_v1";
    private static final int MESSAGE_ID = 4101;
    private static final int CALL_ID = 4102;
    private BlissNotifications() {}

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    static boolean permitted(Context c) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return false;
        return NotificationManagerCompat.from(c).areNotificationsEnabled();
    }

    static synchronized void clear(Context c) {
        prefs(c).edit().clear().commit();
        cancelDisplayed(c);
    }

    static void cancelDisplayed(Context c) {
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.cancel(MESSAGE_ID);
            manager.cancel(CALL_ID);
        }
    }

    static synchronized boolean activate(Context c, String binding, String scope) {
        if (!permitted(c)) return false;
        cancelDisplayed(c);
        return prefs(c).edit().putString("binding", binding).putString("scope", scope).commit();
    }

    static synchronized void show(Context c, String binding, String kind, long expiresSeconds, boolean test) {
        if (!permitted(c) || (!test && foreground)) return;
        String active = prefs(c).getString("binding", "");
        if (active.isEmpty() || !active.equals(binding)) return;
        long remaining = expiresSeconds - System.currentTimeMillis() / 1000;
        if (remaining <= 0 || remaining > 600) return;
        boolean call = "call".equals(kind);
        if (!call && !"message".equals(kind)) return;
        NotificationManager manager = c.getSystemService(NotificationManager.class);
        if (manager == null) return;
        String channel = call ? "bliss_calls_v1" : "bliss_messages_v1";
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel settings = new NotificationChannel(channel,
                call ? "Incoming calls" : "Messages", call ? NotificationManager.IMPORTANCE_HIGH : NotificationManager.IMPORTANCE_DEFAULT);
            settings.setDescription(call ? "Private incoming call alerts" : "Private new-message alerts");
            settings.setLockscreenVisibility(Notification.VISIBILITY_PRIVATE);
            manager.createNotificationChannel(settings);
        }
        Intent open = new Intent(c, MainActivity.class);
        open.setAction(Intent.ACTION_MAIN);
        open.addCategory(Intent.CATEGORY_LAUNCHER);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notice = new NotificationCompat.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_bliss_notification)
            .setContentTitle("Bliss")
            .setContentText(test ? "Android notifications are enabled." : call ? "Incoming call" : "New message")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(!call)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(call ? NotificationCompat.CATEGORY_CALL : NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(call ? NotificationCompat.PRIORITY_HIGH : NotificationCompat.PRIORITY_DEFAULT)
            .setTimeoutAfter(remaining * 1000L)
            .build();
        try { manager.notify(call ? CALL_ID : MESSAGE_ID, notice); }
        catch (SecurityException ignored) { /* permission revoked while receiving */ }
    }
}
