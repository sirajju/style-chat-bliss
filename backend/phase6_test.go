package main

import (
	"context"
	"crypto/ecdh"
	"crypto/rand"
	"encoding/base64"
	"encoding/json"
	"strings"
	"testing"
)

func pubKey(t *testing.T) string {
	t.Helper()
	k, err := ecdh.P256().GenerateKey(rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	return base64.RawURLEncoding.EncodeToString(k.PublicKey().Bytes())
}

func randB64(n int) string {
	b := make([]byte, n)
	rand.Read(b)
	return base64.RawURLEncoding.EncodeToString(b)
}

func addDevice(t *testing.T, s *server, uid string, want int) string {
	t.Helper()
	w := request(t, s, "POST", "/devices", uid, `{"enc":"`+pubKey(t)+`","sig":"`+pubKey(t)+`","label":"Test browser"}`, want)
	var out struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &out)
	return out.ID
}

// fakeEnvelope has the right shape; the server cannot check the cryptography.
func fakeEnvelope(sender string, recipients ...string) string {
	keys := []string{}
	for _, d := range recipients {
		keys = append(keys, `{"d":"`+d+`","iv":"`+randB64(12)+`","w":"`+randB64(48)+`"}`)
	}
	return `{"v":1,"s":"` + sender + `","epk":"` + base64.RawURLEncoding.EncodeToString(append([]byte{4}, make([]byte, 64)...)) + `","iv":"` + randB64(12) + `","ct":"` + randB64(40) + `","k":[` + strings.Join(keys, ",") + `],"sig":"` + randB64(64) + `"}`
}

func TestE2EEDevices(t *testing.T) {
	s := fixture(t)
	request(t, s, "POST", "/devices", "a", `{"enc":"bad","sig":"bad"}`, 400)
	same := pubKey(t)
	request(t, s, "POST", "/devices", "a", `{"enc":"`+same+`","sig":"`+same+`"}`, 400)
	enc, sig := pubKey(t), pubKey(t)
	w := request(t, s, "POST", "/devices", "a", `{"enc":"`+enc+`","sig":"`+sig+`"}`, 201)
	var first struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &first)
	// Re-registering the same keys returns the same device.
	w = request(t, s, "POST", "/devices", "a", `{"enc":"`+enc+`","sig":"`+sig+`"}`, 200)
	if !strings.Contains(w.Body.String(), first.ID) {
		t.Fatalf("re-register: %s", w.Body.String())
	}
	// First device: no security notice.
	for _, m := range listFor(t, s, "b") {
		if m["system"] != nil {
			t.Fatalf("unexpected notice on first device: %v", m)
		}
	}
	addDevice(t, s, "b", 201)
	// A second device for a is a key change: notice in a's chats.
	second := addDevice(t, s, "a", 201)
	notices := 0
	for _, m := range listFor(t, s, "b") {
		if m["system"] == "security:a" {
			notices++
			if !strings.Contains(m["text"].(string), "security code changed") {
				t.Fatalf("notice text: %v", m["text"])
			}
		}
	}
	if notices != 1 {
		t.Fatalf("want 1 security notice, got %d", notices)
	}
	w = request(t, s, "GET", "/devices", "a", "", 200)
	if strings.Count(w.Body.String(), `"id"`) != 2 {
		t.Fatalf("devices: %s", w.Body.String())
	}
	// Chat device list: participants only, includes everyone's keys.
	request(t, s, "GET", "/chats/ab/devices", "c", "", 404)
	w = request(t, s, "GET", "/chats/ab/devices", "b", "", 200)
	var cd struct {
		Encrypted bool
		Members   []map[string]any
		Devices   []map[string]any
	}
	json.Unmarshal(w.Body.Bytes(), &cd)
	if len(cd.Members) != 2 || len(cd.Devices) != 3 || cd.Encrypted {
		t.Fatalf("chat devices: %s", w.Body.String())
	}
	// Unlink: only own devices; revoked stays listed (old messages verify) but flagged.
	request(t, s, "DELETE", "/devices/"+second, "b", "", 404)
	request(t, s, "DELETE", "/devices/"+second, "a", "", 200)
	w = request(t, s, "GET", "/chats/ab/devices", "b", "", 200)
	if !strings.Contains(w.Body.String(), `"revoked":true`) {
		t.Fatalf("revoked not flagged: %s", w.Body.String())
	}
	// A revoked device's keys cannot come back.
	request(t, s, "POST", "/devices", "a", `{"enc":"`+enc+`","sig":"`+sig+`"}`, 200)
}

func TestE2EEMessages(t *testing.T) {
	s := fixture(t)
	da, db, dc := addDevice(t, s, "a", 201), addDevice(t, s, "b", 201), addDevice(t, s, "c", 201)
	post := func(uid, env string, want int) string {
		w := request(t, s, "POST", "/chats/ab/messages", uid, `{"e2ee":`+env+`}`, want)
		var out struct{ ID string }
		json.Unmarshal(w.Body.Bytes(), &out)
		return out.ID
	}
	post("a", fakeEnvelope(db, da, db), 400)     // not a's device
	post("a", fakeEnvelope(da, da, db, dc), 400) // c is not in this chat
	post("a", fakeEnvelope(da, db), 400)         // sender can't read it back
	post("a", `{"v":2}`, 400)                    // wrong shape
	request(t, s, "POST", "/chats/ab/messages", "a", `{"text":"x","e2ee":`+fakeEnvelope(da, da, db)+`}`, 400)
	id := post("a", fakeEnvelope(da, da, db), 201)

	m := listFor(t, s, "b")[id]
	if m["text"] != "" || m["e2ee"] == nil {
		t.Fatalf("encrypted message as listed: %v", m)
	}
	var body string
	s.db.QueryRow("SELECT body FROM messages WHERE id=?", id).Scan(&body)
	if body != "" {
		t.Fatalf("server stored plaintext body %q", body)
	}
	// No downgrade once encrypted.
	w := request(t, s, "POST", "/chats/ab/messages", "b", `{"text":"plain"}`, 400)
	if !strings.Contains(w.Body.String(), "E2EE_REQUIRED") {
		t.Fatal(w.Body.String())
	}
	request(t, s, "PATCH", "/chats/ab/messages/3", "b", `{"text":"plain edit"}`, 400)
	// Other chats are unaffected.
	request(t, s, "POST", "/chats/ac/messages", "a", `{"text":"still plain"}`, 201)

	// Encrypted edit; quote of an encrypted message carries its envelope.
	request(t, s, "PATCH", "/chats/ab/messages/"+id, "a", `{"e2ee":`+fakeEnvelope(da, da, db)+`}`, 200)
	request(t, s, "PATCH", "/chats/ab/messages/"+id, "b", `{"e2ee":`+fakeEnvelope(db, da, db)+`}`, 404)
	if listFor(t, s, "b")[id]["edited"] != true {
		t.Fatal("edit flag missing")
	}
	w = request(t, s, "POST", "/chats/ab/messages", "b", `{"replyId":"`+id+`","e2ee":`+fakeEnvelope(db, da, db)+`}`, 201)
	var reply struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &reply)
	quote, _ := listFor(t, s, "a")[reply.ID]["replyTo"].(map[string]any)
	if quote == nil || quote["e2ee"] == nil || quote["text"] != "" {
		t.Fatalf("quote: %v", quote)
	}

	// Chat list: encrypted flag and the latest envelope for the preview.
	w = request(t, s, "GET", "/chats", "a", "", 200)
	var chats []map[string]any
	json.Unmarshal(w.Body.Bytes(), &chats)
	for _, c := range chats {
		switch c["id"] {
		case "ab":
			if c["encrypted"] != true || c["lastE2ee"] == nil || c["lastMessage"] != "" {
				t.Fatalf("ab in list: %v", c)
			}
		case "ac":
			if c["encrypted"] != false || c["lastE2ee"] != nil {
				t.Fatalf("ac in list: %v", c)
			}
		}
	}

	// Revoked devices can no longer receive.
	request(t, s, "DELETE", "/devices/"+db, "b", "", 200)
	post("a", fakeEnvelope(da, da, db), 400)

	// Reporting an encrypted message stores what the reporter saw.
	request(t, s, "POST", "/chats/ab/messages/"+id+"/report", "b", `{"reason":"Spam","text":"buy now"}`, 200)
	var reported string
	s.db.QueryRow("SELECT reported_text FROM reports WHERE message_id=?", id).Scan(&reported)
	if reported != "buy now" {
		t.Fatalf("reported text %q", reported)
	}

	// Deleting for everyone and purging erase the envelope.
	request(t, s, "DELETE", "/chats/ab/messages/"+id, "a", "", 200)
	var env *string
	s.db.Exec("UPDATE messages SET deleted_at=1 WHERE id=?", id)
	if _, err := s.purgeDeleted(context.Background()); err != nil {
		t.Fatal(err)
	}
	s.db.QueryRow("SELECT e2ee FROM messages WHERE id=?", id).Scan(&env)
	if env != nil {
		t.Fatalf("envelope survived purge: %s", *env)
	}
}
