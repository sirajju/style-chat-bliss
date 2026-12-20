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
    public void reportFocus(PluginCall call) {
        String state = call.getString("state", "");
        if (!BuildConfig.N0_BENCHMARK || !state.matches("gained|lost")) {
            call.reject("Invalid benchmark focus");
            return;
        }
        Log.i("BlissN0", "BLISS_N0_FOCUS=" + state);
        call.resolve();
    }

    @PluginMethod
    public void reportEdge(PluginCall call) {
        String edge = call.getString("edge");
        String pack = call.getString("pack", "");
        String theme = call.getString("theme", "");
        String accent = call.getString("accent", "");
        if (!BuildConfig.N0_BENCHMARK || !("top".equals(edge) || "bottom".equals(edge)) ||
            !pack.matches("twemoji|noto|system") || !theme.matches("light|dark") ||
            !accent.matches("emerald|blue|violet|rose|amber|slate")) {
            call.reject("Invalid benchmark edge");
            return;
        }
        Log.i("BlissN0", "BLISS_N0_SCROLL_EDGE=" + edge + " pack=" + pack + " theme=" + theme + " accent=" + accent);
        call.resolve();
    }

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
