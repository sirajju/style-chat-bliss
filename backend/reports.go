package main

import (
	"context"
	"database/sql"
	"errors"
	"net/http"
	"strconv"
)

const reportSchema = `
CREATE TABLE IF NOT EXISTS reports (
 id TEXT PRIMARY KEY,
 message_id INTEGER NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
 reporter TEXT NOT NULL REFERENCES users(id),
 reason TEXT NOT NULL,
 created INTEGER NOT NULL DEFAULT (unixepoch()),
 UNIQUE(message_id,reporter)
);
CREATE INDEX IF NOT EXISTS reports_by_date_id ON reports(created,id);
DROP INDEX IF EXISTS reports_by_date;
CREATE INDEX IF NOT EXISTS reports_by_reporter ON reports(reporter);
CREATE TRIGGER IF NOT EXISTS clear_stale_reports AFTER UPDATE OF deleted ON messages
 WHEN NEW.deleted=1
 BEGIN DELETE FROM reports WHERE message_id=NEW.id; END;
CREATE TRIGGER IF NOT EXISTS refresh_edited_reports AFTER UPDATE OF body ON messages
 WHEN NEW.body<>OLD.body
 BEGIN UPDATE reports SET id=lower(hex(randomblob(8))) WHERE message_id=NEW.id; END;
`

const conversationReportQuotaSQL = `SELECT count(*) FROM (SELECT 1 FROM reports q CROSS JOIN messages qm ON qm.id=q.message_id WHERE qm.chat_id=` + "?5 LIMIT 500)"

type reportItem struct {
	ID      string `json:"id"`
	Author  string `json:"author"`
	Text    string `json:"text"`
	Reason  string `json:"reason"`
	Created int64  `json:"created"`
}

func (s *server) reportMessage(w http.ResponseWriter, r *http.Request, u user) {
	var x struct{ Reason, Text string }
	if !decode(w, r, &x) {
		return
	}
	switch x.Reason {
	case "Spam", "Harassment", "Scam", "Inappropriate content", "Other":
	default:
		fail(w, 400, "INVALID_REASON")
		return
	}
	if s.limited(w, r, "report:"+u.ID, 30, 3600) {
		return
	}
	chat := r.PathValue("chat")
	id, err := strconv.ParseInt(r.PathValue("message"), 10, 64)
	if err != nil || id < 1 {
		fail(w, 400, "INVALID_MESSAGE")
		return
	}
	tx, err := s.db.BeginTx(r.Context(), nil)
	if err != nil {
		fail(w, 500, "REPORT_FAILED")
		return
	}
	defer tx.Rollback()
	res, err := tx.ExecContext(r.Context(), `INSERT INTO reports(id,message_id,reporter,reason)
 SELECT ?,m.id,?,? FROM messages m JOIN participants p ON p.chat_id=m.chat_id
 WHERE m.id=? AND m.chat_id=? AND m.deleted=0 AND (m.body=? OR m.e2ee IS NOT NULL) AND m.sender_id<>? AND p.user_id=? AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=m.id AND h.user_id=p.user_id)
 AND (EXISTS(SELECT 1 FROM reports WHERE message_id=m.id AND reporter=?2)
 OR ((SELECT count(*) FROM (SELECT 1 FROM reports WHERE reporter=?2 LIMIT 100))<100
 AND (SELECT count(*) FROM (SELECT 1 FROM reports LIMIT 10000))<10000
 AND (`+conversationReportQuotaSQL+`)<500))
 ON CONFLICT(message_id,reporter) DO UPDATE SET reason=reports.reason`, token()[:16], u.ID, x.Reason, id, chat, x.Text, u.ID, u.ID)
	if err != nil {
		fail(w, 500, "REPORT_FAILED")
		return
	}
	n, err := res.RowsAffected()
	if err != nil {
		fail(w, 500, "REPORT_FAILED")
		return
	}
	if n == 0 {
		// Only disclose capacity to callers eligible to report this exact message.
		var eligible int
		err = tx.QueryRowContext(r.Context(), `SELECT 1 FROM messages m JOIN participants p ON p.chat_id=m.chat_id
 WHERE m.id=? AND m.chat_id=? AND m.deleted=0 AND (m.body=? OR m.e2ee IS NOT NULL) AND m.sender_id<>? AND p.user_id=? AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=m.id AND h.user_id=p.user_id)`, id, chat, x.Text, u.ID, u.ID).Scan(&eligible)
		if errors.Is(err, sql.ErrNoRows) {
			fail(w, 404, "MESSAGE_NOT_FOUND")
		} else if err != nil {
			fail(w, 500, "REPORT_FAILED")
		} else {
			fail(w, 429, "REPORT_QUEUE_FULL")
		}
		return
	}
	if len(x.Text) > 16000 {
		x.Text = x.Text[:16000]
	}
	if _, err = tx.ExecContext(r.Context(), "UPDATE reports SET reported_text=? WHERE message_id=? AND reporter=? AND EXISTS(SELECT 1 FROM messages WHERE id=? AND e2ee IS NOT NULL)", x.Text, id, u.ID, id); err != nil {
		fail(w, 500, "REPORT_FAILED")
		return
	}
	if err = tx.Commit(); err != nil {
		fail(w, 500, "REPORT_FAILED")
		return
	}
	send(w, 200, true)
}

// Empty reviewer is reserved for the owner's private Unix socket.
func (s *server) pendingReports(ctx context.Context, chat, reviewer string) ([]reportItem, error) {
	query := `SELECT r.id,u.name,CASE WHEN m.e2ee IS NOT NULL THEN '[as reported, encrypted] '||COALESCE(r.reported_text,'') ELSE m.body END,r.reason,r.created
 FROM reports r JOIN messages m ON m.id=r.message_id JOIN users u ON u.id=m.sender_id
 WHERE m.deleted=0`
	var args []any
	if reviewer != "" {
		// Bound group review work by the pending report queue, not chat history.
		// The ordered report scan also avoids sorting matching message rows.
		query = `SELECT r.id,u.name,CASE WHEN m.e2ee IS NOT NULL THEN '[as reported, encrypted] '||COALESCE(r.reported_text,'') ELSE m.body END,r.reason,r.created
 FROM reports r CROSS JOIN messages m ON m.id=r.message_id JOIN users u ON u.id=m.sender_id
 WHERE m.deleted=0`
		query += ` AND m.chat_id=?2 AND m.sender_id<>?1 AND EXISTS(
 SELECT 1 FROM group_members g WHERE g.chat_id=?2 AND g.user_id=?1 AND g.admin=1)`
		args = []any{reviewer, chat}
	}
	query += ` ORDER BY r.created,r.id LIMIT 50`
	rows, err := s.db.QueryContext(ctx, query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	list := []reportItem{}
	for rows.Next() {
		var item reportItem
		if err = rows.Scan(&item.ID, &item.Author, &item.Text, &item.Reason, &item.Created); err != nil {
			return nil, err
		}
		list = append(list, item)
	}
	return list, rows.Err()
}

func (s *server) decideReport(ctx context.Context, chat, reviewer, id, action string) error {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return err
	}
	defer tx.Rollback()
	var mid int64
	var target string
	err = tx.QueryRowContext(ctx, `SELECT m.id,m.chat_id FROM reports r JOIN messages m ON m.id=r.message_id
 WHERE r.id=? AND m.deleted=0 AND (?='' OR (m.chat_id=? AND m.sender_id<>? AND EXISTS(
 SELECT 1 FROM group_members WHERE chat_id=m.chat_id AND user_id=? AND admin=1)))`, id, reviewer, chat, reviewer, reviewer).Scan(&mid, &target)
	if err != nil {
		return err
	}
	switch action {
	case "dismiss":
		_, err = tx.ExecContext(ctx, "DELETE FROM reports WHERE id=?", id)
	case "remove":
		_, err = tx.ExecContext(ctx, "UPDATE messages SET deleted=1,deleted_at=unixepoch(),deleted_by=? WHERE id=?", moderationRemoval, mid)
	default:
		return errors.New("unknown action")
	}
	if err != nil {
		return err
	}
	if err = tx.Commit(); err != nil {
		return err
	}
	if action == "remove" {
		s.notifyChat(context.Background(), target)
	}
	return nil
}
func (s *server) groupReports(w http.ResponseWriter, r *http.Request, u user) {
	chat := r.PathValue("chat")
	var ok int
	if u.ID == "" || s.db.QueryRowContext(r.Context(), "SELECT 1 FROM group_members WHERE chat_id=? AND user_id=? AND admin=1", chat, u.ID).Scan(&ok) != nil {
		fail(w, 403, "ADMIN_REQUIRED")
		return
	}
	if r.Method == "GET" {
		list, err := s.pendingReports(r.Context(), chat, u.ID)
		if err != nil {
			fail(w, 500, "REVIEW_FAILED")
			return
		}
		send(w, 200, list)
		return
	}
	var x struct{ Action string }
	if !decode(w, r, &x) {
		return
	}
	if x.Action != "dismiss" && x.Action != "remove" {
		fail(w, 400, "INVALID_ACTION")
		return
	}
	err := s.decideReport(r.Context(), chat, u.ID, r.PathValue("report"), x.Action)
	if errors.Is(err, sql.ErrNoRows) {
		fail(w, 404, "REPORT_NOT_FOUND")
		return
	}
	if err != nil {
		fail(w, 500, "REVIEW_FAILED")
		return
	}
	send(w, 200, true)
}
