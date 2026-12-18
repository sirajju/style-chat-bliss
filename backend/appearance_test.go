package main

import (
	"bytes"
	"encoding/json"
	"image"
	"image/jpeg"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func photoJSON(t *testing.T, name string) string {
	t.Helper()
	var buf bytes.Buffer
	if err := jpeg.Encode(&buf, image.NewGray(image.Rect(0, 0, 256, 256)), nil); err != nil {
		t.Fatal(err)
	}
	body, _ := json.Marshal(map[string]any{"name": name, "photo": buf.Bytes()})
	return string(body)
}

func newGroup(t *testing.T, s *server, admin string, emails ...string) string {
	t.Helper()
	list, _ := json.Marshal(emails)
	w := request(t, s, "POST", "/groups", admin, `{"name":"Tea","emails":`+string(list)+`}`, 200)
	var g struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &g)
	return g.ID
}

func chatAvatar(t *testing.T, s *server, uid, chat string) string {
	t.Helper()
	var list []map[string]any
	json.Unmarshal(request(t, s, "GET", "/chats", uid, "", 200).Body.Bytes(), &list)
	for _, c := range list {
		if c["id"] == chat {
			return c["avatar"].(string)
		}
	}
	t.Fatalf("chat %s not listed for %s", chat, uid)
	return ""
}

func TestPhotoPrivacyAndGroups(t *testing.T) {
	s := fixture(t)
	var p profileData
	json.Unmarshal(request(t, s, "PUT", "/profile", "b", photoJSON(t, "Bee"), 200).Body.Bytes(), &p)

	// c shares no chat with b, so cannot see the photo until they share a group.
	request(t, s, "GET", p.Avatar, "c", "", 404)
	group := newGroup(t, s, "a", "b@example.test", "c@example.test")
	request(t, s, "GET", p.Avatar, "c", "", 200)
	var members []map[string]any
	json.Unmarshal(request(t, s, "GET", "/groups/"+group, "c", "", 200).Body.Bytes(), &members)
	found := false
	for _, m := range members {
		if m["id"] == "b" && m["avatar"] == p.Avatar {
			found = true
		}
	}
	if !found {
		t.Fatalf("group member avatar missing: %v", members)
	}
	request(t, s, "POST", "/chats/"+group+"/messages", "b", `{"text":"hi"}`, 201)
	if body := request(t, s, "GET", "/chats/"+group+"/messages", "c", "", 200).Body.String(); !strings.Contains(body, `"authorAvatar":"`+p.Avatar+`"`) {
		t.Fatalf("author avatar missing: %s", body)
	}
	if chatAvatar(t, s, "a", "ab") != p.Avatar {
		t.Fatal("direct chat avatar missing")
	}

	// ETag revalidation.
	r := httptest.NewRequest("GET", p.Avatar, nil)
	r.AddCookie(&http.Cookie{Name: "bliss_session", Value: "a"})
	r.Header.Set("If-None-Match", `"`+strings.TrimPrefix(p.Avatar, "/profile/photos/")+`"`)
	rec := httptest.NewRecorder()
	s.routes().ServeHTTP(rec, r)
	if rec.Code != 304 {
		t.Fatalf("revalidate: %d", rec.Code)
	}

	// "Nobody" hides the photo everywhere except from its owner.
	request(t, s, "PUT", "/privacy", "b", `{"photoVisibility":"everyone"}`, 400)
	request(t, s, "PUT", "/privacy", "b", `{"photoVisibility":"nobody"}`, 200)
	if body := request(t, s, "GET", "/privacy", "b", "", 200).Body.String(); !strings.Contains(body, `"photoVisibility":"nobody"`) || !strings.Contains(body, `"showPresence":true`) {
		t.Fatalf("privacy: %s", body)
	}
	request(t, s, "GET", p.Avatar, "a", "", 404)
	request(t, s, "GET", p.Avatar, "c", "", 404)
	request(t, s, "GET", p.Avatar, "b", "", 200)
	if chatAvatar(t, s, "a", "ab") != "" {
		t.Fatal("hidden photo listed")
	}
	if strings.Contains(request(t, s, "GET", "/chats/"+group+"/messages", "c", "", 200).Body.String(), "authorAvatar") {
		t.Fatal("hidden author avatar")
	}
	request(t, s, "PUT", "/privacy", "b", `{"showPresence":false}`, 200)
	if body := request(t, s, "GET", "/privacy", "b", "", 200).Body.String(); !strings.Contains(body, `"photoVisibility":"nobody"`) {
		t.Fatalf("presence update reset photo visibility: %s", body)
	}
}

func TestGroupPhoto(t *testing.T) {
	s := fixture(t)
	group := newGroup(t, s, "a", "b@example.test")
	body := strings.Replace(photoJSON(t, "x"), `"name":"x",`, "", 1)
	request(t, s, "PUT", "/groups/"+group+"/photo", "b", body, 403)
	request(t, s, "PUT", "/groups/"+group+"/photo", "c", body, 404)
	request(t, s, "PUT", "/groups/"+group+"/photo", "a", `{"photo":"YWJj"}`, 400)
	var out struct{ Avatar string }
	json.Unmarshal(request(t, s, "PUT", "/groups/"+group+"/photo", "a", body, 200).Body.Bytes(), &out)
	if !strings.HasPrefix(out.Avatar, "/group-photos/") || chatAvatar(t, s, "b", group) != out.Avatar {
		t.Fatalf("group avatar: %v", out)
	}
	request(t, s, "GET", out.Avatar, "b", "", 200)
	request(t, s, "GET", out.Avatar, "c", "", 404)
	request(t, s, "PUT", "/groups/"+group+"/photo", "a", `{"photo":""}`, 200)
	request(t, s, "GET", out.Avatar, "b", "", 404)
}

func TestAppearanceAndWallpapers(t *testing.T) {
	s := fixture(t)
	if body := request(t, s, "GET", "/appearance", "a", "", 200).Body.String(); !strings.Contains(body, `"accent":"emerald"`) || !strings.Contains(body, `"kind":"doodle"`) {
		t.Fatalf("defaults: %s", body)
	}
	valid := `{"theme":"dark","accent":"violet","fontSize":"large","wallpaper":{"kind":"color","value":"#1a2b3c","dim":40},"chatWallpapers":{"ab":{"kind":"gradient","value":"g3","dim":0}}}`
	request(t, s, "PUT", "/appearance", "a", valid, 200)
	if body := request(t, s, "GET", "/appearance", "a", "", 200).Body.String(); !strings.Contains(body, `"g3"`) || !strings.Contains(body, `"violet"`) {
		t.Fatalf("saved: %s", body)
	}
	for _, bad := range []string{
		strings.Replace(valid, "violet", "neon", 1),
		strings.Replace(valid, "#1a2b3c", "red;background:url(x)", 1),
		strings.Replace(valid, `"dim":40`, `"dim":95`, 1),
		strings.Replace(valid, `"g3"`, `"g9"`, 1),
		strings.Replace(valid, `"kind":"color","value":"#1a2b3c"`, `"kind":"image","value":"00000000000000000000000000000000"`, 1),
		strings.Replace(valid, `"theme":"dark"`, `"theme":"dark","extra":1`, 1),
	} {
		request(t, s, "PUT", "/appearance", "a", bad, 400)
	}

	// An override for a chat the caller is not in is dropped, not stored.
	request(t, s, "PUT", "/appearance", "a", strings.Replace(valid, `"ab"`, `"bc"`, 1), 200)
	if body := request(t, s, "GET", "/appearance", "a", "", 200).Body.String(); strings.Contains(body, `"bc"`) || strings.Contains(body, `"g3"`) {
		t.Fatalf("foreign chat override kept: %s", body)
	}
	request(t, s, "PUT", "/appearance", "a", valid, 200)

	var img bytes.Buffer
	jpeg.Encode(&img, image.NewRGBA(image.Rect(0, 0, 400, 300)), nil)
	request(t, s, "POST", "/appearance/wallpapers", "a", "not a jpeg", 400)
	w := request(t, s, "POST", "/appearance/wallpapers", "a", img.String(), 201)
	var up struct{ ID string }
	json.Unmarshal(w.Body.Bytes(), &up)
	request(t, s, "GET", "/appearance/wallpapers/"+up.ID, "a", "", 200)
	request(t, s, "GET", "/appearance/wallpapers/"+up.ID, "b", "", 404)
	if !strings.Contains(request(t, s, "GET", "/appearance/wallpapers", "a", "", 200).Body.String(), up.ID) {
		t.Fatal("wallpaper not listed")
	}
	withImage := strings.Replace(valid, `"kind":"color","value":"#1a2b3c"`, `"kind":"image","value":"`+up.ID+`"`, 1)
	request(t, s, "PUT", "/appearance", "b", strings.Replace(withImage, `"chatWallpapers":{"ab":{"kind":"gradient","value":"g3","dim":0}}`, `"chatWallpapers":{}`, 1), 400) // not b's
	request(t, s, "PUT", "/appearance", "a", withImage, 200)
	for i := 0; i < maxWallpapers-1; i++ {
		request(t, s, "POST", "/appearance/wallpapers", "a", img.String(), 201)
	}
	request(t, s, "POST", "/appearance/wallpapers", "a", img.String(), 409)

	// Deleting the wallpaper in use falls back to the doodle.
	request(t, s, "DELETE", "/appearance/wallpapers/"+up.ID, "b", "", 404)
	if body := request(t, s, "DELETE", "/appearance/wallpapers/"+up.ID, "a", "", 200).Body.String(); !strings.Contains(body, `"wallpaper":{"kind":"doodle","dim":40}`) {
		t.Fatalf("reset: %s", body)
	}
	request(t, s, "GET", "/appearance/wallpapers/"+up.ID, "a", "", 404)
}
