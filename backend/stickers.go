package main

import (
	"bytes"
	"context"
	"crypto/sha256"
	"database/sql"
	"encoding/hex"
	"errors"
	"image/png"
	"io"
	"net/http"
	"os"
	"strconv"
	"time"
)

const (
	maxStickerSide   = 512
	minStickerSide   = 64
	maxStickerUpload = 1 << 20 // PNG as sent by the client
	maxStickerBytes  = 1 << 20 // after re-encoding
	maxStickers      = 120
)

var (
	errInvalidSticker = errors.New("invalid sticker")
	stickerSlots      = make(chan struct{}, 2) // decoding is the memory-heavy part
)

func migrateStickerSchema(db *sql.DB) error {
	if _, err := db.Exec(`CREATE TABLE IF NOT EXISTS user_stickers(id TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, sum TEXT NOT NULL, data BLOB NOT NULL, created INTEGER NOT NULL, UNIQUE(user_id,sum));
CREATE INDEX IF NOT EXISTS user_stickers_user ON user_stickers(user_id,created)`); err != nil {
		return err
	}
	// kind marks how an attachment is shown: "" (normal), "sticker" or "gif".
	return addColumns(db, "message_attachments", []struct{ name, def string }{{"kind", "TEXT"}})
}

// cleanSticker accepts a PNG of 64-512 px per side and re-encodes it, which
// drops any metadata or trailing data. Animated WebP stickers are checked and
// rebuilt without their metadata instead (see sticker_webp.go).
func cleanSticker(data []byte) ([]byte, int, int, error) {
	if isWebP(data) {
		return cleanAnimatedWebP(data)
	}
	config, err := png.DecodeConfig(bytes.NewReader(data))
	if err != nil || config.Width < minStickerSide || config.Height < minStickerSide || config.Width > maxStickerSide || config.Height > maxStickerSide {
		return nil, 0, 0, errInvalidSticker
	}
	stickerSlots <- struct{}{}
	defer func() { <-stickerSlots }()
	img, err := png.Decode(bytes.NewReader(data))
	if err != nil {
		return nil, 0, 0, errInvalidSticker
	}
	var out bytes.Buffer
	enc := png.Encoder{CompressionLevel: png.BestCompression}
	if enc.Encode(&out, img) != nil || out.Len() > maxStickerBytes {
		return nil, 0, 0, errInvalidSticker
	}
	return out.Bytes(), config.Width, config.Height, nil
}

func readSticker(w http.ResponseWriter, r *http.Request) ([]byte, bool) {
	body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxStickerUpload))
	if err != nil {
		fail(w, 413, "STICKER_TOO_LARGE")
		return nil, false
	}
	return body, true
}

// addSticker stores a cleaned sticker in the user's library. Saving the same
// picture again returns the existing entry.
func (s *server) addSticker(ctx context.Context, uid string, data []byte) (string, int, error) {
	sum := sha256.Sum256(data)
	key := hex.EncodeToString(sum[:])
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return "", 500, err
	}
	defer tx.Rollback()
	var id string
	if err := tx.QueryRowContext(ctx, "SELECT id FROM user_stickers WHERE user_id=? AND sum=?", uid, key).Scan(&id); err == nil {
		return id, 200, nil
	}
	var n int
	if err := tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM user_stickers WHERE user_id=?", uid).Scan(&n); err != nil {
		return "", 500, err
	}
	if n >= maxStickers {
		return "", 409, errors.New("limit")
	}
	id = token()[:32]
	if _, err := tx.ExecContext(ctx, "INSERT INTO user_stickers(id,user_id,sum,data,created) VALUES(?,?,?,?,?)", id, uid, key, data, time.Now().UnixNano()); err != nil {
		return "", 500, err
	}
	if err := tx.Commit(); err != nil {
		return "", 500, err
	}
	return id, 201, nil
}

// stickers lists the caller's library (GET) or adds a PNG to it (POST).
func (s *server) stickers(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	if r.Method == "POST" {
		body, ok := readSticker(w, r)
		if !ok {
			return
		}
		clean, _, _, err := cleanSticker(body)
		if err != nil {
			fail(w, 400, "INVALID_STICKER")
			return
		}
		id, status, err := s.addSticker(ctx, u.ID, clean)
		switch {
		case status == 409:
			fail(w, 409, "STICKER_LIMIT")
		case err != nil:
			fail(w, 500, "STICKER_FAILED")
		default:
			send(w, status, map[string]string{"id": id})
		}
		return
	}
	rows, err := s.db.QueryContext(ctx, "SELECT id FROM user_stickers WHERE user_id=? ORDER BY created DESC", u.ID)
	if err != nil {
		fail(w, 500, "STICKER_FAILED")
		return
	}
	defer rows.Close()
	ids := []string{}
	for rows.Next() {
		var id string
		if rows.Scan(&id) == nil {
			ids = append(ids, id)
		}
	}
	send(w, 200, ids)
}

// sticker serves (GET) or removes (DELETE) one of the caller's stickers.
func (s *server) sticker(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	id := r.PathValue("id")
	if r.Method == "DELETE" {
		res, err := s.db.ExecContext(ctx, "DELETE FROM user_stickers WHERE id=? AND user_id=?", id, u.ID)
		if err != nil {
			fail(w, 500, "STICKER_FAILED")
			return
		}
		if n, _ := res.RowsAffected(); n == 0 {
			fail(w, 404, "STICKER_NOT_FOUND")
			return
		}
		send(w, 200, map[string]bool{"ok": true})
		return
	}
	var data []byte
	if s.db.QueryRowContext(ctx, "SELECT data FROM user_stickers WHERE id=? AND user_id=?", id, u.ID).Scan(&data) != nil {
		fail(w, 404, "STICKER_NOT_FOUND")
		return
	}
	serveImage(w, r, id, stickerMime(data), data)
}

type mediaMessage struct {
	name, body, kind string
	width, height    int64
	durationMs       int64
}

// sendMediaMessage stores data as the caller's media and posts it to chat as
// one message. It answers the request itself.
func (s *server) sendMediaMessage(w http.ResponseWriter, r *http.Request, u user, chat string, data io.Reader, mm mediaMessage, wantMime string) {
	ctx := r.Context()
	if s.plainMediaRefused(w, ctx, chat) {
		return
	}
	m, err := s.storeMedia(data, mm.name)
	if err != nil {
		if errors.Is(err, errMediaRead) {
			fail(w, 413, "ATTACHMENT_TOO_LARGE")
		} else {
			fail(w, 500, "ATTACHMENT_FAILED")
		}
		return
	}
	committed := false
	defer func() {
		if !committed {
			os.Remove(s.mediaPath(m.id))
		}
	}()
	if m.mime != wantMime {
		fail(w, 400, "INVALID_MEDIA")
		return
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	defer tx.Rollback()
	var used int64
	if tx.QueryRowContext(ctx, "SELECT COALESCE(SUM(size),0) FROM media WHERE owner=?", u.ID).Scan(&used) != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	if used+m.size > maxUserAttachments {
		fail(w, 413, "ATTACHMENT_QUOTA")
		return
	}
	if insertMedia(ctx, tx, m, u.ID) != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	res, err := tx.ExecContext(ctx, "INSERT INTO messages(chat_id,sender_id,body,created) VALUES(?,?,?,?)", chat, u.ID, mm.body, time.Now().Unix())
	if err != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	id, err := res.LastInsertId()
	if err != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	if _, err = tx.ExecContext(ctx, "INSERT INTO message_attachments(message_id,name,data,media_id,width,height,duration_ms,kind) VALUES(?,?,X'',?,?,?,?,?)", id, mm.name, m.id, nullInt(mm.width), nullInt(mm.height), nullInt(mm.durationMs), mm.kind); err != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	if tx.Commit() != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	committed = true
	s.publishMessage(ctx, chat, id, "new")
	s.queuePush(chat, u.ID)
	send(w, 201, map[string]any{"id": strconv.FormatInt(id, 10)})
}

// sendSticker posts a sticker: one from the caller's library (?id=) or a PNG
// in the request body (built-in stickers are drawn on the device).
func (s *server) sendSticker(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	chat := r.PathValue("chat")
	if !s.member(ctx, chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	var data []byte
	if id := r.URL.Query().Get("id"); id != "" {
		if s.db.QueryRowContext(ctx, "SELECT data FROM user_stickers WHERE id=? AND user_id=?", id, u.ID).Scan(&data) != nil {
			fail(w, 404, "STICKER_NOT_FOUND")
			return
		}
	} else {
		body, ok := readSticker(w, r)
		if !ok {
			return
		}
		data = body
	}
	clean, width, height, err := cleanSticker(data)
	if err != nil {
		fail(w, 400, "INVALID_STICKER")
		return
	}
	s.sendMediaMessage(w, r, u, chat, bytes.NewReader(clean), mediaMessage{name: stickerFileName(clean), body: "Sticker", kind: "sticker", width: int64(width), height: int64(height)}, stickerMime(clean))
}

// saveSticker copies a sticker someone sent into the caller's library.
func (s *server) saveSticker(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	chat := r.PathValue("chat")
	mid, err := strconv.ParseInt(r.PathValue("message"), 10, 64)
	if err != nil || !s.member(ctx, chat, u.ID) {
		fail(w, 404, "MESSAGE_NOT_FOUND")
		return
	}
	var media string
	err = s.db.QueryRowContext(ctx, `SELECT at.media_id FROM messages m JOIN message_attachments at ON at.message_id=m.id
 WHERE m.id=? AND m.chat_id=? AND m.deleted=0 AND at.kind='sticker' AND at.media_id IS NOT NULL
 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=m.id AND h.user_id=?)`, mid, chat, u.ID).Scan(&media)
	if err != nil || !validMediaID(media) {
		fail(w, 404, "MESSAGE_NOT_FOUND")
		return
	}
	f, err := os.Open(s.mediaPath(media))
	if err != nil {
		fail(w, 404, "MESSAGE_NOT_FOUND")
		return
	}
	data, err := io.ReadAll(io.LimitReader(f, maxStickerBytes+1))
	f.Close()
	if err != nil {
		fail(w, 500, "STICKER_FAILED")
		return
	}
	clean, _, _, err := cleanSticker(data)
	if err != nil {
		fail(w, 400, "INVALID_STICKER")
		return
	}
	id, status, err := s.addSticker(ctx, u.ID, clean)
	switch {
	case status == 409:
		fail(w, 409, "STICKER_LIMIT")
	case err != nil:
		fail(w, 500, "STICKER_FAILED")
	default:
		send(w, status, map[string]string{"id": id})
	}
}

// stickerToTop puts one saved sticker first in its owner's library, which is listed newest first.
func (s *server) stickerToTop(w http.ResponseWriter, r *http.Request, u user) {
	res, err := s.db.ExecContext(r.Context(), "UPDATE user_stickers SET created=? WHERE id=? AND user_id=?", time.Now().UnixNano(), r.PathValue("id"), u.ID)
	if err != nil {
		fail(w, 500, "STICKER_FAILED")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 {
		fail(w, 404, "NOT_FOUND")
		return
	}
	w.WriteHeader(204)
}
