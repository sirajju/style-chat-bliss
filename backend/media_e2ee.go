package main

import (
	"bytes"
	"context"
	"database/sql"
	"errors"
	"net/http"
	"os"
	"strconv"
	"time"
)

// e2eeMime marks media that is end-to-end encrypted: opaque bytes the server
// can't read. The real type, name, size and the key travel inside the
// message envelope.
const e2eeMime = "application/x-bliss-e2ee"

// maxBlobPending bounds encrypted uploads not yet attached to a message.
const maxBlobPending = 24

// blobOverhead allows for the AES-GCM tag and any framing.
const blobOverhead = 4096

// encryptedMedia is the media part of an encrypted message.
type encryptedMedia struct {
	File     string `json:"file"`
	Thumb    string `json:"thumb"`
	Kind     string `json:"kind"`
	ViewOnce bool   `json:"viewOnce"`
}

func (m *encryptedMedia) valid() bool {
	if !validMediaID(m.File) || m.Thumb != "" && (!validMediaID(m.Thumb) || m.Thumb == m.File) {
		return false
	}
	switch m.Kind {
	case "", "sticker", "gif":
	default:
		return false
	}
	return !m.ViewOnce || m.Kind == "" && m.Thumb == ""
}

// uploadBlob stores an encrypted file (or thumbnail) for a message the caller
// is about to send. It stays pending until a message claims it; unclaimed
// blobs are swept after orphanAge.
func (s *server) uploadBlob(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	chat := r.PathValue("chat")
	if !s.member(ctx, chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	s.storeEncryptedBlob(w, r, u)
}

// Shared bounded, quota-checked ciphertext staging. Callers authorize the
// upload context first; a subsequent transaction must claim the blob.
func (s *server) storeEncryptedBlob(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	var pending int
	if s.db.QueryRowContext(ctx, "SELECT COUNT(*) FROM media WHERE owner=? AND pending=1 AND mime=?", u.ID, e2eeMime).Scan(&pending) != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	if pending >= maxBlobPending {
		fail(w, 429, "TOO_MANY_UPLOADS")
		return
	}
	if !acquireAttachment(w) {
		return
	}
	defer releaseAttachment()
	rc := http.NewResponseController(w)
	_ = rc.SetReadDeadline(time.Now().Add(3 * time.Minute))
	_ = rc.SetWriteDeadline(time.Now().Add(4 * time.Minute))
	r.Body = http.MaxBytesReader(w, r.Body, maxAttachment+blobOverhead)
	m, err := s.storeMedia(r.Body, "blob")
	switch {
	case errors.Is(err, errEmptyMedia):
		fail(w, 400, "EMPTY_ATTACHMENT")
		return
	case errors.Is(err, errMediaRead):
		fail(w, 413, "ATTACHMENT_TOO_LARGE")
		return
	case err != nil:
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	m.mime = e2eeMime
	committed := false
	defer func() {
		if !committed {
			os.Remove(s.mediaPath(m.id))
		}
	}()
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
	if _, err := tx.ExecContext(ctx, "INSERT INTO media(id,owner,mime,size,sha256,created,pending) VALUES(?,?,?,?,?,?,1)", m.id, u.ID, m.mime, m.size, m.sum, time.Now().Unix()); err != nil || tx.Commit() != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	committed = true
	send(w, 201, map[string]any{"id": m.id, "size": m.size})
}

// claimBlob attaches a pending encrypted upload of owner to a message in tx.
func claimBlob(ctx context.Context, tx *sql.Tx, id, owner string) error {
	res, err := tx.ExecContext(ctx, "UPDATE media SET pending=0 WHERE id=? AND owner=? AND pending=1 AND mime=?", id, owner, e2eeMime)
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n != 1 {
		return errors.New("blob unavailable")
	}
	return nil
}

// attachEncryptedMedia records the encrypted file of message mid.
func attachEncryptedMedia(ctx context.Context, tx *sql.Tx, mid int64, owner string, m *encryptedMedia) error {
	if err := claimBlob(ctx, tx, m.File, owner); err != nil {
		return err
	}
	if m.Thumb != "" {
		if err := claimBlob(ctx, tx, m.Thumb, owner); err != nil {
			return err
		}
	}
	_, err := tx.ExecContext(ctx, "INSERT INTO message_attachments(message_id,name,data,media_id,thumb_id,kind,view_once) VALUES(?,'encrypted',X'',?,?,?,?)", mid, m.File, nullStr(m.Thumb), nullStr(m.Kind), m.ViewOnce)
	return err
}

// gifFile downloads a GIF for the caller's browser, which encrypts it and
// sends it like any other video. The provider only ever sees the server.
func (s *server) gifFile(w http.ResponseWriter, r *http.Request, u user) {
	body, width, height, ok := s.fetchGif(w, r, u, r.URL.Query().Get("id"))
	if !ok {
		return
	}
	w.Header().Set("Content-Type", "application/octet-stream")
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-Gif-Width", strconv.FormatInt(width, 10))
	w.Header().Set("X-Gif-Height", strconv.FormatInt(height, 10))
	http.ServeContent(w, r, "", time.Time{}, bytes.NewReader(body))
}

// plainMediaRefused answers E2EE_REQUIRED when a chat only takes encrypted media.
func (s *server) plainMediaRefused(w http.ResponseWriter, ctx context.Context, chat string) bool {
	if chatEncrypted(ctx, s.db, chat) {
		fail(w, 400, "E2EE_REQUIRED")
		return true
	}
	return false
}
