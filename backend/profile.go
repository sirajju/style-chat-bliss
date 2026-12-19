package main

import (
	"context"
	"net/http"
	"strings"
)

type profileData struct {
	Avatar   string `json:"avatar"`
	Name     string `json:"name"`
	Email    string `json:"email"`
	About    string `json:"about"`
	Phone    string `json:"phone"`
	Location string `json:"location"`
}

func (s *server) profile(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	if r.Method == "PUT" {
		var x struct {
			Name, About, Phone, Location string
			Photo                        *[]byte
		}
		if !decode(w, r, &x) {
			return
		}
		x.Name = strings.TrimSpace(x.Name)
		x.About = strings.TrimSpace(x.About)
		x.Phone = strings.TrimSpace(x.Phone)
		x.Location = strings.TrimSpace(x.Location)
		if len(x.Name) == 0 || len(x.Name) > 120 || len(x.About) > 500 || len(x.Phone) > 64 || len(x.Location) > 200 {
			fail(w, 400, "INVALID_PROFILE")
			return
		}
		var photo []byte
		if x.Photo != nil && len(*x.Photo) > 0 {
			var err error
			if photo, err = cleanPhoto(*x.Photo); err != nil {
				fail(w, 400, "INVALID_PHOTO")
				return
			}
		}
		tx, err := s.db.BeginTx(ctx, nil)
		if err != nil {
			fail(w, 500, "PROFILE_FAILED")
			return
		}
		defer tx.Rollback()
		if _, err = tx.ExecContext(ctx, "UPDATE users SET name=? WHERE id=?", x.Name, u.ID); err != nil {
			fail(w, 500, "PROFILE_FAILED")
			return
		}
		if _, err = tx.ExecContext(ctx, "INSERT INTO user_profiles(user_id,about,phone,location) VALUES(?,?,?,?) ON CONFLICT(user_id) DO UPDATE SET about=excluded.about,phone=excluded.phone,location=excluded.location", u.ID, x.About, x.Phone, x.Location); err != nil {
			fail(w, 500, "PROFILE_FAILED")
			return
		}
		if x.Photo != nil {
			if len(photo) == 0 {
				_, err = tx.ExecContext(ctx, "DELETE FROM profile_photos WHERE user_id=?", u.ID)
			} else {
				_, err = tx.ExecContext(ctx, "INSERT INTO profile_photos(user_id,version,data) VALUES(?,?,?) ON CONFLICT(user_id) DO UPDATE SET version=excluded.version,data=excluded.data", u.ID, token(), photo)
			}
			if err != nil {
				fail(w, 500, "PROFILE_FAILED")
				return
			}
		}
		var version string
		if err := tx.QueryRowContext(ctx, "SELECT COALESCE((SELECT version FROM profile_photos WHERE user_id=?),'')", u.ID).Scan(&version); err != nil {
			fail(w, 500, "PROFILE_FAILED")
			return
		}
		if tx.Commit() != nil {
			fail(w, 500, "PROFILE_FAILED")
			return
		}
		s.notifyProfile(ctx, u.ID)
		send(w, 200, profileData{Avatar: photoPath(version), Name: x.Name, Email: u.Email, About: x.About, Phone: x.Phone, Location: x.Location})
		return
	}
	var p profileData
	if s.db.QueryRowContext(ctx, "SELECT u.name,u.email,COALESCE(p.about,''),COALESCE(p.phone,''),COALESCE(p.location,''),COALESCE((SELECT version FROM profile_photos WHERE user_id=u.id),'') FROM users u LEFT JOIN user_profiles p ON p.user_id=u.id WHERE u.id=?", u.ID).Scan(&p.Name, &p.Email, &p.About, &p.Phone, &p.Location, &p.Avatar) != nil {
		fail(w, 500, "PROFILE_FAILED")
		return
	}
	p.Avatar = photoPath(p.Avatar)
	send(w, 200, p)
}

func photoPath(version string) string {
	if version == "" {
		return ""
	}
	return "/profile/photos/" + version
}

func (s *server) notifyProfile(ctx context.Context, uid string) {
	s.events.notify(uid)
	rows, err := s.db.QueryContext(ctx, "SELECT CASE WHEN a=? THEN b ELSE a END FROM chats WHERE a=? OR b=? UNION SELECT m.user_id FROM group_members m JOIN group_members me ON me.chat_id=m.chat_id WHERE me.user_id=? AND m.user_id<>?", uid, uid, uid, uid, uid)
	if err != nil {
		return
	}
	defer rows.Close()
	for rows.Next() {
		var peer string
		if rows.Scan(&peer) == nil {
			s.events.notify(peer)
		}
	}
}
