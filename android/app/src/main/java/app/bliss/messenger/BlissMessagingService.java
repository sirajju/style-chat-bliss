package app.bliss.messenger;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;
import java.util.Map;

/** Data-only FCM messages. Ignore stale enrolments and never fetch or log private content. */
public class BlissMessagingService extends FirebaseMessagingService {
    @Override
    public void onMessageReceived(RemoteMessage message) {
        Map<String, String> data = message.getData();
        try {
            BlissNotifications.show(this, data.get("binding"), data.get("kind"),
                Long.parseLong(data.get("expires")), false);
        } catch (NumberFormatException ignored) { /* invalid or expired payload */ }
    }
    // Token rotation is reconciled against the authenticated server on next app resume.
}
