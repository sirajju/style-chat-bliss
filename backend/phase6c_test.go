package main

import (
	"encoding/json"
	"strings"
	"testing"
)

func sealedJSON() string {
	return `{"v":1,"salt":"` + randB64(16) + `","iter":200000,"iv":"` + randB64(12) + `","ct":"` + randB64(200) + `"}`
}

func TestRecoveryKey(t *testing.T) {
	s := fixture(t)
	da, db := addDevice(t, s, "a", 201), addDevice(t, s, "b", 201)
	request(t, s, "GET", "/e2ee/recovery", "a", "", 404)
	request(t, s, "GET", "/e2ee/recovery", "", "", 401)

	// Shape checks.
	enc, sig := pubKey(t), pubKey(t)
	request(t, s, "PUT", "/e2ee/recovery", "a", `{"enc":"`+enc+`","sig":"`+sig+`","sealed":{"v":1,"salt":"x","iter":1,"iv":"y","ct":"z"}}`, 400)
	request(t, s, "PUT", "/e2ee/recovery", "a", `{"enc":"`+enc+`","sig":"`+enc+`","sealed":`+sealedJSON()+`}`, 400)

	w := request(t, s, "PUT", "/e2ee/recovery", "a", `{"enc":"`+enc+`","sig":"`+sig+`","sealed":`+sealedJSON()+`}`, 201)
	var made struct{ DeviceID string }
	json.Unmarshal(w.Body.Bytes(), &made)
	got := request(t, s, "GET", "/e2ee/recovery", "a", "", 200).Body.String()
	if !strings.Contains(got, made.DeviceID) || !strings.Contains(got, `"iter":200000`) {
		t.Fatalf("recovery: %s", got)
	}
	request(t, s, "GET", "/e2ee/recovery", "b", "", 404) // only the owner's

	// It is a recipient like any device: listed, flagged, and messages addressed to it pass.
	list := request(t, s, "GET", "/chats/ab/devices", "b", "", 200).Body.String()
	if !strings.Contains(list, made.DeviceID) || !strings.Contains(list, `"recovery":true`) {
		t.Fatalf("chat devices: %s", list)
	}
	if !strings.Contains(request(t, s, "GET", "/devices", "a", "", 200).Body.String(), `"recovery":true`) {
		t.Fatal("own device list")
	}
	request(t, s, "POST", "/chats/ab/messages", "b", `{"e2ee":`+fakeEnvelope(db, da, db, made.DeviceID)+`}`, 201)
	// ...but it can never send.
	request(t, s, "POST", "/chats/ab/messages", "a", `{"e2ee":`+fakeEnvelope(made.DeviceID, da, db, made.DeviceID)+`}`, 400)

	// Contacts are told the security code changed.
	var notices int
	s.db.QueryRow("SELECT COUNT(*) FROM messages WHERE system LIKE 'security:%'").Scan(&notices)
	if notices == 0 {
		t.Fatal("no security notice")
	}

	// A new key replaces the old one.
	enc2, sig2 := pubKey(t), pubKey(t)
	w = request(t, s, "PUT", "/e2ee/recovery", "a", `{"enc":"`+enc2+`","sig":"`+sig2+`","sealed":`+sealedJSON()+`}`, 201)
	var second struct{ DeviceID string }
	json.Unmarshal(w.Body.Bytes(), &second)
	var active int
	s.db.QueryRow("SELECT COUNT(*) FROM user_devices WHERE user_id='a' AND backup=1 AND revoked=0").Scan(&active)
	if active != 1 || second.DeviceID == made.DeviceID {
		t.Fatalf("active recovery devices: %d", active)
	}
	request(t, s, "POST", "/chats/ab/messages", "b", `{"e2ee":`+fakeEnvelope(db, da, db, made.DeviceID)+`}`, 400) // old one retired

	// Unlinking it from Linked devices removes the sealed key too.
	request(t, s, "DELETE", "/devices/"+second.DeviceID, "a", "", 200)
	request(t, s, "GET", "/e2ee/recovery", "a", "", 404)

	// Turning it off.
	request(t, s, "PUT", "/e2ee/recovery", "a", `{"enc":"`+pubKey(t)+`","sig":"`+pubKey(t)+`","sealed":`+sealedJSON()+`}`, 201)
	request(t, s, "DELETE", "/e2ee/recovery", "a", "", 200)
	request(t, s, "GET", "/e2ee/recovery", "a", "", 404)
	request(t, s, "DELETE", "/e2ee/recovery", "a", "", 200) // idempotent
}
