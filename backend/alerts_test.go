package main

import (
	"encoding/json"
	"testing"
)

func TestIncomingAlertCursor(t *testing.T) {
	s := fixture(t)
	check := func(want string) {
		t.Helper()
		w := request(t, s, "GET", "/chats", "b", "", 200)
		var chats []struct {
			LastIncomingID string `json:"lastIncomingId"`
		}
		if err := json.Unmarshal(w.Body.Bytes(), &chats); err != nil || len(chats) != 1 || chats[0].LastIncomingID != want {
			t.Fatalf("want incoming %s, got %s", want, w.Body)
		}
	}
	check("5")
	request(t, s, "PUT", "/chats/ab/receipt", "b", `{"messageId":"5","read":true}`, 200)
	check("5")
	request(t, s, "POST", "/chats/ab/messages", "b", `{"text":"outgoing"}`, 201)
	check("5")
	request(t, s, "POST", "/chats/ab/messages", "a", `{"text":"incoming"}`, 201)
	check("7")
}
