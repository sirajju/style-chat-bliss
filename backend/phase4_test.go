package main

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"image"
	"image/color"
	"image/jpeg"
	"image/png"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func reactionsOf(t *testing.T, s *server, uid, id string) []map[string]any {
	t.Helper()
	m := listFor(t, s, uid)[id]
	if m == nil {
		t.Fatalf("message %s missing for %s", id, uid)
	}
	list, _ := m["reactions"].([]any)
	out := []map[string]any{}
	for _, x := range list {
		out = append(out, x.(map[string]any))
	}
	return out
}

func TestValidEmoji(t *testing.T) {
	for _, ok := range []string{"👍", "❤️", "😂", "👍🏽", "👨‍👩‍👧", "🏳️‍🌈", "🇮🇳", "1️⃣", "#️⃣", "✨", "🙏🏿", "🫠"} {
		if !validEmoji(ok) {
			t.Errorf("rejected %q", ok)
		}
	}
	for _, bad := range []string{"", "a", "hi", "😀😀", "👍 ", "<b>", "1", "🇮", "🇮🇳🇮🇳", strings.Repeat("👍", 9), "👍\u0000", "‍"} {
		if validEmoji(bad) {
			t.Errorf("accepted %q", bad)
		}
	}
}

func TestReactions(t *testing.T) {
	s := fixture(t)
	b, release, _ := s.events.subscribe("b", true)
	defer release()
	path := "/chats/ab/messages/3/reaction"
	request(t, s, "PUT", path, "a", `{"emoji":"👍"}`, 200)
	events, _ := b.drain()
	if len(events) != 1 || events[0].name != "message" || !strings.Contains(string(events[0].data), `"op":"react"`) {
		t.Fatalf("event: %+v", events)
	}
	got := reactionsOf(t, s, "a", "3")
	if len(got) != 1 || got[0]["emoji"] != "👍" || got[0]["count"] != 1.0 || got[0]["mine"] != true || fmt.Sprint(got[0]["users"]) != "[You]" {
		t.Fatalf("a sees %v", got)
	}
	if got := reactionsOf(t, s, "b", "3"); got[0]["mine"] != nil || fmt.Sprint(got[0]["users"]) != "[a]" {
		t.Fatalf("b sees %v", got)
	}
	request(t, s, "PUT", path, "b", `{"emoji":"❤️"}`, 200)
	if got := reactionsOf(t, s, "a", "3"); len(got) != 2 || got[1]["emoji"] != "❤️" {
		t.Fatalf("two emojis: %v", got)
	}
	request(t, s, "PUT", path, "b", `{"emoji":"👍"}`, 200) // replaces b's heart
	if got := reactionsOf(t, s, "a", "3"); len(got) != 1 || got[0]["count"] != 2.0 || fmt.Sprint(got[0]["users"]) != "[You b]" {
		t.Fatalf("replaced: %v", got)
	}
	request(t, s, "PUT", path, "b", `{"emoji":""}`, 200)
	if got := reactionsOf(t, s, "a", "3"); len(got) != 1 || got[0]["count"] != 1.0 {
		t.Fatalf("removed: %v", got)
	}
	for _, bad := range []string{`{"emoji":"lol"}`, `{"emoji":"😀😀"}`, `{"emoji":"<img>"}`, `{"emoji":"👍","x":1}`} {
		request(t, s, "PUT", path, "a", bad, 400)
	}
	request(t, s, "PUT", path, "c", `{"emoji":"👍"}`, 404)                            // not in the chat
	request(t, s, "PUT", "/chats/ab/messages/4/reaction", "a", `{"emoji":"👍"}`, 404) // message of another chat
	request(t, s, "PUT", "/chats/ab/messages/x/reaction", "a", `{"emoji":"👍"}`, 404)
	request(t, s, "PUT", path, "", `{"emoji":"👍"}`, 401)

	// Deleted messages show no reactions and take no new ones; purge removes them.
	id := sendText(t, s, "a", "react then delete")
	request(t, s, "PUT", "/chats/ab/messages/"+id+"/reaction", "b", `{"emoji":"😂"}`, 200)
	request(t, s, "DELETE", "/chats/ab/messages/"+id, "a", "", 200)
	if m := listFor(t, s, "b")[id]; m["reactions"] != nil {
		t.Fatalf("tombstone kept reactions: %v", m)
	}
	request(t, s, "PUT", "/chats/ab/messages/"+id+"/reaction", "b", `{"emoji":"😂"}`, 404)
	s.db.Exec("UPDATE messages SET deleted_at=1 WHERE id=?", id)
	if _, err := s.purgeDeleted(context.Background()); err != nil {
		t.Fatal(err)
	}
	var n int
	s.db.QueryRow("SELECT COUNT(*) FROM message_reactions WHERE message_id=?", id).Scan(&n)
	if n != 0 {
		t.Fatalf("purge left %d reactions", n)
	}

	// Hidden for me: no reacting.
	request(t, s, "DELETE", "/chats/ab/messages/1?scope=me", "b", "", 200)
	request(t, s, "PUT", "/chats/ab/messages/1/reaction", "b", `{"emoji":"👍"}`, 404)
}

func pngOf(t *testing.T, w, h int) string {
	t.Helper()
	m := image.NewNRGBA(image.Rect(0, 0, w, h))
	for y := 0; y < h; y++ {
		for x := 0; x < w; x++ {
			m.Set(x, y, color.NRGBA{uint8(x), uint8(y), 200, uint8(255 - x%200)})
		}
	}
	var b bytes.Buffer
	png.Encode(&b, m)
	b.WriteString("trailing-bytes-are-dropped")
	return b.String()
}

func idOf(t *testing.T, w *httptest.ResponseRecorder) string {
	t.Helper()
	var x struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &x)
	if x.ID == "" {
		t.Fatalf("no id in %s", w.Body.String())
	}
	return x.ID
}

func TestStickers(t *testing.T) {
	s := fixture(t)
	art := pngOf(t, 128, 128)
	id := idOf(t, request(t, s, "POST", "/stickers", "a", art, 201))
	if again := idOf(t, request(t, s, "POST", "/stickers", "a", art, 200)); again != id {
		t.Fatalf("duplicate stored: %s vs %s", again, id)
	}
	w := request(t, s, "GET", "/stickers/"+id, "a", "", 200)
	if w.Header().Get("Content-Type") != "image/png" || strings.Contains(w.Body.String(), "trailing-bytes") {
		t.Fatalf("served %q", w.Header().Get("Content-Type"))
	}
	request(t, s, "GET", "/stickers/"+id, "b", "", 404)
	// Moving one to the top reorders the owner's list, and only theirs.
	second := idOf(t, request(t, s, "POST", "/stickers", "a", pngOf(t, 120, 128), 201))
	first := func() string {
		var ids []string
		if err := json.Unmarshal(request(t, s, "GET", "/stickers", "a", "", 200).Body.Bytes(), &ids); err != nil || len(ids) < 2 {
			t.Fatal(ids, err)
		}
		return ids[0]
	}
	if first() != second {
		t.Fatal("the newest sticker should come first")
	}
	request(t, s, "POST", "/stickers/"+id+"/top", "b", "", 404)
	request(t, s, "POST", "/stickers/"+id+"/top", "a", "", 204)
	if first() != id {
		t.Fatal("sticker did not move to the top")
	}
	if list := request(t, s, "GET", "/stickers", "a", "", 200).Body.String(); !strings.Contains(list, id) {
		t.Fatalf("list %s", list)
	}
	var jp bytes.Buffer
	jpeg.Encode(&jp, image.NewRGBA(image.Rect(0, 0, 128, 128)), nil)
	for _, bad := range []string{jp.String(), pngOf(t, 600, 300), pngOf(t, 32, 32), "not an image"} {
		request(t, s, "POST", "/stickers", "a", bad, 400)
	}

	// Send from the library and from raw bytes (built-in stickers).
	sent := idOf(t, request(t, s, "POST", "/chats/ab/stickers?id="+id, "a", "", 201))
	att := listFor(t, s, "b")[sent]["attachment"].(map[string]any)
	if att["kind"] != "sticker" || att["mime"] != "image/png" || att["width"] != 128.0 {
		t.Fatalf("sticker attachment: %v", att)
	}
	request(t, s, "POST", "/chats/ab/stickers", "a", pngOf(t, 256, 200), 201)
	request(t, s, "POST", "/chats/ab/stickers?id="+id, "b", "", 404) // not b's sticker
	request(t, s, "POST", "/chats/ab/stickers?id="+id, "c", "", 404) // not in chat
	request(t, s, "POST", "/chats/ab/stickers", "a", jp.String(), 400)

	// Save a received sticker.
	saved := idOf(t, request(t, s, "POST", "/chats/ab/messages/"+sent+"/sticker", "b", "", 201))
	request(t, s, "GET", "/stickers/"+saved, "b", "", 200)
	request(t, s, "POST", "/chats/ab/messages/"+sent+"/sticker", "c", "", 404)
	request(t, s, "POST", "/chats/ab/messages/1/sticker", "b", "", 404) // not a sticker

	request(t, s, "DELETE", "/stickers/"+id, "b", "", 404)
	request(t, s, "DELETE", "/stickers/"+id, "a", "", 200)
	request(t, s, "GET", "/stickers/"+id, "a", "", 404)

	for i := 0; i < maxStickers; i++ {
		s.db.Exec("INSERT INTO user_stickers(id,user_id,sum,data,created) VALUES(?,?,?,?,?)", fmt.Sprint("fill", i), "c", fmt.Sprint(i), []byte{1}, i)
	}
	request(t, s, "POST", "/stickers", "c", art, 409)
}

func fakeMP4() []byte {
	b := []byte{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 2, 0, 'i', 's', 'o', 'm', 'm', 'p', '4', '1'}
	return append(b, make([]byte, 2000)...)
}

func TestGifs(t *testing.T) {
	s := fixture(t)
	var srv *httptest.Server
	gifJSON := func(id, full string) string {
		return fmt.Sprintf(`{"id":%q,"title":"Happy dance","images":{"fixed_width_small":{"url":"%[3]s/media/p.gif","webp":"%[3]s/media/p.webp","width":"100","height":"80"},"original":{"mp4":%[2]q,"width":"480","height":"270","mp4_size":"2024"}}}`, id, full, srv.URL)
	}
	hits := 0
	srv = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/media/p.webp" && r.URL.Path != "/media/full.mp4" && r.URL.Query().Get("api_key") != "k" {
			w.WriteHeader(403)
			return
		}
		switch r.URL.Path {
		case "/v1/gifs/trending", "/v1/gifs/search":
			hits++
			fmt.Fprintf(w, `{"data":[%s,{"id":"../bad","images":{}}],"pagination":{"offset":0,"count":2,"total_count":50}}`, gifJSON("abc123", srv.URL+"/media/full.mp4"))
		case "/v1/gifs/abc123":
			fmt.Fprintf(w, `{"data":%s}`, gifJSON("abc123", srv.URL+"/media/full.mp4"))
		case "/v1/gifs/elsewhere":
			fmt.Fprintf(w, `{"data":%s}`, gifJSON("elsewhere", "http://evil.example/x.mp4"))
		case "/media/p.webp":
			w.Write(append([]byte("RIFF\x00\x00\x00\x00WEBPVP8 "), make([]byte, 64)...))
		case "/media/full.mp4":
			w.Write(fakeMP4())
		default:
			w.WriteHeader(404)
		}
	}))
	defer srv.Close()
	saved := []any{gifEndpoints["giphy"], gifHosts["giphy"], gifSchemes, gifClient, gifSettings}
	t.Cleanup(func() {
		gifEndpoints["giphy"], gifHosts["giphy"], gifSchemes, gifClient = saved[0].(string), saved[1].([]string), saved[2].(map[string]bool), saved[3].(*http.Client)
		gifSettings = saved[4].(func() (gifConfig, bool))
	})
	gifEndpoints["giphy"] = srv.URL + "/v1/gifs"
	gifHosts["giphy"] = []string{".127.0.0.1"}
	gifSchemes = map[string]bool{"http": true}
	gifClient = &http.Client{Timeout: 5 * time.Second}

	gifSettings = func() (gifConfig, bool) { return gifConfig{}, false }
	if body := request(t, s, "GET", "/gifs/status", "a", "", 200).Body.String(); !strings.Contains(body, `"enabled":false`) {
		t.Fatalf("status %s", body)
	}
	request(t, s, "GET", "/gifs/search", "a", "", 404)
	request(t, s, "POST", "/chats/ab/gifs", "a", `{"id":"abc123"}`, 404)

	gifSettings = func() (gifConfig, bool) { return gifConfig{Provider: "giphy", Key: "k"}, true }
	if body := request(t, s, "GET", "/gifs/status", "a", "", 200).Body.String(); !strings.Contains(body, `"provider":"giphy"`) || strings.Contains(body, `"k"`) {
		t.Fatalf("status %s", body)
	}
	var page struct {
		Items []struct{ ID, Preview, Title string }
		Next  string
	}
	json.Unmarshal(request(t, s, "GET", "/gifs/search?q=dance", "a", "", 200).Body.Bytes(), &page)
	if len(page.Items) != 1 || page.Items[0].ID != "abc123" || page.Next != "2" || !strings.HasPrefix(page.Items[0].Preview, "/gifs/preview?") || strings.Contains(page.Items[0].Preview, "api_key") {
		t.Fatalf("page %+v", page)
	}
	w := request(t, s, "GET", page.Items[0].Preview, "a", "", 200)
	if w.Header().Get("Content-Type") != "image/webp" || w.Header().Get("X-Content-Type-Options") != "nosniff" {
		t.Fatalf("preview headers %v", w.Header())
	}
	request(t, s, "GET", page.Items[0].Preview, "", "", 401)
	request(t, s, "GET", strings.Replace(page.Items[0].Preview, "s=", "s=x", 1), "a", "", 404)
	request(t, s, "GET", gifPreviewPath("http://evil.example/p.webp"), "a", "", 404) // signed but not a provider host
	request(t, s, "GET", "/gifs/search?q="+strings.Repeat("x", 101), "a", "", 400)

	sent := idOf(t, request(t, s, "POST", "/chats/ab/gifs", "a", `{"id":"abc123"}`, 201))
	att := listFor(t, s, "b")[sent]["attachment"].(map[string]any)
	if att["kind"] != "gif" || att["mime"] != "video/mp4" || att["width"] != 480.0 {
		t.Fatalf("gif attachment %v", att)
	}
	request(t, s, "POST", "/chats/ab/gifs", "c", `{"id":"abc123"}`, 404)
	request(t, s, "POST", "/chats/ab/gifs", "a", `{"id":"../x"}`, 400)
	request(t, s, "POST", "/chats/ab/gifs", "a", `{"id":"elsewhere"}`, 404) // download host not allowed
	request(t, s, "POST", "/chats/ab/gifs", "a", `{"id":"missing"}`, 404)

	gifLimits = map[string]*linkWindow{"a": {start: time.Now().Unix(), n: gifRequestsPerMin}}
	request(t, s, "GET", "/gifs/search", "a", "", 429)
	gifLimits = map[string]*linkWindow{}
}
