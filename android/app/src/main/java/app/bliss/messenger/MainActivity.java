package app.bliss.messenger;

import android.os.Bundle;
import android.os.Build;
import android.content.res.Configuration;
import android.graphics.Color;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import androidx.core.graphics.Insets;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import android.content.Intent;
import android.net.Uri;
import androidx.activity.OnBackPressedCallback;
import android.webkit.CookieManager;
import android.webkit.WebView;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    private boolean backInFlight = false;
    private int backGeneration = 0;
    private Boolean n0ImeVisible;
    @Override
    public void onCreate(Bundle savedInstanceState) {
        if (BuildConfig.N0_BENCHMARK) registerPlugin(BlissN0BenchmarkPlugin.class);
        registerPlugin(BlissSystemUiPlugin.class);
        registerPlugin(BlissSecurityPlugin.class);
        registerPlugin(BlissBiometricPlugin.class);
        registerPlugin(BlissPasskeyPlugin.class);
        registerPlugin(BlissNotificationsPlugin.class);
        registerPlugin(BlissMediaPickerPlugin.class);
        registerPlugin(BlissFileSavePlugin.class);
        // Consume a share intent once, before the WebView starts. Do not replay on recreation.
        if (BlissShareInbox.isShare(getIntent())) {
            BlissShareInbox.capture(this, getIntent());
            setIntent(new Intent(this, MainActivity.class).setAction(Intent.ACTION_MAIN));
        }
        super.onCreate(savedInstanceState);
        configureWindowInsets();
        allowServerSessionCookie();
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                dispatchBlissBack();
            }
        });
    }

    /**
     * One owner for system and IME insets. Android 15 enforces edge-to-edge;
     * the WebView must actually shrink above the keyboard, not merely move
     * its content with a JS transform. Capacitor margin handling is disabled.
     */
    private void configureWindowInsets() {
        Window window = getWindow();
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        View content = findViewById(android.R.id.content);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowCompat.setDecorFitsSystemWindows(window, false);
            ViewCompat.setOnApplyWindowInsetsListener(content, (view, insets) -> {
                Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
                if (BuildConfig.N0_BENCHMARK) {
                    boolean visible = insets.isVisible(WindowInsetsCompat.Type.ime());
                    if (n0ImeVisible == null || n0ImeVisible != visible) {
                        n0ImeVisible = visible;
                        android.util.Log.i("BlissN0", "BLISS_N0_IME=" + (visible ? "shown" : "hidden"));
                    }
                }
                view.setPadding(Math.max(bars.left, ime.left), bars.top,
                    Math.max(bars.right, ime.right), Math.max(bars.bottom, ime.bottom));
                // The WebView is already inset, so do not apply these twice.
                return WindowInsetsCompat.CONSUMED;
            });
            ViewCompat.requestApplyInsets(content);
        } else {
            WindowCompat.setDecorFitsSystemWindows(window, true);
        }
        boolean dark = (getResources().getConfiguration().uiMode
            & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        applySystemBarColor(Color.parseColor(dark ? "#0c1318" : "#ffffff"));
    }

    void applySystemBarColor(int color) {
        Window window = getWindow();
        View content = findViewById(android.R.id.content);
        content.setBackgroundColor(color);
        window.setStatusBarColor(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? Color.TRANSPARENT : color);
        boolean darkIcons = ColorUtils.calculateLuminance(color) > 0.179;
        // Android 6–7 cannot draw dark navigation icons. Keep their light-mode
        // navigation bar dark enough for the system white icons to remain visible.
        int navigationColor = Build.VERSION.SDK_INT < Build.VERSION_CODES.O && darkIcons
            ? Color.parseColor("#0c1318") : color;
        window.setNavigationBarColor(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R ? Color.TRANSPARENT : navigationColor);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, content);
        controller.setAppearanceLightStatusBars(darkIcons);
        controller.setAppearanceLightNavigationBars(darkIcons);
    }

    @Override
    public void onNewIntent(Intent intent) {
        if (BlissShareInbox.isShare(intent)) {
            BlissShareInbox.capture(this, intent);
            Intent clean = new Intent(this, MainActivity.class).setAction(Intent.ACTION_MAIN);
            setIntent(clean);
            super.onNewIntent(clean);
            notifyShare();
        } else super.onNewIntent(intent);
    }

    private void notifyShare() {
        if (getBridge() == null || getBridge().getWebView() == null) return;
        WebView webView = getBridge().getWebView();
        Uri url = webView.getUrl() == null ? null : Uri.parse(webView.getUrl());
        if (url != null && "https".equals(url.getScheme()) && "localhost".equals(url.getHost())
                && (url.getPort() == -1 || url.getPort() == 443)) {
            webView.evaluateJavascript("window.dispatchEvent(new Event('bliss:android-share'))", null);
        }
    }

    /**
     * Android owns IME dismissal. When Back reaches the activity, ask the bundled
     * UI to unwind one layer. A cancelled event means the UI handled the press;
     * otherwise background the task instead of replaying auth/WebView history.
     */
    private void dispatchBlissBack() {
        if (backInFlight || isFinishing() || isDestroyed()) return;
        WebView webView = getBridge() == null ? null : getBridge().getWebView();
        Uri url = webView == null || webView.getUrl() == null ? null : Uri.parse(webView.getUrl());
        if (url == null || !"https".equals(url.getScheme()) || !"localhost".equals(url.getHost())
                || (url.getPort() != -1 && url.getPort() != 443)) {
            moveTaskToBack(true);
            return;
        }
        backInFlight = true;
        final int generation = ++backGeneration;
        // A renderer reload or stall must not disable Back for the rest of the session.
        webView.postDelayed(() -> {
            if (backGeneration == generation) {
                backGeneration++;
                backInFlight = false;
            }
        }, 1500);
        webView.evaluateJavascript(
            "window.dispatchEvent(new Event('bliss:android-back',{cancelable:true}))",
            result -> {
                if (backGeneration != generation) return;
                backGeneration++;
                backInFlight = false;
                if ("true".equals(result) && !isFinishing() && !isDestroyed() && hasWindowFocus()) {
                    moveTaskToBack(true);
                }
            }
        );
    }

    /**
     * The bundled app runs at https://localhost and its Bliss server is another
     * site, so the server's HttpOnly session cookie is a third-party cookie to
     * this WebView, which Android blocks by default. Accept it for this app's
     * own WebView only: it loads only bundled assets (no remote code, external
     * links leave the app), and the cookie jar is private to this app. The
     * server issues such cookies only to the origins listed in its
     * BLISS_APP_ORIGINS, with Secure, HttpOnly and SameSite=None.
     */
    private void allowServerSessionCookie() {
        if (getBridge() == null) return;
        WebView webView = getBridge().getWebView();
        if (webView == null) return;
        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        cookies.setAcceptThirdPartyCookies(webView, true);
    }

    @Override
    public void onResume() {
        super.onResume();
        BlissNotifications.foreground = true;
        BlissNotifications.cancelDisplayed(this);
        if (getBridge() != null && getBridge().getWebView() != null) {
            WebView webView = getBridge().getWebView();
            Uri current = webView.getUrl() == null ? null : Uri.parse(webView.getUrl());
            if (current != null && "https".equals(current.getScheme()) && "localhost".equals(current.getHost()) && (current.getPort() == -1 || current.getPort() == 443)) {
                webView.evaluateJavascript("window.dispatchEvent(new Event('bliss:android-resume'))", null);
            }
        }
    }

    /** Persist the session cookie so sign-in survives the app being killed. */
    @Override
    public void onPause() {
        BlissNotifications.foreground = false;
        backGeneration++;
        backInFlight = false;
        super.onPause();
        CookieManager.getInstance().flush();
    }
}
