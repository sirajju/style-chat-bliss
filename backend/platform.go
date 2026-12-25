package main

import (
	"crypto/sha256"
	_ "embed"
	"encoding/hex"
	"io"
	"strconv"
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

// Platform ownership, account approval, bans, maintenance mode and the
// "Bliss" system chat.
//
//   - The owner is the first account on the platform. Everyone who registers
//     afterwards is "pending" until the owner approves them.
//   - A pending or banned account cannot hold a session: every authenticated
//     route answers 403 ACCOUNT_PENDING / ACCOUNT_BANNED.
//   - In maintenance mode every authenticated route answers 503 MAINTENANCE
//     for everyone but the owner.
//   - The "Bliss" chat is a read-only conversation with a system account. The
//     owner's copy carries approval requests; other people get notices.
//
// users is left untouched (many callers insert into it positionally); the
// status lives in its own table, and no row means "active".

const blissSystemID = "bliss"

type accountError struct{ code, reason string }

func (e *accountError) Error() string { return e.code }

type maintenanceState struct {
	Message string `json:"message"`
	Until   int64  `json:"until"`
}

// platformCache holds the owner and maintenance state so the per-request
// checks don't read the database.
type platformCache struct {
	mu          sync.Mutex
	loaded      bool
	owner       string
	maintenance *maintenanceState
}

func migratePlatformSchema(db *sql.DB) error {
	_, err := db.Exec(`
CREATE TABLE IF NOT EXISTS platform(key TEXT PRIMARY KEY, value TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS account_status(user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
 status TEXT NOT NULL CHECK(status IN('pending','banned','system')), reason TEXT NOT NULL DEFAULT '', changed INTEGER NOT NULL);`)
	return err
}

func (s *server) platformValue(ctx context.Context, key string) string {
	var v string
	_ = s.db.QueryRowContext(ctx, "SELECT value FROM platform WHERE key=?", key).Scan(&v)
	return v
}

func (s *server) setPlatformValue(ctx context.Context, key, value string) error {
	var err error
	if value == "" {
		_, err = s.db.ExecContext(ctx, "DELETE FROM platform WHERE key=?", key)
	} else {
		_, err = s.db.ExecContext(ctx, "INSERT INTO platform VALUES(?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value", key, value)
	}
	s.platform.mu.Lock()
	s.platform.loaded = false
	s.platform.mu.Unlock()
	return err
}

// platformState returns the owner's id and the maintenance state (nil when off).
// With no owner recorded yet, the earliest account becomes the owner.
func (s *server) platformState(ctx context.Context) (string, *maintenanceState) {
	p := &s.platform
	p.mu.Lock()
	defer p.mu.Unlock()
	if !p.loaded {
		p.owner = s.platformValue(ctx, "owner")
		if p.owner == "" {
			var id string
			if s.db.QueryRowContext(ctx, "SELECT id FROM users WHERE id NOT IN (SELECT user_id FROM account_status) ORDER BY rowid LIMIT 1").Scan(&id) == nil {
				if _, err := s.db.ExecContext(ctx, "INSERT OR IGNORE INTO platform VALUES('owner',?)", id); err == nil {
					p.owner = id
				}
			}
		}
		p.maintenance = nil
		if raw := s.platformValue(ctx, "maintenance"); raw != "" {
			var m maintenanceState
			if json.Unmarshal([]byte(raw), &m) == nil {
				p.maintenance = &m
			}
		}
		p.loaded = p.owner != ""
	}
	m := p.maintenance
	if m != nil && m.Until > 0 && m.Until <= time.Now().Unix() {
		m = nil // the announced end has passed
	}
	return p.owner, m
}

func (s *server) accountStatus(ctx context.Context, id string) (string, string) {
	var status, reason string
	_ = s.db.QueryRowContext(ctx, "SELECT status,reason FROM account_status WHERE user_id=?", id).Scan(&status, &reason)
	return status, reason
}

// accountGate turns a pending or banned status into the error every caller of current() rejects.
func accountGate(status, reason string) error {
	switch status {
	case "pending":
		return &accountError{"ACCOUNT_PENDING", ""}
	case "banned":
		return &accountError{"ACCOUNT_BANNED", reason}
	case "system":
		return sql.ErrNoRows
	}
	return nil
}

func failAccount(w http.ResponseWriter, e *accountError) {
	send(w, 403, map[string]string{"code": e.code, "message": e.code, "reason": e.reason})
}

func failMaintenance(w http.ResponseWriter, m *maintenanceState) {
	send(w, 503, map[string]any{"code": "MAINTENANCE", "message": m.Message, "until": m.Until})
}

// platformGate runs after the session is known: maintenance stops everyone but
// the owner, and nobody writes into the read-only Bliss chat.
func (s *server) platformGate(w http.ResponseWriter, r *http.Request, u user) bool {
	owner, m := s.platformState(r.Context())
	if m != nil && u.ID != owner {
		failMaintenance(w, m)
		return false
	}
	if r.Method != http.MethodGet && r.Method != http.MethodHead {
		if rest, ok := strings.CutPrefix(r.URL.Path, "/chats/bliss-"); ok && !blissChatWrite(r.Method, rest) {
			fail(w, 403, "READ_ONLY_CHAT")
			return false
		}
	}
	return true
}

// blissChatWrite lists the only changes a person can make in their Bliss chat; everything else is refused.
// rest is the path after "/chats/bliss-".
func blissChatWrite(method, rest string) bool {
	i := strings.IndexByte(rest, '/')
	if i < 0 {
		return false
	}
	tail := rest[i:]
	switch {
	case method == http.MethodPut && (tail == "/receipt" || tail == "/prefs"):
		return true
	case method == http.MethodPost && (tail == "/search" || tail == "/delete-messages"):
		return true
	case method == http.MethodPut && strings.HasPrefix(tail, "/messages/") && strings.HasSuffix(tail, "/flags") && strings.Count(tail, "/") == 3:
		return true
	}
	return false
}

// registrationsFull pauses sign-ups while many requests already wait for the owner, so a flood cannot bury them.
func (s *server) registrationsFull(ctx context.Context) bool {
	var waiting int
	return s.db.QueryRowContext(ctx, "SELECT count(*) FROM account_status WHERE status='pending'").Scan(&waiting) == nil && waiting >= maxWaitingAccounts
}

const maxWaitingAccounts = 25

//go:embed bliss-avatar.jpg
var blissAvatar []byte

// blissAvatarVersion changes only when the picture does, so clients cache it like any profile photo.
var blissAvatarVersion = func() string { sum := sha256.Sum256(blissAvatar); return hex.EncodeToString(sum[:16]) }()

// ensureBlissPhoto gives the system account the Bliss logo as its profile photo (web and app show it like any other).
func (s *server) ensureBlissPhoto(ctx context.Context) error {
	_, err := s.db.ExecContext(ctx, `INSERT INTO profile_photos(user_id,version,data) SELECT id,?,? FROM users WHERE id=?
ON CONFLICT(user_id) DO UPDATE SET version=excluded.version,data=excluded.data WHERE profile_photos.version<>excluded.version`,
		blissAvatarVersion, blissAvatar, blissSystemID)
	return err
}

// systemChat returns the Bliss chat for a person, creating the system account and the chat on first use.
func (s *server) systemChat(ctx context.Context, uid string) (string, error) {
	if uid == blissSystemID {
		return "", errors.New("system account")
	}
	for _, q := range []string{
		"INSERT OR IGNORE INTO users(id,name,email,password) VALUES(?,'Bliss','bliss@system.invalid',X'00')",
		"INSERT OR IGNORE INTO account_status VALUES(?,'system','',unixepoch())",
		"INSERT OR IGNORE INTO verified VALUES(?)",
	} {
		if _, err := s.db.ExecContext(ctx, q, blissSystemID); err != nil {
			return "", err
		}
	}
	if err := s.ensureBlissPhoto(ctx); err != nil {
		return "", err
	}
	a, b := blissSystemID, uid
	if a > b {
		a, b = b, a
	}
	var id string
	err := s.db.QueryRowContext(ctx, "SELECT id FROM chats WHERE a=? AND b=?", a, b).Scan(&id)
	if errors.Is(err, sql.ErrNoRows) {
		id = "bliss-" + token()[:24]
		_, err = s.db.ExecContext(ctx, "INSERT INTO chats(id,a,b) VALUES(?,?,?)", id, a, b)
	}
	return id, err
}

// systemNote posts a message from Bliss into a person's Bliss chat.
// kind is stored in messages.system so clients can attach actions to it.
func (s *server) systemNote(ctx context.Context, uid, body, kind string) error {
	chat, err := s.systemChat(ctx, uid)
	if err != nil {
		return err
	}
	if _, err = s.db.ExecContext(ctx, "INSERT INTO messages(chat_id,sender_id,body,created,system) VALUES(?,?,?,?,?)", chat, blissSystemID, body, time.Now().Unix(), kind); err != nil {
		return err
	}
	s.events.notify(uid)
	return nil
}

func (s *server) mailLater(to, subject, text string) {
	c := mailSettings()
	if c.Host == "" || c.Host == "invalid" || to == "" {
		return
	}
	go func() { _ = c.message(to, subject, text) }()
}

// admitRegistration decides what a brand-new account is: the first one owns the
// platform; later ones wait for the owner. It reports whether the account is pending.
// recoveryTip is the note that asks a new member to save both ways back into their account.
const recoveryTip = "Keep a way back in\nSave a recovery code (Settings › Account) so you can reset your password without email, and a recovery key (Settings › Privacy) so a new phone or browser can read your older messages. Keep both somewhere safe, like a password manager: Bliss can't recover them for you."

func (s *server) admitRegistration(ctx context.Context, id, name, email string) (bool, error) {
	owner, _ := s.platformState(ctx)
	if owner == "" || owner == id {
		_ = s.systemNote(ctx, id, recoveryTip, "recovery-tip")
		return false, nil
	}
	if _, err := s.db.ExecContext(ctx, "INSERT INTO account_status VALUES(?,'pending','',?)", id, time.Now().Unix()); err != nil {
		return false, err
	}
	_ = s.systemNote(ctx, owner, "New account request\n"+name+" · "+email, "approval:"+id)
	var ownerEmail string
	_ = s.db.QueryRowContext(ctx, "SELECT email FROM users WHERE id=?", owner).Scan(&ownerEmail)
	s.mailLater(ownerEmail, "Bliss: new account request", name+" ("+email+") asked to join your Bliss server.\r\nApprove or decline in the Bliss chat inside the app, or on the admin page.")
	return true, nil
}

var errNotPending = errors.New("not pending")

// decideRequest approves or declines a pending account. A declined account is removed, so the email can ask again.
func (s *server) decideRequest(ctx context.Context, target string, approve bool) error {
	var name, email string
	if s.db.QueryRowContext(ctx, "SELECT u.name,u.email FROM users u JOIN account_status a ON a.user_id=u.id WHERE u.id=? AND a.status='pending'", target).Scan(&name, &email) != nil {
		return errNotPending
	}
	verdict := "Declined"
	if approve {
		verdict = "Approved"
		if _, err := s.db.ExecContext(ctx, "DELETE FROM account_status WHERE user_id=? AND status='pending'", target); err != nil {
			return err
		}
		_ = s.systemNote(ctx, target, "Welcome to Bliss\nYour account was approved. Messages and calls here are end-to-end encrypted.", "notice")
		_ = s.systemNote(ctx, target, recoveryTip, "recovery-tip")
		s.mailLater(email, "Bliss: your account is approved", "Hi "+name+",\r\nYour Bliss account was approved. You can sign in now.")
	} else {
		if _, err := s.db.ExecContext(ctx, "DELETE FROM sessions WHERE user_id=?", target); err != nil {
			return err
		}
		if _, err := s.db.ExecContext(ctx, "DELETE FROM users WHERE id=?", target); err != nil {
			// Something already refers to the account: keep it, but locked.
			if _, err = s.db.ExecContext(ctx, "UPDATE account_status SET status='banned',reason='Registration declined',changed=? WHERE user_id=?", time.Now().Unix(), target); err != nil {
				return err
			}
		}
		s.mailLater(email, "Bliss: your account request", "Hi "+name+",\r\nYour request to join this Bliss server was declined.")
	}
	_, _ = s.db.ExecContext(ctx, "UPDATE messages SET body=body||char(10)||?,system=? WHERE system=?", verdict, "approval-done:"+target, "approval:"+target)
	if owner, _ := s.platformState(ctx); owner != "" {
		s.events.notify(owner)
	}
	return nil
}

var errProtectedAccount = errors.New("protected account")

// setBan bans (with a reason shown to the person) or restores an account. The owner and Bliss can't be banned.
func (s *server) setBan(ctx context.Context, target, reason string, banned bool) error {
	owner, _ := s.platformState(ctx)
	if target == owner || target == blissSystemID {
		return errProtectedAccount
	}
	var n int
	if s.db.QueryRowContext(ctx, "SELECT COUNT(*) FROM users WHERE id=?", target).Scan(&n) != nil || n == 0 {
		return sql.ErrNoRows
	}
	if !banned {
		_, err := s.db.ExecContext(ctx, "DELETE FROM account_status WHERE user_id=? AND status='banned'", target)
		return err
	}
	if len(reason) > 300 {
		reason = reason[:300]
	}
	if _, err := s.db.ExecContext(ctx, "INSERT INTO account_status VALUES(?,'banned',?,?) ON CONFLICT(user_id) DO UPDATE SET status='banned',reason=excluded.reason,changed=excluded.changed", target, reason, time.Now().Unix()); err != nil {
		return err
	}
	_, err := s.db.ExecContext(ctx, "DELETE FROM sessions WHERE user_id=?", target)
	s.events.notify(target)
	return err
}

func (s *server) setMaintenance(ctx context.Context, on bool, message string, until int64) error {
	if !on {
		return s.setPlatformValue(ctx, "maintenance", "")
	}
	if len(message) > 500 {
		message = message[:500]
	}
	raw, _ := json.Marshal(maintenanceState{Message: strings.TrimSpace(message), Until: until})
	return s.setPlatformValue(ctx, "maintenance", string(raw))
}

type accountRow struct {
	ID     string `json:"id"`
	Name   string `json:"name"`
	Email  string `json:"email"`
	Status string `json:"status"`
	Reason string `json:"reason,omitempty"`
	Since  int64  `json:"since,omitempty"`
	Owner  bool   `json:"owner,omitempty"`
}

func (s *server) accounts(ctx context.Context, pendingOnly bool) ([]accountRow, error) {
	owner, _ := s.platformState(ctx)
	q := "SELECT u.id,u.name,u.email,COALESCE(a.status,'active'),COALESCE(a.reason,''),COALESCE(a.changed,0) FROM users u LEFT JOIN account_status a ON a.user_id=u.id WHERE COALESCE(a.status,'')!='system'"
	if pendingOnly {
		q += " AND a.status='pending'"
	}
	rows, err := s.db.QueryContext(ctx, q+" ORDER BY u.rowid LIMIT 1000")
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []accountRow{}
	for rows.Next() {
		var a accountRow
		if rows.Scan(&a.ID, &a.Name, &a.Email, &a.Status, &a.Reason, &a.Since) != nil {
			return nil, errors.New("scan")
		}
		a.Owner = a.ID == owner
		out = append(out, a)
	}
	return out, rows.Err()
}

// platformInfo handles GET /platform: public, so sign-in pages can show maintenance and that sign-ups need approval.
func (s *server) platformInfo(w http.ResponseWriter, r *http.Request) {
	owner, m := s.platformState(r.Context())
	send(w, 200, map[string]any{"maintenance": m, "approval": owner != "", "android": androidDownload()})
}

// platformRequests handles the owner's in-app approvals:
// GET /platform/requests lists pending accounts; POST /platform/requests/{user} {"approve":bool} decides one.
func (s *server) platformRequests(w http.ResponseWriter, r *http.Request, u user) {
	ctx := r.Context()
	if owner, _ := s.platformState(ctx); owner != u.ID {
		fail(w, 403, "OWNER_REQUIRED")
		return
	}
	if r.Method == "GET" {
		list, err := s.accounts(ctx, true)
		if err != nil {
			fail(w, 500, "PLATFORM_FAILED")
			return
		}
		send(w, 200, list)
		return
	}
	var x struct{ Approve *bool }
	if !decode(w, r, &x) {
		return
	}
	if x.Approve == nil {
		fail(w, 400, "APPROVE_REQUIRED")
		return
	}
	switch err := s.decideRequest(ctx, r.PathValue("user"), *x.Approve); {
	case errors.Is(err, errNotPending):
		fail(w, 404, "REQUEST_NOT_FOUND")
	case err != nil:
		fail(w, 500, "PLATFORM_FAILED")
	default:
		send(w, 200, map[string]bool{"ok": true})
	}
}

// androidApp is the Android app offered on the landing page: bliss.apk next to the database.
func androidApp() string {
	return filepath.Join(filepath.Dir(os.Getenv("BLISS_DB")), "bliss.apk")
}

// androidDownload describes that file for the landing page, or is nil when the owner has not put one there.
// The version comes from the optional one-line file bliss.apk.version.
func androidDownload() map[string]any {
	info, err := os.Stat(androidApp())
	if err != nil || info.IsDir() || info.Size() == 0 {
		return nil
	}
	// bliss.apk.version holds "<version name> <version code>", for example "1.0.1 45".
	version, _ := os.ReadFile(androidApp() + ".version")
	fields := strings.Fields(string(version))
	label, code := "", 0
	if len(fields) > 0 {
		label = fields[0]
		if len(label) > 40 {
			label = label[:40]
		}
	}
	if len(fields) > 1 {
		code, _ = strconv.Atoi(fields[1])
	}
	offer := map[string]any{"path": "/download/bliss.apk", "size": info.Size(), "version": label}
	if sum := apkFingerprint(info); sum != "" && code > 0 {
		offer["code"], offer["sha256"] = code, sum // the app updates itself only when both are known
	}
	return offer
}

var apkSum struct {
	sync.Mutex
	size    int64
	modTime time.Time
	sum     string
}

// apkFingerprint is the SHA-256 of bliss.apk, worked out again only when the file changes.
func apkFingerprint(info os.FileInfo) string {
	apkSum.Lock()
	defer apkSum.Unlock()
	if apkSum.sum != "" && apkSum.size == info.Size() && apkSum.modTime.Equal(info.ModTime()) {
		return apkSum.sum
	}
	f, err := os.Open(androidApp())
	if err != nil {
		return ""
	}
	defer f.Close()
	h := sha256.New()
	if _, err := io.Copy(h, f); err != nil {
		return ""
	}
	apkSum.size, apkSum.modTime, apkSum.sum = info.Size(), info.ModTime(), hex.EncodeToString(h.Sum(nil))
	return apkSum.sum
}

// serveAndroidApp sends the app file. It is never cached, so a new build is what people get.
func serveAndroidApp(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet && r.Method != http.MethodHead {
		http.Error(w, "Method not allowed", http.StatusMethodNotAllowed)
		return
	}
	if androidDownload() == nil {
		http.NotFound(w, r)
		return
	}
	w.Header().Set("Content-Type", "application/vnd.android.package-archive")
	w.Header().Set("Content-Disposition", `attachment; filename="Bliss.apk"`)
	w.Header().Set("Cache-Control", "no-store")
	http.ServeFile(w, r, androidApp())
}
