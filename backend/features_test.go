package main

import (
	"database/sql"
	"encoding/json"
	"fmt"
	"golang.org/x/crypto/bcrypt"
	"io"
	"net/http"
	"strings"
	"testing"
	"time"
)

func TestLegacyGroupMigration(t *testing.T) {
	db, err := sql.Open("sqlite3", ":memory:?_foreign_keys=on")
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	db.SetMaxOpenConns(1)
	_, err = db.Exec(`CREATE TABLE users(id TEXT PRIMARY KEY,name TEXT,email TEXT,password BLOB);
 CREATE TABLE chats(id TEXT PRIMARY KEY,a TEXT NOT NULL REFERENCES users(id),b TEXT NOT NULL REFERENCES users(id),UNIQUE(a,b),CHECK(a<b));
 INSERT INTO users VALUES('a','Ann','a',NULL),('b','Bob','b',NULL);
 INSERT INTO chats VALUES('ab','a','b');
 CREATE TABLE old_refs(chat TEXT REFERENCES chats(id));
 INSERT INTO old_refs VALUES('ab');`)
	if err != nil {
		t.Fatal(err)
	}
	for i := 0; i < 2; i++ {
		if err = schema(db); err != nil {
			t.Fatal(err)
		}
	}
	var n int
	if db.QueryRow("SELECT COUNT(*) FROM participants WHERE chat_id='ab'").Scan(&n) != nil || n != 2 {
		t.Fatal("conversation lost")
	}
	if _, err = db.Exec("DELETE FROM chats WHERE id='ab'"); err == nil {
		t.Fatal("foreign keys disabled")
	}
}
func TestGroupAccessAndLargeFiles(t *testing.T) {
	s := fixture(t)
	w := request(t, s, "POST", "/groups", "a", `{"name":"Tea","emails":["b@example.test"]}`, 200)
	var g struct{ ID string }
	if err := json.Unmarshal(w.Body.Bytes(), &g); err != nil {
		t.Fatal(err)
	}
	path := "/groups/" + g.ID
	chat := "/chats/" + g.ID
	request(t, s, "GET", path, "c", "", 404)
	request(t, s, "PATCH", path, "b", `{"action":"rename","name":"Coffee"}`, 403)
	request(t, s, "PATCH", path, "a", `{"action":"leave"}`, 409)
	request(t, s, "PATCH", path, "a", `{"action":"promote","target":"b"}`, 200)
	request(t, s, "PATCH", path, "b", `{"action":"add","emails":["c@example.test"]}`, 200)
	request(t, s, "PATCH", path, "a", `{"action":"demote","target":"b"}`, 200)
	request(t, s, "POST", chat+"/messages", "b", `{"text":"hello"}`, 201)
	if !strings.Contains(request(t, s, "GET", chat+"/messages", "c", "", 200).Body.String(), `"author":"b"`) {
		t.Fatal("missing author")
	}
	file := strings.Repeat("x", maxAttachment)
	upload := chat + "/attachments?name=x.bin"
	var result struct{ ID string }
	w = request(t, s, "POST", upload, "a", file, 201)
	if err := json.Unmarshal(w.Body.Bytes(), &result); err != nil {
		t.Fatal(err)
	}
	download := chat + "/messages/" + result.ID + "/attachment"
	if request(t, s, "GET", download, "c", "", 200).Body.String() != file {
		t.Fatal("incorrect bytes")
	}
	request(t, s, "POST", upload, "a", file+"x", 413)
	request(t, s, "PATCH", path, "a", `{"action":"remove","target":"c"}`, 200)
	request(t, s, "GET", download, "c", "", 404)
	request(t, s, "GET", chat+"/messages", "c", "", 404)
	request(t, s, "POST", chat+"/messages", "c", `{"text":"oops"}`, 404)
}
func TestRecoveryAndLimits(t *testing.T) {
	s := fixture(t)
	hash, _ := bcrypt.GenerateFromPassword([]byte("oldpassword"), bcrypt.MinCost)
	if _, err := s.db.Exec("UPDATE users SET password=? WHERE id='a'", hash); err != nil {
		t.Fatal(err)
	}
	w := request(t, s, "POST", "/security/recovery", "a", `{"password":"oldpassword"}`, 200)
	var key struct{ Code string }
	if err := json.Unmarshal(w.Body.Bytes(), &key); err != nil {
		t.Fatal(err)
	}
	body := fmt.Sprintf(`{"email":"a@example.test","password":"newpassword","code":%q}`, key.Code)
	request(t, s, "POST", "/auth/reset", "", body, 200)
	request(t, s, "GET", "/auth/get-session", "a", "", 401)
	request(t, s, "POST", "/auth/reset", "", body, 400)
	for i := 0; i < 10; i++ {
		request(t, s, "POST", "/auth/login", "", `{"email":"b@example.test","password":"wrong"}`, 401)
	}
	request(t, s, "POST", "/auth/login", "", `{"email":"B@example.test","password":"wrong"}`, 429)
	challenge := token()
	if _, err := s.db.Exec("INSERT INTO challenges VALUES('b','verify',?,?,?,0)", challenge, digest(challenge+"123456"), time.Now().Unix()+60); err != nil {
		t.Fatal(err)
	}
	for i := 0; i < 5; i++ {
		if s.consume("b", "verify", challenge, "000000") {
			t.Fatal("wrong code")
		}
	}
	if s.consume("b", "verify", challenge, "123456") {
		t.Fatal("too many guesses")
	}
}

type pushTransport func(*http.Request) (*http.Response, error)

func (f pushTransport) RoundTrip(r *http.Request) (*http.Response, error) { return f(r) }

func TestPushScope(t *testing.T) {
	s := fixture(t)
	_, pub, err := s.keys()
	if err != nil {
		t.Fatal(err)
	}
	sub := fmt.Sprintf(`{"endpoint":"https://fcm.googleapis.com/fcm/send/test","keys":{"auth":"AAAAAAAAAAAAAAAAAAAAAA","p256dh":%q}}`, pub)
	request(t, s, "PUT", "/push", "b", strings.Replace(sub, "fcm.googleapis.com", "example.org", 1), 400)
	request(t, s, "PUT", "/push", "b", sub, 200)
	pending := func(want int) {
		t.Helper()
		var n int
		if s.db.QueryRow("SELECT COUNT(*) FROM push_devices WHERE pending<>''").Scan(&n) != nil || n != want {
			t.Fatalf("pending %d", n)
		}
	}
	s.queuePush("ab", "b")
	s.queuePush("ac", "a")
	pending(0)
	request(t, s, "POST", "/chats/ab/messages", "a", `{"text":"new"}`, 201)
	pending(1)
	called := false
	client := &http.Client{Transport: pushTransport(func(r *http.Request) (*http.Response, error) {
		called = true
		if !strings.HasPrefix(r.Header.Get("Authorization"), "vapid ") || r.Header.Get("Content-Encoding") != "aes128gcm" || r.ContentLength < 100 {
			t.Fatal("expected signed, encrypted push")
		}
		return &http.Response{StatusCode: 201, Body: io.NopCloser(strings.NewReader(""))}, nil
	})}
	if !s.sendNextPush(client) || !called {
		t.Fatal("no notification delivered")
	}
	pending(0)
	s.queuePush("ab", "a")
	pending(1)
	request(t, s, "POST", "/auth/logout", "b", "", 200)
	pending(0)
}
