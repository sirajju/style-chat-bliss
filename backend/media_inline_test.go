package main

import (
	"bytes"
	"context"
	"encoding/base64"
	"encoding/json"
	"image"
	"image/color"
	"image/jpeg"
	"image/png"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"testing"
)

func jpegBytes(t *testing.T, w, h int) []byte {
	t.Helper()
	img := image.NewRGBA(image.Rect(0, 0, w, h))
	for i := range img.Pix {
		img.Pix[i] = byte(i)
	}
	var b bytes.Buffer
	if err := jpeg.Encode(&b, img, nil); err != nil {
		t.Fatal(err)
	}
	return b.Bytes()
}

func pngBytes(t *testing.T, w, h int) []byte {
	t.Helper()
	img := image.NewRGBA(image.Rect(0, 0, w, h))
	img.Set(0, 0, color.RGBA{255, 0, 0, 255})
	var b bytes.Buffer
	if err := png.Encode(&b, img); err != nil {
		t.Fatal(err)
	}
	return b.Bytes()
}

func uploadThumb(t *testing.T, s *server, uid string, body []byte, want int) string {
	t.Helper()
	w := request(t, s, "POST", "/chats/ab/thumbnails", uid, string(body), want)
	var out struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &out)
	return out.ID
}

func upload(t *testing.T, s *server, uid, query string, body []byte, want int) string {
	t.Helper()
	w := request(t, s, "POST", "/chats/ab/attachments?"+query, uid, string(body), want)
	var out struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &out)
	return out.ID
}

func TestInlinePhotoWithThumbnail(t *testing.T) {
	s := fixture(t)
	uploadThumb(t, s, "c", jpegBytes(t, 32, 32), 404) // not a member
	uploadThumb(t, s, "a", []byte("not a jpeg"), 400)
	uploadThumb(t, s, "a", jpegBytes(t, 800, 10), 400) // too large a side
	uploadThumb(t, s, "a", pngBytes(t, 20, 20), 400)   // must be JPEG
	thumb := uploadThumb(t, s, "a", jpegBytes(t, 320, 240), 201)
	other := uploadThumb(t, s, "b", jpegBytes(t, 32, 32), 201)

	ph := base64.StdEncoding.EncodeToString(jpegBytes(t, 16, 12))
	photo := pngBytes(t, 1600, 1200)
	upload(t, s, "a", "name=p.png&w=1600&h=1200&thumb="+other, photo, 400) // someone else's thumbnail
	upload(t, s, "a", "name=p.png&w=1600", photo, 400)                     // width without height
	upload(t, s, "a", "name=p.png&w=0&h=5", photo, 400)
	upload(t, s, "a", "name=p.png&placeholder="+base64.StdEncoding.EncodeToString(jpegBytes(t, 200, 200)), photo, 400)
	id := upload(t, s, "a", "name=p.png&w=1600&h=1200&duration=5000&waveform=AAEC&thumb="+thumb+"&placeholder="+strings.ReplaceAll(ph, "+", "%2B"), photo, 201)
	upload(t, s, "a", "name=again.png&thumb="+thumb, photo, 400) // a thumbnail is claimed once

	att := listFor(t, s, "b")[id]["attachment"].(map[string]any)
	if att["width"] != 1600.0 || att["height"] != 1200.0 || att["thumb"] != true || att["inline"] != true || att["mime"] != "image/png" {
		t.Fatalf("attachment meta: %v", att)
	}
	if _, ok := att["duration"]; ok {
		t.Fatal("duration kept for a photo")
	}
	if _, ok := att["waveform"]; ok {
		t.Fatal("waveform kept for a photo")
	}
	if att["placeholder"] != "data:image/jpeg;base64,"+ph {
		t.Fatalf("placeholder: %v", att["placeholder"])
	}

	media := "/chats/ab/messages/" + id + "/media"
	w := request(t, s, "GET", media, "b", "", 200)
	h := w.Header()
	if !bytes.Equal(w.Body.Bytes(), photo) || h.Get("Content-Type") != "image/png" || h.Get("X-Content-Type-Options") != "nosniff" ||
		!strings.Contains(h.Get("Content-Security-Policy"), "sandbox") || !strings.HasPrefix(h.Get("Content-Disposition"), "inline") || h.Get("ETag") == "" {
		t.Fatalf("inline headers: %v", h)
	}
	if got := request(t, s, "GET", media+"?thumb=1", "b", "", 200); got.Header().Get("Content-Type") != "image/jpeg" || got.Body.Len() == 0 {
		t.Fatal("thumbnail not served")
	}
	request(t, s, "GET", media, "c", "", 404)

	// Revalidation answers 304 while the message exists, 404 once deleted.
	r := httptest.NewRequest("GET", media, nil)
	r.AddCookie(&http.Cookie{Name: "bliss_session", Value: "b"})
	r.Header.Set("If-None-Match", h.Get("ETag"))
	rec := httptest.NewRecorder()
	s.routes().ServeHTTP(rec, r)
	if rec.Code != 304 {
		t.Fatalf("revalidate: %d", rec.Code)
	}
	request(t, s, "DELETE", "/chats/ab/messages/"+id+"?scope=me", "b", "", 200)
	request(t, s, "GET", media, "b", "", 404) // hidden for b
	request(t, s, "GET", media, "a", "", 200)
	request(t, s, "DELETE", "/chats/ab/messages/"+id, "a", "", 200)
	request(t, s, "GET", media, "a", "", 404)
	request(t, s, "GET", media+"?thumb=1", "a", "", 404)

	// Purge removes the thumbnail file with the photo.
	var thumbFile = s.mediaPath(thumb)
	s.db.Exec("UPDATE messages SET deleted_at=0 WHERE id=?", id)
	if _, err := s.purgeDeleted(context.Background()); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(thumbFile); !os.IsNotExist(err) {
		t.Fatal("thumbnail file survived purge")
	}
}

func TestInlineMediaTypesAndRanges(t *testing.T) {
	s := fixture(t)
	doc := upload(t, s, "a", "name=page.html&w=10&h=10", []byte("<html><script>alert(1)</script></html>"), 201)
	request(t, s, "GET", "/chats/ab/messages/"+doc+"/media", "b", "", 415)
	att := listFor(t, s, "b")[doc]["attachment"].(map[string]any)
	if att["inline"] != false || att["width"] != nil {
		t.Fatalf("html attachment meta: %v", att)
	}
	// A WebM voice note keeps its duration and waveform.
	webm := append([]byte{0x1a, 0x45, 0xdf, 0xa3}, bytes.Repeat([]byte{0}, 600)...)
	voice := upload(t, s, "a", "name=voice.webm&duration=4200&waveform=AAECAwQF", webm, 201)
	att = listFor(t, s, "b")[voice]["attachment"].(map[string]any)
	if att["duration"] != 4200.0 || att["waveform"] != "AAECAwQF" || att["inline"] != true {
		t.Fatalf("voice meta: %v", att)
	}
	r := httptest.NewRequest("GET", "/chats/ab/messages/"+voice+"/media", nil)
	r.AddCookie(&http.Cookie{Name: "bliss_session", Value: "b"})
	r.Header.Set("Range", "bytes=0-3")
	rec := httptest.NewRecorder()
	s.routes().ServeHTTP(rec, r)
	if rec.Code != 206 || rec.Body.Len() != 4 {
		t.Fatalf("range: %d %d", rec.Code, rec.Body.Len())
	}
	upload(t, s, "a", "name=v.webm&waveform="+strings.Repeat("A", 400), webm, 400)
	upload(t, s, "a", "name=v.webm&duration=99999999999", webm, 400)
}

func TestPendingThumbnailSweep(t *testing.T) {
	s := fixture(t)
	thumb := uploadThumb(t, s, "a", jpegBytes(t, 40, 40), 201)
	s.sweepMedia(context.Background())
	if _, err := os.Stat(s.mediaPath(thumb)); err != nil {
		t.Fatal("fresh pending thumbnail swept")
	}
	s.db.Exec("UPDATE media SET created=created-7200 WHERE id=?", thumb)
	s.sweepMedia(context.Background())
	if _, err := os.Stat(s.mediaPath(thumb)); !os.IsNotExist(err) {
		t.Fatal("abandoned thumbnail kept")
	}
}
