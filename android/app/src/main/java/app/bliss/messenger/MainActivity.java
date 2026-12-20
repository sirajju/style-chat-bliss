package app.bliss.messenger;

import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.WebView;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(BlissSecurityPlugin.class);
        super.onCreate(savedInstanceState);
        allowServerSessionCookie();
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

    /** Persist the session cookie so sign-in survives the app being killed. */
    @Override
    public void onPause() {
        super.onPause();
        CookieManager.getInstance().flush();
    }
}
