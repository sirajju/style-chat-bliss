package main

// End-to-end encrypted message text. Clients encrypt and sign; the server
// only stores and relays an opaque envelope. What it enforces:
//   - devices are registered per user with two P-256 public keys;
//   - an envelope names an active device of its sender and wraps keys only for
//     active devices of current participants;
//   - once a chat has carried an encrypted message, plain text is refused, so
//     the server cannot be asked to downgrade a conversation;
//   - linking or removing a device posts a "security code changed" notice.
// It cannot check signatures or ciphertext meaningfully; clients do.

import (
	"bytes"
	"context"
	"database/sql"
	"encoding/base64"
	"encoding/json"
	"errors"
	"net/http"
	"strings"
	"time"
)

const maxDevicesPerUser = 10

func migrateE2EESchema(db *sql.DB) error {
	if err := addColumns(db, "messages", []struct{ name, def string }{{"e2ee", "TEXT"}}); err != nil {
		return err
	}
	if err := addColumns(db, "reports", []struct{ name, def string }{{"reported_text", "TEXT"}}); err != nil {
		return err
	}
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS user_devices(
 id TEXT PRIMARY KEY,
 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 enc TEXT NOT NULL,
 sig TEXT NOT NULL,
 label TEXT NOT NULL DEFAULT '',
 created INTEGER NOT NULL,
 last_seen INTEGER NOT NULL,
 revoked INTEGER NOT NULL DEFAULT 0,
 UNIQUE(user_id,sig)
);
CREATE INDEX IF NOT EXISTS user_devices_user ON user_devices(user_id,revoked);
CREATE TABLE IF NOT EXISTS chat_e2ee(chat_id TEXT PRIMARY KEY REFERENCES chats(id), since INTEGER NOT NULL);
CREATE TRIGGER IF NOT EXISTS refresh_edited_reports_e2ee AFTER UPDATE OF e2ee ON messages
 WHEN NEW.e2ee IS NOT OLD.e2ee
 BEGIN UPDATE reports SET id=lower(hex(randomblob(8))) WHERE message_id=NEW.id; END;`)
	return err
}

// p256Key checks an uncompressed P-256 public key in base64url (65 bytes, 0x04 prefix).
func p256Key(s string) bool {
	b, err := base64.RawURLEncoding.DecodeString(s)
	return err == nil && len(b) == 65 && b[0] == 4
}

func b64Len(s string, min, max int) bool {
	b, err := base64.RawURLEncoding.DecodeString(s)
	return err == nil && len(b) >= min && len(b) <= max
}

type envelope struct {
	V   int    `json:"v"`
	S   string `json:"s"`
	Epk string `json:"epk"`
	IV  string `json:"iv"`
	CT  string `json:"ct"`
	K   []struct {
		D  string `json:"d"`
		IV string `json:"iv"`
		W  string `json:"w"`
	} `json:"k"`
	Sig string `json:"sig"`
}

var errEnvelope = errors.New("invalid envelope")

// checkEnvelope validates shape and addressing and returns the compact JSON to store.
func checkEnvelope(ctx context.Context, q rowQuerier, chat, uid string, raw json.RawMessage) (string, error) {
	var e envelope
	d := json.NewDecoder(bytes.NewReader(raw))
	d.DisallowUnknownFields()
	if d.Decode(&e) != nil || e.V != 1 || !p256Key(e.Epk) || !b64Len(e.IV, 12, 12) || !b64Len(e.CT, 17, 24000) || !b64Len(e.Sig, 64, 80) || len(e.K) == 0 || len(e.K) > 512 {
		return "", errEnvelope
	}
	var ok int
	if q.QueryRowContext(ctx, "SELECT 1 FROM user_devices WHERE id=? AND user_id=? AND revoked=0 AND backup=0", e.S, uid).Scan(&ok) != nil {
		return "", errEnvelope
	}
	seen := map[string]bool{}
	for _, k := range e.K {
		if seen[k.D] || !b64Len(k.IV, 12, 12) || !b64Len(k.W, 48, 48) {
			return "", errEnvelope
		}
		seen[k.D] = true
		if q.QueryRowContext(ctx, "SELECT 1 FROM user_devices dv JOIN participants p ON p.user_id=dv.user_id WHERE dv.id=? AND dv.revoked=0 AND p.chat_id=?", k.D, chat).Scan(&ok) != nil {
			return "", errEnvelope
		}
	}
	if !seen[e.S] {
		return "", errEnvelope // the sender's own device must be able to read it back
	}
	// A private note must wrap the key for every current device of the
	// sole owner, including recovery. A stale list cannot silently omit a
	// linked device (the client refreshes and asks to review device changes).
	if strings.HasPrefix(chat, "self-") {
		var active int
		if q.QueryRowContext(ctx, `SELECT COUNT(*) FROM self_chats sc JOIN user_devices dv ON dv.user_id=sc.owner
 WHERE sc.chat_id=? AND sc.owner=? AND dv.revoked=0`, chat, uid).Scan(&active) != nil || active != len(seen) {
			return "", errEnvelope
		}
	}
	var buf bytes.Buffer
	if json.Compact(&buf, raw) != nil {
		return "", errEnvelope
	}
	return buf.String(), nil
}

// coversDevices reports whether a checked envelope can be read on every current
// device of everyone in the chat. A client that sends with a device list it kept
// from before asks for this, so a phone linked since is never silently left out.
func coversDevices(ctx context.Context, q rowQuerier, chat, env string) bool {
	var e envelope
	var active int
	return json.Unmarshal([]byte(env), &e) == nil &&
		q.QueryRowContext(ctx, `SELECT COUNT(*) FROM participants p JOIN user_devices dv ON dv.user_id=p.user_id WHERE p.chat_id=? AND dv.revoked=0`, chat).Scan(&active) == nil &&
		active == len(e.K) // checkEnvelope: all different, and each one of these
}

func chatEncrypted(ctx context.Context, q rowQuerier, chat string) bool {
	var one int
	return q.QueryRowContext(ctx, "SELECT 1 FROM chat_e2ee WHERE chat_id=?", chat).Scan(&one) == nil
}

// POST /devices {enc, sig, label}: register this browser's public keys.
func (s *server) registerDevice(w http.ResponseWriter, r *http.Request, u user) {
	var x struct{ Enc, Sig, Label string }
	if !decode(w, r, &x) {
		return
	}
	if !p256Key(x.Enc) || !p256Key(x.Sig) || x.Enc == x.Sig {
		fail(w, 400, "INVALID_DEVICE_KEY")
		return
	}
	x.Label = strings.TrimSpace(x.Label)
	if len(x.Label) > 80 {
		x.Label = x.Label[:80]
	}
	if s.limited(w, r, "device:"+u.ID, 20, 3600) {
		return
	}
	ctx := r.Context()
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		fail(w, 500, "DEVICE_FAILED")
		return
	}
	defer tx.Rollback()
	now := time.Now().Unix()
	var id, enc string
	var revoked int
	switch err := tx.QueryRowContext(ctx, "SELECT id,enc,revoked FROM user_devices WHERE user_id=? AND sig=?", u.ID, x.Sig).Scan(&id, &enc, &revoked); {
	case err == nil:
		if revoked != 0 || enc != x.Enc {
			fail(w, 409, "DEVICE_REVOKED")
			return
		}
		_, _ = tx.ExecContext(ctx, "UPDATE user_devices SET last_seen=? WHERE id=?", now, id)
		if tx.Commit() != nil {
			fail(w, 500, "DEVICE_FAILED")
			return
		}
		send(w, 200, map[string]any{"id": id, "created": false})
		return
	case !errors.Is(err, sql.ErrNoRows):
		fail(w, 500, "DEVICE_FAILED")
		return
	}
	var active, ever int
	_ = tx.QueryRowContext(ctx, "SELECT COUNT(*) FILTER (WHERE revoked=0),COUNT(*) FROM user_devices WHERE user_id=?", u.ID).Scan(&active, &ever)
	if active >= maxDevicesPerUser {
		fail(w, 409, "TOO_MANY_DEVICES")
		return
	}
	id = token()[:24]
	if _, err := tx.ExecContext(ctx, "INSERT INTO user_devices(id,user_id,enc,sig,label,created,last_seen) VALUES(?,?,?,?,?,?,?)", id, u.ID, x.Enc, x.Sig, x.Label, now, now); err != nil {
		fail(w, 500, "DEVICE_FAILED")
		return
	}
	var notices []chatMessage
	if ever > 0 {
		if notices, err = securityNotices(ctx, tx, u.ID); err != nil {
			fail(w, 500, "DEVICE_FAILED")
			return
		}
	}
	if tx.Commit() != nil {
		fail(w, 500, "DEVICE_FAILED")
		return
	}
	s.announce(ctx, u.ID, notices)
	send(w, 201, map[string]any{"id": id, "created": true})
}

type chatMessage struct {
	chat string
	id   int64
}

// securityNotices posts "X's security code changed" in every chat the user is in.
func securityNotices(ctx context.Context, tx *sql.Tx, uid string) ([]chatMessage, error) {
	var name string
	_ = tx.QueryRowContext(ctx, "SELECT name FROM users WHERE id=?", uid).Scan(&name)
	rows, err := tx.QueryContext(ctx, "SELECT DISTINCT chat_id FROM participants WHERE user_id=?", uid)
	if err != nil {
		return nil, err
	}
	var chats []string
	for rows.Next() {
		var c string
		if rows.Scan(&c) == nil {
			chats = append(chats, c)
		}
	}
	rows.Close()
	now := time.Now().Unix()
	var out []chatMessage
	for _, c := range chats {
		res, err := tx.ExecContext(ctx, "INSERT INTO messages(chat_id,sender_id,body,created,system) VALUES(?,?,?,?,?)", c, uid, name+"'s security code changed. Tap to verify.", now, "security:"+uid)
		if err != nil {
			return nil, err
		}
		mid, _ := res.LastInsertId()
		out = append(out, chatMessage{c, mid})
	}
	return out, nil
}

func (s *server) announce(ctx context.Context, uid string, notices []chatMessage) {
	for _, n := range notices {
		s.publishMessage(ctx, n.chat, n.id, "new")
	}
	if len(notices) > 0 {
		s.notifyDevicePeers(ctx, uid)
	}
}

// notifyDevicePeers wakes everyone who shares a chat with uid so they refetch keys.
func (s *server) notifyDevicePeers(ctx context.Context, uid string) {
	rows, err := s.db.QueryContext(ctx, "SELECT DISTINCT p2.user_id FROM participants p1 JOIN participants p2 ON p2.chat_id=p1.chat_id WHERE p1.user_id=?", uid)
	if err != nil {
		return
	}
	defer rows.Close()
	var ids []string
	for rows.Next() {
		var id string
		if rows.Scan(&id) == nil {
			ids = append(ids, id)
		}
	}
	s.events.notify(ids...)
}

// GET /devices: the caller's linked devices.
func (s *server) devices(w http.ResponseWriter, r *http.Request, u user) {
	rows, err := s.db.QueryContext(r.Context(), "SELECT id,label,created,last_seen,backup FROM user_devices WHERE user_id=? AND revoked=0 ORDER BY created", u.ID)
	if err != nil {
		fail(w, 500, "DEVICE_FAILED")
		return
	}
	defer rows.Close()
	out := []map[string]any{}
	for rows.Next() {
		var id, label string
		var created, seen int64
		var backup bool
		if rows.Scan(&id, &label, &created, &seen, &backup) != nil {
			fail(w, 500, "DEVICE_FAILED")
			return
		}
		out = append(out, map[string]any{"id": id, "label": label, "created": created, "lastSeen": seen, "recovery": backup})
	}
	send(w, 200, out)
}

// DELETE /devices/{device}: unlink one of the caller's devices.
func (s *server) revokeDevice(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		fail(w, 500, "DEVICE_FAILED")
		return
	}
	defer tx.Rollback()
	res, err := tx.ExecContext(ctx, "UPDATE user_devices SET revoked=1 WHERE id=? AND user_id=? AND revoked=0", r.PathValue("device"), u.ID)
	if err != nil {
		fail(w, 500, "DEVICE_FAILED")
		return
	}
	if n, _ := res.RowsAffected(); n == 0 {
		fail(w, 404, "DEVICE_NOT_FOUND")
		return
	}
	if _, err := tx.ExecContext(ctx, "DELETE FROM key_backups WHERE user_id=? AND device_id=?", u.ID, r.PathValue("device")); err != nil {
		fail(w, 500, "DEVICE_FAILED")
		return
	}
	notices, err := securityNotices(ctx, tx, u.ID)
	if err != nil || tx.Commit() != nil {
		fail(w, 500, "DEVICE_FAILED")
		return
	}
	s.announce(ctx, u.ID, notices)
	send(w, 200, map[string]bool{"ok": true})
}

// GET /chats/{chat}/devices: keys of everyone in the chat (revoked ones too, so
// old messages still verify), plus who is in it.
func (s *server) chatDevices(w http.ResponseWriter, r *http.Request, u user) {
	chat := r.PathValue("chat")
	if !s.member(r.Context(), chat, u.ID) {
		fail(w, 404, "CHAT_NOT_FOUND")
		return
	}
	rows, err := s.db.QueryContext(r.Context(), `SELECT p.user_id,COALESCE(us.name,''),COALESCE(dv.id,''),COALESCE(dv.enc,''),COALESCE(dv.sig,''),COALESCE(dv.revoked,0),COALESCE(dv.backup,0)
 FROM participants p JOIN users us ON us.id=p.user_id LEFT JOIN user_devices dv ON dv.user_id=p.user_id WHERE p.chat_id=? ORDER BY p.user_id,dv.created`, chat)
	if err != nil {
		fail(w, 500, "DEVICE_FAILED")
		return
	}
	defer rows.Close()
	members := []map[string]any{}
	devices := []map[string]any{}
	seen := map[string]bool{}
	for rows.Next() {
		var uid, name, id, enc, sig string
		var revoked, backup int
		if rows.Scan(&uid, &name, &id, &enc, &sig, &revoked, &backup) != nil {
			fail(w, 500, "DEVICE_FAILED")
			return
		}
		if !seen[uid] {
			seen[uid] = true
			members = append(members, map[string]any{"userId": uid, "name": name, "me": uid == u.ID})
		}
		if id != "" {
			devices = append(devices, map[string]any{"id": id, "userId": uid, "enc": enc, "sig": sig, "revoked": revoked != 0, "recovery": backup != 0})
		}
	}
	send(w, 200, map[string]any{"encrypted": chatEncrypted(r.Context(), s.db, chat), "self": strings.HasPrefix(chat, "self-"), "members": members, "devices": devices, "checksDevices": true})
}
