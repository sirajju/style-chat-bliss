package main

import (
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"

	"golang.org/x/crypto/bcrypt"
)

// The Capacitor Android app runs at https://localhost and calls the API on
// another site. Before BLISS_APP_ORIGINS, every preflight from it was refused
// (403, no Access-Control-Allow-Origin) and every POST failed with
// CROSS_SITE_REQUEST, so the app could not log in at all.

const testApp = "https://localhost"

func appEnv(t *testing.T, apps string) {
	t.Helper()
	t.Setenv("BLISS_DB", filepath.Join(t.TempDir(), "bliss.db"))
	t.Setenv("BLISS_ORIGIN", "https://192.168.1.2:8090")
	t.Setenv("BLISS_EXTRA_ORIGINS", "https://box.tail.ts.net")
	t.Setenv("BLISS_APP_ORIGINS", apps)
}

func TestAppOriginsParse(t *testing.T) {
	appEnv(t, " https://localhost , https://app.example:8443/ ,")
	got, err := parseAppOrigins()
	if err != nil || strings.Join(got, " ") != "https://localhost https://app.example:8443" {
		t.Fatalf("parsed %v %v", got, err)
	}
	for origin, want := range map[string]bool{
		"https://localhost":          true,
		"https://app.example:8443":   true,
		"http://localhost":           false,
		"https://localhost:8443":     false,
		"https://app.example":        false,
		"https://localhost.evil.com": false,
		"null":                       false,
		"":                           false,
		"https://192.168.1.2:8090":   false, // a browser origin is not an app origin
	} {
		if appOrigin(origin) != want {
			t.Errorf("appOrigin(%q) != %v", origin, want)
		}
	}
	for _, bad := range []string{"*", "localhost", "https://h/path", "capacitor-electron://-", "https://u@h", "https://h?x=1", "https://h#f"} {
		t.Setenv("BLISS_APP_ORIGINS", bad)
		if _, err := parseAppOrigins(); err == nil {
			t.Errorf("accepted %q", bad)
		}
		if appOrigin("https://h") || appOrigin(testApp) {
			t.Errorf("invalid list %q allowed an origin", bad)
		}
	}
}

func preflight(t *testing.T, h http.Handler, origin string) *httptest.ResponseRecorder {
	t.Helper()
	r := httptest.NewRequest(http.MethodOptions, "/auth/login", nil)
	r.Header.Set("Origin", origin)
	r.Header.Set("Access-Control-Request-Method", "POST")
	r.Header.Set("Access-Control-Request-Headers", "content-type")
	r.Header.Set("Sec-Fetch-Site", "cross-site")
	r.Header.Set("Sec-Fetch-Mode", "cors")
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

func TestAppOriginPreflight(t *testing.T) {
	appEnv(t, testApp)
	h := fixture(t).routes()

	w := preflight(t, h, testApp)
	if w.Code != http.StatusNoContent ||
		w.Header().Get("Access-Control-Allow-Origin") != testApp ||
		w.Header().Get("Access-Control-Allow-Credentials") != "true" ||
		!strings.Contains(w.Header().Get("Access-Control-Allow-Methods"), "POST") ||
		!strings.Contains(w.Header().Get("Access-Control-Allow-Headers"), "Content-Type") ||
		!strings.Contains(strings.Join(w.Header().Values("Vary"), ","), "Origin") {
		t.Fatalf("app preflight: %d %v", w.Code, w.Header())
	}

	for _, origin := range []string{"https://evil.example", "http://localhost", "null", "https://localhost:1"} {
		w := preflight(t, h, origin)
		if w.Code != http.StatusForbidden || w.Header().Get("Access-Control-Allow-Origin") != "" ||
			w.Header().Get("Access-Control-Allow-Credentials") != "" {
			t.Errorf("%s preflight: %d %v", origin, w.Code, w.Header())
		}
	}

	t.Setenv("BLISS_APP_ORIGINS", "")
	if w := preflight(t, h, testApp); w.Code != http.StatusForbidden || w.Header().Get("Access-Control-Allow-Origin") != "" {
		t.Fatalf("unconfigured app preflight: %d %v", w.Code, w.Header())
	}
}

func TestAppOriginCSRFPolicy(t *testing.T) {
	appEnv(t, testApp)
	h := fixture(t).routes()
	cases := []struct {
		name, apps, origin, site string
		blocked                  string
		cors                     bool
	}{
		{"app cross-site", testApp, testApp, "cross-site", "", true},
		{"app not configured", "", testApp, "cross-site", "CROSS_SITE_REQUEST", false},
		{"other site", testApp, "https://evil.example", "cross-site", "CROSS_SITE_REQUEST", false},
		{"other site without fetch metadata", testApp, "https://evil.example", "", "ORIGIN_NOT_ALLOWED", false},
		{"opaque origin", testApp, "null", "cross-site", "CROSS_SITE_REQUEST", false},
		{"app scheme mismatch", testApp, "http://localhost", "cross-site", "CROSS_SITE_REQUEST", false},
		{"browser same-origin", testApp, "https://192.168.1.2:8090", "same-origin", "", false},
		{"browser via proxy", testApp, "https://box.tail.ts.net", "same-origin", "", false},
	}
	for _, c := range cases {
		t.Setenv("BLISS_APP_ORIGINS", c.apps)
		r := httptest.NewRequest(http.MethodPost, "/auth/login", strings.NewReader(`{"email":"nobody@example.test","password":"wrong-password"}`))
		r.Header.Set("Content-Type", "application/json")
		r.Header.Set("Origin", c.origin)
		if c.site != "" {
			r.Header.Set("Sec-Fetch-Site", c.site)
		}
		w := httptest.NewRecorder()
		h.ServeHTTP(w, r)
		if c.blocked != "" {
			if w.Code != http.StatusForbidden || !strings.Contains(w.Body.String(), c.blocked) {
				t.Errorf("%s: want 403 %s, got %d %s", c.name, c.blocked, w.Code, w.Body.String())
			}
		} else if w.Code != http.StatusUnauthorized || !strings.Contains(w.Body.String(), "INVALID_EMAIL_OR_PASSWORD") {
			t.Errorf("%s: request should reach login, got %d %s", c.name, w.Code, w.Body.String())
		}
		if got := w.Header().Get("Access-Control-Allow-Origin"); (got != "") != c.cors || (c.cors && got != c.origin) {
			t.Errorf("%s: Access-Control-Allow-Origin %q", c.name, got)
		}
	}

	// Reads from another site never become readable through CORS either.
	r := httptest.NewRequest(http.MethodGet, "/auth/get-session", nil)
	r.Header.Set("Origin", "https://evil.example")
	r.AddCookie(&http.Cookie{Name: "bliss_session", Value: "a"})
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	if w.Header().Get("Access-Control-Allow-Origin") != "" || w.Header().Get("Access-Control-Allow-Credentials") != "" {
		t.Fatalf("cross-site read exposed: %v", w.Header())
	}
}

func sessionCookie(t *testing.T, w *httptest.ResponseRecorder) *http.Cookie {
	t.Helper()
	for _, c := range w.Result().Cookies() {
		if c.Name == "bliss_session" {
			return c
		}
	}
	t.Fatalf("no session cookie: %d %s %v", w.Code, w.Body.String(), w.Header())
	return nil
}

func appCall(h http.Handler, method, path, origin, site, body string, cookie *http.Cookie) *httptest.ResponseRecorder {
	r := httptest.NewRequest(method, path, strings.NewReader(body))
	if body != "" {
		r.Header.Set("Content-Type", "application/json")
	}
	r.Header.Set("Origin", origin)
	r.Header.Set("Sec-Fetch-Site", site)
	if cookie != nil {
		r.AddCookie(&http.Cookie{Name: cookie.Name, Value: cookie.Value})
	}
	w := httptest.NewRecorder()
	h.ServeHTTP(w, r)
	return w
}

func TestAppSessionLifecycle(t *testing.T) {
	appEnv(t, testApp)
	s := fixture(t)
	s.secure = true
	hash, err := bcrypt.GenerateFromPassword([]byte("correct horse"), bcrypt.MinCost)
	if err != nil {
		t.Fatal(err)
	}
	if _, err := s.db.Exec("INSERT INTO users VALUES('d','Dee','d@example.test',?)", hash); err != nil {
		t.Fatal(err)
	}
	h := s.routes()
	login := `{"email":"d@example.test","password":"correct horse"}`

	// Browser sessions keep SameSite=Strict.
	w := appCall(h, "POST", "/auth/login", "https://192.168.1.2:8090", "same-origin", login, nil)
	if c := sessionCookie(t, w); w.Code != 200 || c.SameSite != http.SameSiteStrictMode || !c.Secure || !c.HttpOnly {
		t.Fatalf("browser cookie: %d %+v", w.Code, c)
	}

	// The app's session must survive cross-site requests: None, Secure, HttpOnly, persistent.
	w = appCall(h, "POST", "/auth/login", testApp, "cross-site", login, nil)
	app := sessionCookie(t, w)
	if w.Code != 200 || app.SameSite != http.SameSiteNoneMode || !app.Secure || !app.HttpOnly || app.MaxAge <= 0 ||
		w.Header().Get("Access-Control-Allow-Origin") != testApp {
		t.Fatalf("app cookie: %d %+v %v", w.Code, app, w.Header())
	}

	// Authenticated reads and writes from the app work and are readable by it.
	w = appCall(h, "GET", "/auth/get-session", testApp, "cross-site", "", app)
	if w.Code != 200 || !strings.Contains(w.Body.String(), `"id":"d"`) || w.Header().Get("Access-Control-Allow-Origin") != testApp {
		t.Fatalf("app session: %d %s", w.Code, w.Body.String())
	}
	if w = appCall(h, "PUT", "/privacy/read-receipts", testApp, "cross-site", `{"enabled":true}`, app); w.Code != 200 {
		t.Fatalf("app write: %d %s", w.Code, w.Body.String())
	}
	// The same cookie replayed by another site is still refused for writes.
	if w = appCall(h, "PUT", "/privacy/read-receipts", "https://evil.example", "cross-site", `{"enabled":false}`, app); w.Code != 403 {
		t.Fatalf("cross-site write with app cookie: %d %s", w.Code, w.Body.String())
	}

	// Logout invalidates the session server-side and clears the cookie with matching attributes.
	w = appCall(h, "POST", "/auth/logout", testApp, "cross-site", "", app)
	cleared := sessionCookie(t, w)
	if w.Code != 200 || cleared.MaxAge >= 0 || cleared.SameSite != http.SameSiteNoneMode || !cleared.Secure {
		t.Fatalf("logout: %d %+v", w.Code, cleared)
	}
	if w = appCall(h, "GET", "/auth/get-session", testApp, "cross-site", "", app); w.Code != 401 {
		t.Fatalf("session survived logout: %d %s", w.Code, w.Body.String())
	}

	// Without TLS cookies (local dev) a cross-site cookie is never issued.
	s.secure = false
	w = appCall(h, "POST", "/auth/login", testApp, "cross-site", login, nil)
	if c := sessionCookie(t, w); c.SameSite != http.SameSiteStrictMode {
		t.Fatalf("insecure server issued %+v", c)
	}
}
