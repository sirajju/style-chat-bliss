package main

import (
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func jsonPackReq(t *testing.T, s *server, method, path, uid, body string, want int) *httptest.ResponseRecorder {
	t.Helper()
	req := httptest.NewRequest(method, path, strings.NewReader(body))
	req.Header.Set("Content-Type", "application/json")
	if uid != "" {
		req.AddCookie(&http.Cookie{Name: "bliss_session", Value: "tok-" + uid})
	}
	w := httptest.NewRecorder()
	s.routes().ServeHTTP(w, req)
	if w.Code != want {
		t.Fatalf("%s %s (%s): got %d want %d: %s", method, path, uid, w.Code, want, w.Body.String())
	}
	return w
}

func TestStickerPacks(t *testing.T) {
	s := fixture(t)
	s1 := idOf(t, request(t, s, "POST", "/stickers", "a", pngOf(t, 128, 128), 201))
	s2 := idOf(t, request(t, s, "POST", "/stickers", "a", pngOf(t, 140, 140), 201))
	b1 := idOf(t, request(t, s, "POST", "/stickers", "b", pngOf(t, 160, 160), 201))

	// Repeat migration must be safe.
	if err := migrateStickerPackSchema(s.db); err != nil {
		t.Fatalf("repeat migration: %v", err)
	}

	// Validation: empty name, control chars, oversized metadata, foreign sticker.
	jsonPackReq(t, s, "POST", "/sticker-packs", "a", `{"name":"   "}`, 400)
	jsonPackReq(t, s, "POST", "/sticker-packs", "a", `{"name":"Bad\nName"}`, 400)
	jsonPackReq(t, s, "POST", "/sticker-packs", "a", `{"name":"`+strings.Repeat("x", maxPackNameBytes+1)+`"}`, 400)
	jsonPackReq(t, s, "POST", "/sticker-packs", "a", `{"name":"Mine","stickerIds":["`+b1+`"]}`, 404)

	// Create pack with attribution and initial stickers.
	w := jsonPackReq(t, s, "POST", "/sticker-packs", "a",
		`{"name":"Mood Pack","author":"Asha","license":"CC-BY-4.0","stickerIds":["`+s1+`","`+s2+`","`+s1+`"]}`, 201)
	var created stickerPack
	if err := json.Unmarshal(w.Body.Bytes(), &created); err != nil {
		t.Fatalf("decode created: %v", err)
	}
	if created.Name != "Mood Pack" || created.Author != "Asha" || created.License != "CC-BY-4.0" || len(created.StickerIDs) != 2 {
		t.Fatalf("unexpected created pack: %+v", created)
	}

	// List isolation: user a sees it, user b does not.
	if listA := request(t, s, "GET", "/sticker-packs", "a", "", 200).Body.String(); !strings.Contains(listA, created.ID) {
		t.Fatalf("list a missing pack: %s", listA)
	}
	if listB := request(t, s, "GET", "/sticker-packs", "b", "", 200).Body.String(); strings.Contains(listB, created.ID) {
		t.Fatalf("list b leaked pack: %s", listB)
	}

	// Owner isolation on PATCH, DELETE, add, remove.
	jsonPackReq(t, s, "PATCH", "/sticker-packs/"+created.ID, "b", `{"name":"Hijack"}`, 404)
	jsonPackReq(t, s, "DELETE", "/sticker-packs/"+created.ID, "b", "", 404)
	jsonPackReq(t, s, "POST", "/sticker-packs/"+created.ID+"/stickers", "b", `{"stickerId":"`+b1+`"}`, 404)
	request(t, s, "DELETE", "/sticker-packs/"+created.ID+"/stickers/"+s1, "b", "", 404)

	// Reorder and update metadata.
	w = jsonPackReq(t, s, "PATCH", "/sticker-packs/"+created.ID, "a",
		`{"name":"Daily Mood","author":"Asha K","stickerIds":["`+s2+`","`+s1+`"]}`, 200)
	var updated stickerPack
	if err := json.Unmarshal(w.Body.Bytes(), &updated); err != nil {
		t.Fatalf("decode updated: %v", err)
	}
	if updated.Name != "Daily Mood" || updated.Author != "Asha K" || updated.License != "CC-BY-4.0" ||
		len(updated.StickerIDs) != 2 || updated.StickerIDs[0] != s2 || updated.StickerIDs[1] != s1 {
		t.Fatalf("unexpected updated pack: %+v", updated)
	}

	// Add raw PNG directly into pack.
	rawID := idOf(t, request(t, s, "POST", "/sticker-packs/"+created.ID+"/stickers", "a", pngOf(t, 180, 180), 201))
	// Re-adding existing sticker is idempotent.
	jsonPackReq(t, s, "POST", "/sticker-packs/"+created.ID+"/stickers", "a", `{"stickerId":"`+rawID+`"}`, 200)

	// Remove sticker from pack keeps it in user library.
	request(t, s, "DELETE", "/sticker-packs/"+created.ID+"/stickers/"+rawID, "a", "", 200)
	request(t, s, "GET", "/stickers/"+rawID, "a", "", 200)

	// Second pack sharing s2; deleting first pack with deleteStickers=1 removes only s1.
	w2 := jsonPackReq(t, s, "POST", "/sticker-packs", "a", `{"name":"Second","stickerIds":["`+s2+`"]}`, 201)
	var second stickerPack
	if err := json.Unmarshal(w2.Body.Bytes(), &second); err != nil {
		t.Fatalf("decode second: %v", err)
	}
	request(t, s, "DELETE", "/sticker-packs/"+created.ID+"?deleteStickers=1", "a", "", 200)
	request(t, s, "GET", "/stickers/"+s1, "a", "", 404)
	request(t, s, "GET", "/stickers/"+s2, "a", "", 200)

	// Pack count limit enforced.
	for i := 0; i < maxStickerPacks; i++ {
		_, _ = s.db.Exec("INSERT INTO sticker_packs(id,user_id,name,author,license,created,updated) VALUES(?,?,?,?,?,?,?)",
			fmt.Sprintf("packfill%02d", i), "c", fmt.Sprintf("Pack %d", i), "", "", i, i)
	}
	jsonPackReq(t, s, "POST", "/sticker-packs", "c", `{"name":"Overflow"}`, 409)
}
