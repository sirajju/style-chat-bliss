package main

import (
	"encoding/json"
	"testing"
)

func TestCards(t *testing.T) {
	s := fixture(t)
	post := func(body string, want int) map[string]any {
		t.Helper()
		w := request(t, s, "POST", "/chats/ab/messages", "a", body, want)
		var out map[string]any
		json.Unmarshal(w.Body.Bytes(), &out)
		return out
	}
	for _, bad := range []string{
		`{"card":{"type":"location","lat":91,"lng":0}}`,
		`{"card":{"type":"location","lat":10}}`,
		`{"card":{"type":"location","lat":10,"lng":20,"name":"x"}}`,
		`{"card":{"type":"location","lat":10,"lng":20,"extra":1}}`,
		`{"card":{"type":"contact","name":"Ben"}}`,
		`{"card":{"type":"contact","name":"","email":"b@example.test"}}`,
		`{"card":{"type":"contact","name":"Ben","phone":"call me"}}`,
		`{"card":{"type":"contact","name":"Ben","email":"not-an-email"}}`,
		`{"card":{"type":"poll"}}`,
		`{"card":"x"}`,
	} {
		post(bad, 400)
	}

	loc := post(`{"card":{"type":"location","lat":9.93123456789,"lng":76.2673041,"acc":12.4,"label":" Fort Kochi "}}`, 201)
	card := loc["card"].(map[string]any)
	if card["lat"] != 9.9312346 || card["acc"] != 12.0 || card["label"] != "Fort Kochi" || loc["text"] != "" {
		t.Fatalf("location: %v", loc)
	}
	post(`{"text":"my number","card":{"type":"contact","name":"Ben Thomas","phone":"+91 98765 43210","email":"B@Example.test"}}`, 201)

	// Listing, chat previews and reply quotes.
	w := request(t, s, "GET", "/chats/ab/messages", "b", "", 200)
	var msgs []map[string]any
	json.Unmarshal(w.Body.Bytes(), &msgs)
	var contact map[string]any
	for _, m := range msgs {
		if c, ok := m["card"].(map[string]any); ok && c["type"] == "contact" {
			contact = m
		}
	}
	if contact == nil || contact["text"] != "my number" || contact["card"].(map[string]any)["email"] != "b@example.test" {
		t.Fatalf("contact: %v", msgs)
	}
	if c := findChatPreview(t, s, "b", "ab"); c != "my number" {
		t.Fatalf("preview: %q", c)
	}
	post(`{"card":{"type":"location","lat":1,"lng":2}}`, 201)
	if c := findChatPreview(t, s, "b", "ab"); c != "📍 Location" {
		t.Fatalf("preview: %q", c)
	}
	locID := loc["id"].(string)
	request(t, s, "POST", "/chats/ab/messages", "b", `{"text":"on my way","replyId":"`+locID+`"}`, 201)
	w = request(t, s, "GET", "/chats/ab/messages", "a", "", 200)
	json.Unmarshal(w.Body.Bytes(), &msgs)
	last := msgs[len(msgs)-1]
	if r := last["replyTo"].(map[string]any); r["text"] != "📍 Fort Kochi" {
		t.Fatalf("reply quote: %v", r)
	}

	// Cards can't ride alongside an envelope or encrypted media.
	post(`{"e2ee":{"v":1},"card":{"type":"location","lat":1,"lng":2}}`, 400)
}

func findChatPreview(t *testing.T, s *server, uid, chat string) string {
	t.Helper()
	w := request(t, s, "GET", "/chats", uid, "", 200)
	var list []struct{ ID, LastMessage string }
	json.Unmarshal(w.Body.Bytes(), &list)
	for _, c := range list {
		if c.ID == chat {
			return c.LastMessage
		}
	}
	t.Fatalf("chat %s missing", chat)
	return ""
}
