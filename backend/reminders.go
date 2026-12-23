package main

import (
	"database/sql"
	"errors"
	"net/http"
	"strconv"
	"time"
)

// Reminders contain only a private owner/message reference and a UTC due time.
// They never copy a body, caption, encryption envelope, attachment or chat name.
// Deleting or hiding a message removes the relevant reminders atomically.
const reminderSchema = `
CREATE TABLE IF NOT EXISTS message_reminders(
 owner TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 message_id INTEGER NOT NULL REFERENCES messages(id) ON DELETE CASCADE,
 due INTEGER NOT NULL CHECK(due>0),
 PRIMARY KEY(owner,message_id)
);
CREATE INDEX IF NOT EXISTS message_reminders_due ON message_reminders(owner,due,message_id);
CREATE INDEX IF NOT EXISTS message_reminders_message ON message_reminders(message_id);
CREATE TRIGGER IF NOT EXISTS reminder_message_unavailable
 AFTER UPDATE OF deleted,expires_at ON messages
 WHEN NEW.deleted<>0 OR COALESCE(NEW.expires_at,0)>0
 BEGIN DELETE FROM message_reminders WHERE message_id=NEW.id; END;
CREATE TRIGGER IF NOT EXISTS reminder_message_hidden
 AFTER INSERT ON message_hidden
 BEGIN DELETE FROM message_reminders WHERE owner=NEW.user_id AND message_id=NEW.message_id; END;
`

const maxReminders = 100

// All list/create checks use the same viewer-specific predicate. In particular
// a deleted-for-me message and a group conversation are not eligible.
const reminderEligibleSQL = `m.deleted=0 AND COALESCE(m.expires_at,0)=0
 AND COALESCE(m.system,'')=''
 AND NOT EXISTS(SELECT 1 FROM groups_meta g WHERE g.chat_id=m.chat_id)
 AND EXISTS(SELECT 1 FROM participants p WHERE p.chat_id=m.chat_id AND p.user_id=?1)
 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=m.id AND h.user_id=?1)
 AND NOT EXISTS(SELECT 1 FROM message_attachments a WHERE a.message_id=m.id AND a.view_once<>0)`

type messageReminder struct {
	ChatID    string `json:"chatId"`
	MessageID string `json:"messageId"`
	Due       int64  `json:"due"`
}

func (s *server) listReminders(w http.ResponseWriter, r *http.Request, u user) {
	rows, err := s.db.QueryContext(r.Context(), `SELECT m.chat_id,m.id,r.due
 FROM message_reminders r JOIN messages m ON m.id=r.message_id
 WHERE r.owner=?1 AND `+reminderEligibleSQL+` ORDER BY r.due,m.id LIMIT ?2`, u.ID, maxReminders)
	if err != nil {
		fail(w, 500, "REMINDER_FAILED")
		return
	}
	defer rows.Close()
	out := []messageReminder{}
	for rows.Next() {
		var item messageReminder
		var id int64
		if err := rows.Scan(&item.ChatID, &id, &item.Due); err != nil {
			fail(w, 500, "REMINDER_FAILED")
			return
		}
		item.MessageID = strconv.FormatInt(id, 10)
		out = append(out, item)
	}
	if rows.Err() != nil {
		fail(w, 500, "REMINDER_FAILED")
		return
	}
	send(w, 200, out)
}

func (s *server) changeReminder(w http.ResponseWriter, r *http.Request, u user) {
	ctx, chat := r.Context(), r.PathValue("chat")
	mid, err := strconv.ParseInt(r.PathValue("message"), 10, 64)
	if err != nil || mid <= 0 || len(chat) == 0 || len(chat) > 256 {
		fail(w, 404, "REMINDER_UNAVAILABLE")
		return
	}
	var x struct {
		Due         int64 `json:"due"`
		PreviousDue int64 `json:"previousDue"`
	}
	if !decode(w, r, &x) {
		return
	}
	now := time.Now().Unix()
	if x.PreviousDue < 0 || (r.Method == "DELETE" && (x.PreviousDue == 0 || x.Due != 0)) ||
		(r.Method == "PUT" && (x.Due < now+30 || x.Due > now+365*86400)) {
		fail(w, 400, "INVALID_REMINDER_TIME")
		return
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		fail(w, 500, "REMINDER_FAILED")
		return
	}
	defer tx.Rollback()
	var eligible bool
	err = tx.QueryRowContext(ctx, `SELECT EXISTS(SELECT 1 FROM messages m
 WHERE m.chat_id=?2 AND m.id=?3 AND `+reminderEligibleSQL+`)`, u.ID, chat, mid).Scan(&eligible)
	if err != nil {
		fail(w, 500, "REMINDER_FAILED")
		return
	}
	if !eligible {
		fail(w, 404, "REMINDER_UNAVAILABLE")
		return
	}
	var current int64
	err = tx.QueryRowContext(ctx, "SELECT due FROM message_reminders WHERE owner=? AND message_id=?", u.ID, mid).Scan(&current)
	found := err == nil
	if !found && !errors.Is(err, sql.ErrNoRows) {
		fail(w, 500, "REMINDER_FAILED")
		return
	}
	if r.Method == "DELETE" {
		// Retrying an already completed cancellation is harmless. A stale
		// cancellation cannot erase a reminder that another device snoozed.
		if found && current != x.PreviousDue {
			fail(w, 409, "REMINDER_CHANGED")
			return
		}
		_, err = tx.ExecContext(ctx, "DELETE FROM message_reminders WHERE owner=? AND message_id=?", u.ID, mid)
	} else {
		// A repeated request for the same due time is idempotent. Otherwise
		// compare with the displayed due time to detect concurrent edits.
		if current != x.Due && current != x.PreviousDue {
			fail(w, 409, "REMINDER_CHANGED")
			return
		}
		if !found {
			var count int
			err = tx.QueryRowContext(ctx, "SELECT count(*) FROM message_reminders WHERE owner=?", u.ID).Scan(&count)
			if err != nil {
				fail(w, 500, "REMINDER_FAILED")
				return
			}
			if count >= maxReminders {
				fail(w, 429, "REMINDER_LIMIT")
				return
			}
		}
		_, err = tx.ExecContext(ctx, `INSERT INTO message_reminders(owner,message_id,due) VALUES(?,?,?)
 ON CONFLICT(owner,message_id) DO UPDATE SET due=excluded.due`, u.ID, mid, x.Due)
	}
	if err != nil || tx.Commit() != nil {
		fail(w, 500, "REMINDER_FAILED")
		return
	}
	// No chat event, message receipt, push or peer-visible mutation.
	if r.Method == "DELETE" {
		send(w, 200, map[string]bool{"ok": true})
	} else {
		send(w, 200, messageReminder{ChatID: chat, MessageID: strconv.FormatInt(mid, 10), Due: x.Due})
	}
}
