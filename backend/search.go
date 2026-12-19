package main

import (
	"net/http"
	"strconv"
	"strings"
)

type searchHit struct {
	ID        string `json:"id"`
	Text      string `json:"text"`
	Filename  string `json:"filename"`
	Timestamp int64  `json:"timestamp"`
	IsOwn     bool   `json:"isOwn"`
}

func (s *server) searchMessages(w http.ResponseWriter, r *http.Request, u user) {
	chat := r.PathValue("chat")
	if !s.member(r.Context(), chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	var input struct{ Query, Before, Around string }
	if !decode(w, r, &input) {
		return
	}
	query := strings.TrimSpace(input.Query)
	if input.Around != "" && (query != "" || input.Before != "") || input.Around == "" && (query == "" || len(query) > 1024) {
		fail(w, 400, "INVALID_SEARCH")
		return
	}
	const pageSize = 30
	const fields = `SELECT m.id,m.body,COALESCE(a.name,''),m.created,m.sender_id=?
 FROM messages m LEFT JOIN message_attachments a ON a.message_id=m.id
 WHERE m.chat_id=? AND m.deleted=0 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=m.id AND h.user_id=?1) AND (m.expires_at IS NULL OR m.expires_at>unixepoch()) `
	var statement string
	var args []any
	if input.Around != "" {
		target, err := strconv.ParseInt(input.Around, 10, 64)
		if err != nil || target < 1 || strconv.FormatInt(target, 10) != input.Around {
			fail(w, 400, "INVALID_CURSOR")
			return
		}
		statement = fields + `AND m.id IN (
    SELECT id FROM (SELECT id FROM messages WHERE chat_id=? AND deleted=0 AND id<=? ORDER BY id DESC LIMIT 6)
    UNION ALL
    SELECT id FROM (SELECT id FROM messages WHERE chat_id=? AND deleted=0 AND id>? ORDER BY id LIMIT 5)
  ) ORDER BY m.id`
		args = []any{u.ID, chat, chat, target, chat, target}
	} else {
		before := int64(9223372036854775807)
		if input.Before != "" {
			var err error
			before, err = strconv.ParseInt(input.Before, 10, 64)
			if err != nil || before < 1 {
				fail(w, 400, "INVALID_CURSOR")
				return
			}
		}
		statement = fields + `AND m.id<? AND (instr(lower(m.body),lower(?))>0 OR instr(lower(a.name),lower(?))>0)
  ORDER BY m.id DESC LIMIT ?`
		args = []any{u.ID, chat, before, query, query, pageSize + 1}
	}
	rows, err := s.db.QueryContext(r.Context(), statement, args...)
	if err != nil {
		fail(w, 500, "SEARCH_FAILED")
		return
	}
	defer rows.Close()
	hits := []searchHit{}
	found := false
	for rows.Next() {
		var hit searchHit
		if err := rows.Scan(&hit.ID, &hit.Text, &hit.Filename, &hit.Timestamp, &hit.IsOwn); err != nil {
			fail(w, 500, "SEARCH_FAILED")
			return
		}
		if hit.ID == input.Around {
			found = true
		}
		hits = append(hits, hit)
	}
	if rows.Err() != nil {
		fail(w, 500, "SEARCH_FAILED")
		return
	}
	if input.Around != "" && !found {
		fail(w, 404, "MESSAGE_NOT_FOUND")
		return
	}
	more := len(hits) > pageSize
	if more {
		hits = hits[:pageSize]
	}
	send(w, 200, map[string]any{"hits": hits, "more": more})
}
