package main

import (
	"bytes"
	"context"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
	"time"
)

var pngHead = []byte("\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR\x00\x00\x00\x01\x00\x00\x00\x01\x08\x06\x00\x00\x00")

func mediaOf(t *testing.T, s *server, messageID string) (id, mime string, size int64) {
	t.Helper()
	err := s.db.QueryRow("SELECT m.id,m.mime,m.size FROM media m JOIN message_attachments a ON a.media_id=m.id WHERE a.message_id=?", messageID).Scan(&id, &mime, &size)
	if err != nil {
		t.Fatalf("media row for %s: %v", messageID, err)
	}
	return
}

func TestMediaStoredOnDisk(t *testing.T) {
	s := fixture(t)
	body := append(append([]byte{}, pngHead...), bytes.Repeat([]byte("x"), 1000)...)
	w := request(t, s, "POST", "/chats/ab/attachments?name=photo.png", "a", string(body), 201)
	var out struct {
		ID         string
		Attachment struct {
			Mime string
			Size int64
		}
	}
	json.Unmarshal(w.Body.Bytes(), &out)
	if out.Attachment.Mime != "image/png" || out.Attachment.Size != int64(len(body)) {
		t.Fatalf("upload response %+v", out)
	}
	id, mime, size := mediaOf(t, s, out.ID)
	if mime != "image/png" || size != int64(len(body)) {
		t.Fatalf("media row %s %d", mime, size)
	}
	if got, err := os.ReadFile(s.mediaPath(id)); err != nil || !bytes.Equal(got, body) {
		t.Fatalf("file on disk: %v", err)
	}
	var blob int
	s.db.QueryRow("SELECT length(data) FROM message_attachments WHERE message_id=?", out.ID).Scan(&blob)
	if blob != 0 {
		t.Fatal("attachment bytes still stored in the database")
	}

	// The message list reports size and type from the media table.
	list := request(t, s, "GET", "/chats/ab/messages", "b", "", 200)
	var rows []map[string]any
	json.Unmarshal(list.Body.Bytes(), &rows)
	att, _ := rows[len(rows)-1]["attachment"].(map[string]any)
	if att["mime"] != "image/png" || att["size"] != float64(len(body)) {
		t.Fatalf("listed attachment %v", att)
	}

	// Range requests, for seeking in video later.
	path := "/chats/ab/messages/" + out.ID + "/attachment"
	r := httptest.NewRequest("GET", path, nil)
	r.AddCookie(&http.Cookie{Name: "bliss_session", Value: "b"})
	r.Header.Set("Range", "bytes=0-7")
	rw := httptest.NewRecorder()
	s.routes().ServeHTTP(rw, r)
	if rw.Code != 206 || !bytes.Equal(rw.Body.Bytes(), body[:8]) || rw.Header().Get("Content-Type") != "application/octet-stream" {
		t.Fatalf("range: %d %q %s", rw.Code, rw.Body.Bytes(), rw.Header().Get("Content-Type"))
	}

	// Deleting keeps the file for the restore window; purge removes file and row.
	request(t, s, "DELETE", "/chats/ab/messages/"+out.ID, "a", "", 200)
	s.sweepMedia(context.Background())
	if _, err := os.Stat(s.mediaPath(id)); err != nil {
		t.Fatal("file removed before the restore window ended")
	}
	s.db.Exec("UPDATE messages SET deleted_at=0 WHERE id=?", out.ID)
	if _, err := s.purgeDeleted(context.Background()); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(s.mediaPath(id)); !os.IsNotExist(err) {
		t.Fatal("file survived delete and sweep")
	}
	var n int
	s.db.QueryRow("SELECT COUNT(*) FROM media WHERE id=?", id).Scan(&n)
	if n != 0 {
		t.Fatal("media row survived sweep")
	}
}

func TestMediaMigrationFromBlobs(t *testing.T) {
	s := fixture(t)
	if _, err := s.db.Exec("INSERT INTO message_attachments(message_id,name,data) VALUES(2,'notes.txt',?)", []byte("legacy bytes")); err != nil {
		t.Fatal(err)
	}
	if err := s.migrateMedia(context.Background()); err != nil {
		t.Fatal(err)
	}
	id, mime, size := mediaOf(t, s, "2")
	if mime != "text/plain" || size != 12 {
		t.Fatalf("migrated %s %d", mime, size)
	}
	var owner string
	s.db.QueryRow("SELECT owner FROM media WHERE id=?", id).Scan(&owner)
	if owner != "a" {
		t.Fatalf("owner %q", owner)
	}
	if got := request(t, s, "GET", "/chats/ab/messages/2/attachment", "b", "", 200); got.Body.String() != "legacy bytes" {
		t.Fatalf("download after migration %q", got.Body.String())
	}
	if err := s.migrateMedia(context.Background()); err != nil {
		t.Fatal("second run", err)
	}
	var count int
	s.db.QueryRow("SELECT COUNT(*) FROM media").Scan(&count)
	if count != 1 {
		t.Fatalf("migration not idempotent: %d media rows", count)
	}
}

func TestMediaSweepOrphansAndQuota(t *testing.T) {
	s := fixture(t)
	old := filepath.Join(s.mediaDir, "ab", "ab"+string(bytes.Repeat([]byte("0"), 30)))
	fresh := filepath.Join(s.mediaDir, "cd", "cd"+string(bytes.Repeat([]byte("0"), 30)))
	tmp := filepath.Join(s.mediaDir, "tmp", "up-1")
	for _, p := range []string{old, fresh, tmp} {
		os.MkdirAll(filepath.Dir(p), 0o700)
		os.WriteFile(p, []byte("x"), 0o600)
	}
	past := time.Now().Add(-2 * orphanAge)
	os.Chtimes(old, past, past)
	os.Chtimes(tmp, past, past)
	s.sweepMedia(context.Background())
	if _, err := os.Stat(old); !os.IsNotExist(err) {
		t.Fatal("old orphan kept")
	}
	if _, err := os.Stat(tmp); !os.IsNotExist(err) {
		t.Fatal("stale temp file kept")
	}
	if _, err := os.Stat(fresh); err != nil {
		t.Fatal("fresh file (upload may be committing) was removed")
	}

	// Quota counts stored media by owner.
	s.db.Exec("INSERT INTO media(id,owner,mime,size,sha256,created) VALUES(?,?,?,?,?,?)", "ef"+string(bytes.Repeat([]byte("0"), 30)), "a", "text/plain", maxUserAttachments-2, "", 0)
	s.db.Exec("INSERT INTO message_attachments(message_id,name,data,media_id) VALUES(1,'big',X'',?)", "ef"+string(bytes.Repeat([]byte("0"), 30)))
	request(t, s, "POST", "/chats/ab/attachments?name=x.txt", "a", "hello", 413)
	request(t, s, "POST", "/chats/ab/attachments?name=x.txt", "b", "hello", 201)
}

func TestSniffMIME(t *testing.T) {
	for name, c := range map[string]struct {
		head []byte
		want string
	}{
		"a.png":   {pngHead, "image/png"},
		"a.jpg":   {pngHead, "image/png"}, // content wins over the extension
		"v.m4a":   {[]byte("\x00\x00\x00\x18ftypM4A \x00\x00\x00\x00mp42isom"), "audio/mp4"},
		"x.docx":  {[]byte("PK\x03\x04"), "application/vnd.openxmlformats-officedocument.wordprocessingml.document"},
		"x.bin":   {[]byte{0, 1, 2, 3}, "application/octet-stream"},
		"evil.js": {[]byte("<html><script>"), "text/html"},
	} {
		if got := sniffMIME(c.head, name); got != c.want {
			t.Errorf("%s: %s, want %s", name, got, c.want)
		}
	}
}
