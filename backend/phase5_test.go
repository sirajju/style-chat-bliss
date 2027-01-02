package main

import (
	"bytes"
	"context"
	"encoding/json"
	"image"
	"image/jpeg"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func chatField(t *testing.T, s *server, uid, chat, field string) any {
	t.Helper()
	var list []map[string]any
	json.Unmarshal(request(t, s, "GET", "/chats", uid, "", 200).Body.Bytes(), &list)
	for _, c := range list {
		if c["id"] == chat {
			return c[field]
		}
	}
	t.Fatalf("chat %s not listed for %s", chat, uid)
	return nil
}

func TestBlocking(t *testing.T) {
	s := fixture(t)
	request(t, s, "PUT", "/profile", "b", photoJSON(t, "b"), 200)
	if chatAvatar(t, s, "a", "ab") == "" {
		t.Fatal("photo should show before blocking")
	}
	group := newGroup(t, s, "a", "b@example.test")

	request(t, s, "POST", "/chats/ab/block", "a", "", 200)
	request(t, s, "POST", "/chats/ab/block", "a", "", 200) // idempotent
	if body := request(t, s, "GET", "/blocks", "a", "", 200).Body.String(); !strings.Contains(body, `"chatId":"ab"`) || !strings.Contains(body, `"name":"b"`) {
		t.Fatalf("blocks %s", body)
	}
	if request(t, s, "GET", "/blocks", "b", "", 200).Body.String() != "[]\n" {
		t.Fatal("b should not see who blocked them")
	}
	if chatField(t, s, "a", "ab", "blocked") != true || chatField(t, s, "b", "ab", "blocked") != false {
		t.Fatal("chat list blocked flags")
	}
	for _, uid := range []string{"a", "b"} { // both directions
		request(t, s, "POST", "/chats/ab/messages", uid, `{"text":"hi"}`, 403)
		request(t, s, "PUT", "/chats/ab/messages/3/reaction", uid, `{"emoji":"👍"}`, 403)
		request(t, s, "PUT", "/chats/ab/typing", uid, `{"typing":true}`, 403)
		request(t, s, "POST", "/chats/ab/attachments?name=x.txt", uid, "hello", 403)
		request(t, s, "POST", "/chats/ab/stickers", uid, "x", 403)
		request(t, s, "POST", "/chats/ab/calls", uid, `{"kind":"audio"}`, 403)
		request(t, s, "PUT", "/chats/ab/disappearing", uid, `{"seconds":86400}`, 403)
	}
	_, release, _ := s.events.subscribe("a", false)
	defer release()
	if body := request(t, s, "GET", "/chats/ab/presence", "b", "", 200).Body.String(); !strings.Contains(body, `"connected":null`) {
		t.Fatalf("presence leaked: %s", body)
	}
	if chatAvatar(t, s, "a", "ab") != "" {
		t.Fatal("blocked person's photo still shown")
	}
	request(t, s, "POST", "/chats/"+group+"/messages", "b", `{"text":"groups still work"}`, 201)
	request(t, s, "POST", "/chats/ac/messages", "a", `{"text":"other chats work"}`, 201)
	request(t, s, "POST", "/chats/ab/block", "c", "", 404)
	request(t, s, "POST", "/chats/"+group+"/block", "a", "", 404)

	request(t, s, "DELETE", "/chats/ab/block", "b", "", 200) // b cannot lift a's block
	request(t, s, "POST", "/chats/ab/messages", "b", `{"text":"still blocked"}`, 403)
	request(t, s, "DELETE", "/chats/ab/block", "a", "", 200)
	request(t, s, "POST", "/chats/ab/messages", "b", `{"text":"hello again"}`, 201)
	if chatAvatar(t, s, "a", "ab") == "" {
		t.Fatal("photo should return after unblocking")
	}
}

func TestDisappearingMessages(t *testing.T) {
	s := fixture(t)
	b, release, _ := s.events.subscribe("b", true)
	defer release()
	before := sendText(t, s, "a", "before the timer")
	request(t, s, "PUT", "/chats/ab/disappearing", "b", `{"seconds":86400}`, 200)
	if chatField(t, s, "a", "ab", "disappearing") != 86400.0 {
		t.Fatal("chat list timer")
	}
	list := listFor(t, s, "a")
	var notice map[string]any
	for _, m := range list {
		if m["system"] != nil {
			notice = m
		}
	}
	if notice == nil || notice["system"] != "disappearing:86400" || !strings.Contains(notice["text"].(string), "24 hours") || notice["expiresAt"] != nil {
		t.Fatalf("notice %v", notice)
	}
	request(t, s, "PUT", "/chats/ab/messages/"+notice["id"].(string)+"/reaction", "a", `{"emoji":"👍"}`, 404)
	request(t, s, "PATCH", "/chats/ab/messages/"+notice["id"].(string), "b", `{"text":"forged"}`, 404)
	if listFor(t, s, "a")[before]["expiresAt"] != nil {
		t.Fatal("earlier messages must not expire")
	}
	soon := sendText(t, s, "a", "this will vanish")
	exp, _ := listFor(t, s, "b")[soon]["expiresAt"].(float64)
	if now := float64(time.Now().Unix()); exp < now+86390 || exp > now+86410 {
		t.Fatalf("expiresAt %v", exp)
	}
	request(t, s, "PUT", "/chats/ab/messages/"+soon+"/reaction", "b", `{"emoji":"😂"}`, 200)

	request(t, s, "PUT", "/chats/ab/disappearing", "a", `{"seconds":5}`, 400)
	request(t, s, "PUT", "/chats/ab/disappearing", "c", `{"seconds":86400}`, 404)
	group := newGroup(t, s, "a", "b@example.test")
	request(t, s, "PUT", "/chats/"+group+"/disappearing", "b", `{"seconds":86400}`, 403) // not an admin
	request(t, s, "PUT", "/chats/"+group+"/disappearing", "a", `{"seconds":604800}`, 200)

	// Expired: hidden at once, then erased with a hide event.
	s.db.Exec("UPDATE messages SET expires_at=? WHERE id=?", time.Now().Unix()-1, soon)
	if listFor(t, s, "b")[soon] != nil {
		t.Fatal("expired message still listed")
	}
	if body := request(t, s, "POST", "/chats/ab/search", "b", `{"query":"vanish"}`, 200).Body.String(); strings.Contains(body, "vanish") {
		t.Fatalf("expired message searchable: %s", body)
	}
	b.drain()
	n, err := s.expireMessages(context.Background())
	if err != nil || n != 1 {
		t.Fatalf("expire: %d %v", n, err)
	}
	var body string
	var reactions int
	s.db.QueryRow("SELECT body,(SELECT COUNT(*) FROM message_reactions WHERE message_id=messages.id) FROM messages WHERE id=?", soon).Scan(&body, &reactions)
	if body != "" || reactions != 0 {
		t.Fatalf("not erased: %q %d", body, reactions)
	}
	events, _ := b.drain()
	if len(events) != 1 || !strings.Contains(string(events[0].data), `"op":"hide"`) || !strings.Contains(string(events[0].data), `"id":"`+soon+`"`) {
		t.Fatalf("events %+v", events)
	}
	if last := chatField(t, s, "b", "ab", "lastMessage"); last == "this will vanish" {
		t.Fatal("chat list still previews the erased message")
	}

	request(t, s, "PUT", "/chats/ab/disappearing", "a", `{"seconds":0}`, 200)
	after := sendText(t, s, "b", "kept")
	if listFor(t, s, "a")[after]["expiresAt"] != nil {
		t.Fatal("timer off but message expires")
	}
}

func TestViewOnce(t *testing.T) {
	s := fixture(t)
	var img bytes.Buffer
	jpeg.Encode(&img, image.NewRGBA(image.Rect(0, 0, 320, 240)), nil)
	request(t, s, "POST", "/chats/ab/attachments?name=notes.txt&viewOnce=1", "a", "plain text", 400)
	id := idOf(t, request(t, s, "POST", "/chats/ab/attachments?name=holiday-beach.jpg&viewOnce=1&w=320&h=240", "a", img.String(), 201))

	m := listFor(t, s, "b")[id]
	att := m["attachment"].(map[string]any)
	if m["text"] != "View once photo" || att["viewOnce"] != true || att["opened"] != false || att["inline"] != false || att["width"] != nil || att["name"] != "view-once.jpg" || att["size"] != nil {
		t.Fatalf("recipient sees %v / %v", m["text"], att)
	}
	for _, path := range []string{"/media", "/media?thumb=1", "/attachment"} {
		request(t, s, "GET", "/chats/ab/messages/"+id+path, "b", "", 404)
		request(t, s, "GET", "/chats/ab/messages/"+id+path, "a", "", 404)
	}
	request(t, s, "POST", "/chats/ab/messages/"+id+"/view", "a", "", 403) // the sender cannot reopen it
	request(t, s, "POST", "/chats/ab/messages/"+id+"/view", "c", "", 404)
	t.Setenv("BLISS_ORIGIN", "https://chat.example")
	// The web never gets to see it, and its tries don't use up the one opening.
	for name, value := range map[string]string{"Origin": "https://chat.example", "Sec-Fetch-Site": "same-origin", "Sec-Fetch-Mode": "cors", "Sec-Fetch-Dest": "empty", "User-Agent": "Mozilla/5.0 (X11; Linux x86_64)"} {
		r := httptest.NewRequest("POST", "/chats/ab/messages/"+id+"/view", nil)
		r.Header.Set(name, value)
		r.AddCookie(&http.Cookie{Name: "bliss_session", Value: "b"})
		w := httptest.NewRecorder()
		s.routes().ServeHTTP(w, r)
		if w.Code != 403 || !strings.Contains(w.Body.String(), "VIEW_ONCE_APP_ONLY") {
			t.Fatalf("browser with %s: %d %s", name, w.Code, w.Body.String())
		}
	}
	if att := listFor(t, s, "b")[id]["attachment"].(map[string]any); att["opened"] != false {
		t.Fatal("a refused try used up the opening")
	}
	w := request(t, s, "POST", "/chats/ab/messages/"+id+"/view", "b", "", 200)
	if w.Header().Get("Content-Type") != "image/jpeg" || w.Header().Get("Cache-Control") != "no-store" || w.Body.Len() != img.Len() {
		t.Fatalf("open: %v %d", w.Header(), w.Body.Len())
	}
	request(t, s, "POST", "/chats/ab/messages/"+id+"/view", "b", "", 410)
	if att := listFor(t, s, "b")[id]["attachment"].(map[string]any); att["opened"] != true || att["openedCount"] != nil {
		t.Fatalf("recipient after opening %v", att)
	}
	if att := listFor(t, s, "a")[id]["attachment"].(map[string]any); att["openedCount"] != 1.0 {
		t.Fatalf("sender sees %v", att)
	}
	if err := s.purgeViewOnce(context.Background()); err != nil {
		t.Fatal(err)
	}
	var media any
	s.db.QueryRow("SELECT media_id FROM message_attachments WHERE message_id=?", id).Scan(&media)
	if media != nil {
		t.Fatalf("file kept after everyone opened it: %v", media)
	}

	// Unopened ones are kept until the deadline.
	kept := idOf(t, request(t, s, "POST", "/chats/ab/attachments?name=a.jpg&viewOnce=1", "a", img.String(), 201))
	s.purgeViewOnce(context.Background())
	s.db.QueryRow("SELECT media_id FROM message_attachments WHERE message_id=?", kept).Scan(&media)
	if media == nil {
		t.Fatal("unopened view-once removed early")
	}
	s.db.Exec("UPDATE messages SET created=? WHERE id=?", time.Now().Unix()-viewOnceKeep-1, kept)
	s.purgeViewOnce(context.Background())
	s.db.QueryRow("SELECT media_id FROM message_attachments WHERE message_id=?", kept).Scan(&media)
	if media != nil {
		t.Fatal("old view-once kept")
	}
	request(t, s, "POST", "/chats/ab/messages/"+kept+"/view", "b", "", 410)
}
