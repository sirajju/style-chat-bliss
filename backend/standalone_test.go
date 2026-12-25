//go:build standalone

package main

import (
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"
)

func TestStandaloneRoutes(t *testing.T) {
	t.Setenv("BLISS_ANDROID_ASSETLINKS_SHA256", "01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF")
	handler := standaloneHandler(fixture(t).routes(), localAddress)
	for _, tc := range []struct {
		path     string
		status   int
		contains string
	}{
		{"/chat", 200, "<html"},
		{"/api/health", 200, `"ok":true`},
		{"/api/chats", 401, "UNAUTHORIZED"},
		{"/.well-known/assetlinks.json", 200, "delegate_permission/common.get_login_creds"},
		{"/assets/missing.js", 404, ""},
		{"/download/bliss.apk", 404, ""},
		{"/api/missing", 404, ""},
	} {
		r := httptest.NewRequest(http.MethodGet, "http://"+localAddress+tc.path, nil)
		w := httptest.NewRecorder()
		handler.ServeHTTP(w, r)
		if w.Code != tc.status || !strings.Contains(w.Body.String(), tc.contains) {
			t.Errorf("%s: got %d %s", tc.path, w.Code, w.Body.String())
		}
	}
}

func TestStandaloneExtraHosts(t *testing.T) {
	handler := standaloneHandler(fixture(t).routes(), "192.168.1.2:8090", "box.tail.ts.net:8090")
	for host, status := range map[string]int{
		"192.168.1.2:8090":     200,
		"box.tail.ts.net:8090": 200,
		"box.tail.ts.net":      400,
		"evil.example":         400,
	} {
		r := httptest.NewRequest(http.MethodGet, "http://"+host+"/api/health", nil)
		w := httptest.NewRecorder()
		handler.ServeHTTP(w, r)
		if w.Code != status {
			t.Errorf("%s: got %d", host, w.Code)
		}
	}
}

func TestLANIdentity(t *testing.T) {
	for _, addr := range []string{"0.0.0.0", "127.0.0.1", "203.0.113.1"} {
		if _, err := privateAddress(addr); err == nil {
			t.Fatalf("accepted %s", addr)
		}
	}
	dir := t.TempDir()
	path, first, err := certificate(dir, "192.168.1.2")
	if err != nil {
		t.Fatal(err)
	}
	_, second, err := certificate(dir, "192.168.1.2")
	if err != nil || first == "" || first != second {
		t.Fatalf("certificate not reused: %v", err)
	}
	file, err := os.Stat(path)
	if err != nil || file.Mode().Perm() != 0600 {
		t.Fatalf("private certificate permissions: %v", err)
	}
}
