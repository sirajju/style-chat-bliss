package main

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"net/http"
	"time"
)

// A recovery key is an extra "device" of the user that every message is also
// encrypted to. Its private key is kept here, sealed in the browser with a
// recovery code the server never sees. A new browser that is given the code
// can read everything sent since the key was made. It can't send: the signing
// key is thrown away when it is created, and the server refuses it as sender.

func migrateRecoverySchema(db *sql.DB) error {
	if err := addColumns(db, "user_devices", []struct{ name, def string }{{"backup", "INTEGER NOT NULL DEFAULT 0"}}); err != nil {
		return err
	}
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS key_backups(user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE, device_id TEXT NOT NULL, sealed TEXT NOT NULL, created INTEGER NOT NULL)`)
	return err
}

// sealedKey is the encrypted private key as the browser produced it.
type sealedKey struct {
	V    int    `json:"v"`
	Salt string `json:"salt"`
	Iter int    `json:"iter"`
	IV   string `json:"iv"`
	CT   string `json:"ct"`
}

func (k *sealedKey) valid() bool {
	return k.V == 1 && k.Iter >= 100000 && k.Iter <= 5000000 && b64Len(k.Salt, 16, 32) && b64Len(k.IV, 12, 12) && b64Len(k.CT, 64, 2048)
}

// revokeRecovery retires the caller's recovery device, if any, in tx.
func revokeRecovery(ctx context.Context, tx *sql.Tx, uid string) (bool, error) {
	res, err := tx.ExecContext(ctx, "UPDATE user_devices SET revoked=1 WHERE user_id=? AND backup=1 AND revoked=0", uid)
	if err != nil {
		return false, err
	}
	if _, err := tx.ExecContext(ctx, "DELETE FROM key_backups WHERE user_id=?", uid); err != nil {
		return false, err
	}
	n, _ := res.RowsAffected()
	return n > 0, nil
}

// recovery serves GET, PUT and DELETE /e2ee/recovery.
func (s *server) recovery(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	switch r.Method {
	case http.MethodGet:
		var id, sealed string
		var created int64
		err := s.db.QueryRowContext(ctx, "SELECT k.device_id,k.sealed,k.created FROM key_backups k JOIN user_devices d ON d.id=k.device_id AND d.revoked=0 WHERE k.user_id=?", u.ID).Scan(&id, &sealed, &created)
		if errors.Is(err, sql.ErrNoRows) {
			fail(w, 404, "NO_RECOVERY_KEY")
			return
		}
		if err != nil {
			fail(w, 500, "RECOVERY_FAILED")
			return
		}
		send(w, 200, map[string]any{"deviceId": id, "sealed": json.RawMessage(sealed), "created": created})
	case http.MethodPut:
		var x struct {
			Enc, Sig string
			Sealed   sealedKey
		}
		if !decode(w, r, &x) {
			return
		}
		if !p256Key(x.Enc) || !p256Key(x.Sig) || x.Enc == x.Sig || !x.Sealed.valid() {
			fail(w, 400, "INVALID_RECOVERY_KEY")
			return
		}
		if s.limited(w, r, "recovery:"+u.ID, 10, 3600) {
			return
		}
		tx, err := s.db.BeginTx(ctx, nil)
		if err != nil {
			fail(w, 500, "RECOVERY_FAILED")
			return
		}
		defer tx.Rollback()
		if _, err := revokeRecovery(ctx, tx, u.ID); err != nil {
			fail(w, 500, "RECOVERY_FAILED")
			return
		}
		var active int
		_ = tx.QueryRowContext(ctx, "SELECT COUNT(*) FROM user_devices WHERE user_id=? AND revoked=0", u.ID).Scan(&active)
		if active >= maxDevicesPerUser {
			fail(w, 409, "TOO_MANY_DEVICES")
			return
		}
		now := time.Now().Unix()
		id := token()[:24]
		sealed, _ := json.Marshal(x.Sealed)
		if _, err := tx.ExecContext(ctx, "INSERT INTO user_devices(id,user_id,enc,sig,label,created,last_seen,backup) VALUES(?,?,?,?,'Recovery key',?,?,1)", id, u.ID, x.Enc, x.Sig, now, now); err != nil {
			fail(w, 409, "INVALID_RECOVERY_KEY") // duplicate key
			return
		}
		if _, err := tx.ExecContext(ctx, "INSERT INTO key_backups(user_id,device_id,sealed,created) VALUES(?,?,?,?)", u.ID, id, string(sealed), now); err != nil {
			fail(w, 500, "RECOVERY_FAILED")
			return
		}
		notices, err := securityNotices(ctx, tx, u.ID)
		if err != nil || tx.Commit() != nil {
			fail(w, 500, "RECOVERY_FAILED")
			return
		}
		s.announce(ctx, u.ID, notices)
		send(w, 201, map[string]any{"deviceId": id, "created": now})
	case http.MethodDelete:
		tx, err := s.db.BeginTx(ctx, nil)
		if err != nil {
			fail(w, 500, "RECOVERY_FAILED")
			return
		}
		defer tx.Rollback()
		had, err := revokeRecovery(ctx, tx, u.ID)
		if err != nil {
			fail(w, 500, "RECOVERY_FAILED")
			return
		}
		var notices []chatMessage
		if had {
			if notices, err = securityNotices(ctx, tx, u.ID); err != nil {
				fail(w, 500, "RECOVERY_FAILED")
				return
			}
		}
		if tx.Commit() != nil {
			fail(w, 500, "RECOVERY_FAILED")
			return
		}
		s.announce(ctx, u.ID, notices)
		send(w, 200, map[string]bool{"ok": true})
	default:
		fail(w, 405, "METHOD_NOT_ALLOWED")
	}
}
