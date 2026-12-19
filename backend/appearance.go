package main

import (
	"bytes"
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"image"
	"image/jpeg"
	"io"
	"net/http"
	"regexp"
	"sync"
	"time"
)

// Appearance (theme, accent colour, chat text size, wallpapers) follows the
// account across devices. Settings are a small JSON document validated
// field by field; custom wallpaper images are kept per user, re-encoded on
// upload, and readable only by their owner.

const (
	maxWallpaperBytes  = 3 << 20
	maxWallpaperSide   = 2560
	maxWallpaperPixels = 5_000_000
	maxWallpapers      = 6
	maxChatWallpapers  = 200
)

var (
	hexColour       = regexp.MustCompile(`^#[0-9a-f]{6}$`)
	gradientID      = regexp.MustCompile(`^g[1-8]$`)
	wallpaperDecode sync.Mutex
	themes          = map[string]bool{"light": true, "dark": true, "system": true}
	accents         = map[string]bool{"emerald": true, "blue": true, "violet": true, "rose": true, "amber": true, "slate": true}
	textSizes       = map[string]bool{"small": true, "medium": true, "large": true}
)

type wallpaperSpec struct {
	Kind  string `json:"kind"`
	Value string `json:"value,omitempty"`
	Dim   int    `json:"dim"`
}

type appearanceSettings struct {
	Theme          string                   `json:"theme"`
	Accent         string                   `json:"accent"`
	FontSize       string                   `json:"fontSize"`
	Wallpaper      wallpaperSpec            `json:"wallpaper"`
	ChatWallpapers map[string]wallpaperSpec `json:"chatWallpapers,omitempty"`
}

func defaultAppearance() appearanceSettings {
	return appearanceSettings{Theme: "system", Accent: "emerald", FontSize: "medium", Wallpaper: wallpaperSpec{Kind: "doodle", Dim: 30}}
}

func migrateAppearanceSchema(db *sql.DB) error {
	_, err := db.Exec(`
CREATE TABLE IF NOT EXISTS user_appearance(user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, data TEXT NOT NULL, updated INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS user_wallpapers(id TEXT PRIMARY KEY, user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, data BLOB NOT NULL, created INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS wallpapers_by_user ON user_wallpapers(user_id);
`)
	return err
}

func (s *server) validWallpaper(r *http.Request, uid string, w wallpaperSpec) bool {
	if w.Dim < 0 || w.Dim > 80 {
		return false
	}
	switch w.Kind {
	case "doodle", "none":
		return w.Value == ""
	case "color":
		return hexColour.MatchString(w.Value)
	case "gradient":
		return gradientID.MatchString(w.Value)
	case "image":
		var one int
		return validMediaID(w.Value) && s.db.QueryRowContext(r.Context(), "SELECT 1 FROM user_wallpapers WHERE id=? AND user_id=?", w.Value, uid).Scan(&one) == nil
	}
	return false
}

// rowQuerier is a *sql.DB or *sql.Tx (the pool has one connection, so code
// inside a transaction must query through it).
type rowQuerier interface {
	QueryRowContext(ctx context.Context, query string, args ...any) *sql.Row
}

func loadAppearance(r *http.Request, q rowQuerier, uid string) (appearanceSettings, error) {
	a := defaultAppearance()
	var data string
	err := q.QueryRowContext(r.Context(), "SELECT data FROM user_appearance WHERE user_id=?", uid).Scan(&data)
	if errors.Is(err, sql.ErrNoRows) {
		return a, nil
	}
	if err != nil {
		return a, err
	}
	return a, json.Unmarshal([]byte(data), &a)
}

func (s *server) saveAppearance(r *http.Request, tx *sql.Tx, uid string, a appearanceSettings) error {
	data, err := json.Marshal(a)
	if err != nil {
		return err
	}
	_, err = tx.ExecContext(r.Context(), "INSERT INTO user_appearance(user_id,data,updated) VALUES(?,?,?) ON CONFLICT(user_id) DO UPDATE SET data=excluded.data,updated=excluded.updated", uid, string(data), time.Now().Unix())
	return err
}

// appearance answers GET with the caller's settings (defaults when unset)
// and replaces them on PUT.
func (s *server) appearance(w http.ResponseWriter, r *http.Request, u user) {
	if r.Method == "PUT" {
		var a appearanceSettings
		if !decode(w, r, &a) {
			return
		}
		ok := themes[a.Theme] && accents[a.Accent] && textSizes[a.FontSize] && s.validWallpaper(r, u.ID, a.Wallpaper) && len(a.ChatWallpapers) <= maxChatWallpapers
		for chat, spec := range a.ChatWallpapers {
			if !ok {
				break
			}
			if !s.member(r.Context(), chat, u.ID) {
				// Left (or never in) this chat: drop the override rather than
				// rejecting the save, so a stale entry cannot block every change.
				delete(a.ChatWallpapers, chat)
				continue
			}
			ok = s.validWallpaper(r, u.ID, spec)
		}
		if !ok {
			fail(w, 400, "INVALID_APPEARANCE")
			return
		}
		tx, err := s.db.BeginTx(r.Context(), nil)
		if err != nil {
			fail(w, 500, "APPEARANCE_FAILED")
			return
		}
		defer tx.Rollback()
		if s.saveAppearance(r, tx, u.ID, a) != nil || tx.Commit() != nil {
			fail(w, 500, "APPEARANCE_FAILED")
			return
		}
		send(w, 200, a)
		return
	}
	a, err := loadAppearance(r, s.db, u.ID)
	if err != nil {
		fail(w, 500, "APPEARANCE_FAILED")
		return
	}
	w.Header().Set("Cache-Control", "private, no-store")
	send(w, 200, a)
}

// wallpapers lists (GET) or adds (POST, raw JPEG body) custom wallpapers.
func (s *server) wallpapers(w http.ResponseWriter, r *http.Request, u user) {
	if r.Method == "GET" {
		rows, err := s.db.QueryContext(r.Context(), "SELECT id FROM user_wallpapers WHERE user_id=? ORDER BY created", u.ID)
		if err != nil {
			fail(w, 500, "WALLPAPER_FAILED")
			return
		}
		defer rows.Close()
		ids := []string{}
		for rows.Next() {
			var id string
			if rows.Scan(&id) == nil {
				ids = append(ids, id)
			}
		}
		send(w, 200, ids)
		return
	}
	body, err := io.ReadAll(http.MaxBytesReader(w, r.Body, maxWallpaperBytes))
	if err != nil {
		fail(w, 413, "WALLPAPER_TOO_LARGE")
		return
	}
	cfg, err := jpeg.DecodeConfig(bytes.NewReader(body))
	if err != nil || cfg.Width < 64 || cfg.Height < 64 || cfg.Width > maxWallpaperSide || cfg.Height > maxWallpaperSide || cfg.Width*cfg.Height > maxWallpaperPixels {
		fail(w, 400, "INVALID_WALLPAPER")
		return
	}
	var count int
	if s.db.QueryRowContext(r.Context(), "SELECT COUNT(*) FROM user_wallpapers WHERE user_id=?", u.ID).Scan(&count) != nil {
		fail(w, 500, "WALLPAPER_FAILED")
		return
	}
	if count >= maxWallpapers {
		fail(w, 409, "WALLPAPER_LIMIT")
		return
	}
	// Re-encode so only pixels are kept (no EXIF location or other metadata).
	wallpaperDecode.Lock()
	var img image.Image
	img, err = jpeg.Decode(bytes.NewReader(body))
	var clean bytes.Buffer
	if err == nil {
		err = jpeg.Encode(&clean, img, &jpeg.Options{Quality: 85})
	}
	wallpaperDecode.Unlock()
	if err != nil {
		fail(w, 400, "INVALID_WALLPAPER")
		return
	}
	id := token()[:32] // 128 random bits, the media id format
	if _, err := s.db.ExecContext(r.Context(), "INSERT INTO user_wallpapers(id,user_id,data,created) VALUES(?,?,?,?)", id, u.ID, clean.Bytes(), time.Now().UnixNano()); err != nil {
		fail(w, 500, "WALLPAPER_FAILED")
		return
	}
	send(w, 201, map[string]string{"id": id})
}

// wallpaper serves (GET) or deletes (DELETE) one of the caller's wallpapers.
// Deleting one resets any setting that used it to the default doodle.
func (s *server) wallpaper(w http.ResponseWriter, r *http.Request, u user) {
	id := r.PathValue("id")
	if r.Method == "GET" {
		var data []byte
		if s.db.QueryRowContext(r.Context(), "SELECT data FROM user_wallpapers WHERE id=? AND user_id=?", id, u.ID).Scan(&data) != nil {
			fail(w, 404, "WALLPAPER_NOT_FOUND")
			return
		}
		servePhoto(w, r, id, data)
		return
	}
	tx, err := s.db.BeginTx(r.Context(), nil)
	if err != nil {
		fail(w, 500, "WALLPAPER_FAILED")
		return
	}
	defer tx.Rollback()
	res, err := tx.ExecContext(r.Context(), "DELETE FROM user_wallpapers WHERE id=? AND user_id=?", id, u.ID)
	if err != nil {
		fail(w, 500, "WALLPAPER_FAILED")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 {
		fail(w, 404, "WALLPAPER_NOT_FOUND")
		return
	}
	a, err := loadAppearance(r, tx, u.ID)
	if err != nil {
		fail(w, 500, "WALLPAPER_FAILED")
		return
	}
	reset := func(spec wallpaperSpec) wallpaperSpec {
		if spec.Kind == "image" && spec.Value == id {
			return wallpaperSpec{Kind: "doodle", Dim: spec.Dim}
		}
		return spec
	}
	a.Wallpaper = reset(a.Wallpaper)
	for chat, spec := range a.ChatWallpapers {
		a.ChatWallpapers[chat] = reset(spec)
	}
	if s.saveAppearance(r, tx, u.ID, a) != nil || tx.Commit() != nil {
		fail(w, 500, "WALLPAPER_FAILED")
		return
	}
	send(w, 200, a)
}
