package main

import (
	"testing"
	"time"
)

func TestSessionsRenewWhileUsedAndKeepTheirValue(t *testing.T) {
	s := fixture(t)
	setPassword(t, s, "a", "alpha-password-1")
	b := newSlotBrowser(t, s)
	res, _ := b.do("POST", "/auth/login", "", `{"email":"a@example.test","password":"alpha-password-1"}`, 200)
	var raw string
	for _, c := range res.Cookies() {
		if c.Name == "bliss_session" {
			raw = c.Value
			if c.MaxAge != int(sessionLifetime/time.Second) {
				t.Fatalf("sign-in cookie max age %d", c.MaxAge)
			}
		}
	}
	if raw == "" {
		t.Fatal("no session cookie")
	}

	// Fresh session: no renewal needed, no Set-Cookie.
	res, _ = b.do("GET", "/auth/get-session", "", "", 200)
	if len(res.Cookies()) != 0 {
		t.Fatalf("fresh session should not be renewed: %v", setCookieNames(res))
	}

	// Two days left: the next request moves it to a full lifetime, same value.
	soon := time.Now().Add(48 * time.Hour).Unix()
	if _, err := s.db.Exec("UPDATE sessions SET expires=? WHERE hash=?", soon, digest(raw)); err != nil {
		t.Fatal(err)
	}
	res, _ = b.do("GET", "/auth/get-session", "", "", 200)
	renewed := false
	for _, c := range res.Cookies() {
		if c.Name == "bliss_session" {
			renewed = true
			if c.Value != raw {
				t.Fatal("renewal must keep the cookie value (phones key their saved chats to it)")
			}
		}
	}
	if !renewed {
		t.Fatal("expected the session cookie to be renewed")
	}
	var expires int64
	if err := s.db.QueryRow("SELECT expires FROM sessions WHERE hash=?", digest(raw)).Scan(&expires); err != nil {
		t.Fatal(err)
	}
	if want := time.Now().Add(sessionLifetime - time.Hour).Unix(); expires < want {
		t.Fatalf("expiry not extended: %d < %d", expires, want)
	}

	// An expired session is not brought back.
	if _, err := s.db.Exec("UPDATE sessions SET expires=? WHERE hash=?", time.Now().Add(-time.Minute).Unix(), digest(raw)); err != nil {
		t.Fatal(err)
	}
	b.do("GET", "/auth/get-session", "", "", 401)
}
