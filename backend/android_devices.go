package main

import (
	"crypto/rand"
	"database/sql"
	"encoding/hex"
	"errors"
	"net/http"
	"os"
	"regexp"
	"strings"
	"time"
)

const (
	androidChallengeTTL = 300 // 5 minutes
	maxAndroidDevices   = 10
)

var (
	androidSha256Re  = regexp.MustCompile(`^[0-9a-f]{64}$`)
	androidVersionRe = regexp.MustCompile(`^\d+\.\d+\.\d+(?:-[0-9A-Za-z.-]+)?$`)
)

type androidDeviceRow struct {
	ID                string `json:"id"`
	Label             string `json:"label"`
	CapabilityVersion int    `json:"capabilityVersion"`
	Attested          bool   `json:"attested"`
	Revoked           bool   `json:"revoked"`
	Created           int64  `json:"created"`
	Expires           int64  `json:"expires"`
}

func migrateAndroidSchema(db *sql.DB) error {
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS android_challenges(
 id TEXT PRIMARY KEY,
 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 challenge TEXT NOT NULL,
 created INTEGER NOT NULL,
 expires INTEGER NOT NULL,
 used INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS android_challenges_user ON android_challenges(user_id,expires DESC);
CREATE TABLE IF NOT EXISTS android_devices(
 id TEXT PRIMARY KEY,
 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 label TEXT NOT NULL,
 capability_version INTEGER NOT NULL DEFAULT 0,
 attested INTEGER NOT NULL DEFAULT 0,
 revoked INTEGER NOT NULL DEFAULT 0,
 created INTEGER NOT NULL,
 expires INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS android_devices_user ON android_devices(user_id,revoked,created DESC);`)
	return err
}

func androidViewOnceEnabled() bool {
	return os.Getenv("BLISS_ANDROID_VIEW_ONCE") == "1"
}

// androidChallenge handles POST /android/challenge.
// Issues a fresh single-use 32-byte server challenge for future hardware-backed
// Android Keystore attestation (A2).
func (s *server) androidChallenge(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	raw := make([]byte, 32)
	if _, err := rand.Read(raw); err != nil {
		fail(w, 500, "CHALLENGE_FAILED")
		return
	}
	id := "ac_" + token()[:20]
	challenge := hex.EncodeToString(raw)
	now := time.Now().Unix()
	expires := now + androidChallengeTTL
	_, _ = s.db.ExecContext(ctx, "DELETE FROM android_challenges WHERE expires<=?", now)
	if _, err := s.db.ExecContext(ctx, "INSERT INTO android_challenges(id,user_id,challenge,created,expires,used) VALUES(?,?,?,?,?,0)",
		id, u.ID, challenge, now, expires); err != nil {
		fail(w, 500, "CHALLENGE_FAILED")
		return
	}
	send(w, 201, map[string]any{
		"id":              id,
		"challenge":       challenge,
		"expires":         expires,
		"viewOnceGate":    androidViewOnceEnabled(),
		"attestationMode": "pending_verifier",
	})
}

// androidDevices handles GET /android/devices (list caller's enrolled devices).
func (s *server) androidDevices(w http.ResponseWriter, r *http.Request, u user) {
	rows, err := s.db.QueryContext(r.Context(),
		"SELECT id,label,capability_version,attested,revoked,created,expires FROM android_devices WHERE user_id=? ORDER BY created DESC LIMIT ?",
		u.ID, maxAndroidDevices)
	if err != nil {
		fail(w, 500, "ANDROID_DEVICES_FAILED")
		return
	}
	defer rows.Close()
	out := []androidDeviceRow{}
	for rows.Next() {
		var d androidDeviceRow
		var attested, revoked int
		if rows.Scan(&d.ID, &d.Label, &d.CapabilityVersion, &attested, &revoked, &d.Created, &d.Expires) == nil {
			d.Attested = attested != 0
			d.Revoked = revoked != 0
			out = append(out, d)
		}
	}
	if err := rows.Err(); err != nil {
		fail(w, 500, "ANDROID_DEVICES_FAILED")
		return
	}
	send(w, 200, map[string]any{
		"devices":      out,
		"viewOnceGate": androidViewOnceEnabled(),
	})
}

// androidDevice handles DELETE /android/devices/{id} (revoke caller's Android device).
func (s *server) androidDevice(w http.ResponseWriter, r *http.Request, u user) {
	id := r.PathValue("id")
	if !userStickerID.MatchString(id) {
		fail(w, 404, "ANDROID_DEVICE_NOT_FOUND")
		return
	}
	res, err := s.db.ExecContext(r.Context(), "UPDATE android_devices SET revoked=1,attested=0 WHERE id=? AND user_id=? AND revoked=0", id, u.ID)
	if err != nil {
		fail(w, 500, "ANDROID_DEVICE_FAILED")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 {
		fail(w, 404, "ANDROID_DEVICE_NOT_FOUND")
		return
	}
	send(w, 200, map[string]bool{"ok": true})
}

// androidRelease handles GET /android/release.
// Returns operator-configured signed APK metadata for in-app update checks.
// Fails closed to available:false when unconfigured or invalid.
func (s *server) androidRelease(w http.ResponseWriter, r *http.Request, u user) {
	version := strings.TrimSpace(os.Getenv("BLISS_ANDROID_RELEASE_VERSION"))
	url := strings.TrimSpace(os.Getenv("BLISS_ANDROID_RELEASE_URL"))
	sha := strings.ToLower(strings.TrimSpace(os.Getenv("BLISS_ANDROID_RELEASE_SHA256")))
	notes := strings.TrimSpace(os.Getenv("BLISS_ANDROID_RELEASE_NOTES"))
	if len(notes) > 1000 {
		notes = notes[:1000]
	}
	if !androidVersionRe.MatchString(version) || !strings.HasPrefix(url, "https://") || !androidSha256Re.MatchString(sha) {
		send(w, 200, map[string]any{"available": false})
		return
	}
	send(w, 200, map[string]any{
		"available": true,
		"version":   version,
		"url":       url,
		"sha256":    sha,
		"notes":     notes,
	})
}

// ensureErrUnused prevents unused import issues in future A2 expansion.
var _ = errors.Is
