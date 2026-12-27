package main

import (
	"net/http"
	"strconv"
)

const syncPageMax = 500

// syncMessages lets a client keep every message of every chat on the device, like WhatsApp:
// GET /sync/messages?after=<id> returns the messages with ids above the cursor across all the
// viewer's chats (grouped by chat, oldest first within each), each described exactly as the per-chat history describes it,
// plus the cursor for the next page and how many are still to come (for a progress bar).
// The first download and later catch-up are the same call: "everything after the newest id I have".
func (s *server) syncMessages(w http.ResponseWriter, r *http.Request, u user) {
	q := r.URL.Query()
	after := int64(0)
	if v := q.Get("after"); v != "" {
		var err error
		if after, err = strconv.ParseInt(v, 10, 64); err != nil || after < 0 {
			fail(w, 400, "INVALID_CURSOR")
			return
		}
	}
	limit := syncPageMax
	if v := q.Get("limit"); v != "" {
		if n, err := strconv.Atoi(v); err == nil && n > 0 && n < limit {
			limit = n
		}
	}
	ctx := r.Context()
	// The next page's id range, across chats: ids only, the cheap part.
	rows, err := s.db.QueryContext(ctx, "SELECT m.id,m.chat_id FROM messages m WHERE m.chat_id IN (SELECT chat_id FROM participants WHERE user_id=?) AND m.id>? ORDER BY m.id LIMIT ?", u.ID, after, limit)
	if err != nil {
		fail(w, 500, "SYNC_FAILED")
		return
	}
	last, count := after, 0
	var order []string
	seen := map[string]bool{}
	for rows.Next() {
		var id int64
		var chat string
		if rows.Scan(&id, &chat) != nil {
			rows.Close()
			fail(w, 500, "SYNC_FAILED")
			return
		}
		last, count = id, count+1
		if !seen[chat] {
			seen[chat] = true
			order = append(order, chat)
		}
	}
	rows.Close()
	if rows.Err() != nil {
		fail(w, 500, "SYNC_FAILED")
		return
	}
	// Then each chat's slice of that range through the shared loader (same filters: expired and
	// deleted-for-me messages are left out, deleted-for-everyone come back as tombstones).
	out := []map[string]any{}
	for _, chat := range order {
		list, err := s.loadMessages(ctx, u.ID, chat, last+1, after+1, limit)
		if err != nil {
			fail(w, 500, "SYNC_FAILED")
			return
		}
		for i := len(list) - 1; i >= 0; i-- {
			list[i]["chat"] = chat
			out = append(out, list[i])
		}
	}
	var remaining int64
	if s.db.QueryRowContext(ctx, "SELECT COUNT(*) FROM messages m WHERE m.chat_id IN (SELECT chat_id FROM participants WHERE user_id=?) AND m.id>?", u.ID, last).Scan(&remaining) != nil {
		fail(w, 500, "SYNC_FAILED")
		return
	}
	send(w, 200, map[string]any{"messages": out, "next": strconv.FormatInt(last, 10), "remaining": remaining, "done": count < limit || remaining == 0})
}
