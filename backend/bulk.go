package main

import (
	"encoding/json"
	"net/http"
	"strconv"
	"time"
)

// Clear through the last visible message so a concurrent arrival survives.
func (s *server) bulkDelete(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	chat := r.PathValue("chat")
	if !s.member(ctx, chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	var x struct {
		Scope, Through string
		IDs            []string
	}
	if !decode(w, r, &x) {
		return
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		fail(w, 500, "MESSAGE_FAILED")
		return
	}
	defer tx.Rollback()
	if x.Scope == "clear" {
		through, e := strconv.ParseInt(x.Through, 10, 64)
		var one int
		if e != nil || through < 1 || len(x.IDs) > 0 || tx.QueryRowContext(ctx, "SELECT 1 FROM messages WHERE chat_id=? AND id=?", chat, through).Scan(&one) != nil {
			fail(w, 400, "INVALID_CURSOR")
			return
		}
		_, err = tx.ExecContext(ctx, "INSERT OR IGNORE INTO message_hidden SELECT ?,id FROM messages WHERE chat_id=? AND id<=?", u.ID, chat, through)
	} else {
		if len(x.IDs) == 0 || len(x.IDs) > 500 || x.Through != "" || (x.Scope != "me" && x.Scope != "everyone") {
			fail(w, 400, "INVALID_SELECTION")
			return
		}
		ids := make([]int64, len(x.IDs))
		for i, v := range x.IDs {
			n, e := strconv.ParseInt(v, 10, 64)
			if e != nil || n <= 0 {
				fail(w, 400, "INVALID_SELECTION")
				return
			}
			ids[i] = n
		}
		raw, _ := json.Marshal(ids)
		const selected = " WHERE chat_id=? AND id IN (SELECT value FROM json_each(?))"
		var count int
		if x.Scope == "me" {
			err = tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM messages"+selected, chat, string(raw)).Scan(&count)
			if err == nil && count == len(ids) {
				_, err = tx.ExecContext(ctx, "INSERT OR IGNORE INTO message_hidden SELECT ?,id FROM messages"+selected, u.ID, chat, string(raw))
			}
		} else {
			now := time.Now().Unix()
			res, e := tx.ExecContext(ctx, "UPDATE messages SET deleted=1,deleted_at=?,deleted_by=?,restored=0"+selected+" AND sender_id=? AND system IS NULL AND deleted=0 AND created>?", now, u.ID, chat, string(raw), u.ID, now-deleteWindowSeconds)
			err = e
			if err == nil {
				n, _ := res.RowsAffected()
				count = int(n)
			}
		}
		if err == nil && count != len(ids) {
			fail(w, 409, "SELECTION_CHANGED")
			return
		}
	}
	if err != nil || tx.Commit() != nil {
		fail(w, 500, "MESSAGE_FAILED")
		return
	}
	if x.Scope == "everyone" {
		s.notifyChat(ctx, chat)
	} else {
		s.events.notify(u.ID)
	}
	send(w, 200, map[string]bool{"ok": true})
}
