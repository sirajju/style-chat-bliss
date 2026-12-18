package main

import (
	"encoding/json"
	"fmt"
	"testing"
)

type listedChat struct {
	ID           string
	Pinned       bool
	Archived     bool
	MutedUntil   int64
	MarkedUnread bool
	UnreadCount  int
}

func listChats(t *testing.T, s *server, uid string) []listedChat {
	t.Helper()
	w := request(t, s, "GET", "/chats", uid, "", 200)
	var out []listedChat
	if err := json.Unmarshal(w.Body.Bytes(), &out); err != nil {
		t.Fatal(err)
	}
	return out
}

func findChat(t *testing.T, list []listedChat, id string) listedChat {
	t.Helper()
	for _, c := range list {
		if c.ID == id {
			return c
		}
	}
	t.Fatalf("chat %s not listed", id)
	return listedChat{}
}

func TestChatPrefs(t *testing.T) {
	s := fixture(t)
	g1 := newGroup(t, s, "a", "b@example.test")
	g2 := newGroup(t, s, "a", "c@example.test")
	prefs := func(chat, body string, want int) {
		t.Helper()
		request(t, s, "PUT", "/chats/"+chat+"/prefs", "a", body, want)
	}

	prefs("ab", `{}`, 400)
	prefs("ab", `{"mute":-2}`, 400)
	prefs("ab", `{"mute":99999999}`, 400)
	request(t, s, "PUT", "/chats/bc/prefs", "a", `{"pinned":true}`, 404) // not a's chat
	request(t, s, "PUT", "/chats/ab/prefs", "", `{"pinned":true}`, 401)

	// Pin: newest pin first, limit 3, repinning keeps its place.
	prefs("ab", `{"pinned":true}`, 200)
	prefs("ac", `{"pinned":true}`, 200)
	prefs(g1, `{"pinned":true}`, 200)
	prefs(g2, `{"pinned":true}`, 409)
	prefs("ab", `{"pinned":true}`, 200)
	list := listChats(t, s, "a")
	if len(list) < 4 || list[0].ID != g1 || list[1].ID != "ac" || list[2].ID != "ab" || !list[0].Pinned || list[3].Pinned {
		t.Fatalf("pinned order: %+v", list)
	}
	if findChat(t, listChats(t, s, "b"), "ab").Pinned {
		t.Fatal("pin leaked to the other person")
	}

	// Archive unpins; pinning unarchives.
	prefs("ac", `{"archived":true}`, 200)
	if c := findChat(t, listChats(t, s, "a"), "ac"); !c.Archived || c.Pinned {
		t.Fatalf("archive: %+v", c)
	}
	prefs(g2, `{"pinned":true}`, 200) // a slot freed up
	prefs("ac", `{"pinned":true}`, 409)
	prefs(g2, `{"pinned":false}`, 200)
	prefs("ac", `{"pinned":true}`, 200)
	if c := findChat(t, listChats(t, s, "a"), "ac"); c.Archived || !c.Pinned {
		t.Fatalf("pin unarchives: %+v", c)
	}

	// Mute: for a while or always; an expired mute reads as 0.
	prefs("ab", `{"mute":3600}`, 200)
	if c := findChat(t, listChats(t, s, "a"), "ab"); c.MutedUntil <= 0 {
		t.Fatalf("mute: %+v", c)
	}
	s.db.Exec("UPDATE chat_prefs SET muted_until=unixepoch()-5 WHERE chat_id='ab'")
	if c := findChat(t, listChats(t, s, "a"), "ab"); c.MutedUntil != 0 {
		t.Fatalf("expired mute: %+v", c)
	}
	prefs("ab", `{"mute":-1}`, 200)
	if c := findChat(t, listChats(t, s, "a"), "ab"); c.MutedUntil != -1 {
		t.Fatalf("mute always: %+v", c)
	}

	// Muted and archived chats get no push.
	_, pub, err := s.keys()
	if err != nil {
		t.Fatal(err)
	}
	request(t, s, "PUT", "/push", "a", fmt.Sprintf(`{"endpoint":"https://fcm.googleapis.com/fcm/send/a","keys":{"auth":"AAAAAAAAAAAAAAAAAAAAAA","p256dh":%q}}`, pub), 200)
	pending := func() (n int) { s.db.QueryRow("SELECT COUNT(*) FROM push_devices WHERE pending<>''").Scan(&n); return }
	request(t, s, "POST", "/chats/ab/messages", "b", `{"text":"muted"}`, 201)
	if pending() != 0 {
		t.Fatal("push sent for a muted chat")
	}
	prefs("ab", `{"mute":0}`, 200)
	prefs("ab", `{"archived":true}`, 200)
	request(t, s, "POST", "/chats/ab/messages", "b", `{"text":"archived"}`, 201)
	if pending() != 0 {
		t.Fatal("push sent for an archived chat")
	}
	prefs("ab", `{"archived":false}`, 200)
	request(t, s, "POST", "/chats/ab/messages", "b", `{"text":"normal"}`, 201)
	if pending() != 1 {
		t.Fatal("no push for a normal chat")
	}
	if c := findChat(t, listChats(t, s, "a"), "ab"); c.Archived {
		t.Fatal("still archived")
	}

	// Mark unread; reading clears it.
	prefs("ab", `{"unread":true}`, 200)
	if c := findChat(t, listChats(t, s, "a"), "ab"); !c.MarkedUnread {
		t.Fatalf("marked unread: %+v", c)
	}
	var last string
	s.db.QueryRow("SELECT CAST(MAX(id) AS TEXT) FROM messages WHERE chat_id='ab'").Scan(&last)
	request(t, s, "PUT", "/chats/ab/receipt", "a", `{"messageId":"`+last+`","read":true}`, 200)
	if c := findChat(t, listChats(t, s, "a"), "ab"); c.MarkedUnread || c.UnreadCount != 0 {
		t.Fatalf("read clears: %+v", c)
	}
	prefs("ab", `{"unread":true}`, 200)
	prefs("ab", `{"unread":false}`, 200)
	if findChat(t, listChats(t, s, "a"), "ab").MarkedUnread {
		t.Fatal("unread:false")
	}
}
