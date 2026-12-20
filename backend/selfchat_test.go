package main

import (
	"encoding/json"
	"strings"
	"testing"
)

func TestPrivateSelfChat(t *testing.T) {
	s := fixture(t)
	a, a2, b := addDevice(t, s, "a", 201), addDevice(t, s, "a", 201), addDevice(t, s, "b", 201)
	request(t, s, "POST", "/chats/self", "", "", 401)
	open := func(uid string) string {
		t.Helper()
		var out struct{ ID string }
		w := request(t, s, "POST", "/chats/self", uid, "", 200)
		if err := json.Unmarshal(w.Body.Bytes(), &out); err != nil || !strings.HasPrefix(out.ID, "self-") {
			t.Fatalf("open: %s %v", w.Body, err)
		}
		return out.ID
	}
	request(t, s, "POST", "/chats", "a", `{"email":"a@example.test"}`, 404)
	id := open("a")
	if open("a") != id || open("b") == id {
		t.Fatal("self chats are not unique per account")
	}
	path := "/chats/" + id
	var count int
	if err := s.db.QueryRow("SELECT COUNT(*) FROM participants WHERE chat_id=?", id).Scan(&count); err != nil || count != 1 {
		t.Fatalf("unexpected membership %d %v", count, err)
	}
	var owner string
	if err := s.db.QueryRow("SELECT user_id FROM participants WHERE chat_id=?", id).Scan(&owner); err != nil || owner != "a" {
		t.Fatalf("wrong owner %q %v", owner, err)
	}
	var rows []map[string]any
	w := request(t, s, "GET", "/chats", "a", "", 200)
	if err := json.Unmarshal(w.Body.Bytes(), &rows); err != nil || len(rows) != 3 || rows[0]["id"] != id || rows[0]["self"] != true || rows[0]["encrypted"] != true || rows[0]["group"] != false || rows[0]["name"] != "Message yourself" {
		t.Fatalf("chat list %s %v", w.Body, err)
	}
	if strings.Contains(request(t, s, "GET", "/chats", "b", "", 200).Body.String(), id) {
		t.Fatal("private chat exposed to another account")
	}
	for _, suffix := range []string{"/messages", "/devices"} {
		request(t, s, "GET", path+suffix, "b", "", 404)
	}
	request(t, s, "POST", path+"/messages", "b", `{"text":"intrusion"}`, 404)
	request(t, s, "GET", path+"/presence", "a", "", 404)
	request(t, s, "POST", path+"/calls", "a", `{"mode":"video"}`, 404)
	w = request(t, s, "GET", path+"/devices", "a", "", 200)
	var keys struct {
		Encrypted, Self bool
		Members []struct{ UserID string; Me bool }
		Devices []struct{ ID, UserID string }
	}
	if err := json.Unmarshal(w.Body.Bytes(), &keys); err != nil || !keys.Encrypted || !keys.Self || len(keys.Members) != 1 || keys.Members[0].UserID != "a" || !keys.Members[0].Me || len(keys.Devices) != 2 {
		t.Fatalf("private keys: %s %v", w.Body, err)
	}
	for _, device := range keys.Devices {
		if device.UserID != "a" { t.Fatal("foreign device") }
	}
	w = request(t, s, "POST", path+"/messages", "a", `{"text":"plaintext"}`, 400)
	if !strings.Contains(w.Body.String(), "E2EE_REQUIRED") { t.Fatal(w.Body.String()) }
	post := func(envelope, extra string, want int) string {
		t.Helper()
		w := request(t, s, "POST", path+"/messages", "a", `{"e2ee":`+envelope+extra+`}`, want)
		var out struct{ ID string }
		json.Unmarshal(w.Body.Bytes(), &out)
		return out.ID
	}
	post(fakeEnvelope(a, a, a2, b), "", 400)
	post(fakeEnvelope(a, a), "", 400)
	post(fakeEnvelope(b, b, a), "", 400)
	ownerStream, closeOwner, ok := s.events.subscribe("a", true)
	if !ok { t.Fatal("owner stream") }; defer closeOwner()
	otherStream, closeOther, ok := s.events.subscribe("b", true)
	if !ok { t.Fatal("other stream") }; defer closeOther()
	mid := post(fakeEnvelope(a, a, a2), "", 201)
	if len(ownerStream.queue) != 1 || ownerStream.queue[0].name != "message" || !strings.Contains(string(ownerStream.queue[0].data), id) || len(otherStream.queue) != 0 || otherStream.dirty {
		t.Fatal("private note did not stay on owner event stream")
	}
	if mid == "" { t.Fatal("missing message id") }
	w = request(t, s, "GET", path+"/messages", "a", "", 200)
	var messages []map[string]any
	if err := json.Unmarshal(w.Body.Bytes(), &messages); err != nil || len(messages) != 1 || messages[0]["id"] != mid || messages[0]["text"] != "" || messages[0]["e2ee"] == nil || messages[0]["isOwn"] != true || messages[0]["status"] != "sent" {
		t.Fatalf("private history: %s %v", w.Body, err)
	}
	w = request(t, s, "GET", path+"/messages/"+mid+"/info", "a", "", 200)
	var info struct{ Recipients []map[string]any }
	if err := json.Unmarshal(w.Body.Bytes(), &info); err != nil || len(info.Recipients) != 0 {
		t.Fatalf("fabricated recipients: %s %v", w.Body, err)
	}
	request(t, s, "PUT", path+"/messages/"+mid+"/flags", "a", `{"bookmarked":true}`, 200)
	if !strings.Contains(request(t, s, "GET", "/starred", "a", "", 200).Body.String(), "Message yourself") { t.Fatal("starred note missing") }
	if strings.Contains(request(t, s, "GET", "/starred", "b", "", 200).Body.String(), id) { t.Fatal("starred note leaked") }

	blob := uploadBlobAs(t, s, "a", id, "private-ciphertext", 201)
	uploadBlobAs(t, s, "b", id, "not authorized", 404)
	env := fakeEnvelope(a2, a, a2)
	post(env, `,"media":{"file":"`+blob+`","viewOnce":true}`, 400)
	file := post(env, `,"media":{"file":"`+blob+`"}`, 201)
	if request(t, s, "GET", path+"/messages/"+file+"/media", "a", "", 200).Body.String() != "private-ciphertext" { t.Fatal("private media mismatch") }
	request(t, s, "GET", path+"/messages/"+file+"/media", "b", "", 404)
	request(t, s, "POST", path+"/attachments?name=plain.txt", "a", "plain", 400)
	// Re-running migrations preserves notes and the direct/group membership view.
	if err := schema(s.db); err != nil { t.Fatal(err) }
	if open("a") != id { t.Fatal("migration changed chat ID") }
	request(t, s, "POST", path+"/delete-messages", "a", `{"scope":"clear","through":"`+file+`"}`, 200)
	if got := strings.TrimSpace(request(t, s, "GET", path+"/messages", "a", "", 200).Body.String()); got != "[]" { t.Fatalf("clear: %s", got) }
	if len(listFor(t, s, "a")) == 0 { t.Fatal("direct history affected") }
	if open("a") != id { t.Fatal("clear removed self chat") }
}
