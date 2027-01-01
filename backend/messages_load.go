package main

import (
	"context"
	"encoding/json"
	"errors"
	"strconv"
	"strings"
	"time"
)

var errScan = errors.New("message scan failed")

// messageSelect returns messages as one viewer sees them (isOwn, bookmarked,
// tick status, "You" in reply quotes). The list endpoint and typed events
// share it so both always describe a message the same way.
var messageSelect = "SELECT m.id,m.sender_id,(SELECT name FROM users WHERE id=m.sender_id),m.body,m.created,m.edited,COALESCE(at.name,''),COALESCE((SELECT size FROM media WHERE id=at.media_id),length(at.data),0),COALESCE((SELECT mime FROM media WHERE id=at.media_id),''),COALESCE(at.width,0),COALESCE(at.height,0),COALESCE(at.duration_ms,0),at.thumb_id IS NOT NULL,COALESCE(at.placeholder,''),COALESCE(at.waveform,''),COALESCE(q.id,0),COALESCE(" + cardPreview("q") + ",''),COALESCE(u.name,''),COALESCE(q.sender_id,''),EXISTS(SELECT 1 FROM message_pins p WHERE p.message_id=m.id),EXISTS(SELECT 1 FROM message_bookmarks b WHERE b.message_id=m.id AND b.user_id=?),COALESCE((SELECT MIN(COALESCE(cr.read_id,0)) FROM participants pp LEFT JOIN chat_receipts cr ON cr.user_id=pp.user_id AND cr.chat_id=pp.chat_id WHERE pp.chat_id=m.chat_id AND pp.user_id<>m.sender_id),0),COALESCE((SELECT MIN(COALESCE(cr.delivered,0)) FROM participants pp LEFT JOIN chat_receipts cr ON cr.user_id=pp.user_id AND cr.chat_id=pp.chat_id WHERE pp.chat_id=m.chat_id AND pp.user_id<>m.sender_id),0),m.deleted,COALESCE(m.deleted_at,0),COALESCE(m.deleted_by,''),m.restored,m.purged,CASE WHEN EXISTS(SELECT 1 FROM groups_meta WHERE chat_id=m.chat_id) THEN COALESCE((SELECT version FROM profile_photos ap WHERE ap.user_id=m.sender_id AND " + photoVisibleSQL("m.sender_id") + "),'') ELSE '' END," + reactionsColumn + ",COALESCE(at.kind,''),COALESCE(m.expires_at,0),COALESCE(m.system,''),COALESCE(at.view_once,0),EXISTS(SELECT 1 FROM view_once_opens vo WHERE vo.message_id=m.id AND vo.user_id=?),(SELECT COUNT(*) FROM view_once_opens vo WHERE vo.message_id=m.id),COALESCE(m.e2ee,''),COALESCE(q.e2ee,''),COALESCE(m.card,''),COALESCE(m.fx,''),COALESCE((SELECT mc.client_id FROM message_clients mc WHERE mc.message_id=m.id AND mc.user_id=m.sender_id),'') FROM messages m LEFT JOIN message_attachments at ON at.message_id=m.id LEFT JOIN message_replies rr ON rr.message_id=m.id LEFT JOIN messages q ON q.id=rr.reply_id AND q.deleted=0 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=q.id AND h.user_id=?1) LEFT JOIN users u ON u.id=q.sender_id"

// loadMessages returns up to limit messages with from <= id < before, newest first.
// Messages deleted for everyone come back as tombstones (no text, attachment or
// quote); messages the viewer deleted for themselves are left out.
func (s *server) loadMessages(ctx context.Context, viewer, chat string, before, from int64, limit int) ([]map[string]any, error) {
	u := user{ID: viewer}
	ringing := s.ringingMessage(viewer)
	rows, err := s.db.QueryContext(ctx, messageSelect+" WHERE m.chat_id=? AND m.id<? AND m.id>=? AND (m.expires_at IS NULL OR m.expires_at>unixepoch()) AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=m.id AND h.user_id=?) ORDER BY m.id DESC LIMIT ?", u.ID, u.ID, u.ID, u.ID, chat, before, from, u.ID, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []map[string]any{}
	for rows.Next() {
		var mid, created, edited, rid, readID, delivered int64
		var author, sender, body, quoted, name, quoteSender, attachmentName string
		var attachmentSize int64
		var attachmentMime, placeholder, waveform string
		var width, height, durationMs int64
		var hasThumb bool
		var authorPhoto, reactionsRaw, attachmentKind, system string
		var expiresAt, viewOnce, openedCount int64
		var openedByMe bool
		var envelope, quotedEnvelope, card, fx, clientID string
		var pinned, bookmarked bool
		var deleted, restored, purged, deletedAt int64
		var deletedBy string
		if rows.Scan(&mid, &sender, &author, &body, &created, &edited, &attachmentName, &attachmentSize, &attachmentMime, &width, &height, &durationMs, &hasThumb, &placeholder, &waveform, &rid, &quoted, &name, &quoteSender, &pinned, &bookmarked, &readID, &delivered, &deleted, &deletedAt, &deletedBy, &restored, &purged, &authorPhoto, &reactionsRaw, &attachmentKind, &expiresAt, &system, &viewOnce, &openedByMe, &openedCount, &envelope, &quotedEnvelope, &card, &fx, &clientID) != nil {
			return nil, errScan
		}
		status := "sent"
		if mid <= readID {
			status = "read"
		} else if mid <= delivered {
			status = "delivered"
		}
		if deleted != 0 {
			item := map[string]any{"id": strconv.FormatInt(mid, 10), "text": "", "timestamp": created, "isOwn": sender == u.ID, "deleted": true, "status": status}
			if strings.HasPrefix(chat, "group-") {
				item["author"] = author
			}
			if deletedBy != "" && deletedBy != sender {
				item["removedByAdmin"] = true
			} else if sender == u.ID && purged == 0 && deletedAt > 0 {
				if until := deletedAt + restoreWindowSeconds; time.Now().Unix() < until {
					item["restorableUntil"] = until
				}
			}
			out = append(out, item)
			continue
		}
		item := map[string]any{"id": strconv.FormatInt(mid, 10), "text": body, "timestamp": created, "isOwn": sender == u.ID, "edited": edited != 0, "pinned": pinned, "bookmarked": bookmarked, "status": status}
		if strings.HasPrefix(chat, "group-") {
			item["author"] = author
			item["authorId"] = sender
			if authorPhoto != "" && sender != u.ID {
				item["authorAvatar"] = photoPath(authorPhoto)
			}
		}
		if envelope != "" {
			item["e2ee"] = json.RawMessage(envelope)
		}
		if card != "" {
			item["card"] = json.RawMessage(card)
		}
		if fx != "" {
			item["fx"] = json.RawMessage(fx)
		}
		// Only the sender needs it, to match a confirmed message to its pending bubble.
		if clientID != "" && sender == u.ID {
			item["clientId"] = clientID
		}
		if restored != 0 {
			item["restored"] = true
		}
		if expiresAt > 0 {
			item["expiresAt"] = expiresAt
		}
		if system != "" {
			item["system"] = system
			if system == ringing {
				item["text"] = strings.Replace(body, "· missed", "· ringing", 1)
			}
		}
		if reactions := summarizeReactions(reactionsRaw, u.ID); len(reactions) > 0 {
			item["reactions"] = reactions
		}
		if attachmentName != "" {
			att := map[string]any{"name": attachmentName, "size": attachmentSize}
			if attachmentMime != "" {
				att["mime"] = attachmentMime
				att["inline"] = inlineTypes[attachmentMime]
			}
			if width > 0 {
				att["width"], att["height"] = width, height
			}
			if durationMs > 0 {
				att["duration"] = durationMs
			}
			if hasThumb {
				att["thumb"] = true
			}
			if placeholder != "" {
				att["placeholder"] = "data:image/jpeg;base64," + placeholder
			}
			if waveform != "" {
				att["waveform"] = waveform
			}
			if attachmentKind == "sticker" || attachmentKind == "gif" {
				att["kind"] = attachmentKind
			}
			if attachmentMime == e2eeMime {
				// Name, type, size and previews are inside the envelope.
				att = map[string]any{"name": "Encrypted file", "size": attachmentSize, "encrypted": true}
				if hasThumb {
					att["thumb"] = true
				}
				if attachmentKind == "sticker" || attachmentKind == "gif" {
					att["kind"] = attachmentKind
				}
			}
			if viewOnce != 0 && (attachmentMime == e2eeMime || envelope != "") { // also once its file is erased
				att = map[string]any{"name": "Encrypted file", "encrypted": true, "viewOnce": true, "opened": openedByMe}
				if sender == u.ID {
					att["openedCount"] = openedCount
				}
			} else if viewOnce != 0 {
				// Nothing that previews the picture: no size, thumbnail or blur.
				att = map[string]any{"name": attachmentName, "mime": attachmentMime, "inline": false, "viewOnce": true, "opened": openedByMe}
				if sender == u.ID {
					att["openedCount"] = openedCount
				}
			}
			item["attachment"] = att
		}
		if rid != 0 {
			if quoteSender == u.ID {
				name = "You"
			}
			reply := map[string]any{"id": strconv.FormatInt(rid, 10), "text": quoted, "sender": name}
			if quotedEnvelope != "" {
				reply["e2ee"] = json.RawMessage(quotedEnvelope)
			}
			item["replyTo"] = reply
		}
		out = append(out, item)
	}
	return out, rows.Err()
}
