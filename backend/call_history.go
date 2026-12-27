package main

import (
	"crypto/hmac"
	"crypto/sha1"
	"encoding/base64"
	"encoding/json"
	"io"
	"net/http"
	"os"
	"strconv"
	"strings"
	"sync"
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

// ICE servers for calls: a TURN relay when one is configured (coturn shared secret, or a Cloudflare TURN key),
// then public STUN so two phones on different networks can still find each other. Without STUN a call only
// connects when both are on the same network. Every entry carries username and credential (empty for STUN):
// Android builds up to 1.0.16 read both fields. Secrets never go to the client.
func (s *server) iceServers(w http.ResponseWriter, r *http.Request, u user) {
	out := []map[string]any{}
	urls := []string{}
	for _, raw := range strings.Split(os.Getenv("BLISS_TURN_URLS"), ",") {
		url := strings.TrimSpace(raw)
		if strings.HasPrefix(url, "turn:") || strings.HasPrefix(url, "turns:") {
			urls = append(urls, url)
		}
	}
	if secret := os.Getenv("BLISS_TURN_SECRET"); secret != "" && len(urls) > 0 {
		username := strconv.FormatInt(time.Now().Add(3*time.Hour).Unix(), 10) + ":" + token()[:16]
		mac := hmac.New(sha1.New, []byte(secret))
		mac.Write([]byte(username))
		out = append(out, map[string]any{"urls": urls, "username": username, "credential": base64.StdEncoding.EncodeToString(mac.Sum(nil))})
	}
	out = append(out, cloudflareTurn()...)
	stun := []string{}
	for _, raw := range strings.Split(envOr("BLISS_STUN_URLS", "stun:stun.cloudflare.com:3478,stun:stun.l.google.com:19302"), ",") {
		if url := strings.TrimSpace(raw); strings.HasPrefix(url, "stun:") {
			stun = append(stun, url)
		}
	}
	if len(stun) > 0 {
		out = append(out, map[string]any{"urls": stun, "username": "", "credential": ""})
	}
	send(w, 200, out)
}

func envOr(key, fallback string) string {
	if value, ok := os.LookupEnv(key); ok {
		return value
	}
	return fallback
}

var turnCache struct {
	sync.Mutex
	servers []map[string]any
	until   time.Time
}

// Cloudflare Realtime TURN (BLISS_CF_TURN_KEY_ID + BLISS_CF_TURN_TOKEN): short-lived credentials, reused for an hour.
func cloudflareTurn() []map[string]any {
	key, apiToken := os.Getenv("BLISS_CF_TURN_KEY_ID"), os.Getenv("BLISS_CF_TURN_TOKEN")
	if key == "" || apiToken == "" {
		return nil
	}
	turnCache.Lock()
	defer turnCache.Unlock()
	if time.Now().Before(turnCache.until) {
		return turnCache.servers
	}
	req, _ := http.NewRequest("POST", "https://rtc.live.cloudflare.com/v1/turn/keys/"+key+"/credentials/generate-ice-servers", strings.NewReader(`{"ttl":14400}`))
	req.Header.Set("Authorization", "Bearer "+apiToken)
	req.Header.Set("Content-Type", "application/json")
	client := http.Client{Timeout: 4 * time.Second}
	res, err := client.Do(req)
	if err != nil {
		return turnCache.servers
	}
	defer res.Body.Close()
	var body struct {
		IceServers []struct {
			URLs       []string `json:"urls"`
			Username   string   `json:"username"`
			Credential string   `json:"credential"`
		} `json:"iceServers"`
	}
	if res.StatusCode/100 != 2 || json.NewDecoder(io.LimitReader(res.Body, 1<<16)).Decode(&body) != nil {
		return turnCache.servers
	}
	servers := []map[string]any{}
	for _, entry := range body.IceServers {
		urls := []string{}
		for _, url := range entry.URLs {
			// Browsers refuse port 53; STUN is added separately.
			if (strings.HasPrefix(url, "turn:") || strings.HasPrefix(url, "turns:")) && !strings.Contains(url, ":53?") && !strings.HasSuffix(url, ":53") {
				urls = append(urls, url)
			}
		}
		if len(urls) > 0 && entry.Username != "" {
			servers = append(servers, map[string]any{"urls": urls, "username": entry.Username, "credential": entry.Credential})
		}
	}
	turnCache.servers, turnCache.until = servers, time.Now().Add(time.Hour)
	return servers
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
