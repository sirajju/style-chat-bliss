package main

import (
	"crypto/rand"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"database/sql"
	"encoding/hex"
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
	KeyProofVerified  bool   `json:"keyProofVerified"`
	Attested          bool   `json:"attested"`
	EvidenceStatus string `json:"evidenceStatus,omitempty"`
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
CREATE INDEX IF NOT EXISTS android_devices_user ON android_devices(user_id,revoked,created DESC);
CREATE TABLE IF NOT EXISTS android_challenge_sessions(
 challenge_id TEXT PRIMARY KEY REFERENCES android_challenges(id) ON DELETE CASCADE,
 session_hash TEXT NOT NULL REFERENCES sessions(hash) ON DELETE CASCADE
);
CREATE TABLE IF NOT EXISTS android_device_keys(
 device_id TEXT PRIMARY KEY REFERENCES android_devices(id) ON DELETE CASCADE,
 public_key BLOB NOT NULL
);
CREATE TABLE IF NOT EXISTS android_session_proof_challenges(
 id TEXT PRIMARY KEY,
 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 device_id TEXT NOT NULL REFERENCES android_devices(id) ON DELETE CASCADE,
 session_hash TEXT NOT NULL REFERENCES sessions(hash) ON DELETE CASCADE,
 challenge TEXT NOT NULL,
 expires INTEGER NOT NULL,
 used INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS android_session_proof_user ON android_session_proof_challenges(user_id,expires);
CREATE INDEX IF NOT EXISTS android_session_proof_expiry ON android_session_proof_challenges(expires);
CREATE TABLE IF NOT EXISTS android_pairing_challenges(
 id TEXT PRIMARY KEY,
 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 device_id TEXT NOT NULL REFERENCES android_devices(id) ON DELETE CASCADE,
 e2ee_id TEXT NOT NULL REFERENCES user_devices(id) ON DELETE CASCADE,
 session_hash TEXT NOT NULL REFERENCES sessions(hash) ON DELETE CASCADE,
 origin TEXT NOT NULL,
 challenge TEXT NOT NULL,
 android_hash TEXT NOT NULL,
 e2ee_hash TEXT NOT NULL,
 expires INTEGER NOT NULL,
 used INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS android_pairing_user ON android_pairing_challenges(user_id,expires);
CREATE INDEX IF NOT EXISTS android_pairing_expiry ON android_pairing_challenges(expires);`)
	return err
}

func androidViewOnceEnabled() bool {
	// No verified hardware attestation/authorization path exists yet.
	return false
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
	cookie, err := r.Cookie("bliss_session")
	if err != nil { fail(w, 401, "UNAUTHORIZED"); return }
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil { fail(w, 500, "CHALLENGE_FAILED"); return }
	defer tx.Rollback()
	if _, err := tx.ExecContext(ctx, "DELETE FROM android_challenges WHERE expires<=?", now); err != nil {
		fail(w, 500, "CHALLENGE_FAILED"); return
	}
	var count int
	if err := tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM android_challenges WHERE user_id=?", u.ID).Scan(&count); err != nil {
		fail(w, 500, "CHALLENGE_FAILED"); return
	}
	if count >= 12 { fail(w, 429, "ANDROID_CHALLENGE_LIMIT"); return }
	if _, err := tx.ExecContext(ctx, "INSERT INTO android_challenges(id,user_id,challenge,created,expires,used) VALUES(?,?,?,?,?,0)",
		id, u.ID, challenge, now, expires); err != nil {
		fail(w, 500, "CHALLENGE_FAILED")
		return
	}
	if _, err := tx.ExecContext(ctx, "INSERT INTO android_challenge_sessions(challenge_id,session_hash) VALUES(?,?)", id, digest(cookie.Value)); err != nil { fail(w, 500, "CHALLENGE_FAILED"); return }
	if err := tx.Commit(); err != nil { fail(w, 500, "CHALLENGE_FAILED"); return }
	send(w, 201, map[string]any{
		"id":              id,
		"challenge":       challenge,
		"expires":         expires,
		"viewOnceGate":    androidViewOnceEnabled(),
		"attestationMode": "key_proof_only",
		"certificateEvidenceAvailable": androidEvidencePreflightAvailable(),
		"certificateEvidenceDiagnostic": androidEvidencePreflightAvailable() && s.androidEvidenceVerifier!=nil,
	})
}

// androidDevices handles GET /android/devices (list caller's enrolled devices).
func (s *server) androidDevices(w http.ResponseWriter, r *http.Request, u user) {
	rows, err := s.db.QueryContext(r.Context(),
		"SELECT d.id,d.label,d.capability_version,d.attested,d.revoked,d.created,d.expires,EXISTS(SELECT 1 FROM android_device_keys k WHERE k.device_id=d.id) FROM android_devices d WHERE d.user_id=? ORDER BY CASE WHEN d.revoked=0 AND d.expires>unixepoch() THEN 0 ELSE 1 END,d.created DESC LIMIT ?",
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
		if err := rows.Scan(&d.ID, &d.Label, &d.CapabilityVersion, &attested, &revoked, &d.Created, &d.Expires, &d.KeyProofVerified); err != nil {
			fail(w, 500, "ANDROID_DEVICES_FAILED"); return
		}
		// Legacy rows cannot assert hardware trust before a verifier exists.
		d.Attested = false
		d.Revoked = revoked != 0
		out = append(out, d)
	}
	if err := rows.Err(); err != nil {
		fail(w, 500, "ANDROID_DEVICES_FAILED")
		return
	}
	send(w, 200, map[string]any{
		"devices":      out,
		"sessionProofAvailable": androidSessionProofAvailable(),
		"pairingProofAvailable": androidPairingOrigin()!="",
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



var androidChallengeID = regexp.MustCompile(`^ac_[0-9a-f]{20}$`)

// androidEnroll verifies possession of a P-256 key for a fresh, session-bound
// enrollment challenge. This is NOT hardware attestation: software keys
// can pass. Never use this record to authorize Android-only media.
func (s *server) androidEnroll(w http.ResponseWriter, r *http.Request, u user) {
	var in struct {
		ChallengeID string `json:"challengeId"`
		PublicKey string `json:"publicKey"`
		Signature string `json:"signature"`
		CertificateChain []string `json:"certificateChain,omitempty"`
	}
	if !decode(w,r,&in) { return }
	if in.CertificateChain != nil && !androidEvidencePreflightAvailable() { fail(w,400,"ANDROID_EVIDENCE_UNAVAILABLE"); return }
	if !androidChallengeID.MatchString(in.ChallengeID) || len(in.PublicKey)>512 || len(in.Signature)>256 {
		fail(w,400,"INVALID_ANDROID_PROOF"); return
	}
	der, err := base64.StdEncoding.DecodeString(in.PublicKey)
	if err != nil { fail(w,400,"INVALID_ANDROID_PROOF"); return }
	sig, err := base64.StdEncoding.DecodeString(in.Signature)
	if err != nil { fail(w,400,"INVALID_ANDROID_PROOF"); return }
	parsed, err := x509.ParsePKIXPublicKey(der)
	if err != nil { fail(w,400,"INVALID_ANDROID_PROOF"); return }
	key, ok := parsed.(*ecdsa.PublicKey)
	if !ok || key.Curve != elliptic.P256() { fail(w,400,"INVALID_ANDROID_PROOF"); return }
	cookie, err := r.Cookie("bliss_session")
	if err != nil { fail(w,401,"UNAUTHORIZED"); return }
	ctx := r.Context()
	// Read and verify before taking the SQLite write transaction. Recheck
	// the same session, challenge and expiry after any external diagnostic.
	const challengeSQL = `SELECT c.challenge FROM android_challenges c JOIN android_challenge_sessions b ON b.challenge_id=c.id JOIN sessions s ON s.hash=b.session_hash
WHERE c.id=? AND c.user_id=? AND b.session_hash=? AND s.user_id=? AND s.expires>? AND c.used=0 AND c.expires>?`
	now := time.Now().Unix()
	sessionHash := digest(cookie.Value)
	var challenge string
	err = s.db.QueryRowContext(ctx,challengeSQL,in.ChallengeID,u.ID,sessionHash,u.ID,now,now).Scan(&challenge)
	if err == sql.ErrNoRows { fail(w,409,"ANDROID_CHALLENGE_EXPIRED"); return }
	if err != nil { fail(w,500,"ANDROID_ENROLL_FAILED"); return }
	proof := sha256.Sum256([]byte("bliss.android.enroll.v1:" + in.ChallengeID + ":" + challenge))
	if !ecdsa.VerifyASN1(key,proof[:],sig) { fail(w,400,"INVALID_ANDROID_PROOF"); return }
	evidenceStatus:=""
	if in.CertificateChain != nil {
		if err:=validateAndroidEnrollmentEvidence(in.CertificateChain,der,challenge);err!=nil {fail(w,400,"INVALID_ANDROID_EVIDENCE");return}
		evidenceStatus="received_unverified"
		if s.androidEvidenceVerifier!=nil {
			if err:=s.androidEvidenceVerifier.verify(ctx,in.CertificateChain,der,challenge);err!=nil {
				fail(w,422,"ANDROID_ATTESTATION_PREFLIGHT_FAILED");return
			}
			evidenceStatus="policy_preflight_passed_unverified"
		}
	}
	tx,err:=s.db.BeginTx(ctx,nil)
	if err!=nil {fail(w,500,"ANDROID_ENROLL_FAILED");return}
	defer tx.Rollback()
	now=time.Now().Unix()
	var currentChallenge string
	err=tx.QueryRowContext(ctx,challengeSQL,in.ChallengeID,u.ID,sessionHash,u.ID,now,now).Scan(&currentChallenge)
	if err==sql.ErrNoRows {fail(w,409,"ANDROID_CHALLENGE_EXPIRED");return}
	if err!=nil {fail(w,500,"ANDROID_ENROLL_FAILED");return}
	if currentChallenge!=challenge {fail(w,409,"ANDROID_CHALLENGE_EXPIRED");return}
	var count int
	if err := tx.QueryRowContext(ctx,"SELECT COUNT(*) FROM android_devices WHERE user_id=? AND revoked=0 AND expires>?",u.ID,now).Scan(&count); err != nil {
		fail(w,500,"ANDROID_ENROLL_FAILED"); return
	}
	if count >= maxAndroidDevices { fail(w,409,"ANDROID_DEVICE_LIMIT"); return }
	id := "ad_" + strings.TrimPrefix(in.ChallengeID,"ac_")
	expires := now + int64(30*24*60*60)
	res, err := tx.ExecContext(ctx,"UPDATE android_challenges SET used=1 WHERE id=? AND used=0 AND expires>?",in.ChallengeID,now)
	if err != nil { fail(w,500,"ANDROID_ENROLL_FAILED"); return }
	if n,err := res.RowsAffected(); err != nil || n!=1 { fail(w,409,"ANDROID_CHALLENGE_EXPIRED"); return }
	if _,err := tx.ExecContext(ctx,"INSERT INTO android_devices(id,user_id,label,capability_version,attested,revoked,created,expires) VALUES(?,?,?,1,0,0,?,?)",id,u.ID,"Android enrollment (unverified)",now,expires); err != nil { fail(w,500,"ANDROID_ENROLL_FAILED"); return }
	if _,err := tx.ExecContext(ctx,"INSERT INTO android_device_keys(device_id,public_key) VALUES(?,?)",id,der); err != nil { fail(w,500,"ANDROID_ENROLL_FAILED"); return }
	if err := tx.Commit(); err != nil { fail(w,500,"ANDROID_ENROLL_FAILED"); return }
	result:=androidDeviceRow{ID:id,Label:"Android enrollment (unverified)",CapabilityVersion:1,KeyProofVerified:true,Created:now,Expires:expires}
	result.EvidenceStatus=evidenceStatus
	send(w,201,result)
}
