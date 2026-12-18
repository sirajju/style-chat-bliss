package main

import (
	"database/sql"
	"net/http"
	"time"
)

// Per-user chat management: pin (up to maxPinned, newest pin first), archive,
// mute (for a while or always) and mark as unread. Muted and archived chats
// get no push notifications. Archived chats stay archived when new messages
// arrive; pinning a chat unarchives it and archiving unpins it.

const maxPinned = 3

func migrateChatPrefsSchema(db *sql.DB) error {
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS chat_prefs(
 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 chat_id TEXT NOT NULL REFERENCES chats(id) ON DELETE CASCADE,
 pinned INTEGER NOT NULL DEFAULT 0,
 archived INTEGER NOT NULL DEFAULT 0,
 muted_until INTEGER NOT NULL DEFAULT 0,
 marked_unread INTEGER NOT NULL DEFAULT 0,
 PRIMARY KEY(user_id,chat_id))`)
	return err
}

// mutedSQL is true when the chat_prefs row cp silences notifications.
const mutedSQL = `(cp.archived=1 OR cp.muted_until=-1 OR cp.muted_until>unixepoch())`

type chatPrefs struct {
	Pinned       bool  `json:"pinned"`
	Archived     bool  `json:"archived"`
	MutedUntil   int64 `json:"mutedUntil"`
	MarkedUnread bool  `json:"markedUnread"`
}

// PUT /chats/{chat}/prefs {pinned?, archived?, mute? (seconds; 0 unmutes,
// -1 is always), unread?}: any subset.
func (s *server) chatPrefsUpdate(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	chat := r.PathValue("chat")
	if !s.member(ctx, chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	var x struct {
		Pinned   *bool  `json:"pinned"`
		Archived *bool  `json:"archived"`
		Mute     *int64 `json:"mute"`
		Unread   *bool  `json:"unread"`
	}
	if !decode(w, r, &x) {
		return
	}
	if x.Pinned == nil && x.Archived == nil && x.Mute == nil && x.Unread == nil || x.Mute != nil && (*x.Mute < -1 || *x.Mute > 366*24*3600) {
		fail(w, 400, "INVALID_PREFS")
		return
	}
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		fail(w, 500, "PREFS_FAILED")
		return
	}
	defer tx.Rollback()
	if _, err = tx.ExecContext(ctx, "INSERT INTO chat_prefs(user_id,chat_id) VALUES(?,?) ON CONFLICT DO NOTHING", u.ID, chat); err != nil {
		fail(w, 500, "PREFS_FAILED")
		return
	}
	set := func(q string, args ...any) bool {
		if err != nil {
			return false
		}
		_, err = tx.ExecContext(ctx, "UPDATE chat_prefs SET "+q+" WHERE user_id=? AND chat_id=?", append(args, u.ID, chat)...)
		return err == nil
	}
	if x.Pinned != nil {
		if *x.Pinned {
			var others int
			if tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM chat_prefs WHERE user_id=? AND chat_id<>? AND pinned>0", u.ID, chat).Scan(&others) != nil {
				fail(w, 500, "PREFS_FAILED")
				return
			}
			if others >= maxPinned {
				fail(w, 409, "PIN_LIMIT")
				return
			}
			// Keep the original pin time when pinning again.
			set("pinned=CASE WHEN pinned>0 THEN pinned ELSE ? END,archived=0", time.Now().UnixNano())
		} else {
			set("pinned=0")
		}
	}
	if x.Archived != nil {
		if *x.Archived {
			set("archived=1,pinned=0")
		} else {
			set("archived=0")
		}
	}
	if x.Mute != nil {
		until := *x.Mute
		if until > 0 {
			until += time.Now().Unix()
		}
		set("muted_until=?", until)
	}
	if x.Unread != nil {
		set("marked_unread=?", *x.Unread)
	}
	if err != nil || tx.Commit() != nil {
		fail(w, 500, "PREFS_FAILED")
		return
	}
	s.events.notify(u.ID) // the user's other browsers refresh their list
	var p chatPrefs
	var pinned int64
	if s.db.QueryRowContext(ctx, "SELECT pinned,archived,muted_until,marked_unread FROM chat_prefs WHERE user_id=? AND chat_id=?", u.ID, chat).Scan(&pinned, &p.Archived, &p.MutedUntil, &p.MarkedUnread) != nil {
		fail(w, 500, "PREFS_FAILED")
		return
	}
	p.Pinned = pinned > 0
	if p.MutedUntil > 0 && p.MutedUntil <= time.Now().Unix() {
		p.MutedUntil = 0
	}
	send(w, 200, p)
}
