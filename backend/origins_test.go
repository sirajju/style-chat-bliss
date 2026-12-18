package main

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestExtraOrigins(t *testing.T) {
	t.Setenv("BLISS_ORIGIN", "https://192.168.1.2:8090")
	t.Setenv("BLISS_EXTRA_ORIGINS", " https://box.tail.ts.net:8090 , https://chat.example/ ,")
	origins, hosts, err := extraOrigins()
	if err != nil || strings.Join(origins, " ") != "https://box.tail.ts.net:8090 https://chat.example" ||
		strings.Join(hosts, " ") != "box.tail.ts.net:8090 chat.example" {
		t.Fatalf("parsed %v %v %v", origins, hosts, err)
	}
	for origin, want := range map[string]bool{
		"https://192.168.1.2:8090":     true,
		"https://box.tail.ts.net:8090": true,
		"https://chat.example":         true,
		"https://box.tail.ts.net":      false,
		"http://box.tail.ts.net:8090":  false,
		"https://evil.example":         false,
	} {
		if allowedOrigin(origin) != want {
			t.Errorf("allowedOrigin(%q) != %v", origin, want)
		}
	}
	for _, bad := range []string{"box.tail.ts.net", "https://h/path", "ftp://h", "https://u@h", "https://h?x=1"} {
		t.Setenv("BLISS_EXTRA_ORIGINS", bad)
		if _, _, err := extraOrigins(); err == nil {
			t.Errorf("accepted %q", bad)
		}
		if allowedOrigin("https://h") {
			t.Errorf("invalid list %q allowed an origin", bad)
		}
	}
}

func TestExtraOriginRequest(t *testing.T) {
	t.Setenv("BLISS_ORIGIN", "https://192.168.1.2:8090")
	t.Setenv("BLISS_EXTRA_ORIGINS", "https://box.tail.ts.net:8090")
	handler := fixture(t).routes()
	for origin, forbidden := range map[string]bool{
		"https://box.tail.ts.net:8090": false,
		"https://192.168.1.2:8090":     false,
		"https://evil.example":         true,
	} {
		r := httptest.NewRequest(http.MethodPost, "/auth/login", strings.NewReader(`{}`))
		r.Header.Set("Origin", origin)
		r.Header.Set("Content-Type", "application/json")
		w := httptest.NewRecorder()
		handler.ServeHTTP(w, r)
		if got := strings.Contains(w.Body.String(), "ORIGIN_NOT_ALLOWED"); got != forbidden {
			t.Errorf("%s: %d %s", origin, w.Code, w.Body.String())
		}
	}
}
