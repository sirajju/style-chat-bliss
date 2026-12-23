package main

import (
	"database/sql"
	"encoding/json"
	"errors"
	"net/http"
	"strconv"
	"strings"
	"unicode"
	"unicode/utf8"
)

// One reaction per person per message; choosing another emoji replaces it.
const maxReactionBytes = 32

// reactionsColumn lists a message's reactions, oldest first, as
// [[emoji, user id, user name], ...].
const reactionsColumn = `COALESCE((SELECT json_group_array(json_array(r.emoji,r.user_id,(SELECT name FROM users WHERE id=r.user_id))) FROM (SELECT emoji,user_id FROM message_reactions WHERE message_id=m.id ORDER BY created,rowid) r),'[]')`

func migrateReactionSchema(db *sql.DB) error {
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS message_reactions(message_id INTEGER NOT NULL REFERENCES messages(id), user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, emoji TEXT NOT NULL, created INTEGER NOT NULL, PRIMARY KEY(message_id,user_id))`)
	return err
}

func emojiModifier(r rune) bool {
	return r == 0x200D || r == 0xFE0F || r == 0xFE0E || r == 0x20E3 || (r >= 0x1F3FB && r <= 0x1F3FF) || (r >= 0xE0020 && r <= 0xE007F)
}

func emojiBase(r rune) bool {
	switch {
	case r >= 0x1F000 && r <= 0x1FAFF, r >= 0x2600 && r <= 0x27BF, r >= 0x2300 && r <= 0x23FF, r >= 0x2B00 && r <= 0x2BFF,
		r >= 0x2190 && r <= 0x21FF, r >= 0x2900 && r <= 0x297F, r >= 0x3290 && r <= 0x329F:
		return true
	}
	switch r {
	case 0x00A9, 0x00AE, 0x203C, 0x2049, 0x2122, 0x2139, 0x24C2, 0x25AA, 0x25AB, 0x25B6, 0x25C0, 0x25FB, 0x25FC, 0x25FD, 0x25FE, 0x3030, 0x303D:
		return true
	}
	return unicode.Is(unicode.So, r)
}

// validEmoji accepts exactly one emoji: a single pictograph with optional
// skin tone and variation selectors, a ZWJ sequence, a flag or a keycap.
func validEmoji(s string) bool {
	if s == "" || len(s) > maxReactionBytes || !utf8.ValidString(s) {
		return false
	}
	bases, joins, regional, keycap := 0, 0, 0, false
	for _, r := range s {
		switch {
		case r >= 0x1F1E6 && r <= 0x1F1FF:
			regional++
		case r == 0x200D:
			joins++
		case r == 0x20E3:
			keycap = true
		case emojiModifier(r):
		case emojiBase(r):
			bases++
		case (r >= '0' && r <= '9') || r == '#' || r == '*':
			bases++
			if !keycapNext(s) {
				return false
			}
		default:
			return false
		}
	}
	if regional > 0 {
		return regional == 2 && bases == 0 && joins == 0
	}
	if keycap {
		return bases == 1 && joins == 0
	}
	return bases >= 1 && bases-joins == 1
}

func keycapNext(s string) bool {
	for _, r := range s {
		if r == 0x20E3 {
			return true
		}
	}
	return false
}

type reactionSummary struct {
	Emoji string   `json:"emoji"`
	Count int      `json:"count"`
	Mine  bool     `json:"mine,omitempty"`
	Users []string `json:"users"`
}

// summarizeReactions groups raw reactions by emoji in order of first use.
func summarizeReactions(raw, viewer string) []reactionSummary {
	var rows [][3]string
	if json.Unmarshal([]byte(raw), &rows) != nil || len(rows) == 0 {
		return nil
	}
	var out []reactionSummary
	index := map[string]int{}
	for _, row := range rows {
		emoji, uid, name := row[0], row[1], row[2]
		i, ok := index[emoji]
		if !ok {
			i = len(out)
			index[emoji] = i
			out = append(out, reactionSummary{Emoji: emoji})
		}
		out[i].Count++
		if uid == viewer {
			out[i].Mine = true
			out[i].Users = append([]string{"You"}, out[i].Users...)
		} else {
			out[i].Users = append(out[i].Users, name)
		}
	}
	return out
}

// react sets (or with an empty emoji removes) the caller's reaction.
func (s *server) react(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	chat := r.PathValue("chat")
	mid, err := strconv.ParseInt(r.PathValue("message"), 10, 64)
	if err != nil || !s.member(ctx, chat, u.ID) {
		fail(w, 404, "MESSAGE_NOT_FOUND")
		return
	}
	var x struct{ Emoji string }
	if !decode(w, r, &x) {
		return
	}
	if strings.HasPrefix(x.Emoji, stickerReactionPrefix) {
		stored, ok := s.stickerReaction(ctx, u.ID, x.Emoji)
		if !ok {
			fail(w, 400, "INVALID_REACTION")
			return
		}
		x.Emoji = stored
	} else if x.Emoji != "" && !validEmoji(x.Emoji) {
		fail(w, 400, "INVALID_REACTION")
		return
	}
	var one int
	err = s.db.QueryRowContext(ctx, "SELECT 1 FROM messages m WHERE m.id=? AND m.chat_id=? AND m.deleted=0 AND m.system IS NULL AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=m.id AND h.user_id=?)", mid, chat, u.ID).Scan(&one)
	if errors.Is(err, sql.ErrNoRows) {
		fail(w, 404, "MESSAGE_NOT_FOUND")
		return
	}
	if err != nil {
		fail(w, 500, "REACTION_FAILED")
		return
	}
	if x.Emoji == "" {
		_, err = s.db.ExecContext(ctx, "DELETE FROM message_reactions WHERE message_id=? AND user_id=?", mid, u.ID)
	} else {
		_, err = s.db.ExecContext(ctx, "INSERT INTO message_reactions(message_id,user_id,emoji,created) VALUES(?,?,?,CAST(unixepoch('subsec')*1000 AS INTEGER)) ON CONFLICT(message_id,user_id) DO UPDATE SET emoji=excluded.emoji,created=excluded.created WHERE emoji<>excluded.emoji", mid, u.ID, x.Emoji)
	}
	if err != nil {
		fail(w, 500, "REACTION_FAILED")
		return
	}
	s.publishMessage(ctx, chat, mid, "react")
	send(w, 200, map[string]string{"emoji": x.Emoji})
}
