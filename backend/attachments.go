package main

import (
	"bytes"
	"encoding/base64"
	"errors"
	"mime"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"time"
	"unicode"
	"unicode/utf8"
)

const maxAttachment = 25 << 20
const maxUserAttachments = 512 << 20
const maxAttachmentCaption = 2048

// Shared process-wide limit for attachment transfers.
var attachmentSlots = make(chan struct{}, 2)

func acquireAttachment(w http.ResponseWriter) bool {
	select {
	case attachmentSlots <- struct{}{}:
		return true
	default:
		fail(w, 429, "ATTACHMENT_BUSY")
		return false
	}
}
func releaseAttachment() { <-attachmentSlots }

// A caption is part of the attachment message body, not a second message.
// The header is used only for unencrypted uploads to avoid caption text in URLs.
// E2EE uploads put it inside the signed encrypted message envelope.
func attachmentCaptionHeader(r *http.Request) (string, error) {
	values := r.Header.Values("X-Bliss-Caption")
	if len(values) == 0 {
		return "", nil
	}
	if len(values) != 1 || len(values[0]) > base64.RawURLEncoding.EncodedLen(maxAttachmentCaption) {
		return "", errors.New("invalid caption")
	}
	data, err := base64.RawURLEncoding.Strict().DecodeString(values[0])
	if err != nil || len(data) > maxAttachmentCaption || !utf8.Valid(data) || bytes.IndexByte(data, 0) >= 0 {
		return "", errors.New("invalid caption")
	}
	return strings.TrimSpace(string(data)), nil
}

// Store the file on disk, then record it with its message in one transaction.
// Never serve user content inline.
func (s *server) uploadAttachment(w http.ResponseWriter, r *http.Request, u user) {
	chat := r.PathValue("chat")
	if !s.member(r.Context(), chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	if s.plainMediaRefused(w, r.Context(), chat) {
		return
	}
	if !acquireAttachment(w) {
		return
	}
	defer releaseAttachment()
	name := strings.TrimSpace(r.URL.Query().Get("name"))
	if name == "" || len(name) > 200 || strings.ContainsAny(name, "/\\") || strings.IndexFunc(name, unicode.IsControl) >= 0 {
		fail(w, 400, "INVALID_FILENAME")
		return
	}
	viewOnce := r.URL.Query().Get("viewOnce") == "1"
	caption, err := attachmentCaptionHeader(r)
	if err != nil || (viewOnce && caption != "") {
		fail(w, 400, "INVALID_CAPTION")
		return
	}
	rc := http.NewResponseController(w)
	_ = rc.SetReadDeadline(time.Now().Add(3 * time.Minute))
	_ = rc.SetWriteDeadline(time.Now().Add(4 * time.Minute))
	r.Body = http.MaxBytesReader(w, r.Body, maxAttachment)
	m, err := s.storeMedia(r.Body, name)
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
	committed := false
	defer func() {
		if !committed {
			os.Remove(s.mediaPath(m.id))
		}
	}()
	meta, err := parseMediaMeta(r.URL.Query(), m.mime)
	if err != nil {
		fail(w, 400, "INVALID_MEDIA_META")
		return
	}
	body := "Attachment: " + name
	if caption != "" {
		body = caption
	}
	if viewOnce {
		isPhoto, isVideo := strings.HasPrefix(m.mime, "image/"), strings.HasPrefix(m.mime, "video/")
		if !inlineTypes[m.mime] || !(isPhoto || isVideo) {
			fail(w, 400, "VIEW_ONCE_MEDIA")
			return
		}
		meta = mediaMeta{} // no thumbnail or blurred preview
		name = "view-once" + strings.ToLower(filepath.Ext(name))
		body = "View once photo"
		if isVideo {
			body = "View once video"
		}
	}
	tx, err := s.db.BeginTx(r.Context(), nil)
	if err != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	defer tx.Rollback()
	// Encryption could become mandatory while the file was being uploaded.
	// Check again in the same write transaction before persisting plaintext.
	var encrypted bool
	if err := tx.QueryRowContext(r.Context(), "SELECT EXISTS(SELECT 1 FROM chat_e2ee WHERE chat_id=?)", chat).Scan(&encrypted); err != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	if encrypted {
		fail(w, 400, "E2EE_REQUIRED")
		return
	}
	var used int64
	if tx.QueryRowContext(r.Context(), "SELECT COALESCE(SUM(size),0) FROM media WHERE owner=?", u.ID).Scan(&used) != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	if used+m.size > maxUserAttachments {
		fail(w, 413, "ATTACHMENT_QUOTA")
		return
	}
	if insertMedia(r.Context(), tx, m, u.ID) != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	if meta.thumb != "" && claimThumbnail(r.Context(), tx, meta.thumb, u.ID) != nil {
		fail(w, 400, "INVALID_MEDIA_META")
		return
	}
	now := time.Now().Unix()
	res, err := tx.ExecContext(r.Context(), "INSERT INTO messages(chat_id,sender_id,body,created) VALUES(?,?,?,?)", chat, u.ID, body, now)
	if err != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	id, err := res.LastInsertId()
	if err != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	if _, err = tx.ExecContext(r.Context(), "INSERT INTO message_attachments(message_id,name,data,media_id,width,height,duration_ms,thumb_id,placeholder,waveform,view_once) VALUES(?,?,X'',?,?,?,?,?,?,?,?)", id, name, m.id, nullInt(meta.width), nullInt(meta.height), nullInt(meta.durationMs), nullStr(meta.thumb), nullStr(meta.placeholder), nullStr(meta.waveform), viewOnce); err != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	if tx.Commit() != nil {
		fail(w, 500, "ATTACHMENT_FAILED")
		return
	}
	committed = true
	s.publishMessage(r.Context(), chat, id, "new")
	s.queuePush(chat, u.ID)
	send(w, 201, map[string]any{"id": strconv.FormatInt(id, 10), "attachment": map[string]any{"name": name, "size": m.size, "mime": m.mime}})
}

func nullInt(n int64) any {
	if n == 0 {
		return nil
	}
	return n
}

func nullStr(v string) any {
	if v == "" {
		return nil
	}
	return v
}

func (s *server) downloadAttachment(w http.ResponseWriter, r *http.Request, u user) {
	chat := r.PathValue("chat")
	if !s.member(r.Context(), chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	if !acquireAttachment(w) {
		return
	}
	defer releaseAttachment()
	var name, mediaID string
	var data []byte
	if s.db.QueryRowContext(r.Context(), "SELECT a.name,COALESCE(a.media_id,''),a.data FROM message_attachments a JOIN messages m ON m.id=a.message_id WHERE m.id=? AND m.chat_id=? AND m.deleted=0 AND (m.expires_at IS NULL OR m.expires_at>unixepoch()) AND a.view_once=0 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=m.id AND h.user_id=?)", r.PathValue("message"), chat, u.ID).Scan(&name, &mediaID, &data) != nil {
		fail(w, 404, "ATTACHMENT_NOT_FOUND")
		return
	}
	_ = http.NewResponseController(w).SetWriteDeadline(time.Now().Add(3 * time.Minute))
	w.Header().Set("Content-Type", "application/octet-stream")
	w.Header().Set("Content-Disposition", mime.FormatMediaType("attachment", map[string]string{"filename": name}))
	w.Header().Set("Cache-Control", "no-store")
	if mediaID == "" { // not yet migrated
		http.ServeContent(w, r, "", time.Time{}, bytes.NewReader(data))
		return
	}
	if !validMediaID(mediaID) {
		fail(w, 404, "ATTACHMENT_NOT_FOUND")
		return
	}
	f, err := os.Open(s.mediaPath(mediaID))
	if err != nil {
		w.Header().Del("Content-Disposition")
		fail(w, 404, "ATTACHMENT_NOT_FOUND")
		return
	}
	defer f.Close()
	http.ServeContent(w, r, "", time.Time{}, f)
}
