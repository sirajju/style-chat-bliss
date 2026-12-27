package main

import (
	"net/http/httptest"
	"testing"
)

func TestClientIP(t *testing.T) {
	for _, tc := range []struct{ remote, header, want string }{
		{"127.0.0.1:5000", "203.0.113.7", "203.0.113.7"},     // through the tunnel: the visitor
		{"127.0.0.1:5000", "", "127.0.0.1"},                  // local, no header
		{"127.0.0.1:5000", "not-an-ip", "127.0.0.1"},         // local, bad header
		{"[::1]:5000", "2001:db8::1", "2001:db8::/64"},       // IPv6 visitor: its /64
		{"198.51.100.9:4000", "203.0.113.7", "198.51.100.9"}, // another machine cannot pick its address
	} {
		r := httptest.NewRequest("GET", "/", nil)
		r.RemoteAddr = tc.remote
		if tc.header != "" {
			r.Header.Set("CF-Connecting-IP", tc.header)
		}
		if got := clientIP(r); got != tc.want {
			t.Errorf("%s with %q: got %s, want %s", tc.remote, tc.header, got, tc.want)
		}
	}
}

func TestPlainName(t *testing.T) {
	for name, want := range map[string]bool{"Sirajudheen Mk": true, "Ana María": true, "Ann\nApproved": false, "Bob\u202eevil": false, "x\u2028y": false} {
		if plainName(name) != want {
			t.Errorf("%q: want %v", name, want)
		}
	}
}
