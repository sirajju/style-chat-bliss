package main

import (
	"encoding/json"
	"strings"
	"testing"
)

func TestMessageStyles(t *testing.T) {
	s := fixture(t)
	for _, bad := range []string{
		`{"text":"hi","fx":{}}`,
		`{"text":"hi","fx":{"s":"comic-sans"}}`,
		`{"text":"hi","fx":{"e":"explode"}}`,
		`{"text":"hi","fx":{"s":"neon","x":1}}`,
		`{"text":"hi","fx":"neon"}`,
	} {
		request(t, s, "POST", "/chats/ab/messages", "a", bad, 400)
	}
	w := request(t, s, "POST", "/chats/ab/messages", "a", `{"text":"Happy birthday!","fx":{"s":"neon","e":"balloons"}}`, 201)
	var out map[string]any
	json.Unmarshal(w.Body.Bytes(), &out)
	fx, _ := out["fx"].(map[string]any)
	if fx["s"] != "neon" || fx["e"] != "balloons" {
		t.Fatalf("send: %v", out)
	}
	id := out["id"].(string)
	m := listFor(t, s, "b")[id]
	if got, _ := m["fx"].(map[string]any); got["s"] != "neon" || got["e"] != "balloons" {
		t.Fatalf("listing: %v", m)
	}
	request(t, s, "POST", "/chats/ab/messages", "a", `{"text":"plain"}`, 201)
	for _, m := range listFor(t, s, "a") {
		if m["text"] == "plain" && m["fx"] != nil {
			t.Fatalf("plain message has fx: %v", m)
		}
	}
	// Encrypted messages carry styles in the envelope, never beside it.
	request(t, s, "POST", "/chats/ab/messages", "a", `{"e2ee":{"v":1},"fx":{"e":"confetti"}}`, 400)
}

func TestStickerReactions(t *testing.T) {
	s := fixture(t)
	art := pngOf(t, 128, 128)
	id := idOf(t, request(t, s, "POST", "/stickers", "a", art, 201))
	path := "/chats/ab/messages/3/reaction"

	// Only your own stickers, and only real ids.
	request(t, s, "PUT", path, "b", `{"emoji":"sticker:`+id+`"}`, 400)
	request(t, s, "PUT", path, "a", `{"emoji":"sticker:../../x"}`, 400)
	request(t, s, "PUT", path, "a", `{"emoji":"sticker:"}`, 400)

	w := request(t, s, "PUT", path, "a", `{"emoji":"sticker:`+id+`"}`, 200)
	var out map[string]string
	json.Unmarshal(w.Body.Bytes(), &out)
	key, ok := strings.CutPrefix(out["emoji"], "sticker:")
	if !ok || !stickerKeyPattern.MatchString(key) {
		t.Fatalf("stored reaction: %v", out)
	}
	got := reactionsOf(t, s, "b", "3")
	if len(got) != 1 || got[0]["emoji"] != out["emoji"] {
		t.Fatalf("b sees %v", got)
	}

	// Chat members can load the picture; outsiders and unknown keys can't.
	img := request(t, s, "GET", "/reaction-stickers/"+key, "b", "", 200)
	if img.Header().Get("Content-Type") != "image/png" || img.Body.Len() == 0 {
		t.Fatalf("image: %v", img.Header())
	}
	request(t, s, "GET", "/reaction-stickers/"+key, "c", "", 404)
	request(t, s, "GET", "/reaction-stickers/0123456789abcdef0123", "b", "", 404)
	request(t, s, "GET", "/reaction-stickers/BAD", "b", "", 404)

	// Removing the reaction also removes access.
	request(t, s, "PUT", path, "a", `{"emoji":""}`, 200)
	request(t, s, "GET", "/reaction-stickers/"+key, "b", "", 404)
}

func TestIdempotentSend(t *testing.T) {
	s := fixture(t)
	body := `{"text":"only once","clientId":"c-0123456789abcdef"}`
	first := request(t, s, "POST", "/chats/ab/messages", "a", body, 201)
	again := request(t, s, "POST", "/chats/ab/messages", "a", body, 200)
	var a, b map[string]any
	json.Unmarshal(first.Body.Bytes(), &a)
	json.Unmarshal(again.Body.Bytes(), &b)
	if a["id"] != b["id"] || b["duplicate"] != true || a["clientId"] != "c-0123456789abcdef" {
		t.Fatalf("retry: %v then %v", a, b)
	}
	n := 0
	for _, m := range listFor(t, s, "b") {
		if m["text"] == "only once" {
			n++
			if m["clientId"] != nil {
				t.Fatalf("recipient sees clientId: %v", m)
			}
		}
	}
	if n != 1 {
		t.Fatalf("stored %d copies", n)
	}
	if m := listFor(t, s, "a")[a["id"].(string)]; m["clientId"] != "c-0123456789abcdef" {
		t.Fatalf("sender listing: %v", m)
	}
	// The same clientId from another sender is a different message.
	request(t, s, "POST", "/chats/ab/messages", "b", body, 201)
	request(t, s, "POST", "/chats/ab/messages", "a", `{"text":"x","clientId":"bad id!"}`, 400)
}
