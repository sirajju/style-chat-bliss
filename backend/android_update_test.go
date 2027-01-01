package main

import (
	"bytes"
	"errors"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

type pushes struct {
	status int
	sent   []string
}

func (p *pushes) RoundTrip(r *http.Request) (*http.Response, error) {
	if r.URL.Host != "fcm.googleapis.com" {
		return nil, errors.New("unexpected host")
	}
	body, _ := io.ReadAll(r.Body)
	p.sent = append(p.sent, string(body))
	return &http.Response{StatusCode: p.status, Header: http.Header{}, Body: io.NopCloser(bytes.NewReader([]byte("{}")))}, nil
}

func TestAndroidUpdatePush(t *testing.T) {
	s := fixture(t)
	dir := t.TempDir()
	t.Setenv("BLISS_DB", filepath.Join(dir, "bliss.db"))
	fcm := &pushes{status: 200}
	s.fcm = &fcmTransport{project: "test-project", client: &http.Client{Transport: fcm}, access: "x", expires: time.Now().Add(time.Hour)}
	publish := func(version string) {
		t.Helper()
		for name, text := range map[string]string{"bliss.apk": "PK " + version, "bliss.apk.version": version} {
			if err := os.WriteFile(filepath.Join(dir, name), []byte(text), 0o600); err != nil {
				t.Fatal(err)
			}
		}
	}
	queued := func() (n int) {
		t.Helper()
		if err := s.db.QueryRow("SELECT count(*) FROM android_update_jobs").Scan(&n); err != nil {
			t.Fatal(err)
		}
		return n
	}
	for _, id := range []string{"a", "b"} {
		if _, err := s.db.Exec("INSERT INTO android_push_devices VALUES(?,?,?)", digest(id), "token-"+id, "binding-"+id); err != nil {
			t.Fatal(err)
		}
	}
	s.announceAndroidUpdate() // no APK at all
	publish("1.0.1 45")
	s.announceAndroidUpdate()
	if queued() != 0 {
		t.Fatal("what was already offered is not news")
	}
	publish("1.0.2 46")
	s.announceAndroidUpdate()
	s.announceAndroidUpdate()
	if queued() != 2 {
		t.Fatalf("one push per phone, got %d", queued())
	}
	for s.sendNextAndroidUpdate() {
	}
	s.announceAndroidUpdate()
	if len(fcm.sent) != 2 || queued() != 0 {
		t.Fatalf("sent %d, left %d", len(fcm.sent), queued())
	}
	if !strings.Contains(fcm.sent[0], `"kind":"update"`) || !strings.Contains(fcm.sent[0], `"priority":"high"`) || !strings.Contains(strings.Join(fcm.sent, ""), "binding-b") {
		t.Fatal(fcm.sent[0])
	}
	// Firebase is down: kept for another try, not sent again at once.
	fcm.status = 503
	publish("1.0.3 47")
	s.announceAndroidUpdate()
	for s.sendNextAndroidUpdate() {
	}
	if len(fcm.sent) != 4 || queued() != 2 {
		t.Fatalf("sent %d, left %d", len(fcm.sent), queued())
	}
	// Signing out takes the phone off the list.
	if _, err := s.db.Exec("DELETE FROM sessions WHERE hash=?", digest("a")); err != nil {
		t.Fatal(err)
	}
	if queued() != 1 {
		t.Fatal("a signed-out phone is still queued")
	}
}

// A slow phone must get the whole app even though other answers are cut off after the server's write timeout.
func TestAndroidDownloadOutlivesTheWriteTimeout(t *testing.T) {
	dir := t.TempDir()
	t.Setenv("BLISS_DB", filepath.Join(dir, "bliss.db"))
	size := 24 << 20
	if err := os.WriteFile(filepath.Join(dir, "bliss.apk"), make([]byte, size), 0o600); err != nil {
		t.Fatal(err)
	}
	srv := httptest.NewUnstartedServer(http.HandlerFunc(serveAndroidApp))
	srv.Config.WriteTimeout = 200 * time.Millisecond
	srv.Start()
	defer srv.Close()
	r, err := http.Get(srv.URL)
	if err != nil {
		t.Fatal(err)
	}
	defer r.Body.Close()
	time.Sleep(600 * time.Millisecond)
	if n, err := io.Copy(io.Discard, r.Body); err != nil || n != int64(size) {
		t.Fatalf("got %d of %d: %v", n, size, err)
	}
}
