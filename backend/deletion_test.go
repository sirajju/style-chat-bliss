package main

import (
	"context"
	"encoding/json"
	"os"
	"strings"
	"testing"
	"time"
)

func listFor(t *testing.T, s *server, uid string) map[string]map[string]any {
	t.Helper()
	w := request(t, s, "GET", "/chats/ab/messages", uid, "", 200)
	var rows []map[string]any
	if err := json.Unmarshal(w.Body.Bytes(), &rows); err != nil {
		t.Fatal(err)
	}
	byID := map[string]map[string]any{}
	for _, r := range rows {
		byID[r["id"].(string)] = r
	}
	return byID
}

func sendText(t *testing.T, s *server, uid, text string) string {
	t.Helper()
	w := request(t, s, "POST", "/chats/ab/messages", uid, `{"text":"`+text+`"}`, 201)
	var out struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &out)
	return out.ID
}

func TestDeleteForEveryoneTombstoneAndRestore(t *testing.T) {
	s := fixture(t)
	b, rb, _ := s.events.subscribe("b", true)
	defer rb()
	id := sendText(t, s, "a", "secret plan")
	b.drain()

	request(t, s, "DELETE", "/chats/ab/messages/"+id, "b", "", 404) // only the sender
	w := request(t, s, "DELETE", "/chats/ab/messages/"+id, "a", "", 200)
	var del struct{ RestorableUntil int64 }
	json.Unmarshal(w.Body.Bytes(), &del)
	if left := del.RestorableUntil - time.Now().Unix(); left < restoreWindowSeconds-5 || left > restoreWindowSeconds {
		t.Fatalf("restorableUntil %d", del.RestorableUntil)
	}
	if e := nextEvent(t, b); e.Op != "delete" || e.Message["deleted"] != true || e.Message["text"] != "" {
		t.Fatalf("recipient event %+v", e)
	}

	forB, forA := listFor(t, s, "b")[id], listFor(t, s, "a")[id]
	if forB["deleted"] != true || forB["text"] != "" || forB["restorableUntil"] != nil {
		t.Fatalf("recipient tombstone %v", forB)
	}
	if forA["deleted"] != true || forA["restorableUntil"] == nil {
		t.Fatalf("sender tombstone %v", forA)
	}
	request(t, s, "DELETE", "/chats/ab/messages/"+id, "a", "", 404) // already deleted
	request(t, s, "PATCH", "/chats/ab/messages/"+id, "a", `{"text":"x"}`, 404)

	request(t, s, "POST", "/chats/ab/messages/"+id+"/restore", "b", "", 404)
	request(t, s, "POST", "/chats/ab/messages/"+id+"/restore", "a", "", 200)
	if e := nextEvent(t, b); e.Op != "restore" || e.Message["text"] != "secret plan" || e.Message["restored"] != true {
		t.Fatalf("restore event %+v", e)
	}
	if m := listFor(t, s, "b")[id]; m["text"] != "secret plan" || m["restored"] != true || m["deleted"] != nil {
		t.Fatalf("restored message %v", m)
	}
	request(t, s, "POST", "/chats/ab/messages/"+id+"/restore", "a", "", 404)

	// Past the restore window the message can no longer come back.
	request(t, s, "DELETE", "/chats/ab/messages/"+id, "a", "", 200)
	s.db.Exec("UPDATE messages SET deleted_at=? WHERE id=?", time.Now().Unix()-restoreWindowSeconds-1, id)
	request(t, s, "POST", "/chats/ab/messages/"+id+"/restore", "a", "", 404)
	if m := listFor(t, s, "a")[id]; m["restorableUntil"] != nil {
		t.Fatalf("expired tombstone still offers restore %v", m)
	}
}

func TestDeleteForEveryoneWindow(t *testing.T) {
	s := fixture(t)
	id := sendText(t, s, "a", "old news")
	s.db.Exec("UPDATE messages SET created=? WHERE id=?", time.Now().Unix()-deleteWindowSeconds-1, id)
	w := request(t, s, "DELETE", "/chats/ab/messages/"+id, "a", "", 403)
	if !json.Valid(w.Body.Bytes()) || !strings.Contains(w.Body.String(), "DELETE_WINDOW_EXPIRED") {
		t.Fatalf("body %s", w.Body.String())
	}
	request(t, s, "DELETE", "/chats/ab/messages/"+id+"?scope=me", "a", "", 200) // no limit for me
}

func TestDeleteForMe(t *testing.T) {
	s := fixture(t)
	a, ra, _ := s.events.subscribe("a", true)
	defer ra()
	b, rb, _ := s.events.subscribe("b", true)
	defer rb()
	request(t, s, "DELETE", "/chats/ab/messages/1?scope=me", "c", "", 404) // not a member
	request(t, s, "DELETE", "/chats/ab/messages/4?scope=me", "b", "", 404) // other chat
	request(t, s, "DELETE", "/chats/ab/messages/1?scope=me", "b", "", 200) // someone else's message
	request(t, s, "DELETE", "/chats/ab/messages/1?scope=me", "b", "", 200) // idempotent
	if e := nextEvent(t, b); e.Op != "hide" || e.ID != "1" {
		t.Fatalf("hide event %+v", e)
	}
	if q, dirty := a.drain(); len(q) != 0 || dirty {
		t.Fatal("delete for me must not notify the other side")
	}
	if _, ok := listFor(t, s, "b")["1"]; ok {
		t.Fatal("hidden message still listed for b")
	}
	if m := listFor(t, s, "a")["1"]; m["text"] != "one" {
		t.Fatal("delete for me changed a's view")
	}
}

func TestPurgeAfterRestoreWindow(t *testing.T) {
	s := fixture(t)
	w := request(t, s, "POST", "/chats/ab/attachments?name=keep.txt", "a", "private bytes", 201)
	var up struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &up)
	mediaID, _, _ := mediaOf(t, s, up.ID)
	request(t, s, "PUT", "/chats/ab/messages/"+up.ID+"/flags", "a", `{"pinned":true}`, 200)
	request(t, s, "PUT", "/chats/ab/messages/"+up.ID+"/flags", "b", `{"bookmarked":true}`, 200)
	reply := sendText(t, s, "b", "quoting")
	s.db.Exec("INSERT INTO message_replies VALUES(?,?)", up.ID, 1)
	request(t, s, "DELETE", "/chats/ab/messages/"+up.ID, "a", "", 200)

	// Inside the window nothing is erased.
	if n, _ := s.purgeDeleted(context.Background()); n != 0 {
		t.Fatalf("purged %d inside the window", n)
	}
	// Legacy rows deleted before deleted_at existed are purged at once.
	s.db.Exec("UPDATE messages SET deleted=1,deleted_at=NULL WHERE id=2")
	s.db.Exec("UPDATE messages SET deleted_at=? WHERE id=?", time.Now().Unix()-restoreWindowSeconds, up.ID)
	if n, err := s.purgeDeleted(context.Background()); err != nil || n != 2 {
		t.Fatalf("purged %d, %v", n, err)
	}
	var body string
	var purged, attachments, pins, bookmarks, replies int
	s.db.QueryRow("SELECT body,purged FROM messages WHERE id=?", up.ID).Scan(&body, &purged)
	s.db.QueryRow("SELECT (SELECT COUNT(*) FROM message_attachments WHERE message_id=?1),(SELECT COUNT(*) FROM message_pins WHERE message_id=?1),(SELECT COUNT(*) FROM message_bookmarks WHERE message_id=?1),(SELECT COUNT(*) FROM message_replies WHERE message_id=?1)", up.ID).Scan(&attachments, &pins, &bookmarks, &replies)
	if body != "" || purged != 1 || attachments+pins+bookmarks+replies != 0 {
		t.Fatalf("not erased: body=%q purged=%d att=%d pins=%d bm=%d replies=%d", body, purged, attachments, pins, bookmarks, replies)
	}
	if _, err := os.Stat(s.mediaPath(mediaID)); !os.IsNotExist(err) {
		t.Fatal("media file survived purge")
	}
	var legacy string
	s.db.QueryRow("SELECT body FROM messages WHERE id=2").Scan(&legacy)
	if legacy != "" {
		t.Fatal("legacy deleted text survived purge")
	}
	request(t, s, "POST", "/chats/ab/messages/"+up.ID+"/restore", "a", "", 404)
	if m := listFor(t, s, "b")[up.ID]; m["deleted"] != true || m["attachment"] != nil {
		t.Fatalf("tombstone after purge %v", m)
	}
	if m := listFor(t, s, "b")[reply]; m["text"] != "quoting" {
		t.Fatal("unrelated message affected")
	}
	if n, _ := s.purgeDeleted(context.Background()); n != 0 {
		t.Fatal("purge not idempotent")
	}
}

func TestModerationRemovalNotRestorable(t *testing.T) {
	s := fixture(t)
	id := sendText(t, s, "a", "reported")
	s.db.Exec("UPDATE messages SET deleted=1,deleted_at=unixepoch(),deleted_by=? WHERE id=?", moderationRemoval, id)
	if m := listFor(t, s, "a")[id]; m["removedByAdmin"] != true || m["restorableUntil"] != nil {
		t.Fatalf("moderation tombstone %v", m)
	}
	request(t, s, "POST", "/chats/ab/messages/"+id+"/restore", "a", "", 404)
}
