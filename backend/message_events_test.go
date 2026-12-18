package main

import (
	"encoding/json"
	"testing"
)

type messageEvent struct {
	Chat    string         `json:"chat"`
	Op      string         `json:"op"`
	ID      string         `json:"id"`
	Message map[string]any `json:"message"`
}

func nextEvent(t *testing.T, c *subscriber) messageEvent {
	t.Helper()
	q, _ := c.drain()
	if len(q) != 1 || q[0].name != "message" {
		t.Fatalf("want one message event, got %d", len(q))
	}
	var e messageEvent
	if err := json.Unmarshal(q[0].data, &e); err != nil {
		t.Fatal(err)
	}
	return e
}

func TestTypedMessageEvents(t *testing.T) {
	s := fixture(t)
	a, ra, _ := s.events.subscribe("a", true)
	defer ra()
	b, rb, _ := s.events.subscribe("b", true)
	defer rb()
	legacy, rl, _ := s.events.subscribe("b", false)
	defer rl()
	outsider, rc, _ := s.events.subscribe("c", true)
	defer rc()

	w := request(t, s, "POST", "/chats/ab/messages", "a", `{"text":"hello","replyId":"3"}`, 201)
	var sent struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &sent)

	ea, eb := nextEvent(t, a), nextEvent(t, b)
	if ea.Op != "new" || ea.Chat != "ab" || ea.ID != sent.ID || ea.Message["isOwn"] != true || ea.Message["text"] != "hello" {
		t.Fatalf("sender view %+v", ea)
	}
	if eb.Message["isOwn"] != false || eb.Message["id"] != sent.ID {
		t.Fatalf("recipient view %+v", eb)
	}
	if reply, _ := eb.Message["replyTo"].(map[string]any); reply["sender"] != "You" {
		t.Fatalf("recipient quote should name them as You: %+v", eb.Message["replyTo"])
	}
	if q, dirty := legacy.drain(); len(q) != 0 || !dirty {
		t.Fatal("legacy stream must get a change signal")
	}
	if q, dirty := outsider.drain(); len(q) != 0 || dirty {
		t.Fatal("non-participant received an event")
	}

	request(t, s, "PATCH", "/chats/ab/messages/"+sent.ID, "a", `{"text":"hello!"}`, 200)
	if e := nextEvent(t, b); e.Op != "edit" || e.Message["text"] != "hello!" || e.Message["edited"] != true {
		t.Fatalf("edit %+v", e)
	}
	nextEvent(t, a)

	request(t, s, "DELETE", "/chats/ab/messages/"+sent.ID, "a", "", 200)
	if e := nextEvent(t, b); e.Op != "delete" || e.ID != sent.ID || e.Message["deleted"] != true || e.Message["text"] != "" {
		t.Fatalf("delete %+v", e)
	}

	// The list endpoint returns oldest first, the deleted message as a tombstone.
	list := request(t, s, "GET", "/chats/ab/messages", "b", "", 200)
	var rows []map[string]any
	json.Unmarshal(list.Body.Bytes(), &rows)
	if len(rows) != 5 || rows[0]["id"] != "1" || rows[3]["id"] != "5" || rows[2]["isOwn"] != true || rows[4]["deleted"] != true {
		t.Fatalf("list %v", rows)
	}
}
