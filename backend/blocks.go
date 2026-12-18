package main

import (
	"context"
	"database/sql"
	"net/http"
)

// Blocking applies to direct chats. While either person has blocked the
// other, neither can send messages, attachments, stickers, GIFs, reactions,
// typing or calls in their chat, and neither sees the other's presence or
// profile photo. Groups are unaffected.

func migrateBlockSchema(db *sql.DB) error {
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS user_blocks(blocker TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, blocked TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, created INTEGER NOT NULL, PRIMARY KEY(blocker,blocked));
CREATE INDEX IF NOT EXISTS user_blocks_blocked ON user_blocks(blocked)`)
	return err
}

// blockedChat reports whether chat is a direct chat of uid with a block in
// either direction.
func (s *server) blockedChat(ctx context.Context, chat, uid string) bool {
	var blocked bool
	err := s.db.QueryRowContext(ctx, `SELECT EXISTS(SELECT 1 FROM chats c JOIN user_blocks b ON (b.blocker=c.a AND b.blocked=c.b) OR (b.blocker=c.b AND b.blocked=c.a)
 WHERE c.id=? AND (c.a=? OR c.b=?))`, chat, uid, uid).Scan(&blocked)
	return err != nil || blocked // fail closed
}

// unblocked refuses the request when the chat is blocked.
func (s *server) unblocked(h func(http.ResponseWriter, *http.Request, user)) func(http.ResponseWriter, *http.Request, user) {
	return func(w http.ResponseWriter, r *http.Request, u user) {
		if s.blockedChat(r.Context(), r.PathValue("chat"), u.ID) {
			fail(w, 403, "BLOCKED")
			return
		}
		h(w, r, u)
	}
}

// presenceUnlessBlocked answers "unknown" presence in a blocked chat.
func (s *server) presenceUnlessBlocked(h func(http.ResponseWriter, *http.Request, user)) func(http.ResponseWriter, *http.Request, user) {
	return func(w http.ResponseWriter, r *http.Request, u user) {
		if r.Method == "GET" && s.member(r.Context(), r.PathValue("chat"), u.ID) && s.blockedChat(r.Context(), r.PathValue("chat"), u.ID) {
			w.Header().Set("Cache-Control", "no-store")
			send(w, 200, map[string]any{"connected": nil})
			return
		}
		h(w, r, u)
	}
}

// directPeer returns the other person in a direct chat of uid.
func (s *server) directPeer(ctx context.Context, chat, uid string) (string, bool) {
	var peer string
	err := s.db.QueryRowContext(ctx, "SELECT CASE WHEN a=? THEN b ELSE a END FROM chats WHERE id=? AND (a=? OR b=?) AND a IS NOT NULL AND b IS NOT NULL", uid, chat, uid, uid).Scan(&peer)
	return peer, err == nil && peer != ""
}

// block blocks (POST) or unblocks (DELETE) the other person in a direct chat.
func (s *server) block(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	chat := r.PathValue("chat")
	peer, ok := s.directPeer(ctx, chat, u.ID)
	if !ok {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	var err error
	if r.Method == "DELETE" {
		_, err = s.db.ExecContext(ctx, "DELETE FROM user_blocks WHERE blocker=? AND blocked=?", u.ID, peer)
	} else {
		_, err = s.db.ExecContext(ctx, "INSERT OR IGNORE INTO user_blocks(blocker,blocked,created) VALUES(?,?,unixepoch())", u.ID, peer)
	}
	if err != nil {
		fail(w, 500, "BLOCK_FAILED")
		return
	}
	// Both sides refresh: the photo, presence and composer state change.
	s.events.notify(u.ID, peer)
	send(w, 200, map[string]bool{"blocked": r.Method != "DELETE"})
}

// blocks lists the people the caller has blocked, with their direct chat.
func (s *server) blocks(w http.ResponseWriter, r *http.Request, u user) {
	rows, err := s.db.QueryContext(r.Context(), `SELECT c.id,us.name FROM user_blocks b JOIN users us ON us.id=b.blocked
 JOIN chats c ON (c.a=b.blocker AND c.b=b.blocked) OR (c.b=b.blocker AND c.a=b.blocked)
 WHERE b.blocker=? ORDER BY b.created DESC`, u.ID)
	if err != nil {
		fail(w, 500, "BLOCK_FAILED")
		return
	}
	defer rows.Close()
	out := []map[string]string{}
	for rows.Next() {
		var chat, name string
		if rows.Scan(&chat, &name) == nil {
			out = append(out, map[string]string{"chatId": chat, "name": name})
		}
	}
	send(w, 200, out)
}
