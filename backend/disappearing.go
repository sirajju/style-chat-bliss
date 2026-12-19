package main

import (
	"context"
	"database/sql"
	"encoding/json"
	"log"
	"net/http"
	"strconv"
	"time"
)

// Disappearing messages: a per-chat timer. A trigger stamps expires_at on
// every new message while the timer is on, the message list hides expired
// messages at once, and the janitor erases them and tells clients.

var disappearOptions = map[int64]string{0: "", 86400: "24 hours", 7 * 86400: "7 days", 90 * 86400: "90 days"}

func migrateDisappearSchema(db *sql.DB) error {
	if err := addColumns(db, "messages", []struct{ name, def string }{{"expires_at", "INTEGER"}, {"system", "TEXT"}}); err != nil {
		return err
	}
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS chat_settings(chat_id TEXT PRIMARY KEY REFERENCES chats(id), disappear_seconds INTEGER NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS messages_expiry ON messages(expires_at) WHERE expires_at IS NOT NULL;
CREATE TRIGGER IF NOT EXISTS messages_disappear AFTER INSERT ON messages FOR EACH ROW WHEN NEW.system IS NULL BEGIN
 UPDATE messages SET expires_at=NEW.created+(SELECT disappear_seconds FROM chat_settings WHERE chat_id=NEW.chat_id AND disappear_seconds>0) WHERE id=NEW.id;
END`)
	return err
}

// setDisappearing changes a chat's timer (any member of a direct chat, admins
// of a group) and posts a notice to the chat.
func (s *server) setDisappearing(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	chat := r.PathValue("chat")
	if !s.member(ctx, chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	var x struct{ Seconds int64 }
	if !decode(w, r, &x) {
		return
	}
	label, ok := disappearOptions[x.Seconds]
	if !ok {
		fail(w, 400, "INVALID_TIMER")
		return
	}
	var admin int
	if err := s.db.QueryRowContext(ctx, "SELECT admin FROM group_members WHERE chat_id=? AND user_id=?", chat, u.ID).Scan(&admin); err == nil && admin == 0 {
		fail(w, 403, "ADMIN_REQUIRED")
		return
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		fail(w, 500, "TIMER_FAILED")
		return
	}
	defer tx.Rollback()
	var current int64
	_ = tx.QueryRowContext(ctx, "SELECT disappear_seconds FROM chat_settings WHERE chat_id=?", chat).Scan(&current)
	if current == x.Seconds {
		send(w, 200, map[string]int64{"seconds": x.Seconds})
		return
	}
	if _, err := tx.ExecContext(ctx, "INSERT INTO chat_settings(chat_id,disappear_seconds) VALUES(?,?) ON CONFLICT(chat_id) DO UPDATE SET disappear_seconds=excluded.disappear_seconds", chat, x.Seconds); err != nil {
		fail(w, 500, "TIMER_FAILED")
		return
	}
	var name string
	_ = tx.QueryRowContext(ctx, "SELECT name FROM users WHERE id=?", u.ID).Scan(&name)
	body := name + " turned off disappearing messages."
	if x.Seconds > 0 {
		body = name + " turned on disappearing messages. New messages will disappear " + label + " after they're sent."
	}
	res, err := tx.ExecContext(ctx, "INSERT INTO messages(chat_id,sender_id,body,created,system) VALUES(?,?,?,?,?)", chat, u.ID, body, time.Now().Unix(), "disappearing:"+strconv.FormatInt(x.Seconds, 10))
	if err != nil {
		fail(w, 500, "TIMER_FAILED")
		return
	}
	mid, _ := res.LastInsertId()
	if tx.Commit() != nil {
		fail(w, 500, "TIMER_FAILED")
		return
	}
	s.publishMessage(ctx, chat, mid, "new")
	send(w, 200, map[string]int64{"seconds": x.Seconds})
}

// expireMessages erases messages whose timer ran out (text, attachment,
// pins, bookmarks, quotes and reactions) and hides them on open screens.
func (s *server) expireMessages(ctx context.Context) (int, error) {
	rows, err := s.db.QueryContext(ctx, "SELECT id,chat_id FROM messages WHERE expires_at IS NOT NULL AND expires_at<=? AND purged=0 LIMIT 500", time.Now().Unix())
	if err != nil {
		return 0, err
	}
	type gone struct {
		id   int64
		chat string
	}
	var list []gone
	for rows.Next() {
		var g gone
		if rows.Scan(&g.id, &g.chat) == nil {
			list = append(list, g)
		}
	}
	rows.Close()
	if len(list) == 0 {
		return 0, rows.Err()
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	now := time.Now().Unix()
	for _, g := range list {
		if _, err := tx.ExecContext(ctx, "UPDATE messages SET body='',e2ee=NULL,edited=0,deleted=1,deleted_at=?,purged=1 WHERE id=?", now, g.id); err != nil {
			return 0, err
		}
		for _, q := range []string{
			"DELETE FROM message_attachments WHERE message_id=?",
			"DELETE FROM message_pins WHERE message_id=?",
			"DELETE FROM message_bookmarks WHERE message_id=?",
			"DELETE FROM message_replies WHERE message_id=?",
			"DELETE FROM message_reactions WHERE message_id=?",
			"DELETE FROM view_once_opens WHERE message_id=?",
		} {
			if _, err := tx.ExecContext(ctx, q, g.id); err != nil {
				return 0, err
			}
		}
	}
	if err := tx.Commit(); err != nil {
		return 0, err
	}
	for _, g := range list {
		data, err := json.Marshal(map[string]any{"chat": g.chat, "op": "hide", "id": strconv.FormatInt(g.id, 10)})
		if err != nil {
			continue
		}
		for _, uid := range s.participants(ctx, g.chat) {
			s.events.publish(uid, event{"message", data})
		}
	}
	s.sweepMedia(ctx)
	if _, err := s.db.ExecContext(ctx, "PRAGMA wal_checkpoint(TRUNCATE)"); err != nil {
		log.Printf("checkpoint after expiry: %v", err)
	}
	return len(list), nil
}
