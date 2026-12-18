package main

import (
	"context"
	"errors"
	"strconv"
	"strings"
)

var errScan = errors.New("message scan failed")

// messageSelect returns messages as one viewer sees them (isOwn, bookmarked,
// tick status, "You" in reply quotes). The list endpoint and typed events
// share it so both always describe a message the same way.
const messageSelect = "SELECT m.id,m.sender_id,(SELECT name FROM users WHERE id=m.sender_id),m.body,m.created,m.edited,COALESCE(at.name,''),COALESCE((SELECT size FROM media WHERE id=at.media_id),length(at.data),0),COALESCE((SELECT mime FROM media WHERE id=at.media_id),''),COALESCE(q.id,0),COALESCE(q.body,''),COALESCE(u.name,''),COALESCE(q.sender_id,''),EXISTS(SELECT 1 FROM message_pins p WHERE p.message_id=m.id),EXISTS(SELECT 1 FROM message_bookmarks b WHERE b.message_id=m.id AND b.user_id=?),COALESCE((SELECT MIN(COALESCE(cr.read_id,0)) FROM participants pp LEFT JOIN chat_receipts cr ON cr.user_id=pp.user_id AND cr.chat_id=pp.chat_id WHERE pp.chat_id=m.chat_id AND pp.user_id<>m.sender_id),0),COALESCE((SELECT MIN(COALESCE(cr.delivered,0)) FROM participants pp LEFT JOIN chat_receipts cr ON cr.user_id=pp.user_id AND cr.chat_id=pp.chat_id WHERE pp.chat_id=m.chat_id AND pp.user_id<>m.sender_id),0) FROM messages m LEFT JOIN message_attachments at ON at.message_id=m.id LEFT JOIN message_replies rr ON rr.message_id=m.id LEFT JOIN messages q ON q.id=rr.reply_id AND q.deleted=0 LEFT JOIN users u ON u.id=q.sender_id"

// loadMessages returns up to limit messages with from <= id < before, newest first.
func (s *server) loadMessages(ctx context.Context, viewer, chat string, before, from int64, limit int) ([]map[string]any, error) {
	u := user{ID: viewer}
	rows, err := s.db.QueryContext(ctx, messageSelect+" WHERE m.chat_id=? AND m.deleted=0 AND m.id<? AND m.id>=? ORDER BY m.id DESC LIMIT ?", u.ID, chat, before, from, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []map[string]any{}
	for rows.Next() {
		var mid, created, edited, rid, readID, delivered int64
		var author, sender, body, quoted, name, quoteSender, attachmentName string
		var attachmentSize int64
		var attachmentMime string
		var pinned, bookmarked bool
		if rows.Scan(&mid, &sender, &author, &body, &created, &edited, &attachmentName, &attachmentSize, &attachmentMime, &rid, &quoted, &name, &quoteSender, &pinned, &bookmarked, &readID, &delivered) != nil {
			return nil, errScan
		}
		status := "sent"
		if mid <= readID {
			status = "read"
		} else if mid <= delivered {
			status = "delivered"
		}
		item := map[string]any{"id": strconv.FormatInt(mid, 10), "text": body, "timestamp": created, "isOwn": sender == u.ID, "edited": edited != 0, "pinned": pinned, "bookmarked": bookmarked, "status": status}
		if strings.HasPrefix(chat, "group-") {
			item["author"] = author
		}
		if attachmentName != "" {
			att := map[string]any{"name": attachmentName, "size": attachmentSize}
			if attachmentMime != "" {
				att["mime"] = attachmentMime
			}
			item["attachment"] = att
		}
		if rid != 0 {
			if quoteSender == u.ID {
				name = "You"
			}
			item["replyTo"] = map[string]string{"id": strconv.FormatInt(rid, 10), "text": quoted, "sender": name}
		}
		out = append(out, item)
	}
	return out, rows.Err()
}
