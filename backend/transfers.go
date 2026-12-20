package main

import (
	"database/sql"
	"encoding/base64"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"regexp"
	"strings"
	"time"
)

const (
	maxActiveTransfers  = 5
	transferTTLSeconds  = 900 // 15 minutes
	minTransferIter     = 100000
	maxTransferIter     = 1000000
	maxTransferCipherB64 = 2 * 1024 * 1024 // ~1.5 MiB encrypted bundle
)

var transferSHA256Re = regexp.MustCompile(`^[0-9a-f]{64}$`)

type deviceTransferMeta struct {
	ID      string `json:"id"`
	Created int64  `json:"created"`
	Expires int64  `json:"expires"`
	Size    int    `json:"size"`
}

type deviceTransferPayload struct {
	ID         string `json:"id"`
	Salt       string `json:"salt"`
	Iterations int    `json:"iterations"`
	Nonce      string `json:"nonce"`
	Ciphertext string `json:"ciphertext"`
	SHA256     string `json:"sha256"`
	Created    int64  `json:"created"`
	Expires    int64  `json:"expires"`
}

func migrateTransferSchema(db *sql.DB) error {
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS device_transfers(
 id TEXT PRIMARY KEY,
 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 salt TEXT NOT NULL,
 iterations INTEGER NOT NULL,
 nonce TEXT NOT NULL,
 ciphertext TEXT NOT NULL,
 sha256 TEXT NOT NULL,
 created INTEGER NOT NULL,
 expires INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS device_transfers_user ON device_transfers(user_id,expires DESC);`)
	return err
}

func validTransferB64(s string, minBytes, maxBytes, maxLen int) bool {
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

// transfers handles GET (list active) and POST (create ephemeral bundle) on /transfers.
func (s *server) transfers(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	now := time.Now().Unix()
	if r.Method == "POST" {
		var x struct {
			ID         string `json:"id"`
			Salt       string `json:"salt"`
			Iterations int    `json:"iterations"`
			Nonce      string `json:"nonce"`
			Ciphertext string `json:"ciphertext"`
			SHA256     string `json:"sha256"`
		}
		if !strings.EqualFold(strings.TrimSpace(strings.SplitN(r.Header.Get("Content-Type"), ";", 2)[0]), "application/json") {
			fail(w, 415, "JSON_REQUIRED")
			return
		}
		dec := json.NewDecoder(http.MaxBytesReader(w, r.Body, maxTransferCipherB64+4096))
		dec.DisallowUnknownFields()
		if dec.Decode(&x) != nil || dec.Decode(&struct{}{}) != io.EOF {
			fail(w, 400, "INVALID_JSON")
			return
		}
		if !userStickerID.MatchString(x.ID) ||
			!transferSHA256Re.MatchString(x.SHA256) ||
			x.Iterations < minTransferIter || x.Iterations > maxTransferIter ||
			!validTransferB64(x.Salt, 16, 32, 64) ||
			!validTransferB64(x.Nonce, 12, 16, 32) ||
			!validTransferB64(x.Ciphertext, 16, 1600000, maxTransferCipherB64) {
			fail(w, 400, "INVALID_TRANSFER")
			return
		}
		tx, err := s.db.BeginTx(ctx, nil)
		if err != nil {
			fail(w, 500, "TRANSFER_FAILED")
			return
		}
		defer tx.Rollback()
		_, _ = tx.ExecContext(ctx, "DELETE FROM device_transfers WHERE expires<=?", now)
		var count int
		if err := tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM device_transfers WHERE user_id=? AND expires>?", u.ID, now).Scan(&count); err != nil {
			fail(w, 500, "TRANSFER_FAILED")
			return
		}
		if count >= maxActiveTransfers {
			fail(w, 409, "TRANSFER_LIMIT")
			return
		}
		var exists string
		if err := tx.QueryRowContext(ctx, "SELECT id FROM device_transfers WHERE id=?", x.ID).Scan(&exists); err == nil {
			fail(w, 409, "TRANSFER_EXISTS")
			return
		}
		expires := now + transferTTLSeconds
		if _, err := tx.ExecContext(ctx, "INSERT INTO device_transfers(id,user_id,salt,iterations,nonce,ciphertext,sha256,created,expires) VALUES(?,?,?,?,?,?,?,?,?)",
			x.ID, u.ID, x.Salt, x.Iterations, x.Nonce, x.Ciphertext, x.SHA256, now, expires); err != nil {
			fail(w, 500, "TRANSFER_FAILED")
			return
		}
		if err := tx.Commit(); err != nil {
			fail(w, 500, "TRANSFER_FAILED")
			return
		}
		send(w, 201, deviceTransferMeta{ID: x.ID, Created: now, Expires: expires, Size: len(x.Ciphertext)})
		return
	}

	_, _ = s.db.ExecContext(ctx, "DELETE FROM device_transfers WHERE expires<=?", now)
	rows, err := s.db.QueryContext(ctx, "SELECT id,created,expires,length(ciphertext) FROM device_transfers WHERE user_id=? AND expires>? ORDER BY created DESC", u.ID, now)
	if err != nil {
		fail(w, 500, "TRANSFER_FAILED")
		return
	}
	defer rows.Close()
	out := []deviceTransferMeta{}
	for rows.Next() {
		var m deviceTransferMeta
		if rows.Scan(&m.ID, &m.Created, &m.Expires, &m.Size) == nil {
			out = append(out, m)
		}
	}
	if err := rows.Err(); err != nil {
		fail(w, 500, "TRANSFER_FAILED")
		return
	}
	send(w, 200, out)
}

// transfer handles GET (fetch encrypted bundle) and DELETE (revoke) on /transfers/{id}.
func (s *server) transfer(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	id := r.PathValue("id")
	if !userStickerID.MatchString(id) {
		fail(w, 404, "TRANSFER_NOT_FOUND")
		return
	}
	if r.Method == "DELETE" {
		res, err := s.db.ExecContext(ctx, "DELETE FROM device_transfers WHERE id=? AND user_id=?", id, u.ID)
		if err != nil {
			fail(w, 500, "TRANSFER_FAILED")
			return
		}
		if n, _ := res.RowsAffected(); n == 0 {
			fail(w, 404, "TRANSFER_NOT_FOUND")
			return
		}
		send(w, 200, map[string]bool{"ok": true})
		return
	}
	var p deviceTransferPayload
	now := time.Now().Unix()
	err := s.db.QueryRowContext(ctx, "SELECT id,salt,iterations,nonce,ciphertext,sha256,created,expires FROM device_transfers WHERE id=? AND user_id=? AND expires>?",
		id, u.ID, now).Scan(&p.ID, &p.Salt, &p.Iterations, &p.Nonce, &p.Ciphertext, &p.SHA256, &p.Created, &p.Expires)
	if errors.Is(err, sql.ErrNoRows) {
		fail(w, 404, "TRANSFER_NOT_FOUND")
		return
	}
	if err != nil {
		fail(w, 500, "TRANSFER_FAILED")
		return
	}
	send(w, 200, p)
}
