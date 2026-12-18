package main

import (
 "database/sql"
 "path/filepath"
 "strings"
 "testing"
 "time"
)

func TestPrivacyAuthorizationAndPresence(t *testing.T) {
 s := fixture(t)
 const path = "/privacy"
 check := func(method, path, uid, body, want string) {
  t.Helper()
  w := request(t,s,method,path,uid,body,200)
  if strings.TrimSpace(w.Body.String()) != want { t.Fatalf("%s %s as %s: %s",method,path,uid,w.Body.String()) }
  if w.Header().Get("Cache-Control") != "no-store" { t.Fatal("missing cache protection") }
 }
 request(t,s,"GET",path,"","",401)
 request(t,s,"PUT",path,"",`{"showPresence":false}`,401)
 check("GET",path,"b","",`{"showPresence":true,"photoVisibility":"chats","infoVisibility":"chats"}`)
 _,release,ok := s.events.subscribe("b", false)
 if !ok { t.Fatal("subscribe") }
 defer release()
 check("GET","/chats/ab/presence","a","",`{"connected":true}`)
 check("PUT",path,"b",`{"showPresence":false}`,`{"showPresence":false,"photoVisibility":"chats","infoVisibility":"chats"}`)
 check("GET",path,"b","",`{"showPresence":false,"photoVisibility":"chats","infoVisibility":"chats"}`)
 check("GET",path,"a","",`{"showPresence":true,"photoVisibility":"chats","infoVisibility":"chats"}`)
 check("GET","/chats/ab/presence","a","",`{"connected":null}`)
 request(t,s,"GET","/chats/ab/presence","c","",404)
 for _,body := range []string{`{}`,`{"showPresence":null}`,`{"showPresence":"true"}`,`{"showPresence":true,"userId":"a"}`} {
  request(t,s,"PUT",path,"b",body,400)
 }
 check("GET",path,"b","",`{"showPresence":false,"photoVisibility":"chats","infoVisibility":"chats"}`)
 var visible bool
 if err := s.db.QueryRow("SELECT show_presence FROM user_privacy WHERE user_id='b'").Scan(&visible); err != nil || visible { t.Fatalf("stored preference: %v %v",visible,err) }
 check("PUT",path,"b",`{"showPresence":true}`,`{"showPresence":true,"photoVisibility":"chats","infoVisibility":"chats"}`)
 check("GET","/chats/ab/presence","a","",`{"connected":true}`)
 release()
 check("GET","/chats/ab/presence","a","",`{"connected":false}`)
 request(t,s,"POST","/auth/logout","b","",200)
 request(t,s,"GET",path,"b","",401)
 request(t,s,"PUT",path,"b",`{"showPresence":false}`,401)
}

// Exercise the production file-backed schema across server instances. A hidden
// peer must stay hidden even after reconnecting to a fresh event hub.
func TestPresencePrivacySurvivesDatabaseReopen(t *testing.T) {
	path := filepath.Join(t.TempDir(), "bliss.db")
	open := func() *server {
		t.Helper()
		db, err := sql.Open("sqlite3", path+"?_journal_mode=WAL&_busy_timeout=5000&_foreign_keys=on")
		if err != nil {
			t.Fatal(err)
		}
		t.Cleanup(func() { _ = db.Close() })
		db.SetMaxOpenConns(1)
		if err := schema(db); err != nil {
			t.Fatal(err)
		}
		return &server{db: db}
	}
	first := open()
	exec := func(q string, args ...any) {
		t.Helper()
		if _, err := first.db.Exec(q, args...); err != nil {
			t.Fatal(err)
		}
	}
	for _, id := range []string{"a", "b"} {
		exec("INSERT INTO users VALUES(?,?,?,?)", id, id, id+"@example.test", []byte("unused"))
		exec("INSERT INTO sessions VALUES(?,?,?)", digest(id), id, time.Now().Add(time.Hour).Unix())
	}
	exec("INSERT INTO chats VALUES('ab','a','b')")
	request(t, first, "PUT", "/privacy", "b", `{"showPresence":false}`, 200)
	if err := first.db.Close(); err != nil {
		t.Fatal(err)
	}

	reopened := open()
	_, release, ok := reopened.events.subscribe("b", false)
	if !ok {
		t.Fatal("subscribe after restart")
	}
	defer release()
	assertPresence := func(want string) {
		t.Helper()
		w := request(t, reopened, "GET", "/chats/ab/presence", "a", "", 200)
		if got := strings.TrimSpace(w.Body.String()); got != want {
			t.Fatalf("presence after reopening database: got %s, want %s", got, want)
		}
	}
	assertPresence(`{"connected":null}`)
	request(t, reopened, "PUT", "/privacy", "b", `{"showPresence":true}`, 200)
	assertPresence(`{"connected":true}`)
}
