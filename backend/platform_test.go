package main

import (
	"fmt"
	"crypto/sha256"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"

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

func TestAndroidDownload(t *testing.T) {
	dir := t.TempDir()
	t.Setenv("BLISS_DB", filepath.Join(dir, "bliss.db"))
	get := func() *httptest.ResponseRecorder {
		w := httptest.NewRecorder()
		serveAndroidApp(w, httptest.NewRequest(http.MethodGet, "/download/bliss.apk", nil))
		return w
	}
	if androidDownload() != nil || get().Code != 404 {
		t.Fatal("no app file: nothing is offered")
	}
	if err := os.WriteFile(filepath.Join(dir, "bliss.apk"), []byte("PK-app"), 0o600); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(dir, "bliss.apk.version"), []byte(" 1.0.1 45\n"), 0o600); err != nil {
		t.Fatal(err)
	}
	d := androidDownload()
	if d == nil || d["version"] != "1.0.1" || d["size"] != int64(6) || d["code"] != 45 ||
		d["sha256"] != fmt.Sprintf("%x", sha256.Sum256([]byte("PK-app"))) {
		t.Fatalf("download: %v", d)
	}
	w := get()
	if w.Code != 200 || w.Body.String() != "PK-app" || w.Header().Get("Content-Type") != "application/vnd.android.package-archive" ||
		w.Header().Get("Cache-Control") != "no-store" {
		t.Fatalf("serve: %d %v", w.Code, w.Header())
	}
	post := httptest.NewRecorder()
	serveAndroidApp(post, httptest.NewRequest(http.MethodPost, "/download/bliss.apk", nil))
	if post.Code != 405 {
		t.Fatalf("post: %d", post.Code)
	}
}

func TestBlissChatWriteAllowList(t *testing.T) {
	for _, tc := range []struct {
		method, rest string
		want         bool
	}{
		{"PUT", "abc/receipt", true},
		{"PUT", "abc/prefs", true},
		{"POST", "abc/search", true},
		{"POST", "abc/delete-messages", true},
		{"PUT", "abc/messages/m1/flags", true},
		{"POST", "abc/messages", false},
		{"POST", "abc/stickers", false},
		{"POST", "abc/gifs", false},
		{"POST", "abc/calls", false},
		{"PUT", "abc/disappearing", false},
		{"PUT", "abc/messages/m1/reaction", false},
		{"PUT", "abc/messages/m1/x/flags", false},
		{"DELETE", "abc/block", false},
		{"POST", "abc", false},
	} {
		if got := blissChatWrite(tc.method, tc.rest); got != tc.want {
			t.Errorf("%s %s: got %v", tc.method, tc.rest, got)
		}
	}
}

func TestBlissSystemAccountHasLogoPhoto(t *testing.T) {
	s := fixture(t)
	ctx := context.Background()
	if _, err := s.db.Exec("INSERT INTO users(id,name,email,password) VALUES('u1','A','a@example.com',X'00')"); err != nil {
		t.Fatal(err)
	}
	if _, err := s.systemChat(ctx, "u1"); err != nil {
		t.Fatal(err)
	}
	var version string
	var data []byte
	if err := s.db.QueryRow("SELECT version,data FROM profile_photos WHERE user_id=?", blissSystemID).Scan(&version, &data); err != nil {
		t.Fatal(err)
	}
	if version != blissAvatarVersion || len(data) == 0 {
		t.Fatalf("unexpected photo %q (%d bytes)", version, len(data))
	}
	if _, err := cleanPhoto(data); err != nil {
		t.Fatalf("logo must be a valid 256px profile photo: %v", err)
	}
	if err := s.ensureBlissPhoto(ctx); err != nil { // idempotent
		t.Fatal(err)
	}
}

func TestFirstAccountIsToldToSaveRecovery(t *testing.T) {
	s := fixture(t)
	ctx := context.Background()
	if _, err := s.db.Exec("INSERT INTO users(id,name,email,password) VALUES('first','A','a@example.com',X'00')"); err != nil {
		t.Fatal(err)
	}
	owner, _ := s.platformState(ctx) // the oldest account owns the server
	if pending, err := s.admitRegistration(ctx, owner, "A", "a@example.com"); err != nil || pending {
		t.Fatalf("first account must not wait: %v %v", pending, err)
	}
	var n int
	if err := s.db.QueryRow("SELECT COUNT(*) FROM messages WHERE sender_id=? AND system='recovery-tip'", blissSystemID).Scan(&n); err != nil || n != 1 {
		t.Fatalf("want one recovery tip, got %d (%v)", n, err)
	}
}
