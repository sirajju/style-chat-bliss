package main

import (
	"encoding/json"
	"strings"
	"testing"
)

func TestSelectionAndClear(t *testing.T) {
	s := fixture(t)
	if _, err := s.db.Exec("DELETE FROM messages WHERE chat_id='ab'"); err != nil {
		t.Fatal(err)
	}
	a := sendText(t, s, "a", "hidden-one")
	b := sendText(t, s, "b", "hidden-two")
	endpoint := "/chats/ab/delete-messages"
	ids := `"ids":["` + a + `","` + b + `"]}`
	request(t, s, "POST", endpoint, "c", `{"scope":"me",`+ids, 404)
	request(t, s, "POST", endpoint, "a", `{"scope":"everyone",`+ids, 409)
	if listFor(t, s, "b")[a]["text"] != "hidden-one" {
		t.Fatal("partial deletion")
	}
	request(t, s, "POST", endpoint, "a", `{"scope":"me",`+ids, 200)
	if len(listFor(t, s, "a")) != 0 || len(listFor(t, s, "b")) != 2 {
		t.Fatal("incorrect visibility")
	}
	for _, w := range []string{
		request(t, s, "GET", "/chats", "a", "", 200).Body.String(),
		request(t, s, "POST", "/chats/ab/search", "a", `{"query":"hidden"}`, 200).Body.String(),
	} {
		if strings.Contains(w, "hidden-") {
			t.Fatal(w)
		}
	}
	last := sendText(t, s, "b", "survives")
	request(t, s, "POST", endpoint, "b", `{"scope":"clear","through":"`+b+`"}`, 200)
	if m := listFor(t, s, "b"); len(m) != 1 || m[last] == nil {
		t.Fatal(m)
	}
	other := sendText(t, s, "b", "another")
	request(t, s, "POST", endpoint, "b", `{"scope":"everyone","ids":["`+last+`","`+other+`"]}`, 200)
	if m := listFor(t, s, "a"); m[last]["deleted"] != true || m[other]["deleted"] != true {
		t.Fatal(m)
	}
}

func TestCallTimeline(t *testing.T) {
	s := fixture(t)
	if _, err := s.db.Exec("DELETE FROM messages WHERE chat_id='ab'"); err != nil {
		t.Fatal(err)
	}
	var call callState
	w := request(t, s, "POST", "/chats/ab/calls", "a", `{"mode":"video"}`, 201)
	if err := json.Unmarshal(w.Body.Bytes(), &call); err != nil {
		t.Fatal(err)
	}
	check := func(uid, outcome string) {
		t.Helper()
		rows := listFor(t, s, uid)
		if len(rows) != 1 {
			t.Fatal(rows)
		}
		for _, m := range rows {
			if m["text"] != "video call · "+outcome || m["system"] != "call:"+call.ID || m["isOwn"] != (uid == "a") {
				t.Fatal(m)
			}
		}
	}
	check("b", "ringing")
	request(t, s, "POST", "/calls/"+call.ID+"/signals", "b", `{"kind":"decline"}`, 200)
	check("a", "declined")
	check("b", "declined")
}
