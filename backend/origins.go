package main

import (
	"fmt"
	"net/http"
	"net/url"
	"os"
	"strings"
)

// extraOrigins parses BLISS_EXTRA_ORIGINS: a comma-separated list of exact
// origins (scheme://host[:port], no path) that may reach Bliss through a TLS
// reverse proxy such as `tailscale serve`, in addition to BLISS_ORIGIN.
// It returns the origins and the Host header each one implies.
func extraOrigins() (origins, hosts []string, err error) {
	for _, raw := range strings.Split(os.Getenv("BLISS_EXTRA_ORIGINS"), ",") {
		raw = strings.TrimSpace(raw)
		if raw == "" {
			continue
		}
		u, err := url.Parse(raw)
		if err != nil || (u.Scheme != "https" && u.Scheme != "http") || u.Host == "" || u.User != nil ||
			(u.Path != "" && u.Path != "/") || u.RawQuery != "" || u.Fragment != "" {
			return nil, nil, fmt.Errorf("BLISS_EXTRA_ORIGINS: %q is not an origin like https://host:port", raw)
		}
		origins = append(origins, u.Scheme+"://"+u.Host)
		hosts = append(hosts, u.Host)
	}
	return origins, hosts, nil
}

// allowedOrigin reports whether a request Origin header matches BLISS_ORIGIN
// or one of BLISS_EXTRA_ORIGINS exactly.
func allowedOrigin(origin string) bool {
	if origin == os.Getenv("BLISS_ORIGIN") {
		return true
	}
	extra, _, err := extraOrigins()
	if err != nil {
		return false
	}
	for _, o := range extra {
		if origin == o {
			return true
		}
	}
	return false
}

// parseAppOrigins parses BLISS_APP_ORIGINS: a comma-separated list of exact origins
// of bundled native clients, such as the Capacitor Android app's
// "https://localhost". Unlike BLISS_EXTRA_ORIGINS (browser origins that serve
// this web app through a proxy, so requests stay same-origin), an app origin
// is a different site from the API: its requests are cross-site and need
// credentialed CORS and cross-site session cookies. Empty by default: native
// clients are opt-in per server. The server refuses to start on an invalid
// entry; should the variable change afterwards, an invalid list allows none.
func parseAppOrigins() ([]string, error) {
	var out []string
	for _, raw := range strings.Split(os.Getenv("BLISS_APP_ORIGINS"), ",") {
		raw = strings.TrimSpace(raw)
		if raw == "" {
			continue
		}
		u, err := url.Parse(raw)
		if err != nil || (u.Scheme != "https" && u.Scheme != "http") || u.Host == "" || u.User != nil ||
			(u.Path != "" && u.Path != "/") || u.RawQuery != "" || u.Fragment != "" || u.Opaque != "" {
			return nil, fmt.Errorf("BLISS_APP_ORIGINS: %q is not an origin like https://localhost", raw)
		}
		out = append(out, u.Scheme+"://"+u.Host)
	}
	return out, nil
}

func appOrigins() []string {
	out, err := parseAppOrigins()
	if err != nil {
		return nil
	}
	return out
}

// appOrigin reports whether origin is exactly one of BLISS_APP_ORIGINS. The
// Origin header is set by the browser engine and cannot be chosen by page
// script, so a web page on another site can never claim an app origin.
func appOrigin(origin string) bool {
	if origin == "" || origin == "null" {
		return false
	}
	for _, o := range appOrigins() {
		if origin == o {
			return true
		}
	}
	return false
}

const (
	corsAllowMethods  = "GET, HEAD, POST, PUT, PATCH, DELETE"
	corsAllowHeaders  = "Content-Type, Range, X-Bliss-Caption, X-Bliss-Account"
	corsExposeHeaders = "Content-Range, Content-Length, Content-Encoding, Content-Disposition, Accept-Ranges, X-Gif-Width, X-Gif-Height"
)

// originPolicy wraps the API with the cross-origin rules. Browser requests
// keep the original CSRF defence: a state-changing request is refused when
// the browser marks it cross-site or its Origin is not one of this server's
// own web origins. Only an exactly listed native app origin is allowed
// cross-site; it gets credentialed CORS for that origin alone (never "*", never
// a reflected arbitrary origin), and its preflights are answered here.
func originPolicy(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("X-Content-Type-Options", "nosniff")
		origin := r.Header.Get("Origin")
		if origin != "" {
			w.Header().Add("Vary", "Origin")
		}
		app := appOrigin(origin)
		if app {
			h := w.Header()
			h.Set("Access-Control-Allow-Origin", origin)
			h.Set("Access-Control-Allow-Credentials", "true")
			h.Set("Access-Control-Expose-Headers", corsExposeHeaders)
		}
		if r.Method == http.MethodOptions && r.Header.Get("Access-Control-Request-Method") != "" {
			if !app {
				fail(w, 403, "ORIGIN_NOT_ALLOWED")
				return
			}
			h := w.Header()
			h.Add("Vary", "Access-Control-Request-Method")
			h.Add("Vary", "Access-Control-Request-Headers")
			h.Set("Access-Control-Allow-Methods", corsAllowMethods)
			h.Set("Access-Control-Allow-Headers", corsAllowHeaders)
			h.Set("Access-Control-Max-Age", "600")
			h.Set("Cache-Control", "no-store")
			w.WriteHeader(http.StatusNoContent)
			return
		}
		if r.Method != http.MethodGet && r.Method != http.MethodHead && !app {
			if r.Header.Get("Sec-Fetch-Site") == "cross-site" {
				fail(w, 403, "CROSS_SITE_REQUEST")
				return
			}
			if origin != "" && !allowedOrigin(origin) {
				fail(w, 403, "ORIGIN_NOT_ALLOWED")
				return
			}
		}
		next.ServeHTTP(w, r)
	})
}

// sessionSameSite picks the session cookie's SameSite mode. Browser sessions
// stay Strict. A session created by a listed native app origin must be sent on
// the app's cross-site API requests, so it is None (which browsers accept
// only together with Secure); it is only ever issued in response to a request
// that the browser engine itself attributed to that app origin.
func (s *server) sessionSameSite(r *http.Request) http.SameSite {
	if s.secure && appOrigin(r.Header.Get("Origin")) {
		return http.SameSiteNoneMode
	}
	return http.SameSiteStrictMode
}
