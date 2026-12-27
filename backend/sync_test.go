package main

import (
	"encoding/json"
	"testing"
)

type syncPage struct {
	Messages  []map[string]any
	Next      string
	Remaining int64
	Done      bool
}

func syncFor(t *testing.T, s *server, uid, query string) syncPage {
	t.Helper()
	w := request(t, s, "GET", "/sync/messages"+query, uid, "", 200)
	var p syncPage
	if err := json.Unmarshal(w.Body.Bytes(), &p); err != nil {
		t.Fatal(err)
	}
	return p
}

func ids(p syncPage) (out []string) {
	for _, m := range p.Messages {
		out = append(out, m["chat"].(string)+":"+m["id"].(string))
	}
	return
}

func TestSyncMessagesAcrossChats(t *testing.T) {
	s := fixture(t)
	// a is in ab and ac: everything, grouped by chat, oldest first within each.
	all := syncFor(t, s, "a", "")
	if got := ids(all); len(got) != 5 || got[0] != "ab:1" || got[3] != "ab:5" || got[4] != "ac:4" {
		t.Fatalf("a's messages %v", got)
	}
	if !all.Done || all.Next != "5" || all.Remaining != 0 {
		t.Fatalf("a's cursor %+v", all)
	}
	if all.Messages[2]["isOwn"] != false || all.Messages[0]["isOwn"] != true {
		t.Fatal("rows are described for the viewer")
	}
	// b only sees ab, never ac.
	if got := ids(syncFor(t, s, "b", "")); len(got) != 4 {
		t.Fatalf("b's messages %v", got)
	}
	// Pages: cursor, remaining count, done.
	first := syncFor(t, s, "a", "?limit=2")
	if got := ids(first); len(got) != 2 || first.Next != "2" || first.Remaining != 3 || first.Done {
		t.Fatalf("first page %v %+v", got, first)
	}
	second := syncFor(t, s, "a", "?after="+first.Next+"&limit=2")
	if got := ids(second); len(got) != 2 || got[0] != "ab:3" || got[1] != "ac:4" || second.Next != "4" {
		t.Fatalf("second page %v %+v", got, second)
	}
	last := syncFor(t, s, "a", "?after="+second.Next+"&limit=2")
	if got := ids(last); len(got) != 1 || !last.Done {
		t.Fatalf("last page %v %+v", got, last)
	}
	// Catch-up after the newest id: nothing.
	if p := syncFor(t, s, "a", "?after=5"); len(p.Messages) != 0 || !p.Done || p.Next != "5" {
		t.Fatalf("caught up %+v", p)
	}
	// Deleted for me stays out; deleted for everyone comes back as a tombstone.
	fresh := sendText(t, s, "a", "just now") // inside the delete-for-everyone window
	request(t, s, "DELETE", "/chats/ab/messages/1?scope=me", "a", "", 200)
	request(t, s, "DELETE", "/chats/ab/messages/"+fresh, "a", "", 200)
	p := syncFor(t, s, "a", "")
	if got := ids(p); len(got) != 5 || got[0] != "ab:2" || got[3] != "ab:"+fresh || p.Messages[3]["deleted"] != true {
		t.Fatalf("after deletes %v", got)
	}
	request(t, s, "GET", "/sync/messages?after=x", "a", "", 400)
	request(t, s, "GET", "/sync/messages", "", "", 401)
}
