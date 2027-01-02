package main

import (
	"encoding/json"
	"strings"
	"testing"
)

// A message sent with a device list the client kept must be for every device of now.
func TestKeptDeviceListIsChecked(t *testing.T) {
	s := fixture(t)
	a, b := addDevice(t, s, "a", 201), addDevice(t, s, "b", 201)
	if w := request(t, s, "GET", "/chats/ab/devices", "a", "", 200); !strings.Contains(w.Body.String(), `"checksDevices":true`) {
		t.Fatal(w.Body.String())
	}
	post := func(envelope, extra string, want int) string {
		t.Helper()
		return request(t, s, "POST", "/chats/ab/messages", "a", `{"e2ee":`+envelope+extra+`}`, want).Body.String()
	}
	count := func() (n int) {
		t.Helper()
		if err := s.db.QueryRow("SELECT COUNT(*) FROM messages WHERE chat_id='ab'").Scan(&n); err != nil {
			t.Fatal(err)
		}
		return
	}
	const all = `,"allDevices":true`
	post(fakeEnvelope(a, a, b), all, 201)
	// The other person links a second phone: the old list is refused and nothing is stored.
	b2 := addDevice(t, s, "b", 201)
	before := count()
	if body := post(fakeEnvelope(a, a, b), all+`,"clientId":"client-id-1"`, 409); !strings.Contains(body, "DEVICES_CHANGED") {
		t.Fatal(body)
	}
	if count() != before {
		t.Fatal("a refused message was stored")
	}
	// Clients that don't ask keep working as before.
	post(fakeEnvelope(a, a, b), "", 201)
	// With the new list it goes out, and a repeat after a lost answer is the same message.
	var first, again struct{ ID string }
	json.Unmarshal([]byte(post(fakeEnvelope(a, a, b, b2), all+`,"clientId":"client-id-1"`, 201)), &first)
	json.Unmarshal([]byte(post(fakeEnvelope(a, a, b, b2), all+`,"clientId":"client-id-1"`, 200)), &again)
	if first.ID == "" || first.ID != again.ID || count() != before+2 {
		t.Fatalf("repeat: %q %q %d", first.ID, again.ID, count())
	}
}
