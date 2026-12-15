package main

import (
	"bytes"
	"encoding/json"
	"image"
	"image/jpeg"
	"testing"
)

func TestPhotoLifecycle(t *testing.T) {
	s := fixture(t)
	var buf bytes.Buffer
	if err := jpeg.Encode(&buf, image.NewGray(image.Rect(0, 0, 256, 256)), nil); err != nil {
		t.Fatal(err)
	}
	body, _ := json.Marshal(map[string]any{"name": "Bee", "photo": buf.Bytes()})
	w := request(t, s, "PUT", "/profile", "b", string(body), 200)
	var p profileData
	if err := json.Unmarshal(w.Body.Bytes(), &p); err != nil || p.Avatar == "" {
		t.Fatal(w.Body.String())
	}
	request(t, s, "GET", p.Avatar, "", "", 401)
	request(t, s, "GET", p.Avatar, "c", "", 404)
	request(t, s, "GET", p.Avatar, "a", "", 200)
	request(t, s, "PUT", "/profile", "b", `{"name":"Other","photo":"YWJj"}`, 400)
	request(t, s, "PUT", "/profile", "b", `{"name":"Other"}`, 200)
	request(t, s, "GET", p.Avatar, "b", "", 200)
	request(t, s, "PUT", "/profile", "b", `{"name":"Other","photo":""}`, 200)
	request(t, s, "GET", p.Avatar, "a", "", 404)
}
