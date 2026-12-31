package main

import (
	"context"
	"encoding/json"
	"fmt"
	"testing"
)

func TestStatusViews(t *testing.T) {
	s := fixture(t)
	a, b, c := addDevice(t, s, "a", 201), addDevice(t, s, "b", 201), addDevice(t, s, "c", 201)
	entry := func(chat, to string) string { return `{"chat":"` + chat + `","envelope":` + fakeEnvelope(a, a, to) + `}` }
	share := func() int64 {
		t.Helper()
		request(t, s, "POST", "/updates", "a", `{"entries":[`+entry("ab", b)+`,`+entry("ac", c)+`]}`, 201)
		var created int64
		if err := s.db.QueryRow("SELECT MAX(created) FROM status_updates WHERE author='a'").Scan(&created); err != nil { t.Fatal(err) }
		return created
	}
	view := func(uid string, created int64, want int) {
		t.Helper()
		request(t, s, "POST", "/updates/views", uid, fmt.Sprintf(`{"author":"a","created":%d}`, created), want)
	}
	receipts := func(uid string, on bool) { request(t, s, "PUT", "/privacy/read-receipts", uid, fmt.Sprintf(`{"enabled":%v}`, on), 200) }
	seen := func(uid string, enabled bool, want ...string) {
		t.Helper()
		var x struct {
			Enabled bool
			Views   []struct { User, Name, Chat string; Viewed int64 }
		}
		if err := json.Unmarshal(request(t, s, "GET", "/updates/views", uid, "", 200).Body.Bytes(), &x); err != nil { t.Fatal(err) }
		got := map[string]bool{}
		for _, v := range x.Views {
			if v.Name == "" || v.Viewed == 0 || v.Chat != "a"+v.User { t.Fatalf("incomplete view %+v", v) }
			got[v.User] = true
		}
		if x.Enabled != enabled || len(x.Views) != len(want) { t.Fatalf("views: %+v want %v", x, want) }
		for _, id := range want { if !got[id] { t.Fatalf("%s missing in %+v", id, x) } }
	}
	exec := func(q string) { t.Helper(); if _, err := s.db.Exec(q); err != nil { t.Fatal(err) } }

	created := share()
	request(t, s, "GET", "/updates/views", "", "", 401)
	request(t, s, "POST", "/updates/views", "b", `{"author":"a"}`, 404)
	view("", created, 401)
	view("a", created, 404)   // your own look doesn't count
	view("b", created-1, 404) // not this status
	seen("a", true)
	view("b", created, 200)
	exec("UPDATE status_views SET viewed=5")
	view("b", created, 200) // opened again: still the first time
	var first int64
	if s.db.QueryRow("SELECT viewed FROM status_views").Scan(&first) != nil || first != 5 { t.Fatalf("first view moved to %d", first) }
	seen("a", true, "b")
	seen("b", true) // only the author sees who looked

	// Read receipts off: not recorded, not even after turning them on again.
	receipts("c", false)
	view("c", created, 200)
	seen("a", true, "b")
	receipts("c", true)
	seen("a", true, "b")
	view("c", created, 200)
	seen("a", true, "b", "c")
	receipts("a", false)
	seen("a", false)
	receipts("a", true)

	exec("INSERT INTO user_blocks(blocker,blocked,created) VALUES('a','c',1)")
	seen("a", true, "b")
	view("c", created, 404)
	exec("DELETE FROM user_blocks")

	// A new status, deleting it and its expiry each start from nobody.
	created = share()
	seen("a", true)
	view("b", created, 200)
	request(t, s, "DELETE", "/updates", "a", "", 200)
	left := func() (n int) { _ = s.db.QueryRow("SELECT COUNT(*) FROM status_views").Scan(&n); return }
	if left() != 0 { t.Fatal("views outlive a deleted status") }
	created = share()
	view("b", created, 200)
	exec("UPDATE status_updates SET created=1")
	exec("UPDATE status_views SET created=1")
	view("b", 1, 404)
	if err := s.expireStatuses(context.Background()); err != nil || left() != 0 { t.Fatalf("views outlive an expired status: %v", err) }
}
