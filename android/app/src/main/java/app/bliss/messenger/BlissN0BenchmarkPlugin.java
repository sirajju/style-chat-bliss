package app.bliss.messenger;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.webkit.WebView;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

/** Registered exclusively in the isolated benchmark APK. No production API. */
@CapacitorPlugin(name = "BlissN0Benchmark")
public class BlissN0BenchmarkPlugin extends Plugin {
    private boolean requested;
    private boolean reported;

    @PluginMethod
    public void reportReady(PluginCall call) {
        if (!BuildConfig.N0_BENCHMARK || Build.VERSION.SDK_INT < 23) {
            call.reject("Benchmark measurement unavailable");
            return;
        }
        getActivity().runOnUiThread(() -> {
            if (reported || requested) { call.reject("Already requested"); return; }
            requested = true;
            WebView web = getBridge().getWebView();
            Handler handler = new Handler(Looper.getMainLooper());
            Runnable timeout = () -> {
                if (!reported) { requested = false; call.reject("Visual state timeout"); }
            };
            handler.postDelayed(timeout, 3500);
            // Callback means DOM updates are ready for the next WebView draw.
            // Wait another frame, and never report for a detached/hidden activity.
            web.postVisualStateCallback(1L, new WebView.VisualStateCallback() {
                @Override public void onComplete(long id) {
                    web.postOnAnimation(() -> web.postOnAnimation(() -> {
                        if (!requested || reported) return;
                        handler.removeCallbacks(timeout);
                        if (!web.isAttachedToWindow() || !web.isShown() ||
                            web.getWindowVisibility() != View.VISIBLE ||
                            getActivity().isFinishing() || getActivity().isDestroyed()) {
                            requested = false;
                            call.reject("Benchmark activity not visible");
                            return;
                        }
                        reported = true;
                        getActivity().reportFullyDrawn();
                        Log.i("BlissN0", "BLISS_N0_OS_READY");
                        call.resolve();
                    }));
                }
            });
            web.invalidate();
        });
    }
}
