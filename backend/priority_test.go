package main

import (
	"crypto/hmac"
	"crypto/sha1"
	"encoding/base64"
	"encoding/json"
	"strings"
	"testing"
)

func TestStatusAudience(t *testing.T) {
	s := fixture(t)
	a := addDevice(t, s, "a", 201)
	b := addDevice(t, s, "b", 201)
	body := `{"entries":[{"chat":"ab","envelope":` + fakeEnvelope(a, a, b) + `}]}`
	request(t, s, "POST", "/updates", "c", body, 403)
	request(t, s, "POST", "/updates", "a", body, 201)
	check := func(uid string, want int) {
		t.Helper()
		var rows []json.RawMessage
		if json.Unmarshal(request(t, s, "GET", "/updates", uid, "", 200).Body.Bytes(), &rows) != nil || len(rows) != want {
			t.Fatalf("expected %d updates for %s", want, uid)
		}
	}
	check("b", 1)
	check("a", 1)
	check("c", 0)
	request(t, s, "DELETE", "/updates", "c", "", 200)
	check("b", 1)
	if _, err := s.db.Exec("UPDATE status_updates SET created=unixepoch()-86400"); err != nil {
		t.Fatal(err)
	}
	check("b", 0)
	request(t, s, "POST", "/updates", "a", body, 201)
	if _, err := s.db.Exec("INSERT INTO user_blocks VALUES('b','a',unixepoch())"); err != nil {
		t.Fatal(err)
	}
	check("b", 0)
	request(t, s, "POST", "/updates", "a", body, 403)
}
func TestRelayAndHistory(t *testing.T) {
	s := fixture(t)
	t.Setenv("BLISS_TURN_URLS", "turn:relay.example.org:3478,turns:relay.example.org:5349")
	t.Setenv("BLISS_TURN_SECRET", "test-only-shared-key")
	request(t, s, "GET", "/ice-servers", "", "", 401)
	w := request(t, s, "GET", "/ice-servers", "a", "", 200)
	var config []struct {
		Username, Credential string
		URLs                 []string
	}
	if json.Unmarshal(w.Body.Bytes(), &config) != nil || len(config) != 2 || len(config[0].URLs) != 2 || config[1].Username != "" || !strings.HasPrefix(config[1].URLs[0], "stun:") || strings.Contains(w.Body.String(), "test-only-shared-key") {
		t.Fatal("invalid TURN response")
	}
	h := hmac.New(sha1.New, []byte("test-only-shared-key"))
	h.Write([]byte(config[0].Username))
	if config[0].Credential != base64.StdEncoding.EncodeToString(h.Sum(nil)) {
		t.Fatal("invalid TURN credential")
	}
	var call callState
	w = request(t, s, "POST", "/chats/ab/calls", "a", `{"mode":"audio"}`, 201)
	if err := json.Unmarshal(w.Body.Bytes(), &call); err != nil {
		t.Fatal(err)
	}
	request(t, s, "POST", "/calls/"+call.ID+"/signals", "b", `{"kind":"accept"}`, 200)
	for _, uid := range []string{"a", "b", "c"} {
		w = request(t, s, "GET", "/call-history", uid, "", 200)
		if strings.Contains(w.Body.String(), "answered") != (uid != "c") {
			t.Fatalf("wrong history %s", w.Body.String())
		}
	}
}
