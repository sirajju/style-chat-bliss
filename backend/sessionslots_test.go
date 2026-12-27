package main

import (
	"bufio"
	"encoding/json"
	"io"
	"net/http"
	"net/http/cookiejar"
	"net/http/httptest"
	"net/url"
	"strings"
	"testing"
	"time"

	"golang.org/x/crypto/bcrypt"
)

// setPassword gives a fixture user a real (fast) password hash.
func setPassword(t *testing.T, s *server, id, password string) {
	t.Helper()
	hash, err := bcrypt.GenerateFromPassword([]byte(password), bcrypt.MinCost)
	if err != nil {
		t.Fatal(err)
	}
	if _, err := s.db.Exec("UPDATE users SET password=? WHERE id=?", hash, id); err != nil {
		t.Fatal(err)
	}
}

type slotBrowser struct {
	t      *testing.T
	srv    *httptest.Server
	client *http.Client
	jar    *cookiejar.Jar
}

func newSlotBrowser(t *testing.T, s *server) *slotBrowser {
	t.Helper()
	srv := httptest.NewServer(s.routes())
	t.Cleanup(srv.Close)
	jar, err := cookiejar.New(nil)
	if err != nil {
		t.Fatal(err)
	}
	return &slotBrowser{t: t, srv: srv, client: &http.Client{Jar: jar, Timeout: 10 * time.Second}, jar: jar}
}

// do sends a request; slot "" sends no X-Bliss-Account header.
func (b *slotBrowser) do(method, path, slot, body string, want int) (*http.Response, string) {
	b.t.Helper()
	req, err := http.NewRequest(method, b.srv.URL+path, strings.NewReader(body))
	if err != nil {
		b.t.Fatal(err)
	}
	if body != "" {
		req.Header.Set("Content-Type", "application/json")
	}
	if slot != "" {
		req.Header.Set("X-Bliss-Account", slot)
	}
	res, err := b.client.Do(req)
	if err != nil {
		b.t.Fatal(err)
	}
	defer res.Body.Close()
	data, _ := io.ReadAll(res.Body)
	if res.StatusCode != want {
		b.t.Fatalf("%s %s slot %q: got %d want %d: %s", method, path, slot, res.StatusCode, want, data)
	}
	return res, string(data)
}

func (b *slotBrowser) whoami(path, slot string) string {
	b.t.Helper()
	_, body := b.do("GET", path, slot, "", 200)
	var u user
	if err := json.Unmarshal([]byte(body), &u); err != nil {
		b.t.Fatal(err)
	}
	return u.ID
}

func setCookieNames(res *http.Response) []string {
	var names []string
	for _, c := range res.Cookies() {
		names = append(names, c.Name)
	}
	return names
}

func TestSessionSlotsTwoAccountsInOneJar(t *testing.T) {
	s := fixture(t)
	setPassword(t, s, "a", "alpha-password-1")
	setPassword(t, s, "b", "bravo-password-2")
	b := newSlotBrowser(t, s)

	res, _ := b.do("POST", "/auth/login", "", `{"email":"a@example.test","password":"alpha-password-1"}`, 200)
	if names := setCookieNames(res); len(names) != 1 || names[0] != "bliss_session" {
		t.Fatalf("slot 0 cookies %v", names)
	}
	res, _ = b.do("POST", "/auth/login", "1", `{"email":"b@example.test","password":"bravo-password-2"}`, 200)
	cookies := res.Cookies()
	if len(cookies) != 1 || cookies[0].Name != "bliss_session_1" || !cookies[0].HttpOnly || cookies[0].Path != "/" || cookies[0].MaxAge != int(sessionLifetime/time.Second) {
		t.Fatalf("slot 1 cookie %+v", cookies)
	}
	u, _ := url.Parse(b.srv.URL)
	jarNames := map[string]bool{}
	for _, c := range b.jar.Cookies(u) {
		jarNames[c.Name] = true
	}
	if !jarNames["bliss_session"] || !jarNames["bliss_session_1"] {
		t.Fatalf("jar %v", jarNames)
	}

	// Each request sees the account of its slot.
	if id := b.whoami("/auth/get-session", ""); id != "a" {
		t.Fatalf("slot 0 is %q", id)
	}
	if id := b.whoami("/auth/get-session", "0"); id != "a" {
		t.Fatalf("explicit slot 0 is %q", id)
	}
	if id := b.whoami("/auth/get-session", "1"); id != "b" {
		t.Fatalf("slot 1 is %q", id)
	}
	if id := b.whoami("/auth/get-session?bliss_account=1", ""); id != "b" {
		t.Fatalf("query slot 1 is %q", id)
	}
	// An empty slot never falls back to slot 0's session.
	b.do("GET", "/auth/get-session", "2", "", 401)
	b.do("GET", "/auth/get-session?bliss_account=4", "", "", 401)

	// Media by query parameter (as an <img> would load it).
	id := idOf(t, request(t, s, "POST", "/stickers", "b", pngOf(t, 128, 128), 201))
	res, _ = b.do("GET", "/stickers/"+id+"?bliss_account=1", "", "", 200)
	if res.Header.Get("Content-Type") != "image/png" {
		t.Fatalf("sticker type %q", res.Header.Get("Content-Type"))
	}
	b.do("GET", "/stickers/"+id, "", "", 404) // slot 0 is a, not the owner

	// Logout on slot 1 clears only slot 1.
	res, _ = b.do("POST", "/auth/logout", "1", "", 200)
	cookies = res.Cookies()
	if len(cookies) != 1 || cookies[0].Name != "bliss_session_1" || cookies[0].MaxAge >= 0 {
		t.Fatalf("logout cookie %+v", cookies)
	}
	b.do("GET", "/auth/get-session", "1", "", 401)
	if id := b.whoami("/auth/get-session", ""); id != "a" {
		t.Fatalf("slot 0 after slot 1 logout is %q", id)
	}
	var n int
	if err := s.db.QueryRow("SELECT COUNT(*) FROM sessions WHERE user_id='b' AND hash<>?", digest("b")).Scan(&n); err != nil || n != 0 {
		t.Fatalf("b's browser session survived: %d %v", n, err)
	}
	if err := s.db.QueryRow("SELECT COUNT(*) FROM sessions WHERE user_id='a' AND hash<>?", digest("a")).Scan(&n); err != nil || n != 1 {
		t.Fatalf("a's browser session: %d %v", n, err)
	}
}

func TestSessionSlotsEventStream(t *testing.T) {
	s := fixture(t)
	b := newSlotBrowser(t, s)
	u, _ := url.Parse(b.srv.URL)
	b.jar.SetCookies(u, []*http.Cookie{{Name: "bliss_session", Value: "a", Path: "/"}, {Name: "bliss_session_3", Value: "c", Path: "/"}})

	b.do("GET", "/events?bliss_account=2", "", "", 401)
	res, err := b.client.Get(b.srv.URL + "/events?v=2&bliss_account=3")
	if err != nil {
		t.Fatal(err)
	}
	defer res.Body.Close()
	if res.StatusCode != 200 || res.Header.Get("Content-Type") != "text/event-stream" {
		t.Fatalf("stream %d %q", res.StatusCode, res.Header.Get("Content-Type"))
	}
	line, err := bufio.NewReader(res.Body).ReadString('\n')
	if err != nil || line != "retry: 3000\n" {
		t.Fatalf("first line %q %v", line, err)
	}
	if on, _ := s.events.listening("c"); !on {
		t.Fatal("the stream should belong to slot 3's account")
	}
	if on, _ := s.events.listening("a"); on {
		t.Fatal("slot 0's account should have no stream")
	}
}

func TestSessionSlotsRejectInvalidSlot(t *testing.T) {
	s := fixture(t)
	for _, slot := range []string{"5", "9", "x", "-1", "01", "1 ", "10"} {
		r := httptest.NewRequest("GET", "/auth/get-session", nil)
		r.Header.Set("X-Bliss-Account", slot)
		r.AddCookie(&http.Cookie{Name: "bliss_session", Value: "a"})
		w := httptest.NewRecorder()
		s.routes().ServeHTTP(w, r)
		if w.Code != 400 || !strings.Contains(w.Body.String(), "INVALID_ACCOUNT_SLOT") {
			t.Fatalf("slot %q: %d %s", slot, w.Code, w.Body.String())
		}
	}
	request(t, s, "GET", "/auth/get-session?bliss_account=7", "a", "", 400)
	request(t, s, "GET", "/auth/get-session?bliss_account=abc", "a", "", 400)
	request(t, s, "GET", "/auth/get-session?bliss_account=0", "a", "", 200)
}

func TestSessionSlotsCORSAllowsHeader(t *testing.T) {
	if !strings.Contains(corsAllowHeaders, "X-Bliss-Account") {
		t.Fatalf("CORS allow headers %q", corsAllowHeaders)
	}
}
