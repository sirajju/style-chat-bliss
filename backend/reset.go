package main

import (
	"context"
	"database/sql"
	"net/http"
	"strings"
	"time"

	"golang.org/x/crypto/bcrypt"
)

// Account reset (N58 §6) keeps the sign-in and wipes everything else for the
// caller. The user row, password, passkeys, recovery code, account status,
// sessions and linked devices stay. Nothing that belongs to another person is
// removed: a chat is only deleted for good when every other member has already
// removed it (or there is none, as in the private self chat).
//
// chat_removals takes a chat off one person's list until a newer visible
// message arrives (or they start the chat again). call_history_cleared hides
// calls up to a time for one person; a call row is deleted once both sides
// have cleared it.
const resetSchema = `
CREATE TABLE IF NOT EXISTS chat_removals(user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, chat_id TEXT NOT NULL REFERENCES chats(id) ON DELETE CASCADE, through INTEGER NOT NULL, PRIMARY KEY(user_id,chat_id)) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS chat_removals_by_chat ON chat_removals(chat_id);
CREATE TABLE IF NOT EXISTS call_history_cleared(user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, through INTEGER NOT NULL);
`

// chatRemovedSQL is true when the chat c is off ?1's list: removed, and no
// visible message has arrived since.
const chatRemovedSQL = `EXISTS(SELECT 1 FROM chat_removals cr WHERE cr.user_id=?1 AND cr.chat_id=c.id AND NOT EXISTS(SELECT 1 FROM messages nm WHERE nm.chat_id=c.id AND nm.id>cr.through AND nm.deleted=0 AND COALESCE(nm.system,'') NOT LIKE 'security:%' AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.user_id=?1 AND h.message_id=nm.id)))`

// resetUserTables lists the caller's own rows that a reset deletes.
var resetUserTables = []string{
	"DELETE FROM status_updates WHERE author=?",
	"DELETE FROM status_views WHERE author=?",
	"DELETE FROM status_views WHERE viewer=?",
	"DELETE FROM status_media WHERE author=?",
	"DELETE FROM sticker_packs WHERE user_id=?",
	"DELETE FROM user_stickers WHERE user_id=?",
	"DELETE FROM vault_notes WHERE user_id=?",
	"DELETE FROM message_bookmarks WHERE user_id=?",
	"DELETE FROM message_reminders WHERE owner=?",
	"DELETE FROM scheduled_messages WHERE owner=?",
	"DELETE FROM outbox_outcomes WHERE owner=?",
	"DELETE FROM message_clients WHERE user_id=?",
	"DELETE FROM chat_prefs WHERE user_id=?",
	"DELETE FROM user_blocks WHERE blocker=?",
	"DELETE FROM user_wallpapers WHERE user_id=?",
	"DELETE FROM user_appearance WHERE user_id=?",
	"DELETE FROM message_reactions WHERE user_id=?",
	"DELETE FROM reports WHERE reporter=?",
	// An open of a view-once whose file still exists stays, so the file is
	// still erased once everyone has opened it and the sender's "opened" holds.
	"DELETE FROM view_once_opens WHERE user_id=? AND NOT EXISTS(SELECT 1 FROM message_attachments a WHERE a.message_id=view_once_opens.message_id AND a.media_id IS NOT NULL)",
	"DELETE FROM device_transfers WHERE user_id=?",
	"DELETE FROM private_reads WHERE user_id=?",
	"UPDATE user_profiles SET about='' WHERE user_id=?",
	"DELETE FROM profile_photos WHERE user_id=?",
}

// purgeChatTables deletes a chat and everything in it; ?1 is the chat id.
var purgeChatTables = []string{
	"DELETE FROM message_hidden WHERE message_id IN (SELECT id FROM messages WHERE chat_id=?1)",
	"DELETE FROM message_pins WHERE message_id IN (SELECT id FROM messages WHERE chat_id=?1)",
	"DELETE FROM message_bookmarks WHERE message_id IN (SELECT id FROM messages WHERE chat_id=?1)",
	"DELETE FROM message_attachments WHERE message_id IN (SELECT id FROM messages WHERE chat_id=?1)",
	"DELETE FROM message_replies WHERE message_id IN (SELECT id FROM messages WHERE chat_id=?1) OR reply_id IN (SELECT id FROM messages WHERE chat_id=?1)",
	"DELETE FROM message_clients WHERE message_id IN (SELECT id FROM messages WHERE chat_id=?1)",
	"DELETE FROM message_reactions WHERE message_id IN (SELECT id FROM messages WHERE chat_id=?1)",
	"DELETE FROM message_reminders WHERE message_id IN (SELECT id FROM messages WHERE chat_id=?1)",
	"DELETE FROM reports WHERE message_id IN (SELECT id FROM messages WHERE chat_id=?1)",
	"DELETE FROM view_once_opens WHERE message_id IN (SELECT id FROM messages WHERE chat_id=?1)",
	"DELETE FROM receipt_log WHERE chat_id=?1",
	"DELETE FROM messages WHERE chat_id=?1",
	"DELETE FROM chat_receipts WHERE chat_id=?1",
	"DELETE FROM private_reads WHERE chat_id=?1",
	"DELETE FROM chat_settings WHERE chat_id=?1",
	"DELETE FROM chat_e2ee WHERE chat_id=?1",
	"DELETE FROM status_updates WHERE chat=?1",
	"DELETE FROM scheduled_messages WHERE chat_id=?1",
	"DELETE FROM chat_prefs WHERE chat_id=?1",
	"DELETE FROM chat_removals WHERE chat_id=?1",
	"DELETE FROM self_chats WHERE chat_id=?1",
	"DELETE FROM chats WHERE id=?1",
}

// resetAccount serves POST /account/reset.
func (s *server) resetAccount(w http.ResponseWriter, r *http.Request, u user) {
	var x struct {
		Password string `json:"password"`
		Confirm  string `json:"confirm"`
	}
	if !decode(w, r, &x) {
		return
	}
	if x.Confirm != "RESET" {
		fail(w, 400, "CONFIRM_REQUIRED")
		return
	}
	// The same buckets as sign-in, so a reset can't be used to guess the password.
	loginKey := "login" + strings.ToLower(strings.TrimSpace(u.Email))
	if s.limited(w, r, loginKey+"|"+clientIP(r), 10, 900) || s.limited(w, r, loginKey, 100, 900) {
		return
	}
	var hash []byte
	if err := s.db.QueryRowContext(r.Context(), "SELECT password FROM users WHERE id=?", u.ID).Scan(&hash); err != nil {
		fail(w, 500, "RESET_FAILED")
		return
	}
	if len(x.Password) == 0 || len(x.Password) > 72 || bcrypt.CompareHashAndPassword(hash, []byte(x.Password)) != nil {
		fail(w, 403, "WRONG_PASSWORD")
		return
	}
	_, _ = s.db.Exec("DELETE FROM auth_limits WHERE bucket IN (?,?)", digest(loginKey), digest(loginKey+"|"+clientIP(r)))
	peers, err := s.reset(r.Context(), u.ID)
	if err != nil {
		fail(w, 500, "RESET_FAILED")
		return
	}
	s.sweepMedia(context.Background())
	s.events.publish(u.ID, event{"reset", []byte("{}")})
	s.events.notify(peers...)
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(http.StatusNoContent)
}

type resetChat struct {
	id    string
	group bool
	last  int64
}

// reset wipes uid's data in one transaction and returns the other people
// whose view changed (members of the caller's chats).
func (s *server) reset(ctx context.Context, uid string) ([]string, error) {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return nil, err
	}
	defer tx.Rollback()
	var chats []resetChat
	rows, err := tx.QueryContext(ctx, `SELECT DISTINCT p.chat_id,EXISTS(SELECT 1 FROM groups_meta g WHERE g.chat_id=p.chat_id),COALESCE((SELECT MAX(id) FROM messages m WHERE m.chat_id=p.chat_id),0) FROM participants p WHERE p.user_id=?`, uid)
	if err != nil {
		return nil, err
	}
	for rows.Next() {
		var c resetChat
		if err := rows.Scan(&c.id, &c.group, &c.last); err != nil {
			rows.Close()
			return nil, err
		}
		chats = append(chats, c)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return nil, err
	}
	seen := map[string]bool{}
	var peers []string
	for _, c := range chats {
		members, err := chatPeers(ctx, tx, c.id, uid)
		if err != nil {
			return nil, err
		}
		for _, p := range members {
			if !seen[p] {
				seen[p] = true
				peers = append(peers, p)
			}
		}
		gone := false
		if !c.group {
			// Every other member already removed the chat with nothing newer, and
			// nobody else has a scheduled message or a status waiting in it.
			err = tx.QueryRowContext(ctx, `SELECT NOT EXISTS(SELECT 1 FROM participants p WHERE p.chat_id=?1 AND p.user_id<>?2 AND NOT EXISTS(SELECT 1 FROM chat_removals cr WHERE cr.chat_id=?1 AND cr.user_id=p.user_id AND cr.through>=?3)) AND NOT EXISTS(SELECT 1 FROM scheduled_messages WHERE chat_id=?1 AND owner<>?2) AND NOT EXISTS(SELECT 1 FROM status_updates WHERE chat=?1 AND author<>?2)`, c.id, uid, c.last).Scan(&gone)
			if err != nil {
				return nil, err
			}
		}
		if gone {
			for _, q := range purgeChatTables {
				if _, err := tx.ExecContext(ctx, q, c.id); err != nil {
					return nil, err
				}
			}
			continue
		}
		// Clear chat + delete chat for me: hide every message, take it off the list.
		if _, err := tx.ExecContext(ctx, "INSERT OR IGNORE INTO message_hidden(user_id,message_id) SELECT ?,id FROM messages WHERE chat_id=?", uid, c.id); err != nil {
			return nil, err
		}
		if _, err := tx.ExecContext(ctx, "INSERT INTO chat_removals(user_id,chat_id,through) VALUES(?,?,?) ON CONFLICT(user_id,chat_id) DO UPDATE SET through=excluded.through", uid, c.id, c.last); err != nil {
			return nil, err
		}
	}
	for _, q := range resetUserTables {
		if _, err := tx.ExecContext(ctx, q, uid); err != nil {
			return nil, err
		}
	}
	if _, err := revokeRecovery(ctx, tx, uid); err != nil {
		return nil, err
	}
	now := time.Now().Unix()
	if _, err := tx.ExecContext(ctx, "INSERT INTO call_history_cleared(user_id,through) VALUES(?,?) ON CONFLICT(user_id) DO UPDATE SET through=excluded.through", uid, now); err != nil {
		return nil, err
	}
	if _, err := tx.ExecContext(ctx, `DELETE FROM call_history WHERE (caller=?1 OR callee=?1) AND started<=?2 AND started<=COALESCE((SELECT through FROM call_history_cleared WHERE user_id=CASE WHEN call_history.caller=?1 THEN call_history.callee ELSE call_history.caller END),-1)`, uid, now); err != nil {
		return nil, err
	}
	if err := tx.Commit(); err != nil {
		return nil, err
	}
	return peers, nil
}

func chatPeers(ctx context.Context, tx *sql.Tx, chat, uid string) ([]string, error) {
	rows, err := tx.QueryContext(ctx, "SELECT DISTINCT user_id FROM participants WHERE chat_id=? AND user_id<>?", chat, uid)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []string
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			return nil, err
		}
		out = append(out, id)
	}
	return out, rows.Err()
}
