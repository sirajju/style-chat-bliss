package main

import (
	"encoding/json"
	"testing"
)

func TestCountdown(t *testing.T) {
	s := fixture(t)
	path := "/chats/ab/countdown"
	if chatField(t, s, "a", "ab", "countdown") != "0" {
		t.Fatal("a chat starts without a countdown")
	}
	write := func(text string) string {
		var m struct{ ID string }
		if err := json.Unmarshal(request(t, s, "POST", "/chats/ab/messages", "a", `{"text":"`+text+`"}`, 201).Body.Bytes(), &m); err != nil || m.ID == "" {
			t.Fatal("not sent", err)
		}
		return m.ID
	}
	id := write("Trip")
	request(t, s, "PUT", path, "", `{"message":"`+id+`","who":6}`, 401)
	request(t, s, "PUT", path, "c", `{"message":"`+id+`","who":6}`, 404)
	request(t, s, "PUT", path, "a", `{"message":"x","who":6}`, 400)
	request(t, s, "PUT", path, "a", `{"message":"`+id+`","who":100}`, 400)
	request(t, s, "PUT", path, "a", `{"message":"99999","who":1}`, 404)
	request(t, s, "PUT", path, "b", `{"message":"`+id+`","who":6}`, 200)
	for _, uid := range []string{"a", "b"} {
		if chatField(t, s, uid, "ab", "countdown") != id || chatField(t, s, uid, "ab", "countdownWho") != 6.0 {
			t.Fatalf("%s does not see it", uid)
		}
	}
	// It shares a row with the timer and the style, and leaves them alone.
	request(t, s, "PUT", "/chats/ab/style", "a", `{"style":151}`, 200)
	request(t, s, "PUT", path, "a", `{"message":"0","who":0}`, 200)
	if chatField(t, s, "b", "ab", "countdown") != "0" || chatField(t, s, "b", "ab", "sharedStyle") != 151.0 {
		t.Fatal("taking it away changed something else")
	}
	request(t, s, "PUT", path, "a", `{"message":"`+id+`","who":2}`, 200)
	if _, err := s.db.Exec("INSERT INTO message_hidden(user_id,message_id) VALUES('b',?)", id); err != nil {
		t.Fatal(err)
	}
	if chatField(t, s, "b", "ab", "countdown") != "0" || chatField(t, s, "a", "ab", "countdown") != id {
		t.Fatal("cleared for one person only")
	}
	if _, err := s.db.Exec("UPDATE messages SET deleted=1 WHERE id=?", id); err != nil {
		t.Fatal(err)
	}
	if chatField(t, s, "a", "ab", "countdown") != "0" {
		t.Fatal("a deleted message still counts down")
	}
	request(t, s, "POST", "/chats/ab/block", "b", "", 200)
	request(t, s, "PUT", path, "a", `{"message":"0","who":0}`, 403)
}
