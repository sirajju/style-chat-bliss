package main

import (
	"database/sql"
	"net/http"
	"strconv"
)

// A countdown pinned to a chat. It is an ordinary event message, end-to-end
// encrypted like any other: the server keeps which message it is and the number
// of the character that stands beside it, never the name or the date. When the
// message is deleted, expires or is cleared by somebody, it is gone for them.

const maxCountdownWho = 99

func migrateCountdownSchema(db *sql.DB) error {
	return addColumns(db, "chat_settings", []struct{ name, def string }{{"countdown", "INTEGER NOT NULL DEFAULT 0"}, {"countdown_who", "INTEGER NOT NULL DEFAULT 0"}})
}

// The countdown's message for viewer ?1 of chat c, or 0.
const countdownSQL = `COALESCE((SELECT cm.id FROM chat_settings cs JOIN messages cm ON cm.id=cs.countdown AND cm.chat_id=cs.chat_id WHERE cs.chat_id=c.id AND cm.deleted=0 AND (cm.expires_at IS NULL OR cm.expires_at>unixepoch()) AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.user_id=?1 AND h.message_id=cm.id)),0),COALESCE((SELECT countdown_who FROM chat_settings WHERE chat_id=c.id),0)`

// setCountdown pins a message of the chat as its countdown, or takes it away
// with message "0": either person in a direct chat, admins of a group.
func (s *server) setCountdown(w http.ResponseWriter, r *http.Request, u user) {
	ctx, chat := r.Context(), r.PathValue("chat")
	if !s.member(ctx, chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	var x struct {
		Message string
		Who     int64
	}
	if !decode(w, r, &x) {
		return
	}
	mid, err := strconv.ParseInt(x.Message, 10, 64)
	if err != nil || mid < 0 || x.Who < 0 || x.Who > maxCountdownWho {
		fail(w, 400, "INVALID_COUNTDOWN")
		return
	}
	var admin int
	if err := s.db.QueryRowContext(ctx, "SELECT admin FROM group_members WHERE chat_id=? AND user_id=?", chat, u.ID).Scan(&admin); err == nil && admin == 0 {
		fail(w, 403, "ADMIN_REQUIRED")
		return
	}
	if mid > 0 {
		var found int
		if s.db.QueryRowContext(ctx, "SELECT 1 FROM messages WHERE id=? AND chat_id=? AND deleted=0 AND system IS NULL", mid, chat).Scan(&found) != nil {
			fail(w, 404, "MESSAGE_NOT_FOUND")
			return
		}
	}
	if _, err := s.db.ExecContext(ctx, "INSERT INTO chat_settings(chat_id,countdown,countdown_who) VALUES(?,?,?) ON CONFLICT(chat_id) DO UPDATE SET countdown=excluded.countdown,countdown_who=excluded.countdown_who", chat, mid, x.Who); err != nil {
		fail(w, 500, "COUNTDOWN_FAILED")
		return
	}
	s.events.notify(s.participants(ctx, chat)...)
	send(w, 200, map[string]any{"countdown": strconv.FormatInt(mid, 10), "countdownWho": x.Who})
}
