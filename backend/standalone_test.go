//go:build standalone

package main

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestStandaloneRoutes(t *testing.T) {
	handler := standaloneHandler(fixture(t).routes())
	for _, tc := range []struct {
		path     string
		status   int
		contains string
	}{
		{"/chat", 200, "<html"},
		{"/api/health", 200, `"ok":true`},
		{"/api/chats", 401, "UNAUTHORIZED"},
		{"/assets/missing.js", 404, ""},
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
