package main

import (
	"encoding/json"
	"net/http"
)

const updateSchema = `
CREATE TABLE IF NOT EXISTS status_updates (
 author TEXT NOT NULL REFERENCES users(id),recipient TEXT NOT NULL REFERENCES users(id),
 chat TEXT NOT NULL REFERENCES chats(id), envelope TEXT NOT NULL,created INTEGER NOT NULL,
 PRIMARY KEY(author,recipient));
CREATE INDEX IF NOT EXISTS updates_by_recipient ON status_updates(recipient,created);`

func (s *server) updates(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	switch r.Method {
	case "GET":
		rows, err := s.db.QueryContext(ctx, `SELECT x.author,p.name,x.chat,x.envelope,x.created FROM status_updates x
 JOIN users p ON p.id=x.author
 WHERE (x.author=?1 OR x.recipient=?1) AND x.created>unixepoch()-86400 AND NOT EXISTS(
 SELECT 1 FROM user_blocks b WHERE (b.blocker=x.author AND b.blocked=x.recipient) OR (b.blocker=x.recipient AND b.blocked=x.author))
 ORDER BY x.created DESC LIMIT 250`, u.ID)
		if err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		defer rows.Close()
		out := []map[string]any{}
		own := false
		for rows.Next() {
			var author, name, chat, env string
			var created int64
			if rows.Scan(&author, &name, &chat, &env, &created) != nil {
				fail(w, 500, "STATUS_FAILED")
				return
			}
			if author == u.ID {
				if own {
					continue
				}
				own = true
			}
			out = append(out, map[string]any{"author": author, "name": name, "chat": chat, "envelope": json.RawMessage(env), "created": created, "own": author == u.ID})
		}
		if rows.Err() != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		send(w, 200, out)
	case "DELETE":
		if _, err := s.db.ExecContext(ctx, "DELETE FROM status_updates WHERE author=?", u.ID); err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		send(w, 200, true)
	case "POST":
		if s.limited(w, r, "status:"+u.ID, 30, 3600) {
			return
		}
		var x struct {
			Entries []struct {
				Chat     string
				Envelope json.RawMessage
			}
		}
		if !decode(w, r, &x) {
			return
		}
		if len(x.Entries) == 0 || len(x.Entries) > 10 {
			fail(w, 400, "INVALID_AUDIENCE")
			return
		}
		tx, err := s.db.BeginTx(ctx, nil)
		if err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		defer tx.Rollback()
		if _, err = tx.ExecContext(ctx, "DELETE FROM status_updates WHERE author=?", u.ID); err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		for _, entry := range x.Entries {
			var peer string
			err = tx.QueryRowContext(ctx, `SELECT CASE WHEN a=?1 THEN b ELSE a END FROM chats c
 WHERE c.id=?2 AND (a=?1 OR b=?1) AND NOT EXISTS(SELECT 1 FROM user_blocks
 WHERE (blocker=c.a AND blocked=c.b) OR (blocker=c.b AND blocked=c.a))`, u.ID, entry.Chat).Scan(&peer)
			if err != nil {
				fail(w, 403, "INVALID_AUDIENCE")
				return
			}
			env, err := checkEnvelope(ctx, tx, entry.Chat, u.ID, entry.Envelope)
			if err != nil {
				fail(w, 400, "INVALID_ENVELOPE")
				return
			}
			if _, err = tx.ExecContext(ctx, "INSERT INTO status_updates VALUES(?,?,?,?,unixepoch())", u.ID, peer, entry.Chat, env); err != nil {
				fail(w, 400, "INVALID_AUDIENCE")
				return
			}
		}
		if tx.Commit() != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		send(w, 201, true)
	}
}
