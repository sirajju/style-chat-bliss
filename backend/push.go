package main

import (
	"crypto/ecdh"
	"database/sql"
	"encoding/base64"
	webpush "github.com/SherClockHolmes/webpush-go"
	"net/http"
	"net/url"
	"strings"
	"time"
)

func validPush(sub webpush.Subscription) bool {
	u, err := url.Parse(sub.Endpoint)
	if err != nil || u.Scheme != "https" || u.User != nil || u.Port() != "" || u.Path == "" || u.Fragment != "" || len(sub.Endpoint) > 4096 {
		return false
	}
	host := u.Hostname()
	if host != "fcm.googleapis.com" && host != "updates.push.services.mozilla.com" && host != "web.push.apple.com" && !strings.HasSuffix(host, ".push.apple.com") && !strings.HasSuffix(host, ".notify.windows.com") {
		return false
	}
	key, err := base64.RawURLEncoding.DecodeString(sub.Keys.P256dh)
	if err != nil {
		return false
	}
	if _, err = ecdh.P256().NewPublicKey(key); err != nil {
		return false
	}
	auth, err := base64.RawURLEncoding.DecodeString(sub.Keys.Auth)
	return err == nil && len(auth) == 16
}

func (s *server) keys() (string, string, error) {
	var priv, pub string
	err := s.db.QueryRow("SELECT private,public FROM vapid WHERE id=1").Scan(&priv, &pub)
	if err == sql.ErrNoRows {
		priv, pub, err = webpush.GenerateVAPIDKeys()
		if err == nil {
			_, err = s.db.Exec("INSERT OR IGNORE INTO vapid VALUES(1,?,?)", priv, pub)
		}
		if err == nil {
			err = s.db.QueryRow("SELECT private,public FROM vapid WHERE id=1").Scan(&priv, &pub)
		}
	}
	return priv, pub, err
}
func (s *server) pushSettings(w http.ResponseWriter, r *http.Request, u user) {
	c, _ := r.Cookie("bliss_session")
	session := digest(c.Value)
	switch r.Method {
	case "GET":
		_, pub, err := s.keys()
		var enabled bool
		if err != nil || s.db.QueryRow("SELECT EXISTS(SELECT 1 FROM push_devices WHERE session=?)", session).Scan(&enabled) != nil {
			fail(w, 500, "PUSH_FAILED")
			return
		}
		send(w, 200, map[string]any{"publicKey": pub, "enabled": enabled})
		return
	case "PUT":
		var sub webpush.Subscription
		if !decode(w, r, &sub) {
			return
		}
		if !validPush(sub) {
			fail(w, 400, "INVALID_SUBSCRIPTION")
			return
		}
		if _, err := s.db.Exec("INSERT OR REPLACE INTO push_devices(session,endpoint,auth,p256dh) VALUES(?,?,?,?)", session, sub.Endpoint, sub.Keys.Auth, sub.Keys.P256dh); err != nil {
			fail(w, 500, "PUSH_FAILED")
			return
		}
	case "DELETE":
		if _, err := s.db.Exec("DELETE FROM push_devices WHERE session=?", session); err != nil {
			fail(w, 500, "PUSH_FAILED")
			return
		}
	}
	send(w, 200, true)
}

// Coalesce pending notifications per device. No chat content leaves Bliss.
func (s *server) queuePush(chat, sender string) {
	defer s.webPushBell.ring(false)
	s.queueAndroidPush(chat,sender,"message","",time.Now().Add(5*time.Minute).Unix())
	_, _ = s.db.Exec(`UPDATE push_devices SET pending=?,retry=0,attempts=0 WHERE session IN
 (SELECT s.hash FROM sessions s JOIN participants p ON p.user_id=s.user_id WHERE p.chat_id=? AND s.user_id<>? AND s.expires>unixepoch()
 AND NOT EXISTS(SELECT 1 FROM chat_prefs cp WHERE cp.user_id=s.user_id AND cp.chat_id=p.chat_id AND `+mutedSQL+`))`, token(), chat, sender)
}
func (s *server) pushWorker() {
	client := &http.Client{Timeout: 10 * time.Second, CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
	s.webPushBell.serve(func() bool { return s.sendNextPush(client) })
}
func (s *server) sendNextPush(client *http.Client) bool {
	var sub webpush.Subscription
	var pending string
	err := s.db.QueryRow(`SELECT endpoint,auth,p256dh,pending FROM push_devices d JOIN sessions s ON s.hash=d.session WHERE pending<>'' AND retry<=unixepoch() AND attempts<4 AND s.expires>unixepoch() LIMIT 1`).Scan(&sub.Endpoint, &sub.Keys.Auth, &sub.Keys.P256dh, &pending)
	if err != nil {
		return false
	}
	resUpdate, err := s.db.Exec("UPDATE push_devices SET attempts=attempts+1,retry=unixepoch()+30*(attempts+1) WHERE endpoint=? AND pending=?", sub.Endpoint, pending)
	if err != nil || !validPush(sub) {
		return false
	}
	if n, _ := resUpdate.RowsAffected(); n == 0 {
		return true
	}
	priv, pub, err := s.keys()
	if err != nil {
		return true
	}
	contact := mailSettings().From
	if contact == "" {
		contact = "admin@localhost.localdomain"
	}
	res, err := webpush.SendNotification([]byte("message"), &sub, &webpush.Options{HTTPClient: client, TTL: 300, Topic: "bliss", Subscriber: contact, VAPIDPrivateKey: priv, VAPIDPublicKey: pub})
	if err != nil {
		return true
	}
	res.Body.Close()
	if res.StatusCode == 404 || res.StatusCode == 410 {
		_, _ = s.db.Exec("DELETE FROM push_devices WHERE endpoint=? AND pending=?", sub.Endpoint, pending)
	} else if res.StatusCode >= 200 && res.StatusCode < 300 {
		_, _ = s.db.Exec("UPDATE push_devices SET pending='' WHERE endpoint=? AND pending=?", sub.Endpoint, pending)
	}
	return true
}
