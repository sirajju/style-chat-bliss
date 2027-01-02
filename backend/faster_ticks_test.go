package main

import (
	"context"
	"encoding/json"
	"net/http/httptest"
	"testing"
	"time"
)

func tickStream(s *server, id string) (*subscriber, func()) {
	c, release, _ := s.events.join(id, &subscriber{wake: make(chan struct{}, 1), typed: true, ticks: true})
	return c, release
}

// Whoever asked for receipts is told how far their messages got. Everyone else is told as before.
func TestReceiptEvents(t *testing.T) {
	s := fixture(t)
	a, ra := tickStream(s, "a")
	defer ra()
	older, ro, _ := s.events.subscribe("a", true)
	defer ro()
	b, rb := tickStream(s, "b")
	defer rb()
	outsider, rc := tickStream(s, "c")
	defer rc()
	status := func(id string) string {
		t.Helper()
		var rows []map[string]any
		json.Unmarshal(request(t, s, "GET", "/chats/ab/messages", "a", "", 200).Body.Bytes(), &rows)
		for _, row := range rows {
			if row["id"] == id {
				return row["status"].(string)
			}
		}
		t.Fatal("no message", id)
		return ""
	}
	expect := func(step, delivered, read string) {
		t.Helper()
		q, dirty := a.drain()
		if len(q) != 1 || dirty || q[0].name != "receipt" {
			t.Fatalf("%s: %v dirty=%v", step, q, dirty)
		}
		var x struct{ Chat, Delivered, Read string }
		if json.Unmarshal(q[0].data, &x) != nil || x.Chat != "ab" || x.Delivered != delivered || x.Read != read {
			t.Fatalf("%s: %s", step, q[0].data)
		}
		if q, dirty := older.drain(); len(q) != 0 || !dirty {
			t.Fatalf("%s: an older app must get a change", step)
		}
		if q, dirty := b.drain(); len(q) != 0 || !dirty {
			t.Fatalf("%s: the reader must get a change", step)
		}
		if q, dirty := outsider.drain(); len(q) != 0 || dirty {
			t.Fatalf("%s: an outsider heard of it", step)
		}
	}
	var sent struct{ ID string }
	json.Unmarshal(request(t, s, "POST", "/chats/ab/messages", "a", `{"text":"hello"}`, 201).Body.Bytes(), &sent)
	for _, c := range []*subscriber{a, older, b} {
		c.drain()
	}
	var before int64
	s.db.QueryRow("SELECT COALESCE((SELECT read_id FROM chat_receipts WHERE chat_id='ab' AND user_id='b'),0)").Scan(&before)

	request(t, s, "PUT", "/receipts/delivery", "b", `{"receipts":[{"chatId":"ab","messageId":"`+sent.ID+`"}]}`, 200)
	expect("delivered", sent.ID, itoa(before))
	if status(sent.ID) != "delivered" {
		t.Fatal(status(sent.ID))
	}
	// Again: nothing new, so nobody is told.
	request(t, s, "PUT", "/receipts/delivery", "b", `{"receipts":[{"chatId":"ab","messageId":"`+sent.ID+`"}]}`, 200)
	if q, dirty := a.drain(); len(q) != 0 || dirty {
		t.Fatal("told twice")
	}
	request(t, s, "PUT", "/chats/ab/receipt", "b", `{"messageId":"`+sent.ID+`","read":true}`, 200)
	expect("read", sent.ID, sent.ID)
	if status(sent.ID) != "read" {
		t.Fatal(status(sent.ID))
	}
}

// With read receipts off, the event must not give away what the message list hides.
func TestReceiptEventKeepsReadPrivate(t *testing.T) {
	s := fixture(t)
	request(t, s, "PUT", "/privacy/read-receipts", "b", `{"enabled":false}`, 200)
	var sent struct{ ID string }
	json.Unmarshal(request(t, s, "POST", "/chats/ab/messages", "a", `{"text":"hello"}`, 201).Body.Bytes(), &sent)
	a, ra := tickStream(s, "a")
	defer ra()
	request(t, s, "PUT", "/chats/ab/receipt", "b", `{"messageId":"`+sent.ID+`","read":true}`, 200)
	q, _ := a.drain()
	var x struct{ Delivered, Read string }
	if len(q) != 1 || json.Unmarshal(q[0].data, &x) != nil || x.Delivered != sent.ID || x.Read == sent.ID {
		t.Fatalf("%v", q)
	}
}

// openRecorder can have a deadline, without which stream() closes at once.
type openRecorder struct{ *httptest.ResponseRecorder }

func (openRecorder) SetWriteDeadline(time.Time) error { return nil }

// The address decides: only &ticks=1 brings receipts, and the version alone stays as it was.
func TestStreamAsksForTicks(t *testing.T) {
	s := fixture(t)
	for query, want := range map[string][2]bool{"": {false, false}, "?v=2": {true, false}, "?v=2&ticks=1": {true, true}} {
		ctx, stop := context.WithCancel(context.Background())
		done := make(chan struct{})
		go func() {
			defer close(done)
			s.stream(openRecorder{httptest.NewRecorder()}, httptest.NewRequest("GET", "/events"+query, nil).WithContext(ctx), user{ID: "a"})
		}()
		var got [2]bool
		for i := 0; i < 200; i++ {
			s.events.mu.Lock()
			n := 0
			for c := range s.events.clients["a"] {
				got, n = [2]bool{c.typed, c.ticks}, n+1
			}
			s.events.mu.Unlock()
			if n > 0 {
				break
			}
			time.Sleep(5 * time.Millisecond)
		}
		stop()
		<-done
		if got != want {
			t.Fatalf("%q: %v", query, got)
		}
	}
}

func itoa(n int64) string { b, _ := json.Marshal(n); return string(b) }

func TestPushBell(t *testing.T) {
	defer func(d time.Duration) { pushRest = d }(pushRest)
	pushRest = 400 * time.Millisecond
	b := newPushBell()
	waiting := 0
	next := func() bool {
		if waiting == 0 {
			return false
		}
		waiting--
		return true
	}
	took := func() time.Duration { start := time.Now(); b.round(next); return time.Since(start) }
	// Rung while idle: no waiting.
	b.ring(false)
	b.ring(false) // a second ring is never in the way
	if d := took(); d > 200*time.Millisecond {
		t.Fatal("a message waited", d)
	}
	// Just sent: a further message waits for the rest, a call doesn't.
	waiting = 2
	b.ring(false)
	if d := took(); d < 300*time.Millisecond || waiting != 0 {
		t.Fatal("no rest after a send", d, waiting)
	}
	waiting = 1
	b.ring(true)
	if d := took(); d > 200*time.Millisecond {
		t.Fatal("a call waited", d)
	}
	// Without a bell, as in a test server, it still goes by the clock and ringing does nothing.
	var none pushBell
	none.ring(false)
	none.ring(true)
}
