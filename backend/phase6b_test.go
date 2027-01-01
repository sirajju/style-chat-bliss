package main

import (
	"context"
	"encoding/json"
	"strings"
	"testing"
)

func uploadBlobAs(t *testing.T, s *server, uid, chat, body string, want int) string {
	t.Helper()
	w := request(t, s, "POST", "/chats/"+chat+"/blobs", uid, body, want)
	var out struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &out)
	return out.ID
}

func TestE2EEMedia(t *testing.T) {
	s := fixture(t)
	da, db := addDevice(t, s, "a", 201), addDevice(t, s, "b", 201)
	env := fakeEnvelope(da, da, db)
	sendMedia := func(uid, media string, want int) string {
		w := request(t, s, "POST", "/chats/ab/messages", uid, `{"e2ee":`+env+`,"media":`+media+`}`, want)
		var out struct{ ID string }
		json.Unmarshal(w.Body.Bytes(), &out)
		return out.ID
	}

	uploadBlobAs(t, s, "c", "ab", "x", 404) // not a member
	uploadBlobAs(t, s, "a", "ab", "", 400)
	cipher := "\x89PNG pretend this is ciphertext"
	file := uploadBlobAs(t, s, "a", "ab", cipher, 201)
	thumb := uploadBlobAs(t, s, "a", "ab", "thumb-ciphertext", 201)
	bobs := uploadBlobAs(t, s, "b", "ab", "bob", 201)

	// Media needs an envelope, a valid shape, and the caller's own pending blobs.
	request(t, s, "POST", "/chats/ab/messages", "a", `{"text":"hi","media":{"file":"`+file+`"}}`, 400)
	sendMedia("a", `{"file":"`+bobs+`"}`, 400)
	sendMedia("a", `{"file":"`+file+`","kind":"poster"}`, 400)
	sendMedia("a", `{"file":"`+file+`","thumb":"`+thumb+`","viewOnce":true}`, 400)
	sendMedia("a", `{"file":"`+file+`","thumb":"`+file+`"}`, 400)
	id := sendMedia("a", `{"file":"`+file+`","thumb":"`+thumb+`"}`, 201)
	sendMedia("a", `{"file":"`+file+`"}`, 400) // already claimed

	att, _ := listFor(t, s, "b")[id]["attachment"].(map[string]any)
	if att == nil || att["encrypted"] != true || att["thumb"] != true || att["mime"] != nil || att["name"] != "Encrypted file" {
		t.Fatalf("listed attachment: %v", att)
	}
	var stored string
	s.db.QueryRow("SELECT mime FROM media WHERE id=?", file).Scan(&stored)
	if stored != e2eeMime {
		t.Fatalf("stored mime %q", stored)
	}
	// Served as opaque bytes, unchanged, to members only.
	w := request(t, s, "GET", "/chats/ab/messages/"+id+"/media", "b", "", 200)
	if w.Body.String() != cipher || w.Header().Get("Content-Type") != "application/octet-stream" {
		t.Fatalf("served %q as %q", w.Body.String(), w.Header().Get("Content-Type"))
	}
	if request(t, s, "GET", "/chats/ab/messages/"+id+"/media?thumb=1", "b", "", 200).Body.String() != "thumb-ciphertext" {
		t.Fatal("thumbnail")
	}
	request(t, s, "GET", "/chats/ab/messages/"+id+"/media", "c", "", 404)

	// Plain media is refused once the chat is encrypted.
	w = request(t, s, "POST", "/chats/ab/attachments?name=p.txt", "b", "plain file", 400)
	if !strings.Contains(w.Body.String(), "E2EE_REQUIRED") {
		t.Fatal(w.Body.String())
	}
	request(t, s, "POST", "/chats/ab/stickers", "b", string(pngBytes(t, 128, 128)), 400)
	request(t, s, "POST", "/chats/ac/attachments?name=p.txt", "a", "plain file", 201) // other chats unaffected

	// Encrypted view once: one open per recipient, never for the sender.
	once := uploadBlobAs(t, s, "a", "ab", "once-ciphertext", 201)
	oid := sendMedia("a", `{"file":"`+once+`","viewOnce":true}`, 201)
	att, _ = listFor(t, s, "b")[oid]["attachment"].(map[string]any)
	if att["viewOnce"] != true || att["encrypted"] != true || att["size"] != nil {
		t.Fatalf("view once listed: %v", att)
	}
	request(t, s, "GET", "/chats/ab/messages/"+oid+"/media", "b", "", 404)
	request(t, s, "POST", "/chats/ab/messages/"+oid+"/view", "a", "", 403)
	if request(t, s, "POST", "/chats/ab/messages/"+oid+"/view", "b", "", 200).Body.String() != "once-ciphertext" {
		t.Fatal("view once body")
	}
	request(t, s, "POST", "/chats/ab/messages/"+oid+"/view", "b", "", 410)
	// Once its file is erased it is still an encrypted, opened message: the apps refuse one that stops saying so.
	if err := s.purgeViewOnce(context.Background()); err != nil {
		t.Fatal(err)
	}
	for _, who := range []string{"a", "b"} {
		att, _ = listFor(t, s, who)[oid]["attachment"].(map[string]any)
		if att["viewOnce"] != true || att["encrypted"] != true || who == "b" && att["opened"] != true || who == "a" && att["openedCount"] != float64(1) {
			t.Fatalf("erased view once as %s sees it: %v", who, att)
		}
	}

	// Stickers and GIFs keep their kind.
	st := uploadBlobAs(t, s, "a", "ab", "sticker-ciphertext", 201)
	sid := sendMedia("a", `{"file":"`+st+`","kind":"sticker"}`, 201)
	if att, _ := listFor(t, s, "a")[sid]["attachment"].(map[string]any); att["kind"] != "sticker" {
		t.Fatalf("sticker: %v", att)
	}

	// Deleting purges the blobs like any media.
	request(t, s, "DELETE", "/chats/ab/messages/"+id+"", "a", "", 200)
	request(t, s, "GET", "/chats/ab/messages/"+id+"/media", "b", "", 404)
}

func TestE2EEBlobLimits(t *testing.T) {
	s := fixture(t)
	for i := 0; i < maxBlobPending; i++ {
		uploadBlobAs(t, s, "a", "ab", "x", 201)
	}
	uploadBlobAs(t, s, "a", "ab", "x", 429)
	uploadBlobAs(t, s, "b", "ab", "x", 201) // per user
}
