package main

import (
	"context"
	"database/sql"
	"net/http"
	"sort"
	"strconv"
)

// Starred messages across chats, and message info (who received and read
// one of your messages, and when). chat_receipts only keeps how far each
// person has got; receipt_log records when each step happened so info can
// show times. Read times exist only while the reader shares read receipts.

func migrateMsgInfoSchema(db *sql.DB) error {
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS receipt_log(
 chat_id TEXT NOT NULL REFERENCES chats(id) ON DELETE CASCADE,
 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 kind TEXT NOT NULL CHECK(kind IN ('d','r')),
 message_id INTEGER NOT NULL,
 at INTEGER NOT NULL,
 PRIMARY KEY(chat_id,user_id,kind,message_id))`)
	return err
}

type execer interface {
	ExecContext(ctx context.Context, query string, args ...any) (sql.Result, error)
}

// logReceipt records that uid got (kind "d") or read ("r") chat up to mid.
func logReceipt(ctx context.Context, db execer, chat, uid, kind string, mid int64) error {
	_, err := db.ExecContext(ctx, "INSERT INTO receipt_log(chat_id,user_id,kind,message_id,at) VALUES(?,?,?,?,unixepoch()) ON CONFLICT DO NOTHING", chat, uid, kind, mid)
	return err
}

// GET /starred: the caller's starred messages, newest first, with their chat.
func (s *server) starred(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	rows, err := s.db.QueryContext(ctx, `SELECT m.chat_id,m.id,COALESCE(g.name,CASE WHEN sc.owner IS NOT NULL THEN 'Message yourself' ELSE (SELECT name FROM users WHERE id=CASE WHEN c.a=? THEN c.b ELSE c.a END) END),g.chat_id IS NOT NULL
 FROM message_bookmarks b JOIN messages m ON m.id=b.message_id JOIN chats c ON c.id=m.chat_id LEFT JOIN groups_meta g ON g.chat_id=m.chat_id LEFT JOIN self_chats sc ON sc.chat_id=m.chat_id
 WHERE b.user_id=? AND m.deleted=0 AND EXISTS(SELECT 1 FROM participants p WHERE p.chat_id=m.chat_id AND p.user_id=?) ORDER BY m.id DESC LIMIT 200`, u.ID, u.ID, u.ID)
	if err != nil {
		fail(w, 500, "STARRED_FAILED")
		return
	}
	type entry struct {
		chat, name string
		id         int64
		group      bool
	}
	var list []entry
	for rows.Next() {
		var e entry
		if rows.Scan(&e.chat, &e.id, &e.name, &e.group) == nil {
			list = append(list, e)
		}
	}
	rows.Close()
	out := []map[string]any{}
	for _, e := range list {
		msgs, err := s.loadMessages(ctx, u.ID, e.chat, e.id+1, e.id, 1)
		if err != nil {
			fail(w, 500, "STARRED_FAILED")
			return
		}
		if len(msgs) == 0 { // expired or hidden from this viewer
			continue
		}
		out = append(out, map[string]any{"chatId": e.chat, "chatName": e.name, "group": e.group, "message": msgs[0]})
	}
	send(w, 200, out)
}

// GET /chats/{chat}/messages/{id}/info: for your own messages, each
// recipient's delivered and read state and times.
func (s *server) messageInfo(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	chat := r.PathValue("chat")
	mid, err := strconv.ParseInt(r.PathValue("message"), 10, 64)
	if err != nil || mid <= 0 || !s.member(ctx, chat, u.ID) {
		fail(w, 404, "MESSAGE_NOT_FOUND")
		return
	}
	var sent int64
	if s.db.QueryRowContext(ctx, "SELECT created FROM messages WHERE id=? AND chat_id=? AND sender_id=? AND deleted=0 AND COALESCE(system,'')=''", mid, chat, u.ID).Scan(&sent) != nil {
		fail(w, 404, "MESSAGE_NOT_FOUND")
		return
	}
	rows, err := s.db.QueryContext(ctx, `SELECT p.user_id,u.name,COALESCE((SELECT version FROM profile_photos pp WHERE pp.user_id=p.user_id AND `+photoVisibleSQL("p.user_id")+`),''),
 COALESCE(cr.delivered,0)>=?3,COALESCE(cr.read_id,0)>=?3,
 COALESCE((SELECT MIN(at) FROM receipt_log l WHERE l.chat_id=p.chat_id AND l.user_id=p.user_id AND l.message_id>=?3),0),
 COALESCE((SELECT MIN(at) FROM receipt_log l WHERE l.chat_id=p.chat_id AND l.user_id=p.user_id AND l.kind='r' AND l.message_id>=?3),0)
 FROM participants p JOIN users u ON u.id=p.user_id LEFT JOIN chat_receipts cr ON cr.chat_id=p.chat_id AND cr.user_id=p.user_id
 WHERE p.chat_id=?4 AND p.user_id<>?1`, u.ID, u.ID, mid, chat)
	if err != nil {
		fail(w, 500, "INFO_FAILED")
		return
	}
	defer rows.Close()
	recipients := []map[string]any{}
	for rows.Next() {
		var id, name, photo string
		var delivered, read bool
		var deliveredAt, readAt int64
		if rows.Scan(&id, &name, &photo, &delivered, &read, &deliveredAt, &readAt) != nil {
			fail(w, 500, "INFO_FAILED")
			return
		}
		item := map[string]any{"id": id, "name": name, "delivered": delivered || read, "read": read}
		if photo != "" {
			item["avatar"] = photoPath(photo)
		}
		if (delivered || read) && deliveredAt > 0 {
			item["deliveredAt"] = deliveredAt
		}
		if read && readAt > 0 {
			item["readAt"] = readAt
		}
		recipients = append(recipients, item)
	}
	if rows.Err() != nil {
		fail(w, 500, "INFO_FAILED")
		return
	}
	rank := func(m map[string]any) int {
		if m["read"] == true {
			return 0
		}
		if m["delivered"] == true {
			return 1
		}
		return 2
	}
	sort.SliceStable(recipients, func(i, j int) bool { return rank(recipients[i]) < rank(recipients[j]) })
	send(w, 200, map[string]any{"sentAt": sent, "recipients": recipients})
}
