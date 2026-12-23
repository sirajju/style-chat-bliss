package main

import (
	"context"
	"encoding/json"
	"os"
	"strings"
	"testing"
)

func TestEncryptedStatusMedia(t *testing.T) {
	s := fixture(t)
	a, b, c := addDevice(t, s, "a", 201), addDevice(t, s, "b", 201), addDevice(t, s, "c", 201)
	ab := `{"chat":"ab","envelope":` + fakeEnvelope(a, a, b) + `}`
	ac := `{"chat":"ac","envelope":` + fakeEnvelope(a, a, c) + `}`
	post := func(uid, id, entries string, want int) {
		t.Helper()
		body := `{"entries":[`+entries+`]`
		if id != "" { body += `,"media":"`+id+`"` }
		request(t, s, "POST", "/updates", uid, body+"}", want)
	}
	upload := func(uid, data string) string {
		t.Helper()
		var result struct{ ID string }
		w := request(t, s, "POST", "/updates/blob", uid, data, 201)
		if err := json.Unmarshal(w.Body.Bytes(), &result); err != nil || !validMediaID(result.ID) { t.Fatalf("upload %s %v", w.Body, err) }
		return result.ID
	}
	download := func(uid, id, data string, want int) {
		t.Helper()
		w := request(t, s, "GET", "/updates/media/"+id, uid, "", want)
		if want == 200 && (w.Body.String() != data || w.Header().Get("Content-Type") != "application/octet-stream" || w.Header().Get("Cache-Control") != "no-store") {
			t.Fatalf("status ciphertext or headers: %s %v", w.Body, w.Header())
		}
	}
	listHas := func(uid, id string, want bool) {
		t.Helper()
		got := strings.Contains(request(t, s, "GET", "/updates", uid, "", 200).Body.String(), id)
		if got != want { t.Fatalf("status visibility %s %s = %v", uid, id, got) }
	}
	exec := func(q string, args ...any) {
		t.Helper()
		if _, err := s.db.Exec(q, args...); err != nil { t.Fatal(err) }
	}
	checkRemoved := func(id string) {
		t.Helper()
		var count int
		if err := s.db.QueryRow("SELECT COUNT(*) FROM media WHERE id=?", id).Scan(&count); err != nil || count != 0 { t.Fatalf("retained media %s %d %v", id, count, err) }
		if _, err := os.Stat(s.mediaPath(id)); !os.IsNotExist(err) { t.Fatalf("retained file %s: %v", id, err) }
	}
	request(t, s, "POST", "/updates/blob", "", "ciphertext", 401)
	first, foreign := upload("a", "cipher-one"), upload("b", "foreign-cipher")
	download("a", first, "", 404) // pending is not readable even by the owner
	download("b", first, "", 404)
	post("a", first, ab, 201)
	listHas("a", first, true)
	listHas("b", first, true)
	listHas("c", first, false)
	download("", first, "", 401)
	download("a", first, "cipher-one", 200)
	download("b", first, "cipher-one", 200)
	download("c", first, "", 404)
	request(t, s, "HEAD", "/updates/media/"+first, "c", "", 404)
	request(t, s, "GET", "/updates/media/invalid", "a", "", 404)
	// Reject foreign, reused and invalid audience media atomically.
	post("a", foreign, ab, 400)
	post("a", first, ac, 400)
	second := upload("a", "cipher-two")
	post("a", second, ab+`,{"chat":"bc","envelope":`+fakeEnvelope(a,a,b)+`}`, 403)
	post("a", second, ab+","+ab, 400)
	download("b", first, "cipher-one", 200)
	download("a", second, "", 404)
	// Existing sweep cannot remove an active story.
	s.sweepMedia(context.Background())
	download("a", first, "cipher-one", 200)
	// A single blob now serves two independently authorized envelopes.
	post("a", second, ab+","+ac, 201)
	download("b", first, "", 404)
	download("b", second, "cipher-two", 200)
	download("c", second, "cipher-two", 200)
	listHas("b", second, true)
	listHas("c", second, true)
	request(t, s, "POST", "/chats/ab/messages", "a", `{"e2ee":`+fakeEnvelope(a,a,b)+`,"media":{"file":"`+second+`"}}`, 400)
	s.sweepMedia(context.Background())
	checkRemoved(first)
	// Block in either direction invalidates both list and file access.
	exec("INSERT INTO user_blocks VALUES('b','a',unixepoch())")
	download("b", second, "", 404)
	listHas("b", second, false)
	download("c", second, "cipher-two", 200)
	download("a", second, "cipher-two", 200)
	request(t, s, "DELETE", "/updates", "c", "", 200)
	download("c", second, "cipher-two", 200)
	exec("DELETE FROM user_blocks")
	// Text replacement instantly denies the former media route.
	post("a", "", ac, 201)
	download("c", second, "", 404)
	s.sweepMedia(context.Background())
	checkRemoved(second)
	third := upload("a", "cipher-three")
	post("a", third, ac, 201)
	if err := schema(s.db); err != nil { t.Fatal(err) }
	download("c", third, "cipher-three", 200)
	exec("UPDATE status_updates SET created=unixepoch()-86400")
	exec("UPDATE status_media SET created=unixepoch()-86400")
	download("a", third, "", 404)
	download("c", third, "", 404)
	listHas("c", third, false)
	if err := s.expireStatuses(context.Background()); err != nil { t.Fatal(err) }
	s.sweepMedia(context.Background())
	checkRemoved(third)
	fourth := upload("a", "cipher-four")
	post("a", fourth, ab, 201)
	request(t, s, "DELETE", "/updates", "a", "", 200)
	download("b", fourth, "", 404)
	s.sweepMedia(context.Background())
	checkRemoved(fourth)
	exec("UPDATE media SET created=unixepoch()-7200 WHERE id=?", foreign)
	s.sweepMedia(context.Background())
	checkRemoved(foreign)
}
