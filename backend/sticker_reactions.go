package main

import (
	"context"
	"database/sql"
	"errors"
	"net/http"
	"regexp"
	"strings"
)

// Sticker reactions. Reacting with one of your stickers copies its (already
// cleaned) PNG into reaction_stickers, keyed by a prefix of its SHA-256, and
// stores the reaction as "sticker:<key>". Anyone in a chat holding such a
// reaction can load the picture; nobody else can.
const stickerReactionPrefix = "sticker:"

var (
	stickerKeyPattern = regexp.MustCompile(`^[0-9a-f]{20}$`)
	userStickerID     = regexp.MustCompile(`^[0-9a-zA-Z_-]{8,64}$`)
)

func migrateStickerReactionSchema(db *sql.DB) error {
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS reaction_stickers(key TEXT PRIMARY KEY, data BLOB NOT NULL)`)
	return err
}

// stickerReaction turns "sticker:<your sticker id>" into the stored
// "sticker:<key>", copying the picture. ok is false for anything else.
func (s *server) stickerReaction(ctx context.Context, uid, value string) (string, bool) {
	id, found := strings.CutPrefix(value, stickerReactionPrefix)
	if !found || !userStickerID.MatchString(id) {
		return "", false
	}
	var sum string
	var data []byte
	if err := s.db.QueryRowContext(ctx, "SELECT sum,data FROM user_stickers WHERE id=? AND user_id=?", id, uid).Scan(&sum, &data); err != nil || len(sum) < 20 {
		return "", false
	}
	key := sum[:20]
	if _, err := s.db.ExecContext(ctx, "INSERT OR IGNORE INTO reaction_stickers(key,data) VALUES(?,?)", key, data); err != nil {
		return "", false
	}
	return stickerReactionPrefix + key, true
}

// reactionSticker serves a sticker used as a reaction in one of the caller's chats.
func (s *server) reactionSticker(w http.ResponseWriter, r *http.Request, u user) {
	key := r.PathValue("key")
	if !stickerKeyPattern.MatchString(key) {
		fail(w, 404, "STICKER_NOT_FOUND")
		return
	}
	var data []byte
	err := s.db.QueryRowContext(r.Context(), `SELECT rs.data FROM reaction_stickers rs WHERE rs.key=? AND EXISTS(
		SELECT 1 FROM message_reactions mr JOIN messages m ON m.id=mr.message_id JOIN participants p ON p.chat_id=m.chat_id AND p.user_id=?
		WHERE mr.emoji=?)`, key, u.ID, stickerReactionPrefix+key).Scan(&data)
	if errors.Is(err, sql.ErrNoRows) {
		fail(w, 404, "STICKER_NOT_FOUND")
		return
	}
	if err != nil {
		fail(w, 500, "STICKER_FAILED")
		return
	}
	serveImage(w, r, "rs-"+key, stickerMime(data), data)
}
