package main

import (
	"context"
	"database/sql"
	"net/http"
	"os"
	"strconv"
	"strings"
	"time"
)

// View once: a photo or video each recipient can open one time. It is never
// served through the normal media, thumbnail or download routes; opening it
// (POST .../view) records the opening and returns the bytes with no-store.
// The file is erased once everyone has opened it, or after 14 days.
// Only the Android app may open one: a browser can send them, never see them.

const viewOnceKeep = 14 * 24 * 3600

func migrateViewOnceSchema(db *sql.DB) error {
	if err := addColumns(db, "message_attachments", []struct{ name, def string }{{"view_once", "INTEGER NOT NULL DEFAULT 0"}}); err != nil {
		return err
	}
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS view_once_opens(message_id INTEGER NOT NULL REFERENCES messages(id), user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, opened INTEGER NOT NULL, PRIMARY KEY(message_id,user_id))`)
	return err
}

// fromBrowser reports whether a browser made the request. Browsers put these
// headers on by themselves and page script can neither remove nor change them;
// the Android app's own HTTP client sends none. It keeps the web out. It is no
// proof of a genuine app: that would take hardware attestation.
func fromBrowser(r *http.Request) bool {
	for _, name := range []string{"Origin", "Sec-Fetch-Site", "Sec-Fetch-Mode", "Sec-Fetch-Dest"} {
		if len(r.Header.Values(name)) > 0 {
			return true
		}
	}
	return strings.Contains(r.UserAgent(), "Mozilla/")
}

// openViewOnce marks a view-once message opened by the caller and sends it.
func (s *server) openViewOnce(w http.ResponseWriter, r *http.Request, u user) {
	// First of all, so a refused try doesn't use up the one opening.
	if fromBrowser(r) {
		fail(w, 403, "VIEW_ONCE_APP_ONLY")
		return
	}
	ctx := r.Context()
	chat := r.PathValue("chat")
	mid, err := strconv.ParseInt(r.PathValue("message"), 10, 64)
	if err != nil || !s.member(ctx, chat, u.ID) {
		fail(w, 404, "MESSAGE_NOT_FOUND")
		return
	}
	var sender, mediaID, mimeType string
	err = s.db.QueryRowContext(ctx, `SELECT m.sender_id,COALESCE(a.media_id,''),COALESCE(md.mime,'') FROM messages m JOIN message_attachments a ON a.message_id=m.id LEFT JOIN media md ON md.id=a.media_id
 WHERE m.id=? AND m.chat_id=? AND m.deleted=0 AND a.view_once=1 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=m.id AND h.user_id=?)`, mid, chat, u.ID).Scan(&sender, &mediaID, &mimeType)
	if err != nil {
		fail(w, 404, "MESSAGE_NOT_FOUND")
		return
	}
	if sender == u.ID {
		fail(w, 403, "VIEW_ONCE_SENDER")
		return
	}
	res, err := s.db.ExecContext(ctx, "INSERT OR IGNORE INTO view_once_opens(message_id,user_id,opened) VALUES(?,?,unixepoch())", mid, u.ID)
	if err != nil {
		fail(w, 500, "VIEW_ONCE_FAILED")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 || mediaID == "" || !validMediaID(mediaID) || !inlineTypes[mimeType] && mimeType != e2eeMime {
		fail(w, 410, "VIEW_ONCE_OPENED")
		return
	}
	f, err := os.Open(s.mediaPath(mediaID))
	if err != nil {
		fail(w, 410, "VIEW_ONCE_OPENED")
		return
	}
	defer f.Close()
	s.publishMessage(ctx, chat, mid, "edit") // the sender sees it was opened
	_ = http.NewResponseController(w).SetWriteDeadline(time.Now().Add(5 * time.Minute))
	if mimeType == e2eeMime {
		mimeType = "application/octet-stream"
	}
	w.Header().Set("Content-Type", mimeType)
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	w.Header().Set("Content-Security-Policy", "sandbox; default-src 'none'")
	http.ServeContent(w, r, "", time.Time{}, f)
}

// purgeViewOnce drops the files of view-once messages everyone has opened,
// or that are older than viewOnceKeep.
func (s *server) purgeViewOnce(ctx context.Context) error {
	_, err := s.db.ExecContext(ctx, `UPDATE message_attachments SET media_id=NULL,data=X'' WHERE view_once=1 AND media_id IS NOT NULL AND message_id IN (
 SELECT m.id FROM messages m WHERE m.id=message_attachments.message_id AND (m.created<?
  OR (SELECT COUNT(*) FROM view_once_opens o WHERE o.message_id=m.id)>=(SELECT COUNT(*) FROM participants p WHERE p.chat_id=m.chat_id AND p.user_id<>m.sender_id)))`, time.Now().Unix()-viewOnceKeep)
	return err
}
