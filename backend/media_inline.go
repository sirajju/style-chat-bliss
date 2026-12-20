package main

import (
	"bytes"
	"context"
	"database/sql"
	"encoding/base64"
	"errors"
	"image/jpeg"
	"io"
	"mime"
	"net/http"
	"net/url"
	"os"
	"strconv"
	"strings"
	"time"
)

// Inline media: the sender's browser measures each photo, video or audio file
// and makes a small JPEG thumbnail (a video's poster), a tiny blurred
// placeholder and, for audio, a waveform. The server only validates these;
// it never decodes or transcodes the media itself.
//
// Media is served inline only for types browsers render passively (raster
// images, audio, video), with nosniff and a sandboxing CSP, so a file can
// never run script on this origin. Everything else stays download-only.

const (
	maxThumbnail       = 256 << 10
	maxThumbnailSide   = 640
	maxPlaceholder     = 2048 // base64 characters, fits the header limit
	maxPlaceholderSide = 64
	maxWaveformBars    = 128
	maxMediaSide       = 20000
	maxDurationMs      = 24 * 3600 * 1000
)

// inlineTypes lists the MIME types served for inline display.
var inlineTypes = map[string]bool{
	"image/png": true, "image/jpeg": true, "image/gif": true, "image/webp": true,
	"video/mp4": true, "video/webm": true, "video/quicktime": true,
	"audio/mpeg": true, "audio/ogg": true, "audio/mp4": true, "audio/aac": true,
	"audio/wave": true, "audio/webm": true, "application/ogg": true,
}

// Inline media requests wait briefly for one of these slots instead of failing
// at once: a chat screen loads many images together.
var inlineSlots = make(chan struct{}, 8)

func migrateMediaMetaSchema(db *sql.DB) error {
	if err := addColumns(db, "media", []struct{ name, def string }{{"pending", "INTEGER NOT NULL DEFAULT 0"}}); err != nil {
		return err
	}
	return addColumns(db, "message_attachments", []struct{ name, def string }{
		{"width", "INTEGER"}, {"height", "INTEGER"}, {"duration_ms", "INTEGER"},
		{"thumb_id", "TEXT"}, {"placeholder", "TEXT"}, {"waveform", "TEXT"},
	})
}

func addColumns(db *sql.DB, table string, cols []struct{ name, def string }) error {
	for _, col := range cols {
		var n int
		if err := db.QueryRow(`SELECT COUNT(*) FROM pragma_table_info(?) WHERE name=?`, table, col.name).Scan(&n); err != nil {
			return err
		}
		if n == 0 {
			if _, err := db.Exec("ALTER TABLE " + table + " ADD COLUMN " + col.name + " " + col.def); err != nil {
				return err
			}
		}
	}
	return nil
}

// mediaMeta is what the client may attach to an upload.
type mediaMeta struct {
	width, height, durationMs int64
	thumb, placeholder        string
	waveform                  string
}

func parseBounded(q url.Values, key string, max int64) (int64, error) {
	v := q.Get(key)
	if v == "" {
		return 0, nil
	}
	n, err := strconv.ParseInt(v, 10, 64)
	if err != nil || n < 1 || n > max {
		return 0, errors.New(key)
	}
	return n, nil
}

// jpegSize returns the dimensions of a baseline or progressive JPEG.
func jpegSize(b []byte) (int, int, bool) {
	if len(b) < 4 || b[0] != 0xff || b[1] != 0xd8 {
		return 0, 0, false
	}
	c, err := jpeg.DecodeConfig(bytes.NewReader(b))
	if err != nil || c.Width < 1 || c.Height < 1 {
		return 0, 0, false
	}
	return c.Width, c.Height, true
}

// parseMediaMeta validates the optional metadata query parameters. Fields that
// do not apply to the file's type are dropped.
func parseMediaMeta(q url.Values, fileMime string) (mediaMeta, error) {
	var m mediaMeta
	var err error
	visual := strings.HasPrefix(fileMime, "image/") || strings.HasPrefix(fileMime, "video/")
	timed := strings.HasPrefix(fileMime, "audio/") || strings.HasPrefix(fileMime, "video/") || fileMime == "application/ogg"
	if m.width, err = parseBounded(q, "w", maxMediaSide); err != nil {
		return m, err
	}
	if m.height, err = parseBounded(q, "h", maxMediaSide); err != nil {
		return m, err
	}
	if (m.width == 0) != (m.height == 0) {
		return m, errors.New("w/h")
	}
	if m.durationMs, err = parseBounded(q, "duration", maxDurationMs); err != nil {
		return m, err
	}
	if t := q.Get("thumb"); t != "" {
		if !validMediaID(t) {
			return m, errors.New("thumb")
		}
		m.thumb = t
	}
	if p := q.Get("placeholder"); p != "" {
		raw, err := base64.StdEncoding.DecodeString(p)
		if err != nil || len(p) > maxPlaceholder {
			return m, errors.New("placeholder")
		}
		if w, h, ok := jpegSize(raw); !ok || w > maxPlaceholderSide || h > maxPlaceholderSide {
			return m, errors.New("placeholder")
		}
		m.placeholder = p
	}
	if wf := q.Get("waveform"); wf != "" {
		raw, err := base64.RawURLEncoding.DecodeString(wf)
		if err != nil || len(raw) < 1 || len(raw) > maxWaveformBars {
			return m, errors.New("waveform")
		}
		m.waveform = wf
	}
	if !visual {
		m.width, m.height, m.thumb, m.placeholder = 0, 0, "", ""
	}
	if !timed {
		m.durationMs = 0
	}
	if !strings.HasPrefix(fileMime, "audio/") && fileMime != "video/webm" && fileMime != "application/ogg" {
		m.waveform = "" // voice notes are WebM or Ogg; other video carries no waveform
	}
	return m, nil
}

// claimThumbnail attaches an uploaded thumbnail to an attachment in tx.
func claimThumbnail(ctx context.Context, tx *sql.Tx, id, owner string) error {
	res, err := tx.ExecContext(ctx, "UPDATE media SET pending=0 WHERE id=? AND owner=? AND pending=1 AND mime='image/jpeg'", id, owner)
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n != 1 {
		return errors.New("thumbnail unavailable")
	}
	return nil
}

// uploadThumbnail stores a small JPEG the client made for a photo or video it
// is about to send. It stays pending until an upload claims it; unclaimed
// thumbnails are swept after an hour.
func (s *server) uploadThumbnail(w http.ResponseWriter, r *http.Request, u user) {
	chat := r.PathValue("chat")
	if !s.member(r.Context(), chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxThumbnail))
	if err != nil {
		fail(w, 413, "THUMBNAIL_TOO_LARGE")
		return
	}
	if wd, ht, ok := jpegSize(body); !ok || wd > maxThumbnailSide || ht > maxThumbnailSide {
		fail(w, 400, "INVALID_THUMBNAIL")
		return
	}
	m, err := s.storeMedia(bytes.NewReader(body), "thumb.jpg")
	if err != nil || m.mime != "image/jpeg" {
		if err == nil {
			os.Remove(s.mediaPath(m.id))
		}
		fail(w, 400, "INVALID_THUMBNAIL")
		return
	}
	if _, err := s.db.ExecContext(r.Context(), "INSERT INTO media(id,owner,mime,size,sha256,created,pending) VALUES(?,?,?,?,?,?,1)", m.id, u.ID, m.mime, m.size, m.sum, time.Now().Unix()); err != nil {
		os.Remove(s.mediaPath(m.id))
		fail(w, 500, "THUMBNAIL_FAILED")
		return
	}
	send(w, 201, map[string]string{"id": m.id})
}

// serveInlineMedia streams an attachment, or with ?thumb=1 its thumbnail, for
// display in the chat. It answers 415 for types that are download-only.
func (s *server) serveInlineMedia(w http.ResponseWriter, r *http.Request, u user) {
	chat := r.PathValue("chat")
	if !s.member(r.Context(), chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	thumb := r.URL.Query().Get("thumb") == "1"
	col := "a.media_id"
	if thumb {
		col = "a.thumb_id"
	}
	var name, mediaID, mimeType string
	err := s.db.QueryRowContext(r.Context(), "SELECT a.name,md.id,md.mime FROM message_attachments a JOIN messages m ON m.id=a.message_id JOIN media md ON md.id="+col+" WHERE m.id=? AND m.chat_id=? AND m.deleted=0 AND (m.expires_at IS NULL OR m.expires_at>unixepoch()) AND a.view_once=0 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=m.id AND h.user_id=?)", r.PathValue("message"), chat, u.ID).Scan(&name, &mediaID, &mimeType)
	if err != nil || !validMediaID(mediaID) {
		fail(w, 404, "MEDIA_NOT_FOUND")
		return
	}
	encrypted := mimeType == e2eeMime
	if !inlineTypes[mimeType] && !encrypted {
		fail(w, 415, "MEDIA_NOT_INLINE")
		return
	}
	if encrypted {
		mimeType = "application/octet-stream"
	}
	if !thumb {
		wait, cancel := context.WithTimeout(r.Context(), 10*time.Second)
		defer cancel()
		select {
		case inlineSlots <- struct{}{}:
			defer func() { <-inlineSlots }()
		case <-wait.Done():
			fail(w, 429, "MEDIA_BUSY")
			return
		}
		_ = http.NewResponseController(w).SetWriteDeadline(time.Now().Add(10 * time.Minute))
	}
	f, err := os.Open(s.mediaPath(mediaID))
	if err != nil {
		fail(w, 404, "MEDIA_NOT_FOUND")
		return
	}
	defer f.Close()
	h := w.Header()
	h.Set("Content-Type", mimeType)
	h.Set("X-Content-Type-Options", "nosniff")
	h.Set("Content-Security-Policy", "default-src 'none'; sandbox")
	h.Set("Content-Disposition", mime.FormatMediaType("inline", map[string]string{"filename": name}))
	// Revalidate every time so a message deleted for everyone stops loading
	// from cache; unchanged media answers 304.
	h.Set("Cache-Control", "private, no-cache")
	h.Set("ETag", `"`+mediaID+`"`)
	http.ServeContent(w, r, "", time.Time{}, f)
}
