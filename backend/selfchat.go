package main

import (
	"database/sql"
	"errors"
	"net/http"
)

// A private conversation is neither a group nor a direct pair. Reuse the
// existing nullable chat record and add exactly one real account participant.
// No chats/messages table rebuild, synthetic account or change to a<b.
func migrateSelfChatSchema(db *sql.DB) error {
	tx, err := db.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	_, err = tx.Exec(`
 CREATE TABLE IF NOT EXISTS self_chats(
   chat_id TEXT PRIMARY KEY NOT NULL REFERENCES chats(id) ON DELETE CASCADE,
   owner TEXT NOT NULL UNIQUE REFERENCES users(id)
 );
 CREATE TRIGGER IF NOT EXISTS self_chat_only_unassigned BEFORE INSERT ON self_chats
 WHEN NOT EXISTS(SELECT 1 FROM chats WHERE id=NEW.chat_id AND a IS NULL AND b IS NULL)
 OR EXISTS(SELECT 1 FROM groups_meta WHERE chat_id=NEW.chat_id)
 BEGIN SELECT RAISE(ABORT,'self chat must be private'); END;
 CREATE TRIGGER IF NOT EXISTS group_not_self BEFORE INSERT ON groups_meta
 WHEN EXISTS(SELECT 1 FROM self_chats WHERE chat_id=NEW.chat_id)
 BEGIN SELECT RAISE(ABORT,'self chat is not a group'); END;
 DROP VIEW IF EXISTS participants;
 CREATE VIEW participants AS
   SELECT id AS chat_id,a AS user_id FROM chats WHERE a IS NOT NULL
   UNION ALL SELECT id,b FROM chats WHERE b IS NOT NULL
   UNION ALL SELECT chat_id,user_id FROM group_members
   UNION ALL SELECT chat_id,owner FROM self_chats;
 `)
	if err != nil {
		return err
	}
	return tx.Commit()
}

// POST /chats/self is idempotent and derives the sole owner from the session.
// Encryption is required at creation, before any content can be written.
func (s *server) createSelfChat(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		fail(w, 500, "CHAT_FAILED")
		return
	}
	defer tx.Rollback()
	var id string
	err = tx.QueryRowContext(ctx, "SELECT chat_id FROM self_chats WHERE owner=?", u.ID).Scan(&id)
	if errors.Is(err, sql.ErrNoRows) {
		id = "self-" + token()
		if _, err = tx.ExecContext(ctx, "INSERT INTO chats(id) VALUES(?)", id); err == nil {
			_, err = tx.ExecContext(ctx, "INSERT INTO self_chats(chat_id,owner) VALUES(?,?)", id, u.ID)
		}
	}
	if err != nil {
		fail(w, 500, "CHAT_FAILED")
		return
	}
	_, err = tx.ExecContext(ctx, "INSERT INTO chat_e2ee(chat_id,since) VALUES(?,unixepoch()) ON CONFLICT DO NOTHING", id)
	if err != nil || tx.Commit() != nil {
		fail(w, 500, "CHAT_FAILED")
		return
	}
	s.events.notify(u.ID)
	send(w, 200, map[string]string{"id": id})
}
