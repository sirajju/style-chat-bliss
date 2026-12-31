package main

import (
	"context"
	"encoding/json"
	"net/http"
	"os"
	"time"
)

const updateSchema = `
CREATE TABLE IF NOT EXISTS status_updates (
 author TEXT NOT NULL REFERENCES users(id),recipient TEXT NOT NULL REFERENCES users(id),
 chat TEXT NOT NULL REFERENCES chats(id), envelope TEXT NOT NULL,created INTEGER NOT NULL,
 PRIMARY KEY(author,recipient));
CREATE INDEX IF NOT EXISTS updates_by_recipient ON status_updates(recipient,created);
CREATE TABLE IF NOT EXISTS status_media (
 author TEXT PRIMARY KEY NOT NULL REFERENCES users(id),
 media_id TEXT UNIQUE NOT NULL REFERENCES media(id),
 created INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS status_media_expiry ON status_media(created);
CREATE TABLE IF NOT EXISTS status_views (
 author TEXT NOT NULL REFERENCES users(id),viewer TEXT NOT NULL REFERENCES users(id),
 created INTEGER NOT NULL,viewed INTEGER NOT NULL,
 PRIMARY KEY(author,viewer));
CREATE INDEX IF NOT EXISTS status_views_expiry ON status_views(created);`

// The status attachment is one encrypted blob shared by all chosen audience
// entries. Keys, original MIME/name and caption are only in their envelopes.
// Pending uploads are inaccessible and use the normal bounded media quota.
func (s *server) uploadStatusBlob(w http.ResponseWriter, r *http.Request, u user) {
	if s.limited(w, r, "status-blob:"+u.ID, 30, 3600) {
		return
	}
	s.storeEncryptedBlob(w, r, u)
}

// Re-evaluate the current status and audience on every fetch, including HEAD.
// A random media id is not an authorization credential.
func (s *server) statusMedia(w http.ResponseWriter, r *http.Request, u user) {
	id := r.PathValue("media")
	if !validMediaID(id) {
		fail(w, 404, "STATUS_MEDIA_NOT_FOUND")
		return
	}
	var one int
	if s.db.QueryRowContext(r.Context(), `SELECT 1 FROM status_media sm JOIN media m ON m.id=sm.media_id
 WHERE sm.media_id=?1 AND m.owner=sm.author AND m.pending=0 AND m.mime=?3 AND sm.created>unixepoch()-86400
 AND EXISTS(SELECT 1 FROM status_updates x WHERE x.author=sm.author AND x.created=sm.created
 AND (x.author=?2 OR (x.recipient=?2 AND NOT EXISTS(SELECT 1 FROM user_blocks b
 WHERE (b.blocker=x.author AND b.blocked=x.recipient) OR (b.blocker=x.recipient AND b.blocked=x.author)))))`,
		id, u.ID, e2eeMime).Scan(&one) != nil {
		fail(w, 404, "STATUS_MEDIA_NOT_FOUND")
		return
	}
	if !acquireAttachment(w) {
		return
	}
	defer releaseAttachment()
	file, err := os.Open(s.mediaPath(id))
	if err != nil {
		fail(w, 404, "STATUS_MEDIA_NOT_FOUND")
		return
	}
	defer file.Close()
	_ = http.NewResponseController(w).SetWriteDeadline(time.Now().Add(3 * time.Minute))
	w.Header().Set("Content-Type", "application/octet-stream")
	w.Header().Set("Content-Disposition", "attachment")
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("Content-Security-Policy", "sandbox")
	w.Header().Set("Cross-Origin-Resource-Policy", "same-origin")
	http.ServeContent(w, r, "", time.Time{}, file)
}

// Expiry removes both status references atomically. The existing disk sweeper
// then reclaims the unreferenced ciphertext; expiry already denies downloads.
func (s *server) expireStatuses(ctx context.Context) error {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	now := time.Now().Unix() - 86400
	if _, err := tx.ExecContext(ctx, "DELETE FROM status_media WHERE created<=?", now); err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx, "DELETE FROM status_updates WHERE created<=?", now); err != nil {
		return err
	}
	if _, err := tx.ExecContext(ctx, "DELETE FROM status_views WHERE created<=?", now); err != nil {
		return err
	}
	return tx.Commit()
}

// Who opened a status. It follows read receipts both ways: someone who turned
// them off is never recorded, and sees nobody's views on their own status.
func (s *server) statusViews(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	var enabled bool
	if s.db.QueryRowContext(ctx, "SELECT COALESCE((SELECT enabled FROM read_privacy WHERE user_id=?),1)", u.ID).Scan(&enabled) != nil {
		fail(w, 500, "STATUS_FAILED")
		return
	}
	if r.Method == "POST" {
		var x struct {
			Author  string `json:"author"`
			Created int64  `json:"created"`
		}
		if !decode(w, r, &x) {
			return
		}
		// Only a live status that was shared with this person, and the first time they open it.
		var one int
		if s.db.QueryRowContext(ctx, `SELECT 1 FROM status_updates x WHERE x.author=?1 AND x.recipient=?2 AND x.author<>?2 AND x.created=?3
 AND x.created>unixepoch()-86400 AND NOT EXISTS(SELECT 1 FROM user_blocks b
 WHERE (b.blocker=?1 AND b.blocked=?2) OR (b.blocker=?2 AND b.blocked=?1))`, x.Author, u.ID, x.Created).Scan(&one) != nil {
			fail(w, 404, "STATUS_NOT_FOUND")
			return
		}
		if enabled {
			if _, err := s.db.ExecContext(ctx, `INSERT INTO status_views(author,viewer,created,viewed) VALUES(?1,?2,?3,unixepoch())
 ON CONFLICT(author,viewer) DO UPDATE SET created=excluded.created,viewed=excluded.viewed WHERE created<>excluded.created`, x.Author, u.ID, x.Created); err != nil {
				fail(w, 500, "STATUS_FAILED")
				return
			}
		}
		send(w, 200, true)
		return
	}
	views := []map[string]any{}
	if enabled {
		rows, err := s.db.QueryContext(ctx, `SELECT v.viewer,p.name,x.chat,v.viewed FROM status_views v JOIN users p ON p.id=v.viewer
 JOIN status_updates x ON x.author=v.author AND x.recipient=v.viewer AND x.created=v.created
 WHERE v.author=?1 AND x.created>unixepoch()-86400 AND NOT EXISTS(SELECT 1 FROM user_blocks b
 WHERE (b.blocker=v.author AND b.blocked=v.viewer) OR (b.blocker=v.viewer AND b.blocked=v.author))
 ORDER BY v.viewed DESC,p.name`, u.ID)
		if err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		defer rows.Close()
		for rows.Next() {
			var id, name, chat string
			var viewed int64
			if rows.Scan(&id, &name, &chat, &viewed) != nil {
				fail(w, 500, "STATUS_FAILED")
				return
			}
			views = append(views, map[string]any{"user": id, "name": name, "chat": chat, "viewed": viewed})
		}
		if rows.Err() != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
	}
	send(w, 200, map[string]any{"enabled": enabled, "views": views})
}

func (s *server) updates(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	switch r.Method {
	case "GET":
		rows, err := s.db.QueryContext(ctx, `SELECT x.author,p.name,x.chat,x.envelope,x.created,COALESCE(sm.media_id,'') FROM status_updates x
 JOIN users p ON p.id=x.author LEFT JOIN status_media sm ON sm.author=x.author AND sm.created=x.created
 WHERE x.created>unixepoch()-86400 AND (x.author=?1 OR (x.recipient=?1 AND NOT EXISTS(
 SELECT 1 FROM user_blocks b WHERE (b.blocker=x.author AND b.blocked=x.recipient) OR (b.blocker=x.recipient AND b.blocked=x.author))))
 ORDER BY (x.author=?1) DESC,x.created DESC LIMIT 250`, u.ID)
		if err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		defer rows.Close()
		out := []map[string]any{}
		own := false
		for rows.Next() {
			var author, name, chat, env, media string
			var created int64
			if rows.Scan(&author, &name, &chat, &env, &created, &media) != nil {
				fail(w, 500, "STATUS_FAILED")
				return
			}
			if author == u.ID {
				if own {
					continue
				}
				own = true
			}
			item := map[string]any{"author": author, "name": name, "chat": chat, "envelope": json.RawMessage(env), "created": created, "own": author == u.ID}
			if media != "" {
				item["media"] = media
			}
			out = append(out, item)
		}
		if rows.Err() != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		send(w, 200, out)
	case "DELETE":
		tx, err := s.db.BeginTx(ctx, nil)
		if err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		defer tx.Rollback()
		if _, err = tx.ExecContext(ctx, "DELETE FROM status_media WHERE author=?", u.ID); err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		if _, err = tx.ExecContext(ctx, "DELETE FROM status_views WHERE author=?", u.ID); err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		if _, err = tx.ExecContext(ctx, "DELETE FROM status_updates WHERE author=?", u.ID); err != nil || tx.Commit() != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		send(w, 200, true)
	case "POST":
		if s.limited(w, r, "status:"+u.ID, 30, 3600) {
			return
		}
		var x struct {
			Media string `json:"media,omitempty"`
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
		if x.Media != "" && !validMediaID(x.Media) {
			fail(w, 400, "INVALID_MEDIA")
			return
		}
		tx, err := s.db.BeginTx(ctx, nil)
		if err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		defer tx.Rollback()
		if _, err = tx.ExecContext(ctx, "DELETE FROM status_media WHERE author=?", u.ID); err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		if _, err = tx.ExecContext(ctx, "DELETE FROM status_updates WHERE author=?", u.ID); err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		if _, err = tx.ExecContext(ctx, "DELETE FROM status_views WHERE author=?", u.ID); err != nil {
			fail(w, 500, "STATUS_FAILED")
			return
		}
		created := time.Now().Unix()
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
			if _, err = tx.ExecContext(ctx, "INSERT INTO status_updates VALUES(?,?,?,?,?)", u.ID, peer, entry.Chat, env, created); err != nil {
				fail(w, 400, "INVALID_AUDIENCE")
				return
			}
		}
		// Claim last, in the same transaction as all recipients. A stale,
		// foreign or already-used upload leaves the previous status intact.
		if x.Media != "" {
			if err := claimBlob(ctx, tx, x.Media, u.ID); err != nil {
				fail(w, 400, "INVALID_MEDIA")
				return
			}
			if _, err := tx.ExecContext(ctx, "INSERT INTO status_media(author,media_id,created) VALUES(?,?,?)", u.ID, x.Media, created); err != nil {
				fail(w, 500, "STATUS_FAILED")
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
