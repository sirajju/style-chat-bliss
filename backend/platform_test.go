package main

import (
	"context"
	"strings"
	"testing"
)

func TestOwnerApprovalBanAndMaintenance(t *testing.T) {
	s := fixture(t)
	ctx := context.Background()
	// The earliest account owns the platform.
	if owner, m := s.platformState(ctx); owner != "a" || m != nil {
		t.Fatalf("owner %q maintenance %v", owner, m)
	}
	request(t, s, "GET", "/platform/requests", "b", "", 403)
	// A later registration waits for approval and cannot use its session.
	if _, err := s.db.Exec("INSERT INTO users VALUES('d','Dee','d@example.test',X'00');INSERT INTO sessions VALUES(?,'d',unixepoch()+3600)", digest("d")); err != nil {
		t.Fatal(err)
	}
	if pending, err := s.admitRegistration(ctx, "d", "Dee", "d@example.test"); err != nil || !pending {
		t.Fatalf("pending %v %v", pending, err)
	}
	if w := request(t, s, "GET", "/chats", "d", "", 403); !strings.Contains(w.Body.String(), "ACCOUNT_PENDING") {
		t.Fatal(w.Body.String())
	}
	if w := request(t, s, "GET", "/platform/requests", "a", "", 200); !strings.Contains(w.Body.String(), "d@example.test") {
		t.Fatal(w.Body.String())
	}
	// The owner's Bliss chat carries the request and is read-only.
	chat, err := s.systemChat(ctx, "a")
	if err != nil || !strings.HasPrefix(chat, "bliss-") {
		t.Fatal(chat, err)
	}
	if w := request(t, s, "GET", "/chats/"+chat+"/messages", "a", "", 200); !strings.Contains(w.Body.String(), "approval:d") {
		t.Fatal(w.Body.String())
	}
	request(t, s, "POST", "/chats/"+chat+"/messages", "a", `{"text":"hi"}`, 403)
	if w := request(t, s, "GET", "/chats", "a", "", 200); !strings.Contains(w.Body.String(), `"official":true`) {
		t.Fatal(w.Body.String())
	}
	// Nobody can open a chat with a pending account.
	request(t, s, "POST", "/chats", "b", `{"email":"d@example.test"}`, 404)
	request(t, s, "POST", "/platform/requests/d", "b", `{"approve":true}`, 403)
	request(t, s, "POST", "/platform/requests/d", "a", `{"approve":true}`, 200)
	request(t, s, "POST", "/platform/requests/d", "a", `{"approve":true}`, 404)
	request(t, s, "GET", "/chats", "d", "", 200)
	if w := request(t, s, "GET", "/chats/"+chat+"/messages", "a", "", 200); !strings.Contains(w.Body.String(), "approval-done:d") || !strings.Contains(w.Body.String(), "Approved") {
		t.Fatal(w.Body.String())
	}
	// Declining removes the account.
	if _, err := s.db.Exec("INSERT INTO users VALUES('e','Eve','e@example.test',X'00')"); err != nil {
		t.Fatal(err)
	}
	if _, err := s.admitRegistration(ctx, "e", "Eve", "e@example.test"); err != nil {
		t.Fatal(err)
	}
	request(t, s, "POST", "/platform/requests/e", "a", `{"approve":false}`, 200)
	var n int
	if s.db.QueryRow("SELECT COUNT(*) FROM users WHERE id='e'").Scan(&n); n != 0 {
		t.Fatal("declined account kept")
	}
	// Bans: the reason reaches the person; the owner is protected.
	if err := s.setBan(ctx, "a", "no", true); err != errProtectedAccount {
		t.Fatal(err)
	}
	if err := s.setBan(ctx, "b", "Spam", true); err != nil {
		t.Fatal(err)
	}
	if _, err := s.db.Exec("INSERT INTO sessions VALUES(?,'b',unixepoch()+3600)", digest("b2")); err != nil {
		t.Fatal(err)
	}
	if w := request(t, s, "GET", "/chats", "b2", "", 403); !strings.Contains(w.Body.String(), "ACCOUNT_BANNED") || !strings.Contains(w.Body.String(), "Spam") {
		t.Fatal(w.Body.String())
	}
	request(t, s, "GET", "/chats", "b", "", 401) // the old session was removed
	if err := s.setBan(ctx, "b", "", false); err != nil {
		t.Fatal(err)
	}
	request(t, s, "GET", "/chats", "b2", "", 200)
	// Maintenance stops everyone but the owner and is public on /platform.
	if err := s.setMaintenance(ctx, true, "Back soon", 0); err != nil {
		t.Fatal(err)
	}
	if w := request(t, s, "GET", "/chats", "c", "", 503); !strings.Contains(w.Body.String(), "Back soon") {
		t.Fatal(w.Body.String())
	}
	request(t, s, "GET", "/chats", "a", "", 200)
	if w := request(t, s, "GET", "/platform", "", "", 200); !strings.Contains(w.Body.String(), "Back soon") {
		t.Fatal(w.Body.String())
	}
	if err := s.setMaintenance(ctx, false, "", 0); err != nil {
		t.Fatal(err)
	}
	request(t, s, "GET", "/chats", "c", "", 200)
}
