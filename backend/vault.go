package main

import (
	"database/sql"
	"encoding/base64"
	"errors"
	"net/http"
	"strings"
	"time"
)

const (
	maxVaultNotes      = 200
	minVaultIterations = 100000
	maxVaultIterations = 1000000
	maxVaultSaltB64    = 64
	maxVaultNonceB64   = 32
	maxVaultCipherB64  = 48 * 1024 // fits within decode()'s 64 KiB JSON body limit
)

type vaultNoteRow struct {
	ID         string `json:"id"`
	Salt       string `json:"salt"`
	Iterations int    `json:"iterations"`
	Nonce      string `json:"nonce"`
	Ciphertext string `json:"ciphertext"`
	Created    int64  `json:"created"`
	Updated    int64  `json:"updated"`
}

func migrateVaultSchema(db *sql.DB) error {
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS vault_notes(
 id TEXT PRIMARY KEY,
 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 salt TEXT NOT NULL,
 iterations INTEGER NOT NULL,
 nonce TEXT NOT NULL,
 ciphertext TEXT NOT NULL,
 created INTEGER NOT NULL,
 updated INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS vault_notes_user ON vault_notes(user_id,updated DESC);`)
	return err
}

func validVaultB64(s string, minBytes, maxBytes int, maxLen int) bool {
	s = strings.TrimSpace(s)
	if len(s) == 0 || len(s) > maxLen {
		return false
	}
	raw, err := base64.StdEncoding.DecodeString(s)
	if err != nil {
		return false
	}
	return len(raw) >= minBytes && len(raw) <= maxBytes
}

// vault handles GET (list) and DELETE (wipe caller's vault) on /vault.
func (s *server) vault(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	if r.Method == "DELETE" {
		res, err := s.db.ExecContext(ctx, "DELETE FROM vault_notes WHERE user_id=?", u.ID)
		if err != nil {
			fail(w, 500, "VAULT_FAILED")
			return
		}
		deleted, _ := res.RowsAffected()
		send(w, 200, map[string]any{"ok": true, "deleted": deleted})
		return
	}
	rows, err := s.db.QueryContext(ctx, "SELECT id,salt,iterations,nonce,ciphertext,created,updated FROM vault_notes WHERE user_id=? ORDER BY updated DESC, created DESC", u.ID)
	if err != nil {
		fail(w, 500, "VAULT_FAILED")
		return
	}
	defer rows.Close()
	out := []vaultNoteRow{}
	for rows.Next() {
		var n vaultNoteRow
		if rows.Scan(&n.ID, &n.Salt, &n.Iterations, &n.Nonce, &n.Ciphertext, &n.Created, &n.Updated) != nil {
			fail(w, 500, "VAULT_FAILED")
			return
		}
		out = append(out, n)
	}
	if err := rows.Err(); err != nil {
		fail(w, 500, "VAULT_FAILED")
		return
	}
	send(w, 200, out)
}

// vaultNote handles PUT (upsert encrypted note) and DELETE (remove one note) on /vault/{id}.
func (s *server) vaultNote(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	id := r.PathValue("id")
	if !userStickerID.MatchString(id) {
		fail(w, 400, "INVALID_VAULT_ID")
		return
	}
	if r.Method == "DELETE" {
		res, err := s.db.ExecContext(ctx, "DELETE FROM vault_notes WHERE id=? AND user_id=?", id, u.ID)
		if err != nil {
			fail(w, 500, "VAULT_FAILED")
			return
		}
		if n, _ := res.RowsAffected(); n == 0 {
			fail(w, 404, "VAULT_NOTE_NOT_FOUND")
			return
		}
		send(w, 200, map[string]bool{"ok": true})
		return
	}
	var x struct {
		Salt       string `json:"salt"`
		Iterations int    `json:"iterations"`
		Nonce      string `json:"nonce"`
		Ciphertext string `json:"ciphertext"`
	}
	if !decode(w, r, &x) {
		return
	}
	if x.Iterations < minVaultIterations || x.Iterations > maxVaultIterations ||
		!validVaultB64(x.Salt, 16, 32, maxVaultSaltB64) ||
		!validVaultB64(x.Nonce, 12, 16, maxVaultNonceB64) ||
		!validVaultB64(x.Ciphertext, 16, 36000, maxVaultCipherB64) {
		fail(w, 400, "INVALID_VAULT_PAYLOAD")
		return
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		fail(w, 500, "VAULT_FAILED")
		return
	}
	defer tx.Rollback()
	var owner string
	var created int64
	err = tx.QueryRowContext(ctx, "SELECT user_id,created FROM vault_notes WHERE id=?", id).Scan(&owner, &created)
	now := time.Now().UnixNano()
	if err == nil {
		if owner != u.ID {
			fail(w, 404, "VAULT_NOTE_NOT_FOUND")
			return
		}
		if _, err := tx.ExecContext(ctx, "UPDATE vault_notes SET salt=?,iterations=?,nonce=?,ciphertext=?,updated=? WHERE id=? AND user_id=?",
			x.Salt, x.Iterations, x.Nonce, x.Ciphertext, now, id, u.ID); err != nil {
			fail(w, 500, "VAULT_FAILED")
			return
		}
		if err := tx.Commit(); err != nil {
			fail(w, 500, "VAULT_FAILED")
			return
		}
		send(w, 200, vaultNoteRow{ID: id, Salt: x.Salt, Iterations: x.Iterations, Nonce: x.Nonce, Ciphertext: x.Ciphertext, Created: created, Updated: now})
		return
	}
	if !errors.Is(err, sql.ErrNoRows) {
		fail(w, 500, "VAULT_FAILED")
		return
	}
	var count int
	if err := tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM vault_notes WHERE user_id=?", u.ID).Scan(&count); err != nil {
		fail(w, 500, "VAULT_FAILED")
		return
	}
	if count >= maxVaultNotes {
		fail(w, 409, "VAULT_LIMIT")
		return
	}
	if _, err := tx.ExecContext(ctx, "INSERT INTO vault_notes(id,user_id,salt,iterations,nonce,ciphertext,created,updated) VALUES(?,?,?,?,?,?,?,?)",
		id, u.ID, x.Salt, x.Iterations, x.Nonce, x.Ciphertext, now, now); err != nil {
		fail(w, 500, "VAULT_FAILED")
		return
	}
	if err := tx.Commit(); err != nil {
		fail(w, 500, "VAULT_FAILED")
		return
	}
	send(w, 201, vaultNoteRow{ID: id, Salt: x.Salt, Iterations: x.Iterations, Nonce: x.Nonce, Ciphertext: x.Ciphertext, Created: now, Updated: now})
}
