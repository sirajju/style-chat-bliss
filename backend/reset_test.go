package main

import (
	"encoding/json"
	"errors"
	"io/fs"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

const resetBody = `{"password":"alpha-password-1","confirm":"RESET"}`

func rowCount(t *testing.T, s *server, q string, args ...any) int {
	t.Helper()
	var n int
	if err := s.db.QueryRow(q, args...).Scan(&n); err != nil {
		t.Fatalf("%s: %v", q, err)
	}
	return n
}

// storeMedia stores a media row and its file, and returns the id.
func storeMedia(t *testing.T, s *server, id, owner string) string {
	t.Helper()
	path := s.mediaPath(id)
	if err := os.MkdirAll(filepath.Dir(path), 0o700); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, []byte("bytes"), 0o600); err != nil {
		t.Fatal(err)
	}
	if _, err := s.db.Exec("INSERT INTO media(id,owner,mime,size,sha256,created) VALUES(?,?,'image/jpeg',5,'x',1)", id, owner); err != nil {
		t.Fatal(err)
	}
	return path
}

func fileGone(t *testing.T, path string) bool {
	t.Helper()
	_, err := os.Stat(path)
	return errors.Is(err, fs.ErrNotExist)
}

func chatIDs(t *testing.T, s *server, uid string) map[string]map[string]any {
	t.Helper()
	var rows []map[string]any
	if err := json.Unmarshal(request(t, s, "GET", "/chats", uid, "", 200).Body.Bytes(), &rows); err != nil {
		t.Fatal(err)
	}
	out := map[string]map[string]any{}
	for _, r := range rows {
		out[r["id"].(string)] = r
	}
	return out
}

func callsOf(t *testing.T, s *server, uid string) int {
	t.Helper()
	var rows []map[string]any
	if err := json.Unmarshal(request(t, s, "GET", "/call-history", uid, "", 200).Body.Bytes(), &rows); err != nil {
		t.Fatal(err)
	}
	return len(rows)
}

func TestAccountResetWipesDataButKeepsSignIn(t *testing.T) {
	s := fixture(t)
	setPassword(t, s, "a", "alpha-password-1")
	setPassword(t, s, "b", "bravo-password-2")
	exec := func(q string, args ...any) {
		t.Helper()
		if _, err := s.db.Exec(q, args...); err != nil {
			t.Fatalf("%s: %v", q, err)
		}
	}
	// a's private self chat with a note.
	self := idOf(t, request(t, s, "POST", "/chats/self", "a", "", 200))
	exec("INSERT INTO messages(id,chat_id,sender_id,body,created) VALUES(6,?,'a','note',6)", self)
	// A group with b, which a must not leave.
	exec("INSERT INTO chats(id) VALUES('g1');INSERT INTO groups_meta VALUES('g1','Team');INSERT INTO group_members VALUES('g1','a',1),('g1','b',0)")
	exec("INSERT INTO messages(id,chat_id,sender_id,body,created) VALUES(7,'g1','b','team news',7)")
	// A photo in chat ab, a status with media, stickers and a pack.
	photo := storeMedia(t, s, strings.Repeat("ab", 16), "a")
	exec("INSERT INTO message_attachments(message_id,name,data,media_id) VALUES(1,'p.jpg',X'',?)", strings.Repeat("ab", 16))
	status := storeMedia(t, s, strings.Repeat("cd", 16), "a")
	exec("INSERT INTO status_media(author,media_id,created) VALUES('a',?,unixepoch())", strings.Repeat("cd", 16))
	exec("INSERT INTO status_updates(author,recipient,chat,envelope,created) VALUES('a','b','ab','{}',unixepoch())")
	sticker := idOf(t, request(t, s, "POST", "/stickers", "a", pngOf(t, 128, 128), 201))
	exec("INSERT INTO sticker_packs(id,user_id,name,created,updated) VALUES('p1','a','Mine',1,1)")
	exec("INSERT INTO sticker_pack_items(pack_id,sticker_id,position) VALUES('p1',?,0)", sticker)
	// Stars, reactions, pins and the rest of a's own data.
	request(t, s, "PUT", "/chats/ab/messages/3/flags", "a", `{"bookmarked":true}`, 200)
	request(t, s, "PUT", "/chats/ab/messages/1/flags", "b", `{"bookmarked":true}`, 200)
	request(t, s, "PUT", "/chats/ab/messages/1/flags", "a", `{"pinned":true}`, 200)
	exec("INSERT INTO message_reactions VALUES(3,'a','👍',1),(1,'b','😂',1)")
	exec("INSERT INTO vault_notes(id,user_id,salt,iterations,nonce,ciphertext,created,updated) VALUES('v1','a','s',1,'n','c',1,1)")
	exec("INSERT INTO chat_prefs(user_id,chat_id,pinned) VALUES('a','ab',1),('b','ab',1)")
	exec("INSERT INTO user_blocks VALUES('a','c',1)")
	exec("INSERT INTO user_appearance VALUES('a','{}',1);INSERT INTO user_wallpapers VALUES('w1','a',X'00',1)")
	exec("INSERT INTO message_reminders VALUES('a',5,9999999999)")
	exec("INSERT INTO scheduled_messages(owner,id,chat_id,due,envelope,state,updated) VALUES('a','s1','ab',9999999999,'{}','pending',1)")
	exec("INSERT INTO outbox_outcomes(owner,operation,chat_id,state,message_id,created) VALUES('a','op1','ab','cancelled',NULL,1)")
	exec("INSERT INTO device_transfers(id,user_id,salt,iterations,nonce,ciphertext,sha256,created,expires) VALUES('t1','a','s',1,'n','c','h',1,9999999999)")
	exec("INSERT INTO private_reads VALUES('ab','a',3)")
	exec("INSERT INTO reports(id,message_id,reporter,reason) VALUES('r1',3,'a','spam')")
	exec("INSERT INTO key_backups VALUES('a','backup-device','sealed',1)")
	exec("INSERT INTO call_history VALUES('call1','ab','a','b','voice',unixepoch()-10,'missed')")
	// What a reset keeps.
	exec("INSERT INTO recovery VALUES('a','code-hash')")
	exec("INSERT INTO passkeys(id,user_id,public_key,created) VALUES('pk1','a',X'00',1)")
	exec("INSERT INTO user_devices(id,user_id,enc,sig,created,last_seen) VALUES('d1','a','enc','sig',1,1)")
	exec("INSERT INTO user_profiles(user_id,about,phone,location) VALUES('a','hello','123','here')")
	exec("INSERT INTO profile_photos VALUES('a','v1',X'00')")

	if callsOf(t, s, "a") != 1 || callsOf(t, s, "b") != 1 {
		t.Fatal("call history setup")
	}
	stream, release, _ := s.events.subscribe("a", true)
	defer release()

	request(t, s, "POST", "/account/reset", "a", resetBody, 204)

	// The other session is told to reload.
	if queue, _ := stream.drain(); len(queue) != 1 || queue[0].name != "reset" {
		t.Fatalf("events %v", queue)
	}
	// a's list is empty and a sees no messages.
	if list := chatIDs(t, s, "a"); len(list) != 0 {
		t.Fatalf("a still lists %v", list)
	}
	if rows := listFor(t, s, "a"); len(rows) != 0 {
		t.Fatalf("a still sees %v", rows)
	}
	// The private self chat had no other member: it is gone for good.
	if rowCount(t, s, "SELECT COUNT(*) FROM chats WHERE id=?", self) != 0 || rowCount(t, s, "SELECT COUNT(*) FROM messages WHERE id=6") != 0 {
		t.Fatal("self chat survived")
	}
	// b keeps the whole history, the chat, b's own star, reaction and prefs.
	rows := listFor(t, s, "b")
	for _, id := range []string{"1", "2", "3", "5"} {
		if rows[id] == nil {
			t.Fatalf("b lost message %s: %v", id, rows)
		}
	}
	if chatIDs(t, s, "b")["ab"] == nil || chatIDs(t, s, "b")["g1"] == nil {
		t.Fatal("b lost a chat")
	}
	if rowCount(t, s, "SELECT COUNT(*) FROM message_bookmarks WHERE user_id='b'") != 1 || rowCount(t, s, "SELECT COUNT(*) FROM message_reactions WHERE user_id='b'") != 1 || rowCount(t, s, "SELECT COUNT(*) FROM chat_prefs WHERE user_id='b'") != 1 {
		t.Fatal("b's own data was touched")
	}
	if rowCount(t, s, "SELECT COUNT(*) FROM message_pins") != 1 || fileGone(t, photo) {
		t.Fatal("the shared chat's pin or photo was removed while b still has it")
	}
	// The group: a is still a member (no "left" note for the others), its messages are hidden for a.
	if rowCount(t, s, "SELECT COUNT(*) FROM group_members WHERE chat_id='g1'") != 2 || rowCount(t, s, "SELECT COUNT(*) FROM messages WHERE chat_id='g1'") != 1 {
		t.Fatal("the group changed for the other members")
	}
	if rowCount(t, s, "SELECT COUNT(*) FROM message_hidden WHERE user_id='a' AND message_id=7") != 1 {
		t.Fatal("group message not hidden for a")
	}
	// c's chat with a stays for c.
	if rowCount(t, s, "SELECT COUNT(*) FROM messages WHERE chat_id='ac'") != 1 || chatIDs(t, s, "c")["ac"] == nil {
		t.Fatal("c lost the chat")
	}
	// Everything listed is gone for a.
	for _, q := range []string{
		"SELECT COUNT(*) FROM status_updates WHERE author='a'",
		"SELECT COUNT(*) FROM status_media WHERE author='a'",
		"SELECT COUNT(*) FROM user_stickers WHERE user_id='a'",
		"SELECT COUNT(*) FROM sticker_packs WHERE user_id='a'",
		"SELECT COUNT(*) FROM sticker_pack_items",
		"SELECT COUNT(*) FROM message_bookmarks WHERE user_id='a'",
		"SELECT COUNT(*) FROM message_reactions WHERE user_id='a'",
		"SELECT COUNT(*) FROM vault_notes WHERE user_id='a'",
		"SELECT COUNT(*) FROM chat_prefs WHERE user_id='a'",
		"SELECT COUNT(*) FROM user_blocks WHERE blocker='a'",
		"SELECT COUNT(*) FROM user_appearance WHERE user_id='a'",
		"SELECT COUNT(*) FROM user_wallpapers WHERE user_id='a'",
		"SELECT COUNT(*) FROM message_reminders WHERE owner='a'",
		"SELECT COUNT(*) FROM scheduled_messages WHERE owner='a'",
		"SELECT COUNT(*) FROM outbox_outcomes WHERE owner='a'",
		"SELECT COUNT(*) FROM device_transfers WHERE user_id='a'",
		"SELECT COUNT(*) FROM private_reads WHERE user_id='a'",
		"SELECT COUNT(*) FROM reports WHERE reporter='a'",
		"SELECT COUNT(*) FROM key_backups WHERE user_id='a'",
		"SELECT COUNT(*) FROM profile_photos WHERE user_id='a'",
	} {
		if n := rowCount(t, s, q); n != 0 {
			t.Errorf("%s = %d after reset", q, n)
		}
	}
	if !fileGone(t, status) {
		t.Error("status media file left on disk")
	}
	request(t, s, "GET", "/stickers/"+sticker, "a", "", 404)
	if callsOf(t, s, "a") != 0 || callsOf(t, s, "b") != 1 {
		t.Fatal("call history: a should see none, b keeps the call")
	}
	// The profile keeps name, email and other fields; about is cleared.
	var about, phone, name, email string
	if err := s.db.QueryRow("SELECT p.about,p.phone,u.name,u.email FROM user_profiles p JOIN users u ON u.id=p.user_id WHERE u.id='a'").Scan(&about, &phone, &name, &email); err != nil || about != "" || phone != "123" || name != "a" || email != "a@example.test" {
		t.Fatalf("profile %q %q %q %q %v", about, phone, name, email, err)
	}
	// Kept: sign-in, passkeys, recovery code, sessions, linked devices.
	if rowCount(t, s, "SELECT COUNT(*) FROM recovery WHERE user_id='a'") != 1 || rowCount(t, s, "SELECT COUNT(*) FROM passkeys WHERE user_id='a'") != 1 || rowCount(t, s, "SELECT COUNT(*) FROM user_devices WHERE user_id='a' AND revoked=0") != 1 {
		t.Fatal("reset removed sign-in data")
	}
	request(t, s, "GET", "/auth/get-session", "a", "", 200)
	request(t, s, "POST", "/auth/login", "", `{"email":"a@example.test","password":"alpha-password-1"}`, 200)

	// A new message brings a chat back to a's list.
	request(t, s, "POST", "/chats/ac/messages", "c", `{"text":"still there?"}`, 201)
	if c := chatIDs(t, s, "a")["ac"]; c == nil || c["lastMessage"] != "still there?" {
		t.Fatalf("ac after a new message: %v", c)
	}

	// Once b resets too, the direct chat is deleted for good, with its files and the shared call.
	setPassword(t, s, "b", "alpha-password-1")
	request(t, s, "POST", "/account/reset", "b", resetBody, 204)
	if rowCount(t, s, "SELECT COUNT(*) FROM chats WHERE id='ab'") != 0 || rowCount(t, s, "SELECT COUNT(*) FROM messages WHERE chat_id='ab'") != 0 || rowCount(t, s, "SELECT COUNT(*) FROM message_pins") != 0 || rowCount(t, s, "SELECT COUNT(*) FROM message_attachments") != 0 {
		t.Fatal("chat ab should be gone for good")
	}
	if !fileGone(t, photo) {
		t.Fatal("photo file of the deleted chat left on disk")
	}
	if rowCount(t, s, "SELECT COUNT(*) FROM call_history WHERE id='call1'") != 0 {
		t.Fatal("call cleared by both should be deleted")
	}
	// The group is never deleted, even when everyone reset.
	if rowCount(t, s, "SELECT COUNT(*) FROM chats WHERE id='g1'") != 1 {
		t.Fatal("group deleted")
	}
	// c is untouched by both resets.
	if rowCount(t, s, "SELECT COUNT(*) FROM messages WHERE chat_id='ac'") != 2 {
		t.Fatal("c's chat changed")
	}
}

func TestAccountResetChecksPasswordAndConfirm(t *testing.T) {
	s := fixture(t)
	setPassword(t, s, "a", "alpha-password-1")
	if _, err := s.db.Exec("INSERT INTO vault_notes(id,user_id,salt,iterations,nonce,ciphertext,created,updated) VALUES('v1','a','s',1,'n','c',1,1)"); err != nil {
		t.Fatal(err)
	}
	request(t, s, "POST", "/account/reset", "", resetBody, 401)
	for _, body := range []string{`{"password":"alpha-password-1"}`, `{"password":"alpha-password-1","confirm":"reset"}`, `{"password":"alpha-password-1","confirm":""}`} {
		if w := request(t, s, "POST", "/account/reset", "a", body, 400); !strings.Contains(w.Body.String(), "CONFIRM_REQUIRED") {
			t.Fatal(w.Body.String())
		}
	}
	request(t, s, "POST", "/account/reset", "a", `{"password":"x","confirm":"RESET","extra":1}`, 400)
	for _, body := range []string{`{"password":"wrong-password","confirm":"RESET"}`, `{"password":"","confirm":"RESET"}`} {
		if w := request(t, s, "POST", "/account/reset", "a", body, 403); !strings.Contains(w.Body.String(), "WRONG_PASSWORD") {
			t.Fatal(w.Body.String())
		}
	}
	if rowCount(t, s, "SELECT COUNT(*) FROM vault_notes") != 1 {
		t.Fatal("a refused reset deleted data")
	}
}

func TestAccountResetSharesTheSignInRateLimit(t *testing.T) {
	s := fixture(t)
	setPassword(t, s, "a", "alpha-password-1")
	// Failed sign-ins fill the same bucket a reset uses.
	for i := 0; i < 10; i++ {
		request(t, s, "POST", "/auth/login", "", `{"email":"a@example.test","password":"wrong-password"}`, 401)
	}
	request(t, s, "POST", "/account/reset", "a", resetBody, 429)

	s2 := fixture(t)
	setPassword(t, s2, "a", "alpha-password-1")
	for i := 0; i < 10; i++ {
		request(t, s2, "POST", "/account/reset", "a", `{"password":"wrong-password","confirm":"RESET"}`, 403)
	}
	request(t, s2, "POST", "/account/reset", "a", resetBody, 429)
	request(t, s2, "POST", "/auth/login", "", `{"email":"a@example.test","password":"alpha-password-1"}`, 429)
}

func TestAccountResetChatComesBackWhenStartedAgain(t *testing.T) {
	s := fixture(t)
	setPassword(t, s, "b", "alpha-password-1")
	request(t, s, "POST", "/account/reset", "b", resetBody, 204)
	if list := chatIDs(t, s, "b"); len(list) != 0 {
		t.Fatalf("b still lists %v", list)
	}
	request(t, s, "POST", "/chats", "b", `{"email":"a@example.test"}`, 200)
	if chatIDs(t, s, "b")["ab"] == nil {
		t.Fatal("starting the chat again should list it")
	}
	if rows := listFor(t, s, "b"); len(rows) != 0 {
		t.Fatalf("old history came back: %v", rows)
	}
	if rows := listFor(t, s, "a"); len(rows) != 4 {
		t.Fatalf("a's history changed: %v", rows)
	}
}
