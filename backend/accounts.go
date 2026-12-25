package main

import (
	"log"
	"errors"
	"crypto/rand"
	"crypto/tls"
	"encoding/json"
	"fmt"
	"golang.org/x/crypto/bcrypt"
	"math/big"
	"net"
	"net/http"
	"net/smtp"
	"os"
	"path/filepath"
	"strings"
	"time"
)

type mailConfig struct{ Host, Port, From, Username, Password string }

func mailSettings() mailConfig {
	var c mailConfig
	data, err := os.ReadFile(filepath.Join(filepath.Dir(os.Getenv("BLISS_DB")), "bliss-mail.json"))
	if os.IsNotExist(err) {
		return c
	}
	if err != nil || json.Unmarshal(data, &c) != nil || c.Host == "" || c.From == "" {
		return mailConfig{Host: "invalid"}
	}
	if c.Port == "" {
		c.Port = "587"
	}
	return c
}
// deliverRetry sends a code, trying a second time after a short pause, and logs why a send failed.
func (c mailConfig) deliverRetry(to, purpose, code string) error {
	err := c.deliver(to, purpose, code)
	if err != nil {
		log.Printf("mail: %s code to %s failed, retrying: %v", purpose, maskEmail(to), err)
		time.Sleep(time.Second)
		if err = c.deliver(to, purpose, code); err != nil {
			log.Printf("mail: %s code to %s failed: %v", purpose, maskEmail(to), err)
		}
	}
	return err
}

// maskEmail keeps logs useful without writing whole addresses: "si***@gmail.com".
func maskEmail(email string) string {
	user, domain, _ := strings.Cut(email, "@")
	if len(user) > 2 {
		user = user[:2]
	}
	return user + "***@" + domain
}

func (c mailConfig) deliver(to, purpose, code string) error {
	return c.message(to, "Bliss "+purpose+" code", "Your "+purpose+" code is "+code+". It expires in 10 minutes. Do not share it.")
}

// message sends one plain-text email. Line breaks in subject or recipient are refused.
func (c mailConfig) message(to, subject, text string) error {
	if strings.ContainsAny(to+subject, "\r\n") {
		return errors.New("invalid header")
	}
	conn, err := net.DialTimeout("tcp", net.JoinHostPort(c.Host, c.Port), 4*time.Second)
	if err != nil {
		return err
	}
	defer conn.Close()
	conn.SetDeadline(time.Now().Add(20 * time.Second)) // Gmail can take several seconds to accept a login
	cfg := &tls.Config{ServerName: c.Host, MinVersion: tls.VersionTLS12}
	if c.Port == "465" {
		conn = tls.Client(conn, cfg)
	}
	client, err := smtp.NewClient(conn, c.Host)
	if err != nil {
		return err
	}
	defer client.Close()
	if c.Port != "465" {
		if err = client.StartTLS(cfg); err != nil {
			return err
		}
	}
	if c.Username != "" {
		if err = client.Auth(smtp.PlainAuth("", c.Username, c.Password, c.Host)); err != nil {
			return err
		}
	}
	if err = client.Mail(c.From); err != nil {
		return err
	}
	if err = client.Rcpt(to); err != nil {
		return err
	}
	body, err := client.Data()
	if err != nil {
		return err
	}
	_, err = fmt.Fprintf(body, "From: %s\r\nTo: %s\r\nSubject: %s\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n%s\r\n", c.From, to, subject, text)
	if err != nil {
		return err
	}
	return body.Close()
}

func (s *server) limited(w http.ResponseWriter, r *http.Request, key string, max int, seconds int64) bool {
	now := time.Now().Unix()
	var count int
	err := s.db.QueryRowContext(r.Context(), `INSERT INTO auth_limits VALUES(?,1,?) ON CONFLICT(bucket) DO UPDATE SET hits=CASE WHEN expires<=? THEN 1 ELSE hits+1 END,expires=CASE WHEN expires<=? THEN excluded.expires ELSE expires END RETURNING hits`, digest(key), now+seconds, now, now).Scan(&count)
	if err != nil {
		fail(w, 503, "TRY_AGAIN_LATER")
		return true
	}
	if count > max {
		w.Header().Set("Retry-After", fmt.Sprint(seconds))
		fail(w, 429, "TRY_AGAIN_LATER")
		return true
	}
	return false
}

func (s *server) issue(w http.ResponseWriter, r *http.Request, email, purpose string, exists bool) {
	c := mailSettings()
	if c.Host == "invalid" {
		fail(w, 503, "MAIL_FAILED")
		return
	}
	if c.Host == "" {
		fail(w, 503, "MAIL_DISABLED")
		return
	}
	// A code went out less than a minute ago (the page was reloaded, or the button pressed twice):
	// continue with that one instead of refusing. The code itself is only in the email.
	if exists {
		var pending string
		if s.db.QueryRow("SELECT challenge FROM challenges WHERE email=? AND purpose=? AND expires>? AND attempts<5",
			email, purpose, time.Now().Unix()+540).Scan(&pending) == nil {
			send(w, 202, map[string]any{"challenge": pending, "resumed": true})
			return
		}
	}
	if s.limited(w, r, "send"+purpose+email, 1, 60) || s.limited(w, r, "send-day"+email, 12, 86400) || s.limited(w, r, "send-all", 120, 3600) {
		return
	}
	n, err := rand.Int(rand.Reader, big.NewInt(1000000))
	if err != nil {
		fail(w, 500, "CODE_FAILED")
		return
	}
	code := fmt.Sprintf("%06d", n)
	challenge := token()
	if exists {
		_, err = s.db.Exec("INSERT OR REPLACE INTO challenges VALUES(?,?,?,?,?,0)", email, purpose, challenge, digest(challenge+code), time.Now().Unix()+600)
		if err != nil {
			fail(w, 500, "CODE_FAILED")
			return
		}
		if purpose == "reset" {
			go func() {
				if c.deliver(email, purpose, code) != nil {
					_, _ = s.db.Exec("DELETE FROM challenges WHERE challenge=?", challenge)
				}
			}()
		} else if err := c.deliverRetry(email, purpose, code); err != nil {
			_, _ = s.db.Exec("DELETE FROM challenges WHERE challenge=?", challenge)
			_, _ = s.db.Exec("DELETE FROM auth_limits WHERE bucket=?", digest("send"+purpose+email)) // let them try again at once
			fail(w, 503, "MAIL_FAILED")
			return
		}
	}
	send(w, 202, map[string]string{"challenge": challenge})
}

func (s *server) consume(email, purpose, challenge, code string) bool {
	if len(challenge) != 64 || len(code) != 6 {
		return false
	}
	var stored string
	err := s.db.QueryRow("UPDATE challenges SET attempts=attempts+1 WHERE email=? AND purpose=? AND challenge=? AND expires>? AND attempts<5 RETURNING hash", email, purpose, challenge, time.Now().Unix()).Scan(&stored)
	if err != nil || stored != digest(challenge+code) {
		return false
	}
	res, err := s.db.Exec("DELETE FROM challenges WHERE challenge=?", challenge)
	if err != nil {
		return false
	}
	n, _ := res.RowsAffected()
	return n == 1
}
func (s *server) recoverAccount(w http.ResponseWriter, r *http.Request) {
	var x struct{ Email, Challenge, Code, Password string }
	if !decode(w, r, &x) {
		return
	}
	email := strings.ToLower(strings.TrimSpace(x.Email))
	if len(email) > 254 || email == "" {
		fail(w, 400, "INVALID_EMAIL")
		return
	}
	var id string
	err := s.db.QueryRow("SELECT id FROM users WHERE email=?", email).Scan(&id)
	if r.URL.Path == "/auth/forgot" {
		s.issue(w, r, email, "reset", err == nil)
		return
	}
	if len(x.Password) < 8 || len(x.Password) > 72 {
		fail(w, 400, "INVALID_PASSWORD")
		return
	}
	if weakPassword(x.Password, email) {
		fail(w, 400, "WEAK_PASSWORD")
		return
	}
	if s.limited(w, r, "reset"+email+"|"+clientIP(r), 10, 900) || s.limited(w, r, "reset"+email, 100, 900) {
		return
	}
	offline := x.Challenge == ""
	if err != nil || (!offline && !s.consume(email, "reset", x.Challenge, x.Code)) {
		fail(w, 400, "INVALID_CODE")
		return
	}
	if offline {
		var found int
		if s.db.QueryRow("SELECT 1 FROM recovery WHERE user_id=? AND hash=?", id, digest(x.Code)).Scan(&found) != nil {
			fail(w, 400, "INVALID_CODE")
			return
		}
	}
	hash, err := bcrypt.GenerateFromPassword([]byte(x.Password), 12)
	if err != nil {
		fail(w, 500, "RESET_FAILED")
		return
	}
	tx, err := s.db.Begin()
	if err != nil {
		fail(w, 500, "RESET_FAILED")
		return
	}
	defer tx.Rollback()
	if offline {
		var found int
		if tx.QueryRow("SELECT 1 FROM recovery WHERE user_id=? AND hash=?", id, digest(x.Code)).Scan(&found) != nil {
			fail(w, 400, "INVALID_CODE")
			return
		}
	}
	if _, err = tx.Exec("UPDATE users SET password=? WHERE id=?", hash, id); err == nil {
		_, err = tx.Exec("DELETE FROM challenges WHERE email=?", email)
	}
	if err == nil {
		_, err = tx.Exec("DELETE FROM auth_limits WHERE bucket=?", digest("login"+email))
	}
	for _, q := range []string{"DELETE FROM recovery WHERE user_id=?", "DELETE FROM sessions WHERE user_id=?"} {
		if err == nil {
			_, err = tx.Exec(q, id)
		}
	}
	if !offline && err == nil {
		_, err = tx.Exec("INSERT OR IGNORE INTO verified VALUES(?)", id)
	}
	if err != nil || tx.Commit() != nil {
		fail(w, 500, "RESET_FAILED")
		return
	}
	s.events.notify(id)
	send(w, 200, true)
}
func (s *server) security(w http.ResponseWriter, r *http.Request, u user) {
	if r.Method == "GET" {
		var ok, code, key bool
		if s.db.QueryRow(`SELECT EXISTS(SELECT 1 FROM verified WHERE user_id=?),EXISTS(SELECT 1 FROM recovery WHERE user_id=?),
EXISTS(SELECT 1 FROM key_backups k JOIN user_devices d ON d.id=k.device_id AND d.revoked=0 WHERE k.user_id=?)`, u.ID, u.ID, u.ID).Scan(&ok, &code, &key) != nil {
			fail(w, 500, "ACCOUNT_FAILED")
			return
		}
		// recoveryCode / recoveryKey let both apps remind people who have not saved a way back in.
		send(w, 200, map[string]bool{"verified": ok, "mail": mailSettings().Host != "", "recoveryCode": code, "recoveryKey": key})
		return
	}
	var x struct{ Password, Code, Challenge string }
	if !decode(w, r, &x) {
		return
	}
	if r.URL.Path == "/security/recovery" {
		if s.limited(w, r, "backup"+u.ID, 5, 900) {
			return
		}
		var hash []byte
		if s.db.QueryRow("SELECT password FROM users WHERE id=?", u.ID).Scan(&hash) != nil || bcrypt.CompareHashAndPassword(hash, []byte(x.Password)) != nil {
			fail(w, 403, "PASSWORD_REQUIRED")
			return
		}
		code := token()[:32]
		var saved string
		if s.db.QueryRow("INSERT OR REPLACE INTO recovery SELECT id,? FROM users WHERE id=? AND password=? RETURNING user_id", digest(code), u.ID, hash).Scan(&saved) != nil {
			fail(w, 500, "ACCOUNT_FAILED")
			return
		}
		send(w, 200, map[string]string{"code": code})
		return
	}
	if x.Challenge == "" {
		s.issue(w, r, u.Email, "verify", true)
		return
	}
	if !s.consume(u.Email, "verify", x.Challenge, x.Code) {
		fail(w, 400, "INVALID_CODE")
		return
	}
	if _, err := s.db.Exec("INSERT OR IGNORE INTO verified VALUES(?)", u.ID); err != nil {
		fail(w, 500, "ACCOUNT_FAILED")
		return
	}
	send(w, 200, true)
}
