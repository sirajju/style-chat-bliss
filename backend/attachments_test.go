package main

import (
	"context"
	"encoding/json"
	"testing"
)

func TestAttachmentAccess(t *testing.T) {
	s := fixture(t)
	p := "/chats/ab/attachments?name=hello.txt"
	request(t, s, "POST", p, "c", "hello", 404)
	request(t, s, "POST", p, "a", "", 400)
	w := request(t, s, "POST", p, "a", "hello", 201)
	var out struct{ ID string }
	if json.Unmarshal(w.Body.Bytes(), &out) != nil || out.ID == "" {
		t.Fatal("missing attachment message")
	}
	path := "/chats/ab/messages/" + out.ID + "/attachment"
	if got := request(t, s, "GET", path, "b", "", 200); got.Body.String() != "hello" || got.Header().Get("Content-Type") != "application/octet-stream" {
		t.Fatal("unexpected download")
	}
	request(t, s, "GET", path, "c", "", 404)
	request(t, s, "GET", "/chats/ac/messages/"+out.ID+"/attachment", "a", "", 404)
	request(t, s, "DELETE", "/chats/ab/messages/"+out.ID, "a", "", 200)
	request(t, s, "GET", path, "b", "", 404)
	var count int
	if err := s.db.QueryRow("SELECT COUNT(*) FROM message_attachments WHERE message_id=?", out.ID).Scan(&count); err != nil || count != 1 {
		t.Fatalf("attachment must survive until purge: count=%d err=%v", count, err)
	}
	s.db.Exec("UPDATE messages SET deleted_at=0 WHERE id=?", out.ID)
	if _, err := s.purgeDeleted(context.Background()); err != nil {
		t.Fatal(err)
	}
	if err := s.db.QueryRow("SELECT COUNT(*) FROM message_attachments WHERE message_id=?", out.ID).Scan(&count); err != nil || count != 0 {
		t.Fatalf("attachment not reclaimed by purge: count=%d err=%v", count, err)
	}
}

func TestAttachmentTransferLimit(t *testing.T) {
	s := fixture(t)
	for i := 0; i < cap(attachmentSlots); i++ {
		attachmentSlots <- struct{}{}
	}
	defer func() {
		for i := 0; i < cap(attachmentSlots); i++ {
			releaseAttachment()
		}
	}()
	request(t, s, "POST", "/chats/ab/attachments?name=x.txt", "a", "hello", 429)
	request(t, s, "GET", "/chats/ab/messages/1/attachment", "b", "", 429)
}
