package main

import "net/http"

// privacy reads or updates the caller's visibility preferences. A PUT may
// change any subset of them.
func (s *server) privacy(w http.ResponseWriter, r *http.Request, u user) {
	type preferences struct {
		ShowPresence    *bool   `json:"showPresence"`
		PhotoVisibility *string `json:"photoVisibility"`
		InfoVisibility  *string `json:"infoVisibility"`
	}
	var x preferences
	if r.Method == "PUT" {
		if !decode(w, r, &x) {
			return
		}
		if x.ShowPresence == nil && x.PhotoVisibility == nil && x.InfoVisibility == nil {
			fail(w, 400, "INVALID_PRIVACY")
			return
		}
		if x.PhotoVisibility != nil && *x.PhotoVisibility != "chats" && *x.PhotoVisibility != "nobody" || x.InfoVisibility != nil && *x.InfoVisibility != "chats" && *x.InfoVisibility != "nobody" {
			fail(w, 400, "INVALID_PRIVACY")
			return
		}
		if x.ShowPresence != nil {
			if _, err := s.db.ExecContext(r.Context(), "INSERT INTO user_privacy(user_id,show_presence) VALUES(?,?) ON CONFLICT(user_id) DO UPDATE SET show_presence=excluded.show_presence", u.ID, *x.ShowPresence); err != nil {
				fail(w, 500, "PRIVACY_FAILED")
				return
			}
		}
		if x.PhotoVisibility != nil {
			if _, err := s.db.ExecContext(r.Context(), "INSERT INTO user_privacy(user_id,show_presence,photo_visibility) VALUES(?,1,?) ON CONFLICT(user_id) DO UPDATE SET photo_visibility=excluded.photo_visibility", u.ID, *x.PhotoVisibility); err != nil {
				fail(w, 500, "PRIVACY_FAILED")
				return
			}
			s.notifyProfile(r.Context(), u.ID) // peers refresh avatars
		}
		if x.InfoVisibility != nil {
			if _, err := s.db.ExecContext(r.Context(), "INSERT INTO user_privacy(user_id,show_presence,info_visibility) VALUES(?,1,?) ON CONFLICT(user_id) DO UPDATE SET info_visibility=excluded.info_visibility", u.ID, *x.InfoVisibility); err != nil {
				fail(w, 500, "PRIVACY_FAILED")
				return
			}
		}
	}
	var visible bool
	var photos, info string
	if err := s.db.QueryRowContext(r.Context(), "SELECT COALESCE((SELECT show_presence FROM user_privacy WHERE user_id=?1),1),COALESCE((SELECT photo_visibility FROM user_privacy WHERE user_id=?1),'chats'),COALESCE((SELECT info_visibility FROM user_privacy WHERE user_id=?1),'chats')", u.ID).Scan(&visible, &photos, &info); err != nil {
		fail(w, 500, "PRIVACY_FAILED")
		return
	}
	send(w, 200, preferences{ShowPresence: &visible, PhotoVisibility: &photos, InfoVisibility: &info})
}
