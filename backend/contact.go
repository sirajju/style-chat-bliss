package main

import (
	"database/sql"
	"net/http"
	"strings"
)

// Contact info: what one member of a chat may see about another. Name always;
// photo by photo privacy; about, email, phone and location by info privacy
// ("People I chat with" by default, or "Nobody"); nothing extra when either
// side has blocked the other.

func migrateContactSchema(db *sql.DB) error {
	return addColumns(db, "user_privacy", []struct{ name, def string }{
		{"info_visibility", "TEXT NOT NULL DEFAULT 'chats' CHECK(info_visibility IN ('chats','nobody'))"},
	})
}

// GET /chats/{chat}/profile?user=: a member's contact info. In a direct chat
// the user defaults to the other person.
func (s *server) contactProfile(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	chat := r.PathValue("chat")
	if !s.member(ctx, chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	target := strings.TrimSpace(r.URL.Query().Get("user"))
	if target == "" {
		if s.db.QueryRowContext(ctx, "SELECT user_id FROM participants WHERE chat_id=? AND user_id<>? AND NOT EXISTS(SELECT 1 FROM groups_meta WHERE chat_id=?) LIMIT 1", chat, u.ID, chat).Scan(&target) != nil {
			fail(w, 404, "USER_NOT_FOUND")
			return
		}
	}
	if target == u.ID || !s.member(ctx, chat, target) {
		fail(w, 404, "USER_NOT_FOUND")
		return
	}
	var name, email, about, phone, location, photo, infoVis string
	var iBlocked, blockedMe bool
	err := s.db.QueryRowContext(ctx, `SELECT u.name,u.email,COALESCE(p.about,''),COALESCE(p.phone,''),COALESCE(p.location,''),
 COALESCE((SELECT version FROM profile_photos pp WHERE pp.user_id=u.id AND `+photoVisibleSQL("u.id")+`),''),
 COALESCE((SELECT info_visibility FROM user_privacy WHERE user_id=u.id),'chats'),
 EXISTS(SELECT 1 FROM user_blocks WHERE blocker=? AND blocked=u.id),EXISTS(SELECT 1 FROM user_blocks WHERE blocker=u.id AND blocked=?)
 FROM users u LEFT JOIN user_profiles p ON p.user_id=u.id WHERE u.id=?`, u.ID, u.ID, u.ID, u.ID, target).Scan(&name, &email, &about, &phone, &location, &photo, &infoVis, &iBlocked, &blockedMe)
	if err != nil {
		fail(w, 404, "USER_NOT_FOUND")
		return
	}
	out := map[string]any{"id": target, "name": name, "blocked": iBlocked}
	if photo != "" && !blockedMe {
		out["avatar"] = photoPath(photo)
	}
	if infoVis == "chats" && !iBlocked && !blockedMe {
		for k, v := range map[string]string{"about": about, "email": email, "phone": phone, "location": location} {
			if v != "" {
				out[k] = v
			}
		}
	} else if infoVis != "chats" {
		out["infoHidden"] = true
	}
	groups := []map[string]string{}
	rows, err := s.db.QueryContext(ctx, `SELECT g.chat_id,g.name FROM groups_meta g JOIN group_members a ON a.chat_id=g.chat_id AND a.user_id=? JOIN group_members b ON b.chat_id=g.chat_id AND b.user_id=? ORDER BY g.name LIMIT 50`, u.ID, target)
	if err == nil {
		for rows.Next() {
			var id, gname string
			if rows.Scan(&id, &gname) == nil {
				groups = append(groups, map[string]string{"id": id, "name": gname})
			}
		}
		rows.Close()
	}
	out["commonGroups"] = groups
	var direct string
	if s.db.QueryRowContext(ctx, "SELECT id FROM chats WHERE ((a=? AND b=?) OR (a=? AND b=?)) AND id NOT IN (SELECT chat_id FROM groups_meta) LIMIT 1", u.ID, target, target, u.ID).Scan(&direct) == nil {
		out["directChat"] = direct
	}
	send(w, 200, out)
}
