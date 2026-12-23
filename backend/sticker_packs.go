package main

import (
	"context"
	"crypto/sha256"
	"database/sql"
	"encoding/hex"
	"errors"
	"net/http"
	"strings"
	"time"
	"unicode"
	"unicode/utf8"
)

const (
	maxStickerPacks     = 24
	maxPackStickers     = 60
	maxPackNameBytes    = 80
	maxPackAuthorBytes  = 80
	maxPackLicenseBytes = 120
)

var (
	errPackNotFound = errors.New("pack not found")
	errPackFull     = errors.New("pack full")
	errBadPackItem  = errors.New("invalid sticker")
)

type stickerPack struct {
	ID         string   `json:"id"`
	Name       string   `json:"name"`
	Author     string   `json:"author"`
	License    string   `json:"license"`
	Created    int64    `json:"created"`
	Updated    int64    `json:"updated"`
	StickerIDs []string `json:"stickerIds"`
}

func migrateStickerPackSchema(db *sql.DB) error {
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS sticker_packs(
 id TEXT PRIMARY KEY,
 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 name TEXT NOT NULL,
 author TEXT NOT NULL DEFAULT '',
 license TEXT NOT NULL DEFAULT '',
 created INTEGER NOT NULL,
 updated INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS sticker_packs_user ON sticker_packs(user_id,updated DESC);
CREATE TABLE IF NOT EXISTS sticker_pack_items(
 pack_id TEXT NOT NULL REFERENCES sticker_packs(id) ON DELETE CASCADE,
 sticker_id TEXT NOT NULL REFERENCES user_stickers(id) ON DELETE CASCADE,
 position INTEGER NOT NULL,
 PRIMARY KEY(pack_id,sticker_id)
);
CREATE INDEX IF NOT EXISTS sticker_pack_items_sticker ON sticker_pack_items(sticker_id);`)
	return err
}

func cleanPackText(s string, maxBytes int, required bool) (string, bool) {
	s = strings.TrimSpace(s)
	if !utf8.ValidString(s) || len(s) > maxBytes {
		return "", false
	}
	if required && len(s) == 0 {
		return "", false
	}
	for _, r := range s {
		if unicode.IsControl(r) {
			return "", false
		}
	}
	return s, true
}

func dedupePackStickerIDs(ids []string) ([]string, bool) {
	if len(ids) > maxPackStickers {
		return nil, false
	}
	seen := make(map[string]struct{}, len(ids))
	out := make([]string, 0, len(ids))
	for _, raw := range ids {
		id := strings.TrimSpace(raw)
		if !userStickerID.MatchString(id) {
			return nil, false
		}
		if _, dup := seen[id]; dup {
			continue
		}
		seen[id] = struct{}{}
		out = append(out, id)
	}
	return out, true
}

func checkOwnedStickersTx(ctx context.Context, tx *sql.Tx, uid string, ids []string) error {
	for _, id := range ids {
		var found string
		if err := tx.QueryRowContext(ctx, "SELECT id FROM user_stickers WHERE id=? AND user_id=?", id, uid).Scan(&found); err != nil {
			if errors.Is(err, sql.ErrNoRows) {
				return errBadPackItem
			}
			return err
		}
	}
	return nil
}

func (s *server) loadStickerPack(ctx context.Context, uid, packID string) (stickerPack, error) {
	var p stickerPack
	err := s.db.QueryRowContext(ctx, "SELECT id,name,author,license,created,updated FROM sticker_packs WHERE id=? AND user_id=?", packID, uid).
		Scan(&p.ID, &p.Name, &p.Author, &p.License, &p.Created, &p.Updated)
	if err != nil {
		return p, err
	}
	p.StickerIDs = []string{}
	rows, err := s.db.QueryContext(ctx, `SELECT i.sticker_id FROM sticker_pack_items i
JOIN user_stickers us ON us.id=i.sticker_id AND us.user_id=?
WHERE i.pack_id=? ORDER BY i.position ASC, i.rowid ASC`, uid, packID)
	if err != nil {
		return p, err
	}
	defer rows.Close()
	for rows.Next() {
		var sid string
		if rows.Scan(&sid) == nil {
			p.StickerIDs = append(p.StickerIDs, sid)
		}
	}
	return p, rows.Err()
}

// stickerPacks handles GET (list) and POST (create) on /sticker-packs.
func (s *server) stickerPacks(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	if r.Method == "POST" {
		var x struct {
			Name       string   `json:"name"`
			Author     string   `json:"author"`
			License    string   `json:"license"`
			StickerIDs []string `json:"stickerIds"`
		}
		if !decode(w, r, &x) {
			return
		}
		name, ok := cleanPackText(x.Name, maxPackNameBytes, true)
		if !ok {
			fail(w, 400, "INVALID_PACK_NAME")
			return
		}
		author, ok := cleanPackText(x.Author, maxPackAuthorBytes, false)
		if !ok {
			fail(w, 400, "INVALID_PACK_METADATA")
			return
		}
		license, ok := cleanPackText(x.License, maxPackLicenseBytes, false)
		if !ok {
			fail(w, 400, "INVALID_PACK_METADATA")
			return
		}
		ids, ok := dedupePackStickerIDs(x.StickerIDs)
		if !ok {
			fail(w, 400, "INVALID_STICKER")
			return
		}
		tx, err := s.db.BeginTx(ctx, nil)
		if err != nil {
			fail(w, 500, "STICKER_PACK_FAILED")
			return
		}
		defer tx.Rollback()
		var n int
		if err := tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM sticker_packs WHERE user_id=?", u.ID).Scan(&n); err != nil {
			fail(w, 500, "STICKER_PACK_FAILED")
			return
		}
		if n >= maxStickerPacks {
			fail(w, 409, "STICKER_PACK_LIMIT")
			return
		}
		if err := checkOwnedStickersTx(ctx, tx, u.ID, ids); err != nil {
			if errors.Is(err, errBadPackItem) {
				fail(w, 404, "STICKER_NOT_FOUND")
			} else {
				fail(w, 500, "STICKER_PACK_FAILED")
			}
			return
		}
		id := token()[:32]
		now := time.Now().UnixNano()
		if _, err := tx.ExecContext(ctx, "INSERT INTO sticker_packs(id,user_id,name,author,license,created,updated) VALUES(?,?,?,?,?,?,?)",
			id, u.ID, name, author, license, now, now); err != nil {
			fail(w, 500, "STICKER_PACK_FAILED")
			return
		}
		for pos, sid := range ids {
			if _, err := tx.ExecContext(ctx, "INSERT INTO sticker_pack_items(pack_id,sticker_id,position) VALUES(?,?,?)", id, sid, pos); err != nil {
				fail(w, 500, "STICKER_PACK_FAILED")
				return
			}
		}
		if err := tx.Commit(); err != nil {
			fail(w, 500, "STICKER_PACK_FAILED")
			return
		}
		send(w, 201, stickerPack{ID: id, Name: name, Author: author, License: license, Created: now, Updated: now, StickerIDs: ids})
		return
	}

	rows, err := s.db.QueryContext(ctx, "SELECT id,name,author,license,created,updated FROM sticker_packs WHERE user_id=? ORDER BY updated DESC, created DESC", u.ID)
	if err != nil {
		fail(w, 500, "STICKER_PACK_FAILED")
		return
	}
	defer rows.Close()
	packs := []stickerPack{}
	index := make(map[string]int)
	for rows.Next() {
		var p stickerPack
		if rows.Scan(&p.ID, &p.Name, &p.Author, &p.License, &p.Created, &p.Updated) != nil {
			fail(w, 500, "STICKER_PACK_FAILED")
			return
		}
		p.StickerIDs = []string{}
		index[p.ID] = len(packs)
		packs = append(packs, p)
	}
	if err := rows.Err(); err != nil {
		fail(w, 500, "STICKER_PACK_FAILED")
		return
	}
	if len(packs) > 0 {
		itemRows, err := s.db.QueryContext(ctx, `SELECT i.pack_id,i.sticker_id FROM sticker_pack_items i
JOIN sticker_packs sp ON sp.id=i.pack_id AND sp.user_id=?
JOIN user_stickers us ON us.id=i.sticker_id AND us.user_id=?
ORDER BY i.position ASC, i.rowid ASC`, u.ID, u.ID)
		if err != nil {
			fail(w, 500, "STICKER_PACK_FAILED")
			return
		}
		defer itemRows.Close()
		for itemRows.Next() {
			var pid, sid string
			if itemRows.Scan(&pid, &sid) == nil {
				if idx, ok := index[pid]; ok {
					packs[idx].StickerIDs = append(packs[idx].StickerIDs, sid)
				}
			}
		}
		if err := itemRows.Err(); err != nil {
			fail(w, 500, "STICKER_PACK_FAILED")
			return
		}
	}
	send(w, 200, packs)
}

// stickerPack handles PATCH (update/reorder) and DELETE on /sticker-packs/{id}.
func (s *server) stickerPack(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	id := r.PathValue("id")
	if !userStickerID.MatchString(id) {
		fail(w, 404, "STICKER_PACK_NOT_FOUND")
		return
	}
	if r.Method == "DELETE" {
		deleteStickers := r.URL.Query().Get("deleteStickers") == "1"
		tx, err := s.db.BeginTx(ctx, nil)
		if err != nil {
			fail(w, 500, "STICKER_PACK_FAILED")
			return
		}
		defer tx.Rollback()
		var exists string
		if err := tx.QueryRowContext(ctx, "SELECT id FROM sticker_packs WHERE id=? AND user_id=?", id, u.ID).Scan(&exists); err != nil {
			if errors.Is(err, sql.ErrNoRows) {
				fail(w, 404, "STICKER_PACK_NOT_FOUND")
			} else {
				fail(w, 500, "STICKER_PACK_FAILED")
			}
			return
		}
		var exclusive []string
		if deleteStickers {
			rows, err := tx.QueryContext(ctx, `SELECT i.sticker_id FROM sticker_pack_items i
WHERE i.pack_id=? AND NOT EXISTS(SELECT 1 FROM sticker_pack_items o WHERE o.sticker_id=i.sticker_id AND o.pack_id<>?)`, id, id)
			if err != nil {
				fail(w, 500, "STICKER_PACK_FAILED")
				return
			}
			for rows.Next() {
				var sid string
				if rows.Scan(&sid) == nil {
					exclusive = append(exclusive, sid)
				}
			}
			rows.Close()
		}
		if _, err := tx.ExecContext(ctx, "DELETE FROM sticker_packs WHERE id=? AND user_id=?", id, u.ID); err != nil {
			fail(w, 500, "STICKER_PACK_FAILED")
			return
		}
		for _, sid := range exclusive {
			if _, err := tx.ExecContext(ctx, "DELETE FROM user_stickers WHERE id=? AND user_id=?", sid, u.ID); err != nil {
				fail(w, 500, "STICKER_PACK_FAILED")
				return
			}
		}
		if err := tx.Commit(); err != nil {
			fail(w, 500, "STICKER_PACK_FAILED")
			return
		}
		send(w, 200, map[string]any{"ok": true, "deletedStickers": len(exclusive)})
		return
	}

	var x struct {
		Name       *string   `json:"name"`
		Author     *string   `json:"author"`
		License    *string   `json:"license"`
		StickerIDs *[]string `json:"stickerIds"`
	}
	if !decode(w, r, &x) {
		return
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		fail(w, 500, "STICKER_PACK_FAILED")
		return
	}
	defer tx.Rollback()
	var p stickerPack
	if err := tx.QueryRowContext(ctx, "SELECT id,name,author,license,created,updated FROM sticker_packs WHERE id=? AND user_id=?", id, u.ID).
		Scan(&p.ID, &p.Name, &p.Author, &p.License, &p.Created, &p.Updated); err != nil {
		if errors.Is(err, sql.ErrNoRows) {
			fail(w, 404, "STICKER_PACK_NOT_FOUND")
		} else {
			fail(w, 500, "STICKER_PACK_FAILED")
		}
		return
	}
	if x.Name != nil {
		name, ok := cleanPackText(*x.Name, maxPackNameBytes, true)
		if !ok {
			fail(w, 400, "INVALID_PACK_NAME")
			return
		}
		p.Name = name
	}
	if x.Author != nil {
		author, ok := cleanPackText(*x.Author, maxPackAuthorBytes, false)
		if !ok {
			fail(w, 400, "INVALID_PACK_METADATA")
			return
		}
		p.Author = author
	}
	if x.License != nil {
		license, ok := cleanPackText(*x.License, maxPackLicenseBytes, false)
		if !ok {
			fail(w, 400, "INVALID_PACK_METADATA")
			return
		}
		p.License = license
	}
	if x.StickerIDs != nil {
		ids, ok := dedupePackStickerIDs(*x.StickerIDs)
		if !ok {
			fail(w, 400, "INVALID_STICKER")
			return
		}
		if err := checkOwnedStickersTx(ctx, tx, u.ID, ids); err != nil {
			if errors.Is(err, errBadPackItem) {
				fail(w, 404, "STICKER_NOT_FOUND")
			} else {
				fail(w, 500, "STICKER_PACK_FAILED")
			}
			return
		}
		if _, err := tx.ExecContext(ctx, "DELETE FROM sticker_pack_items WHERE pack_id=?", id); err != nil {
			fail(w, 500, "STICKER_PACK_FAILED")
			return
		}
		for pos, sid := range ids {
			if _, err := tx.ExecContext(ctx, "INSERT INTO sticker_pack_items(pack_id,sticker_id,position) VALUES(?,?,?)", id, sid, pos); err != nil {
				fail(w, 500, "STICKER_PACK_FAILED")
				return
			}
		}
	}
	p.Updated = time.Now().UnixNano()
	if _, err := tx.ExecContext(ctx, "UPDATE sticker_packs SET name=?,author=?,license=?,updated=? WHERE id=? AND user_id=?",
		p.Name, p.Author, p.License, p.Updated, id, u.ID); err != nil {
		fail(w, 500, "STICKER_PACK_FAILED")
		return
	}
	if err := tx.Commit(); err != nil {
		fail(w, 500, "STICKER_PACK_FAILED")
		return
	}
	loaded, err := s.loadStickerPack(ctx, u.ID, id)
	if err != nil {
		fail(w, 500, "STICKER_PACK_FAILED")
		return
	}
	send(w, 200, loaded)
}

func (s *server) addStickerToPack(ctx context.Context, uid, packID, stickerID string) (int, error) {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return 500, err
	}
	defer tx.Rollback()
	var exists string
	if err := tx.QueryRowContext(ctx, "SELECT id FROM sticker_packs WHERE id=? AND user_id=?", packID, uid).Scan(&exists); err != nil {
		if errors.Is(err, sql.ErrNoRows) {
			return 404, errPackNotFound
		}
		return 500, err
	}
	if err := tx.QueryRowContext(ctx, "SELECT id FROM user_stickers WHERE id=? AND user_id=?", stickerID, uid).Scan(&exists); err != nil {
		if errors.Is(err, sql.ErrNoRows) {
			return 404, errBadPackItem
		}
		return 500, err
	}
	var already int
	if err := tx.QueryRowContext(ctx, "SELECT 1 FROM sticker_pack_items WHERE pack_id=? AND sticker_id=?", packID, stickerID).Scan(&already); err == nil {
		return 200, nil
	}
	var count int
	if err := tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM sticker_pack_items WHERE pack_id=?", packID).Scan(&count); err != nil {
		return 500, err
	}
	if count >= maxPackStickers {
		return 409, errPackFull
	}
	var maxPos int
	_ = tx.QueryRowContext(ctx, "SELECT COALESCE(MAX(position),-1) FROM sticker_pack_items WHERE pack_id=?", packID).Scan(&maxPos)
	now := time.Now().UnixNano()
	if _, err := tx.ExecContext(ctx, "INSERT INTO sticker_pack_items(pack_id,sticker_id,position) VALUES(?,?,?)", packID, stickerID, maxPos+1); err != nil {
		return 500, err
	}
	if _, err := tx.ExecContext(ctx, "UPDATE sticker_packs SET updated=? WHERE id=? AND user_id=?", now, packID, uid); err != nil {
		return 500, err
	}
	if err := tx.Commit(); err != nil {
		return 500, err
	}
	return 201, nil
}

// addRawStickerToPack stores a cleaned PNG in user_stickers and links it into
// packID inside one transaction, so a full or missing pack never consumes quota.
func (s *server) addRawStickerToPack(ctx context.Context, uid, packID string, data []byte) (string, int, error) {
	sum := sha256.Sum256(data)
	key := hex.EncodeToString(sum[:])
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return "", 500, err
	}
	defer tx.Rollback()
	var exists string
	if err := tx.QueryRowContext(ctx, "SELECT id FROM sticker_packs WHERE id=? AND user_id=?", packID, uid).Scan(&exists); err != nil {
		if errors.Is(err, sql.ErrNoRows) {
			return "", 404, errPackNotFound
		}
		return "", 500, err
	}
	var stickerID string
	if err := tx.QueryRowContext(ctx, "SELECT id FROM user_stickers WHERE user_id=? AND sum=?", uid, key).Scan(&stickerID); err != nil {
		if !errors.Is(err, sql.ErrNoRows) {
			return "", 500, err
		}
		var n int
		if err := tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM user_stickers WHERE user_id=?", uid).Scan(&n); err != nil {
			return "", 500, err
		}
		if n >= maxStickers {
			return "", 409, errors.New("sticker limit")
		}
		stickerID = token()[:32]
		if _, err := tx.ExecContext(ctx, "INSERT INTO user_stickers(id,user_id,sum,data,created) VALUES(?,?,?,?,?)", stickerID, uid, key, data, time.Now().UnixNano()); err != nil {
			return "", 500, err
		}
	}
	var already int
	if err := tx.QueryRowContext(ctx, "SELECT 1 FROM sticker_pack_items WHERE pack_id=? AND sticker_id=?", packID, stickerID).Scan(&already); err == nil {
		if err := tx.Commit(); err != nil {
			return "", 500, err
		}
		return stickerID, 200, nil
	}
	var count int
	if err := tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM sticker_pack_items WHERE pack_id=?", packID).Scan(&count); err != nil {
		return "", 500, err
	}
	if count >= maxPackStickers {
		return "", 409, errPackFull
	}
	var maxPos int
	_ = tx.QueryRowContext(ctx, "SELECT COALESCE(MAX(position),-1) FROM sticker_pack_items WHERE pack_id=?", packID).Scan(&maxPos)
	now := time.Now().UnixNano()
	if _, err := tx.ExecContext(ctx, "INSERT INTO sticker_pack_items(pack_id,sticker_id,position) VALUES(?,?,?)", packID, stickerID, maxPos+1); err != nil {
		return "", 500, err
	}
	if _, err := tx.ExecContext(ctx, "UPDATE sticker_packs SET updated=? WHERE id=? AND user_id=?", now, packID, uid); err != nil {
		return "", 500, err
	}
	if err := tx.Commit(); err != nil {
		return "", 500, err
	}
	return stickerID, 201, nil
}

// stickerPackAdd handles POST /sticker-packs/{id}/stickers.
// Accepts JSON {"stickerId": "..."} to link an existing sticker, or raw PNG bytes
// to clean, store in user_stickers, and add to the pack atomically.
func (s *server) stickerPackAdd(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	packID := r.PathValue("id")
	if !userStickerID.MatchString(packID) {
		fail(w, 404, "STICKER_PACK_NOT_FOUND")
		return
	}
	if strings.HasPrefix(r.Header.Get("Content-Type"), "application/json") {
		var x struct {
			StickerID string `json:"stickerId"`
		}
		if !decode(w, r, &x) {
			return
		}
		if !userStickerID.MatchString(x.StickerID) {
			fail(w, 400, "INVALID_STICKER")
			return
		}
		status, err := s.addStickerToPack(ctx, u.ID, packID, x.StickerID)
		switch {
		case errors.Is(err, errPackNotFound):
			fail(w, 404, "STICKER_PACK_NOT_FOUND")
		case errors.Is(err, errBadPackItem):
			fail(w, 404, "STICKER_NOT_FOUND")
		case errors.Is(err, errPackFull):
			fail(w, 409, "STICKER_PACK_FULL")
		case err != nil:
			fail(w, 500, "STICKER_PACK_FAILED")
		default:
			send(w, status, map[string]string{"id": x.StickerID, "packId": packID})
		}
		return
	}
	// Verify pack ownership before doing expensive PNG decoding.
	var exists string
	if err := s.db.QueryRowContext(ctx, "SELECT id FROM sticker_packs WHERE id=? AND user_id=?", packID, u.ID).Scan(&exists); err != nil {
		if errors.Is(err, sql.ErrNoRows) {
			fail(w, 404, "STICKER_PACK_NOT_FOUND")
		} else {
			fail(w, 500, "STICKER_PACK_FAILED")
		}
		return
	}
	body, ok := readSticker(w, r)
	if !ok {
		return
	}
	clean, _, _, err := cleanSticker(body)
	if err != nil {
		fail(w, 400, "INVALID_STICKER")
		return
	}
	stickerID, status, err := s.addRawStickerToPack(ctx, u.ID, packID, clean)
	switch {
	case errors.Is(err, errPackNotFound):
		fail(w, 404, "STICKER_PACK_NOT_FOUND")
	case errors.Is(err, errPackFull):
		fail(w, 409, "STICKER_PACK_FULL")
	case status == 409:
		fail(w, 409, "STICKER_LIMIT")
	case err != nil:
		fail(w, 500, "STICKER_PACK_FAILED")
	default:
		send(w, status, map[string]string{"id": stickerID, "packId": packID})
	}
}

// stickerPackRemove handles DELETE /sticker-packs/{id}/stickers/{sticker}.
// Removes the sticker from the pack without deleting it from the user's library.
func (s *server) stickerPackRemove(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	packID := r.PathValue("id")
	stickerID := r.PathValue("sticker")
	if !userStickerID.MatchString(packID) || !userStickerID.MatchString(stickerID) {
		fail(w, 404, "STICKER_NOT_FOUND")
		return
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		fail(w, 500, "STICKER_PACK_FAILED")
		return
	}
	defer tx.Rollback()
	var exists string
	if err := tx.QueryRowContext(ctx, "SELECT id FROM sticker_packs WHERE id=? AND user_id=?", packID, u.ID).Scan(&exists); err != nil {
		if errors.Is(err, sql.ErrNoRows) {
			fail(w, 404, "STICKER_PACK_NOT_FOUND")
		} else {
			fail(w, 500, "STICKER_PACK_FAILED")
		}
		return
	}
	res, err := tx.ExecContext(ctx, "DELETE FROM sticker_pack_items WHERE pack_id=? AND sticker_id=?", packID, stickerID)
	if err != nil {
		fail(w, 500, "STICKER_PACK_FAILED")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 {
		fail(w, 404, "STICKER_NOT_FOUND")
		return
	}
	_, _ = tx.ExecContext(ctx, "UPDATE sticker_packs SET updated=? WHERE id=? AND user_id=?", time.Now().UnixNano(), packID, u.ID)
	if err := tx.Commit(); err != nil {
		fail(w, 500, "STICKER_PACK_FAILED")
		return
	}
	send(w, 200, map[string]bool{"ok": true})
}
