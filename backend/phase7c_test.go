package main

import (
	"encoding/json"
	"testing"
)

func postText(t *testing.T, s *server, uid, chat, text string) string {
	t.Helper()
	w := request(t, s, "POST", "/chats/"+chat+"/messages", uid, `{"text":"`+text+`"}`, 201)
	var m struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &m)
	if m.ID == "" {
		t.Fatalf("no id: %s", w.Body.String())
	}
	return m.ID
}

type infoRecipient struct {
	ID          string
	Name        string
	Delivered   bool
	Read        bool
	DeliveredAt int64
	ReadAt      int64
}

func messageInfoOf(t *testing.T, s *server, uid, chat, id string, want int) []infoRecipient {
	t.Helper()
	w := request(t, s, "GET", "/chats/"+chat+"/messages/"+id+"/info", uid, "", want)
	var out struct {
		SentAt     int64
		Recipients []infoRecipient
	}
	json.Unmarshal(w.Body.Bytes(), &out)
	if want == 200 && out.SentAt == 0 {
		t.Fatalf("no sentAt: %s", w.Body.String())
	}
	return out.Recipients
}

func TestMessageInfo(t *testing.T) {
	s := fixture(t)
	g := newGroup(t, s, "a", "b@example.test", "c@example.test")
	id := postText(t, s, "a", g, "hello group")

	r := messageInfoOf(t, s, "a", g, id, 200)
	if len(r) != 2 || r[0].Delivered || r[1].Delivered {
		t.Fatalf("fresh: %+v", r)
	}
	messageInfoOf(t, s, "b", g, id, 404)    // only the sender
	messageInfoOf(t, s, "a", "ab", id, 404) // wrong chat
	messageInfoOf(t, s, "a", g, "99999", 404)
	request(t, s, "GET", "/chats/"+g+"/messages/"+id+"/info", "", "", 401)

	// b gets it, then reads it; c turns read receipts off and reads it.
	request(t, s, "PUT", "/receipts/delivery", "b", `{"receipts":[{"chatId":"`+g+`","messageId":"`+id+`"}]}`, 200)
	r = messageInfoOf(t, s, "a", g, id, 200)
	if r[0].ID != "b" || !r[0].Delivered || r[0].DeliveredAt == 0 || r[0].Read {
		t.Fatalf("delivered: %+v", r)
	}
	request(t, s, "PUT", "/chats/"+g+"/receipt", "b", `{"messageId":"`+id+`","read":true}`, 200)
	request(t, s, "PUT", "/privacy/read-receipts", "c", `{"enabled":false}`, 200)
	request(t, s, "PUT", "/chats/"+g+"/receipt", "c", `{"messageId":"`+id+`","read":true}`, 200)
	r = messageInfoOf(t, s, "a", g, id, 200)
	byID := map[string]infoRecipient{}
	for _, x := range r {
		byID[x.ID] = x
	}
	if b := byID["b"]; !b.Read || b.ReadAt == 0 || b.DeliveredAt == 0 {
		t.Fatalf("b read: %+v", b)
	}
	if c := byID["c"]; c.Read || c.ReadAt != 0 || !c.Delivered {
		t.Fatalf("c hides reads: %+v", c)
	}
	if r[0].ID != "b" {
		t.Fatalf("read first: %+v", r)
	}

	// A later read covers earlier messages too.
	id2 := postText(t, s, "a", g, "second")
	id3 := postText(t, s, "a", g, "third")
	request(t, s, "PUT", "/chats/"+g+"/receipt", "b", `{"messageId":"`+id3+`","read":true}`, 200)
	if r := messageInfoOf(t, s, "a", g, id2, 200); r[0].ID != "b" || !r[0].Read || r[0].ReadAt == 0 {
		t.Fatalf("covered read: %+v", r)
	}
}

func TestStarred(t *testing.T) {
	s := fixture(t)
	g := newGroup(t, s, "a", "b@example.test")
	m1 := postText(t, s, "b", "ab", "direct note")
	m2 := postText(t, s, "b", g, "group note")
	m3 := postText(t, s, "a", "ac", "to delete")
	for _, x := range []struct{ chat, id string }{{"ab", m1}, {g, m2}, {"ac", m3}} {
		request(t, s, "PUT", "/chats/"+x.chat+"/messages/"+x.id+"/flags", "a", `{"bookmarked":true}`, 200)
	}
	list := func(uid string) []map[string]any {
		t.Helper()
		w := request(t, s, "GET", "/starred", uid, "", 200)
		var out []map[string]any
		json.Unmarshal(w.Body.Bytes(), &out)
		return out
	}
	got := list("a")
	if len(got) != 3 || got[0]["chatId"] != "ac" || got[1]["chatName"] != "Tea" || got[1]["group"] != true || got[2]["chatName"] != "b" {
		t.Fatalf("starred: %v", got)
	}
	if msg := got[2]["message"].(map[string]any); msg["text"] != "direct note" || msg["bookmarked"] != true {
		t.Fatalf("message: %v", msg)
	}
	if len(list("b")) != 0 {
		t.Fatal("stars are private")
	}
	request(t, s, "DELETE", "/chats/ac/messages/"+m3, "a", "", 200)
	request(t, s, "PUT", "/chats/ab/messages/"+m1+"/flags", "a", `{"bookmarked":false}`, 200)
	if got := list("a"); len(got) != 1 || got[0]["chatId"] != g {
		t.Fatalf("after unstar and delete: %v", got)
	}
	request(t, s, "GET", "/starred", "", "", 401)
}
