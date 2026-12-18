package main

import "testing"

func woke(c *subscriber) bool {
	select {
	case <-c.wake:
		return true
	default:
		return false
	}
}

func TestEventHubIsolationAndBounds(t *testing.T) {
	var h eventHub
	a, done, ok := h.subscribe("a", false)
	if !ok {
		t.Fatal("subscribe")
	}
	defer done()
	b, doneB, ok := h.subscribe("b", false)
	if !ok {
		t.Fatal("subscribe b")
	}
	defer doneB()
	for i := 0; i < 100; i++ {
		h.notify("a")
	}
	if !woke(a) {
		t.Fatal("missing event")
	}
	if woke(a) {
		t.Fatal("not coalesced")
	}
	if q, dirty := a.drain(); len(q) != 0 || !dirty {
		t.Fatalf("drain %v %v", q, dirty)
	}
	if woke(b) {
		t.Fatal("cross-user event")
	}
	for i := 0; i < 3; i++ {
		_, release, ok := h.subscribe("a", false)
		if !ok {
			t.Fatal("early limit")
		}
		defer release()
	}
	if _, _, ok := h.subscribe("a", false); ok {
		t.Fatal("limit bypass")
	}
	done()
	done()
	if h.total != 4 {
		t.Fatalf("release count %d", h.total)
	}
}

func TestEventHubTypedDelivery(t *testing.T) {
	var h eventHub
	typed, done, _ := h.subscribe("a", true)
	defer done()
	legacy, doneL, _ := h.subscribe("a", false)
	defer doneL()
	if on, ty := h.listening("a"); !on || !ty {
		t.Fatal("listening")
	}
	if on, _ := h.listening("z"); on {
		t.Fatal("phantom listener")
	}
	h.publish("a", event{"message", []byte(`{"n":1}`)})
	h.publish("a", event{"message", []byte(`{"n":2}`)})
	if !woke(typed) || !woke(legacy) {
		t.Fatal("not woken")
	}
	if q, dirty := typed.drain(); len(q) != 2 || dirty || string(q[1].data) != `{"n":2}` {
		t.Fatalf("typed got %v %v", q, dirty)
	}
	if q, dirty := legacy.drain(); len(q) != 0 || !dirty {
		t.Fatalf("legacy got %v %v", q, dirty)
	}
	for i := 0; i < maxQueued+5; i++ {
		h.publish("a", event{"message", []byte(`{}`)})
	}
	if q, dirty := typed.drain(); len(q) > maxQueued || !dirty {
		t.Fatalf("overflow kept %d events, dirty %v", len(q), dirty)
	}
}
