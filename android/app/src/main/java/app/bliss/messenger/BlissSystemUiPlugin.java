package app.bliss.messenger;

import android.graphics.Color;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/** Cosmetic only: matches the native system bars to the resolved app theme. */
@CapacitorPlugin(name = "BlissSystemUi")
public class BlissSystemUiPlugin extends Plugin {
    @PluginMethod
    public void setColor(PluginCall call) {
        String value = call.getString("color");
        if (value == null || !value.matches("#[0-9a-fA-F]{6}")) {
            call.reject("Invalid system bar color.");
            return;
        }
        if (!(getActivity() instanceof MainActivity)) {
            call.reject("System bars unavailable.");
            return;
        }
        MainActivity activity = (MainActivity) getActivity();
        activity.runOnUiThread(() -> {
            activity.applySystemBarColor(Color.parseColor(value));
            call.resolve();
        });
    }
}
