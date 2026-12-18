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

// Deletion follows WhatsApp: a sender may delete a message for everyone within
// deleteWindowSeconds of sending; anyone may delete any message for themselves.
// A message deleted for everyone stays restorable by its sender for
// restoreWindowSeconds, then purge removes its text, attachment, pins,
// bookmarks and reply link, leaving a tombstone row. The database runs with
// secure_delete, so freed pages are overwritten rather than left readable.
const (
	deleteWindowSeconds  = 60 * 3600
	restoreWindowSeconds = 24 * 3600
	moderationRemoval    = "moderation"
)

func migrateDeletionSchema(db *sql.DB) error {
	for _, col := range []struct{ name, def string }{
		{"deleted_at", "INTEGER"},
		{"deleted_by", "TEXT"},
		{"restored", "INTEGER NOT NULL DEFAULT 0"},
		{"purged", "INTEGER NOT NULL DEFAULT 0"},
	} {
		var n int
		if err := db.QueryRow(`SELECT COUNT(*) FROM pragma_table_info('messages') WHERE name=?`, col.name).Scan(&n); err != nil {
			return err
		}
		if n == 0 {
			if _, err := db.Exec("ALTER TABLE messages ADD COLUMN " + col.name + " " + col.def); err != nil {
				return err
			}
		}
	}
	_, err := db.Exec(`
DROP TRIGGER IF EXISTS reclaim_deleted_attachment;
CREATE TABLE IF NOT EXISTS message_hidden(user_id TEXT NOT NULL REFERENCES users(id), message_id INTEGER NOT NULL REFERENCES messages(id), PRIMARY KEY(user_id,message_id)) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS hidden_by_message ON message_hidden(message_id);
CREATE INDEX IF NOT EXISTS messages_to_purge ON messages(deleted,purged,deleted_at);
`)
	return err
}

func (s *server) deleteMessage(w http.ResponseWriter, r *http.Request, u user, chat string, mid int64) {
	now := time.Now().Unix()
	if r.URL.Query().Get("scope") == "me" {
		var one int
		if s.db.QueryRowContext(r.Context(), "SELECT 1 FROM messages WHERE id=? AND chat_id=?", mid, chat).Scan(&one) != nil {
			fail(w, 404, "MESSAGE_NOT_FOUND")
			return
		}
		res, err := s.db.ExecContext(r.Context(), "INSERT OR IGNORE INTO message_hidden(user_id,message_id) VALUES(?,?)", u.ID, mid)
		if err != nil {
			fail(w, 500, "MESSAGE_FAILED")
			return
		}
		if n, _ := res.RowsAffected(); n == 0 {
			send(w, 200, map[string]bool{"ok": true})
			return
		}
		if data, err := json.Marshal(map[string]any{"chat": chat, "op": "hide", "id": strconv.FormatInt(mid, 10)}); err == nil {
			s.events.publish(u.ID, event{"message", data})
		}
		send(w, 200, map[string]bool{"ok": true})
		return
	}
	res, err := s.db.ExecContext(r.Context(), "UPDATE messages SET deleted=1,deleted_at=?,deleted_by=?,restored=0 WHERE id=? AND chat_id=? AND sender_id=? AND system IS NULL AND deleted=0 AND created>?", now, u.ID, mid, chat, u.ID, now-deleteWindowSeconds)
	if err != nil {
		fail(w, 500, "MESSAGE_FAILED")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 {
		var created, deleted int64
		if s.db.QueryRowContext(r.Context(), "SELECT created,deleted FROM messages WHERE id=? AND chat_id=? AND sender_id=?", mid, chat, u.ID).Scan(&created, &deleted) == nil && deleted == 0 {
			fail(w, 403, "DELETE_WINDOW_EXPIRED")
			return
		}
		fail(w, 404, "MESSAGE_NOT_FOUND")
		return
	}
	s.publishMessage(r.Context(), chat, mid, "delete")
	send(w, 200, map[string]any{"ok": true, "restorableUntil": now + restoreWindowSeconds})
}

func (s *server) restoreMessage(w http.ResponseWriter, r *http.Request, u user) {
	chat := r.PathValue("chat")
	if !s.member(r.Context(), chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	mid, err := strconv.ParseInt(r.PathValue("message"), 10, 64)
	if err != nil {
		fail(w, 400, "INVALID_MESSAGE")
		return
	}
	res, err := s.db.ExecContext(r.Context(), "UPDATE messages SET deleted=0,deleted_at=NULL,deleted_by=NULL,restored=1 WHERE id=? AND chat_id=? AND sender_id=? AND deleted=1 AND purged=0 AND deleted_by=sender_id AND deleted_at>?", mid, chat, u.ID, time.Now().Unix()-restoreWindowSeconds)
	if err != nil {
		fail(w, 500, "MESSAGE_FAILED")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 {
		fail(w, 404, "RESTORE_UNAVAILABLE")
		return
	}
	s.publishMessage(r.Context(), chat, mid, "restore")
	send(w, 200, map[string]bool{"ok": true})
}

// purgeDeleted erases messages whose restore window has passed. Rows deleted
// before deleted_at existed count as expired.
func (s *server) purgeDeleted(ctx context.Context) (int, error) {
	rows, err := s.db.QueryContext(ctx, "SELECT id FROM messages WHERE deleted=1 AND purged=0 AND COALESCE(deleted_at,0)<=? LIMIT 500", time.Now().Unix()-restoreWindowSeconds)
	if err != nil {
		return 0, err
	}
	var ids []int64
	for rows.Next() {
		var id int64
		if rows.Scan(&id) == nil {
			ids = append(ids, id)
		}
	}
	rows.Close()
	if len(ids) == 0 {
		return 0, rows.Err()
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	for _, id := range ids {
		for _, q := range []string{
			"UPDATE messages SET body='',e2ee=NULL,edited=0,purged=1 WHERE id=?",
			"DELETE FROM message_attachments WHERE message_id=?",
			"DELETE FROM message_pins WHERE message_id=?",
			"DELETE FROM message_bookmarks WHERE message_id=?",
			"DELETE FROM message_replies WHERE message_id=?",
			"DELETE FROM message_reactions WHERE message_id=?",
			"DELETE FROM view_once_opens WHERE message_id=?",
		} {
			if _, err := tx.ExecContext(ctx, q, id); err != nil {
				return 0, err
			}
		}
	}
	if err := tx.Commit(); err != nil {
		return 0, err
	}
	s.sweepMedia(ctx)
	if _, err := s.db.ExecContext(ctx, "PRAGMA wal_checkpoint(TRUNCATE)"); err != nil {
		log.Printf("checkpoint after purge: %v", err)
	}
	return len(ids), nil
}

// janitor purges expired deletions every minute and sweeps media every ten.
func (s *server) janitor() {
	ctx := context.Background()
	tick := func(i int) {
		_, _ = s.db.ExecContext(ctx, "DELETE FROM status_updates WHERE created<=unixepoch()-86400")
		if n, err := s.purgeDeleted(ctx); err != nil {
			log.Printf("purge: %v", err)
		} else if n > 0 {
			log.Printf("purged %d deleted messages", n)
		}
		if n, err := s.expireMessages(ctx); err != nil {
			log.Printf("expire: %v", err)
		} else if n > 0 {
			log.Printf("erased %d disappearing messages", n)
		}
		if err := s.purgeViewOnce(ctx); err != nil {
			log.Printf("view once: %v", err)
		}
		if i%10 == 0 {
			s.sweepMedia(ctx)
			s.expireLinkPreviews(ctx)
		}
	}
	tick(0)
	t := time.NewTicker(time.Minute)
	defer t.Stop()
	for i := 1; ; i++ {
		<-t.C
		tick(i)
	}
}
