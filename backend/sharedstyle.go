package main

import (
	"database/sql"
	"net/http"
	"regexp"
	"time"
)

// A chat style both people see: the number of a wallpaper and bubble colour the
// Android app knows, plus one (0: everybody has their own). The server stores the
// number only, and clients that don't know it show the notice and nothing else.

const maxSharedStyle = 9999

// The name the app gives a style, for the notice. Words only: it ends up in everybody's chat.
var styleName = regexp.MustCompile(`^\p{L}[\p{L} ]{0,22}\p{L}$`)

func migrateSharedStyleSchema(db *sql.DB) error {
	return addColumns(db, "chat_settings", []struct{ name, def string }{{"style", "INTEGER NOT NULL DEFAULT 0"}, {"style_rev", "INTEGER NOT NULL DEFAULT 0"}})
}

// setSharedStyle changes it for everyone (either person in a direct chat, admins
// of a group) and posts a notice. style_rev is the notice's id, so a phone can
// tell a new choice from one its owner has already replaced with their own.
func (s *server) setSharedStyle(w http.ResponseWriter, r *http.Request, u user) {
	ctx, chat := r.Context(), r.PathValue("chat")
	if !s.member(ctx, chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	var x struct {
		Style int64
		Name  string
	}
	if !decode(w, r, &x) {
		return
	}
	if x.Style < 0 || x.Style > maxSharedStyle || x.Name != "" && !styleName.MatchString(x.Name) {
		fail(w, 400, "INVALID_STYLE")
		return
	}
	var admin int
	if err := s.db.QueryRowContext(ctx, "SELECT admin FROM group_members WHERE chat_id=? AND user_id=?", chat, u.ID).Scan(&admin); err == nil && admin == 0 {
		fail(w, 403, "ADMIN_REQUIRED")
		return
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		fail(w, 500, "STYLE_FAILED")
		return
	}
	defer tx.Rollback()
	var current, rev int64
	_ = tx.QueryRowContext(ctx, "SELECT style,style_rev FROM chat_settings WHERE chat_id=?", chat).Scan(&current, &rev)
	if current == x.Style {
		send(w, 200, map[string]int64{"style": current, "rev": rev})
		return
	}
	var name string
	_ = tx.QueryRowContext(ctx, "SELECT name FROM users WHERE id=?", u.ID).Scan(&name)
	body := name + " set a chat style for everyone here."
	if x.Name != "" {
		body = name + " set the " + x.Name + " theme for everyone here."
	}
	if x.Style == 0 {
		body = name + " stopped sharing a chat style."
	}
	res, err := tx.ExecContext(ctx, "INSERT INTO messages(chat_id,sender_id,body,created,system) VALUES(?,?,?,?,'style')", chat, u.ID, body, time.Now().Unix())
	if err != nil {
		fail(w, 500, "STYLE_FAILED")
		return
	}
	mid, _ := res.LastInsertId()
	if _, err := tx.ExecContext(ctx, "INSERT INTO chat_settings(chat_id,style,style_rev) VALUES(?,?,?) ON CONFLICT(chat_id) DO UPDATE SET style=excluded.style,style_rev=excluded.style_rev", chat, x.Style, mid); err != nil {
		fail(w, 500, "STYLE_FAILED")
		return
	}
	if tx.Commit() != nil {
		fail(w, 500, "STYLE_FAILED")
		return
	}
	s.publishMessage(ctx, chat, mid, "new")
	send(w, 200, map[string]int64{"style": x.Style, "rev": mid})
}
