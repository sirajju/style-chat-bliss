package app.bliss.messenger;

import android.Manifest;
import android.os.Build;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;
import com.google.firebase.FirebaseApp;
import com.google.firebase.messaging.FirebaseMessaging;

@CapacitorPlugin(name = "BlissNotifications", permissions = {
    @Permission(alias = "notifications", strings = { Manifest.permission.POST_NOTIFICATIONS })
})
public class BlissNotificationsPlugin extends Plugin {
    private boolean configured() { return !FirebaseApp.getApps(getContext()).isEmpty(); }

    @PluginMethod
    public void status(PluginCall call) {
        JSObject out = new JSObject();
        out.put("configured", configured());
        out.put("permitted", BlissNotifications.permitted(getContext()));
        out.put("binding", BlissNotifications.prefs(getContext()).getString("binding", ""));
        out.put("scope", BlissNotifications.prefs(getContext()).getString("scope", ""));
        call.resolve(out);
    }

    @PluginMethod
    public void prepare(PluginCall call) {
        if (!configured()) { call.reject("This APK has no Firebase configuration."); return; }
        if (Build.VERSION.SDK_INT >= 33 && !BlissNotifications.permitted(getContext())) {
            requestPermissionForAlias("notifications", call, "permissionResult");
            return;
        }
        getToken(call);
    }

    @PermissionCallback
    private void permissionResult(PluginCall call) { getToken(call); }

    private void getToken(PluginCall call) {
        if (!BlissNotifications.permitted(getContext())) { call.reject("Allow notifications in Android settings."); return; }
        FirebaseMessaging.getInstance().getToken().addOnCompleteListener(task -> {
            if (!task.isSuccessful() || task.getResult() == null) { call.reject("Could not register with the push provider."); return; }
            JSObject out = new JSObject();
            out.put("token", task.getResult());
            call.resolve(out);
        });
    }

    // Refresh never prompts, and only runs for an already active local binding.
    @PluginMethod
    public void refresh(PluginCall call) {
        String binding = call.getString("binding", "");
        if (!configured() || binding.isEmpty() ||
            !binding.equals(BlissNotifications.prefs(getContext()).getString("binding", ""))) {
            call.reject("Notifications are not enrolled."); return;
        }
        getToken(call);
    }

    @PluginMethod
    public void activate(PluginCall call) {
        String binding = call.getString("binding", "");
        String scope = call.getString("scope", "");
        if (!configured() || !binding.matches("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
                || scope.isEmpty() || scope.length() > 1024 || !BlissNotifications.activate(getContext(), binding, scope)) {
            call.reject("Could not activate Android notifications."); return;
        }
        call.resolve();
    }

    @PluginMethod
    public void clear(PluginCall call) {
        BlissNotifications.clear(getContext());
        call.resolve();
    }

    @PluginMethod
    public void test(PluginCall call) {
        String binding = BlissNotifications.prefs(getContext()).getString("binding", "");
        if (binding.isEmpty() || !BlissNotifications.permitted(getContext())) {
            call.reject("Android notifications are disabled."); return;
        }
        BlissNotifications.show(getContext(), binding, "message", System.currentTimeMillis()/1000 + 30, true);
        call.resolve();
    }
}
