package main

import (
	"crypto/hmac"
	"crypto/sha1"
	"encoding/base64"
	"net/http"
	"os"
	"strconv"
	"strings"
	"time"
)

const callSchema = `
CREATE TABLE IF NOT EXISTS call_history (
 id TEXT PRIMARY KEY,chat TEXT NOT NULL,caller TEXT NOT NULL,callee TEXT NOT NULL,
 mode TEXT NOT NULL,started INTEGER NOT NULL,outcome TEXT NOT NULL);
CREATE INDEX IF NOT EXISTS calls_by_caller ON call_history(caller,started DESC);
CREATE INDEX IF NOT EXISTS calls_by_callee ON call_history(callee,started DESC);`

func (s *server) callHistory(w http.ResponseWriter, r *http.Request, u user) {
	s.calls.mu.Lock()
	active := s.calls.active[u.ID]
	ringing := s.calls.calls[active] != nil && s.calls.calls[active].Status == "ringing" && s.calls.calls[active].Expires.After(time.Now())
	s.calls.mu.Unlock()
	rows, err := s.db.QueryContext(r.Context(), `SELECT h.id,h.chat,u.name,h.mode,h.started,h.outcome,h.caller=?1
 FROM call_history h JOIN users u ON u.id=CASE WHEN h.caller=?1 THEN h.callee ELSE h.caller END
 WHERE (h.caller=?1 OR h.callee=?1) AND h.started>COALESCE((SELECT through FROM call_history_cleared WHERE user_id=?1),-1) ORDER BY h.started DESC,h.rowid DESC LIMIT 100`, u.ID)
	if err != nil {
		fail(w, 500, "HISTORY_FAILED")
		return
	}
	defer rows.Close()
	out := []map[string]any{}
	for rows.Next() {
		var id, chat, name, mode, outcome string
		var started int64
		var outgoing bool
		if rows.Scan(&id, &chat, &name, &mode, &started, &outcome, &outgoing) != nil {
			fail(w, 500, "HISTORY_FAILED")
			return
		}
		if id == active && ringing {
			outcome = "ringing"
		}
		out = append(out, map[string]any{"id": id, "chat": chat, "name": name, "mode": mode, "started": started, "outcome": outcome, "outgoing": outgoing})
	}
	if rows.Err() != nil {
		fail(w, 500, "HISTORY_FAILED")
		return
	}
	send(w, 200, out)
}

// coturn REST API credentials. The shared secret never goes to the client.
func (s *server) iceServers(w http.ResponseWriter, r *http.Request, u user) {
	urls := []string{}
	for _, raw := range strings.Split(os.Getenv("BLISS_TURN_URLS"), ",") {
		url := strings.TrimSpace(raw)
		if strings.HasPrefix(url, "turn:") || strings.HasPrefix(url, "turns:") {
			urls = append(urls, url)
		}
	}
	secret := os.Getenv("BLISS_TURN_SECRET")
	if secret == "" || len(urls) == 0 {
		send(w, 200, []any{})
		return
	}
	username := strconv.FormatInt(time.Now().Add(3*time.Hour).Unix(), 10) + ":" + token()[:16]
	mac := hmac.New(sha1.New, []byte(secret))
	mac.Write([]byte(username))
	send(w, 200, []any{map[string]any{"urls": urls, "username": username, "credential": base64.StdEncoding.EncodeToString(mac.Sum(nil))}})
}

// Store one timeline row per call. Keep missed as the durable fallback when
// ringing times out or the host restarts before receiving a signal.
const callTimelineSchema = `
CREATE INDEX IF NOT EXISTS call_message_lookup ON messages(system) WHERE system IS NOT NULL;
CREATE TRIGGER IF NOT EXISTS call_message AFTER INSERT ON call_history BEGIN
 INSERT INTO messages(chat_id,sender_id,body,created,system)
 VALUES(NEW.chat,NEW.caller,NEW.mode||' call · '||NEW.outcome,NEW.started,'call:'||NEW.id);
END;
CREATE TRIGGER IF NOT EXISTS call_outcome AFTER UPDATE OF outcome ON call_history BEGIN
 UPDATE messages SET body=NEW.mode||' call · '||NEW.outcome WHERE system='call:'||NEW.id;
END;`

// Snapshot before opening a database cursor to keep lock ordering consistent.
func (s *server) ringingMessage(viewer string) string {
	s.calls.mu.Lock()
	defer s.calls.mu.Unlock()
	if c := s.calls.calls[s.calls.active[viewer]]; c != nil && c.Status == "ringing" && c.Expires.After(time.Now()) {
		return "call:" + c.ID
	}
	return ""
}
