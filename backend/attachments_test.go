package main

import (
	"bytes"
	"context"
	"encoding/base64"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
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

func TestAttachmentCaption(t *testing.T) {
	s := fixture(t)
	path := "/chats/ab/attachments?name=photo.png"
	photo := pngBytes(t, 12, 12)
	var initial int
	if err := s.db.QueryRow("SELECT COUNT(*) FROM messages WHERE chat_id='ab'").Scan(&initial); err != nil {
		t.Fatal(err)
	}
	encode := func(text string) string { return base64.RawURLEncoding.EncodeToString([]byte(text)) }
	uploadCaption := func(uid, path, header string, want int) *httptest.ResponseRecorder {
		t.Helper()
		r := httptest.NewRequest("POST", path, bytes.NewReader(photo))
		r.Header.Set("Content-Type", "application/octet-stream")
		if header != "" {
			r.Header.Set("X-Bliss-Caption", header)
		}
		r.AddCookie(&http.Cookie{Name: "bliss_session", Value: uid})
		w := httptest.NewRecorder()
		s.routes().ServeHTTP(w, r)
		if w.Code != want {
			t.Fatalf("caption upload: got %d want %d: %s", w.Code, want, w.Body.String())
		}
		return w
	}
	caption := "Hello 👋\nA photo caption"
	uploadCaption("c", path, encode(caption), 404)
	uploadCaption("a", path, "not valid!", 400)
	uploadCaption("a", path, encode(strings.Repeat("x", maxAttachmentCaption+1)), 400)
	uploadCaption("a", path, encode(string([]byte{0xff})), 400)
	uploadCaption("a", path, encode("a\x00b"), 400)
	uploadCaption("a", path+"&viewOnce=1", encode(caption), 400)
	uploadCaption("a", path, "", 201)
	uploadCaption("a", path, encode("  "+caption+"  "), 201)
	var rows []struct {
		Text string
		Attachment map[string]any
	}
	w := request(t, s, "GET", "/chats/ab/messages", "b", "", 200)
	if err := json.Unmarshal(w.Body.Bytes(), &rows); err != nil || len(rows) != initial+2 {
		t.Fatalf("expected exactly two new messages: %s", w.Body.String())
	}
	if rows[initial].Text != "Attachment: photo.png" || rows[initial+1].Text != caption || rows[initial+1].Attachment["name"] != "photo.png" {
		t.Fatalf("caption should be on the same attachment message: %#v", rows)
	}
	if _, err := s.db.Exec("INSERT INTO chat_e2ee(chat_id,since) VALUES('ab',unixepoch())"); err != nil {
		t.Fatal(err)
	}
	uploadCaption("a", path, encode(caption), 400)
	var count int
	if err := s.db.QueryRow("SELECT COUNT(*) FROM messages WHERE chat_id='ab'").Scan(&count); err != nil || count != initial+2 {
		t.Fatalf("rejected caption requests committed messages: count=%d err=%v", count, err)
	}
}

// Switch the chat to encrypted when the handler starts reading the file,
// after its initial encrypted-mode guard but before its write transaction.
type captionTransitionReader struct {
	reader *bytes.Reader
	beforeRead func()
}

func (r *captionTransitionReader) Read(p []byte) (int, error) {
	if r.beforeRead != nil {
		r.beforeRead()
		r.beforeRead = nil
	}
	return r.reader.Read(p)
}

func TestAttachmentCaptionEncryptionTransition(t *testing.T) {
	s := fixture(t)
	photo := pngBytes(t, 12, 12)
	caption := "must not persist"
	body := &captionTransitionReader{reader: bytes.NewReader(photo), beforeRead: func() {
		if _, err := s.db.Exec("INSERT INTO chat_e2ee(chat_id,since) VALUES('ab',unixepoch())"); err != nil {
			t.Fatal(err)
		}
	}}
	r := httptest.NewRequest("POST", "/chats/ab/attachments?name=photo.png", body)
	r.Header.Set("Content-Type", "application/octet-stream")
	r.Header.Set("X-Bliss-Caption", base64.RawURLEncoding.EncodeToString([]byte(caption)))
	r.AddCookie(&http.Cookie{Name: "bliss_session", Value: "a"})
	w := httptest.NewRecorder()
	s.routes().ServeHTTP(w, r)
	if w.Code != 400 || !strings.Contains(w.Body.String(), "E2EE_REQUIRED") {
		t.Fatalf("expected recheck at commit: %d %s", w.Code, w.Body.String())
	}
	var count int
	if err := s.db.QueryRow("SELECT COUNT(*) FROM messages WHERE body=?", caption).Scan(&count); err != nil || count != 0 {
		t.Fatalf("plaintext caption committed: count=%d err=%v", count, err)
	}
}
