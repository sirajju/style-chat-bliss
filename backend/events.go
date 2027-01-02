package main

import (
	"context"
	"encoding/json"
	"fmt"
	"log"
	"net/http"
	"strconv"
	"sync"
	"time"
)

// maxQueued bounds typed events held for one slow stream. On overflow the queue
// collapses into a single "change", so the client resynchronises; a slow
// subscriber never blocks a writer.
const maxQueued = 32

type event struct {
	name string
	data []byte
}

type subscriber struct {
	wake  chan struct{}
	typed bool // the client asked for typed events (/events?v=2)
	ticks bool // and for receipts as events of their own (&ticks=1)
	mu    sync.Mutex
	queue []event
	dirty bool // a coalesced "change" is due
}

func (c *subscriber) push(e *event) {
	c.mu.Lock()
	switch {
	case e == nil || !c.typed || e.name == "receipt" && !c.ticks:
		c.dirty = true
	case len(c.queue) >= maxQueued:
		c.queue, c.dirty = nil, true
	default:
		c.queue = append(c.queue, *e)
	}
	c.mu.Unlock()
	select {
	case c.wake <- struct{}{}:
	default:
	}
}

func (c *subscriber) drain() ([]event, bool) {
	c.mu.Lock()
	defer c.mu.Unlock()
	q, d := c.queue, c.dirty
	c.queue, c.dirty = nil, false
	return q, d
}

type eventHub struct {
	mu      sync.Mutex
	clients map[string]map[*subscriber]struct{}
	total   int
}

func (h *eventHub) subscribe(id string, typed bool) (*subscriber, func(), bool) {
	return h.join(id, &subscriber{wake: make(chan struct{}, 1), typed: typed})
}

func (h *eventHub) join(id string, c *subscriber) (*subscriber, func(), bool) {
	h.mu.Lock()
	defer h.mu.Unlock()
	if h.total >= 512 || len(h.clients[id]) >= 4 {
		return nil, nil, false
	}
	if h.clients == nil {
		h.clients = make(map[string]map[*subscriber]struct{})
	}
	if h.clients[id] == nil {
		h.clients[id] = make(map[*subscriber]struct{})
	}
	h.clients[id][c] = struct{}{}
	h.total++
	var once sync.Once
	return c, func() {
		once.Do(func() {
			h.mu.Lock()
			defer h.mu.Unlock()
			delete(h.clients[id], c)
			h.total--
			if len(h.clients[id]) == 0 {
				delete(h.clients, id)
			}
		})
	}, true
}

// notify sends a coalesced "change" (refetch) signal to every stream of each user.
func (h *eventHub) notify(ids ...string) {
	h.mu.Lock()
	defer h.mu.Unlock()
	for _, id := range ids {
		for c := range h.clients[id] {
			c.push(nil)
		}
	}
}

// publish queues a typed event for one user; legacy streams get a "change".
func (h *eventHub) publish(id string, e event) {
	h.mu.Lock()
	defer h.mu.Unlock()
	for c := range h.clients[id] {
		c.push(&e)
	}
}

// listening reports whether the user has any stream, and any typed stream.
func (h *eventHub) listening(id string) (on, typed bool) {
	h.mu.Lock()
	defer h.mu.Unlock()
	for c := range h.clients[id] {
		on = true
		typed = typed || c.typed
	}
	return
}

func (s *server) notifyChat(ctx context.Context, id string) {
	for _, uid := range s.participants(ctx, id) {
		s.events.notify(uid)
	}
}

func (s *server) participants(ctx context.Context, chat string) []string {
	rows, err := s.db.QueryContext(ctx, "SELECT user_id FROM participants WHERE chat_id=?", chat)
	if err != nil {
		return nil
	}
	defer rows.Close()
	var ids []string
	for rows.Next() {
		var uid string
		if rows.Scan(&uid) == nil {
			ids = append(ids, uid)
		}
	}
	return ids
}

// publishMessage tells every participant about a new, edited, deleted or
// restored message. Typed streams receive the message as that participant sees
// it (a deleted message arrives as its tombstone).
func (s *server) publishMessage(ctx context.Context, chat string, mid int64, op string) {
	id := strconv.FormatInt(mid, 10)
	for _, uid := range s.participants(ctx, chat) {
		on, typed := s.events.listening(uid)
		if !on {
			continue
		}
		if !typed {
			s.events.notify(uid)
			continue
		}
		list, err := s.loadMessages(ctx, uid, chat, mid+1, mid, 1)
		if err != nil || len(list) == 0 { // e.g. the viewer deleted it for themselves
			s.events.notify(uid)
			continue
		}
		payload := map[string]any{"chat": chat, "op": op, "id": id, "message": list[0]}
		data, err := json.Marshal(payload)
		if err != nil {
			log.Printf("event encode: %v", err)
			s.events.notify(uid)
			continue
		}
		s.events.publish(uid, event{"message", data})
	}
}

// publishReceipt tells a chat how far its messages got after reader confirmed some.
// Each participant hears what it means for the messages they sent: the same lowest
// mark over everyone else that loadMessages turns into a status. The reader gets a
// plain "change": their unread count is what changed.
func (s *server) publishReceipt(ctx context.Context, chat, reader string) {
	for _, uid := range s.participants(ctx, chat) {
		on, typed := s.events.listening(uid)
		if !on {
			continue
		}
		if uid == reader || !typed {
			s.events.notify(uid)
			continue
		}
		var delivered, read int64
		if err := s.db.QueryRowContext(ctx, `SELECT COALESCE(MIN(COALESCE(cr.delivered,0)),0),COALESCE(MIN(COALESCE(cr.read_id,0)),0)
FROM participants p LEFT JOIN chat_receipts cr ON cr.user_id=p.user_id AND cr.chat_id=p.chat_id WHERE p.chat_id=? AND p.user_id<>?`, chat, uid).Scan(&delivered, &read); err != nil {
			s.events.notify(uid)
			continue
		}
		data, err := json.Marshal(map[string]string{"chat": chat, "delivered": strconv.FormatInt(delivered, 10), "read": strconv.FormatInt(read, 10)})
		if err != nil {
			s.events.notify(uid)
			continue
		}
		s.events.publish(uid, event{"receipt", data})
	}
}

func (s *server) stream(w http.ResponseWriter, r *http.Request, u user) {
	// An older client would ignore an event it doesn't know and miss the tick, so it has to ask for them.
	// The version stays 2: an older server then still gives a newer client its messages.
	query := r.URL.Query()
	c, release, ok := s.events.join(u.ID, &subscriber{wake: make(chan struct{}, 1), typed: query.Get("v") == "2", ticks: query.Get("ticks") == "1"})
	if !ok {
		fail(w, 429, "STREAM_LIMIT")
		return
	}
	defer release()
	rc := http.NewResponseController(w)
	if rc.SetWriteDeadline(time.Now().Add(10*time.Second)) != nil {
		fail(w, 500, "STREAM_UNAVAILABLE")
		return
	}
	w.Header().Set("Content-Type", "text/event-stream")
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-Accel-Buffering", "no")
	write := func(body string) bool {
		if rc.SetWriteDeadline(time.Now().Add(10*time.Second)) != nil {
			return false
		}
		if _, err := fmt.Fprint(w, body); err != nil {
			return false
		}
		return rc.Flush() == nil
	}
	if !write("retry: 3000\nevent: change\ndata: {}\n\n") {
		return
	}
	heartbeat := time.NewTicker(20 * time.Second)
	defer heartbeat.Stop()
	lifetime := time.NewTimer(10 * time.Minute)
	defer lifetime.Stop()
	for {
		select {
		case <-r.Context().Done():
			return
		case <-lifetime.C:
			return
		case <-heartbeat.C:
			if _, err := s.current(r); err != nil {
				return
			}
			if !write(": heartbeat\n\n") {
				return
			}
		case <-c.wake:
			if _, err := s.current(r); err != nil {
				return
			}
			queue, dirty := c.drain()
			for _, e := range queue {
				if !write("event: " + e.name + "\ndata: " + string(e.data) + "\n\n") {
					return
				}
			}
			if dirty && !write("event: change\ndata: {}\n\n") {
				return
			}
		}
	}
}
