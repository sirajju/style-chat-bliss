package main

import (
	"bytes"
	"database/sql"
	"errors"
	"fmt"
	"image/jpeg"
	"net/http"
	"time"
)

// Profile photos are visible to people the owner shares a chat with (direct
// or group), unless the owner chooses "nobody". Group photos are visible to
// the group's members and set by its admins. Photos are 256×256 JPEGs,
// re-encoded on upload so no metadata (such as location) survives.

func migratePhotoSchema(db *sql.DB) error {
	if err := addColumns(db, "user_privacy", []struct{ name, def string }{
		{"photo_visibility", "TEXT NOT NULL DEFAULT 'chats' CHECK(photo_visibility IN ('chats','nobody'))"},
	}); err != nil {
		return err
	}
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS group_photos(chat_id TEXT PRIMARY KEY REFERENCES chats(id) ON DELETE CASCADE, version TEXT UNIQUE NOT NULL, data BLOB NOT NULL)`)
	return err
}

// photoVisibleSQL is a condition that the profile photo of owner (an SQL
// expression) may be shown to the viewer. It takes the viewer's id twice.
func photoVisibleSQL(owner string) string {
	return fmt.Sprintf(`(%[1]s=? OR (COALESCE((SELECT photo_visibility FROM user_privacy WHERE user_id=%[1]s),'chats')='chats' AND EXISTS(SELECT 1 FROM participants pa JOIN participants pb ON pb.chat_id=pa.chat_id WHERE pa.user_id=%[1]s AND pb.user_id=? AND NOT EXISTS(SELECT 1 FROM user_blocks ub WHERE (ub.blocker=%[1]s AND ub.blocked=pb.user_id) OR (ub.blocker=pb.user_id AND ub.blocked=%[1]s)))))`, owner)
}

var errInvalidPhoto = errors.New("invalid photo")

// cleanPhoto validates a 256×256 JPEG and re-encodes it, dropping metadata.
func cleanPhoto(data []byte) ([]byte, error) {
	config, err := jpeg.DecodeConfig(bytes.NewReader(data))
	if err != nil || config.Width != 256 || config.Height != 256 {
		return nil, errInvalidPhoto
	}
	img, err := jpeg.Decode(bytes.NewReader(data))
	if err != nil {
		return nil, errInvalidPhoto
	}
	var clean bytes.Buffer
	if jpeg.Encode(&clean, img, &jpeg.Options{Quality: 90}) != nil {
		return nil, errInvalidPhoto
	}
	return clean.Bytes(), nil
}

// servePhoto answers with a versioned photo. Versions change with the photo,
// so the ETag lets browsers revalidate cheaply; access is checked every time.
func servePhoto(w http.ResponseWriter, r *http.Request, version string, data []byte) {
	serveImage(w, r, version, "image/jpeg", data)
}

// serveImage answers with an image whose content never changes for its tag.
func serveImage(w http.ResponseWriter, r *http.Request, version, mime string, data []byte) {
	w.Header().Set("Cache-Control", "private, no-cache")
	w.Header().Set("Content-Type", mime)
	w.Header().Set("X-Content-Type-Options", "nosniff")
	w.Header().Set("ETag", `"`+version+`"`)
	http.ServeContent(w, r, "", time.Time{}, bytes.NewReader(data))
}

func (s *server) profilePhoto(w http.ResponseWriter, r *http.Request, u user) {
	var data []byte
	err := s.db.QueryRowContext(r.Context(), "SELECT data FROM profile_photos p WHERE version=? AND "+photoVisibleSQL("p.user_id"), r.PathValue("version"), u.ID, u.ID).Scan(&data)
	if errors.Is(err, sql.ErrNoRows) {
		fail(w, 404, "PHOTO_NOT_FOUND")
		return
	}
	if err != nil {
		fail(w, 500, "PHOTO_FAILED")
		return
	}
	servePhoto(w, r, r.PathValue("version"), data)
}

func groupPhotoPath(version string) string {
	if version == "" {
		return ""
	}
	return "/group-photos/" + version
}

func (s *server) groupPhotoFile(w http.ResponseWriter, r *http.Request, u user) {
	var data []byte
	err := s.db.QueryRowContext(r.Context(), "SELECT data FROM group_photos g WHERE version=? AND EXISTS(SELECT 1 FROM group_members m WHERE m.chat_id=g.chat_id AND m.user_id=?)", r.PathValue("version"), u.ID).Scan(&data)
	if errors.Is(err, sql.ErrNoRows) {
		fail(w, 404, "PHOTO_NOT_FOUND")
		return
	}
	if err != nil {
		fail(w, 500, "PHOTO_FAILED")
		return
	}
	servePhoto(w, r, r.PathValue("version"), data)
}

// setGroupPhoto replaces (or with an empty photo removes) a group's photo.
func (s *server) setGroupPhoto(w http.ResponseWriter, r *http.Request, u user) {
	chat := r.PathValue("chat")
	var admin bool
	if s.db.QueryRowContext(r.Context(), "SELECT admin FROM group_members WHERE chat_id=? AND user_id=?", chat, u.ID).Scan(&admin) != nil {
		fail(w, 404, "GROUP_NOT_FOUND")
		return
	}
	if !admin {
		fail(w, 403, "ADMIN_REQUIRED")
		return
	}
	var x struct{ Photo []byte }
	if !decode(w, r, &x) {
		return
	}
	version := ""
	var err error
	if len(x.Photo) == 0 {
		_, err = s.db.ExecContext(r.Context(), "DELETE FROM group_photos WHERE chat_id=?", chat)
	} else {
		photo, perr := cleanPhoto(x.Photo)
		if perr != nil {
			fail(w, 400, "INVALID_PHOTO")
			return
		}
		version = token()
		_, err = s.db.ExecContext(r.Context(), "INSERT INTO group_photos(chat_id,version,data) VALUES(?,?,?) ON CONFLICT(chat_id) DO UPDATE SET version=excluded.version,data=excluded.data", chat, version, photo)
	}
	if err != nil {
		fail(w, 500, "PHOTO_FAILED")
		return
	}
	s.notifyChat(r.Context(), chat)
	send(w, 200, map[string]string{"avatar": groupPhotoPath(version)})
}
