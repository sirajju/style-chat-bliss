package main

import (
	"strings"
	"testing"
)

func TestSharedStyle(t *testing.T) {
	s := fixture(t)
	path := "/chats/ab/style"
	if chatField(t, s, "a", "ab", "sharedStyle") != 0.0 {
		t.Fatal("a chat starts without a shared style")
	}
	request(t, s, "PUT", path, "", `{"style":151}`, 401)
	request(t, s, "PUT", path, "c", `{"style":151}`, 404)
	request(t, s, "PUT", path, "a", `{"style":-1}`, 400)
	request(t, s, "PUT", path, "a", `{"style":10000}`, 400)
	request(t, s, "PUT", path, "a", `{"style":151}`, 200)
	for _, uid := range []string{"a", "b"} {
		if chatField(t, s, uid, "ab", "sharedStyle") != 151.0 {
			t.Fatalf("%s does not see it", uid)
		}
	}
	first := chatField(t, s, "b", "ab", "sharedStyleRev").(float64)
	request(t, s, "PUT", path, "b", `{"style":151}`, 200) // the same again: no second notice
	if chatField(t, s, "b", "ab", "sharedStyleRev") != first {
		t.Fatal("an unchanged style made a notice")
	}
	if body := request(t, s, "GET", "/chats/ab/messages", "b", "", 200).Body.String(); !strings.Contains(body, "set a chat style for everyone here.") {
		t.Fatalf("no notice: %s", body)
	}
	for _, bad := range []string{"Cats.", "<b>Cats</b>", " Cats", "https://x", strings.Repeat("a", 25)} {
		request(t, s, "PUT", path, "b", `{"style":160,"name":"`+bad+`"}`, 400)
	}
	request(t, s, "PUT", path, "b", `{"style":157,"name":"Deep sea"}`, 200)
	if body := request(t, s, "GET", "/chats/ab/messages", "a", "", 200).Body.String(); !strings.Contains(body, " set the Deep sea theme for everyone here.") {
		t.Fatalf("the notice does not name the theme: %s", body)
	}
	request(t, s, "PUT", path, "a", `{"style":151}`, 200)
	request(t, s, "PUT", "/chats/ab/disappearing", "a", `{"seconds":86400}`, 200)
	if chatField(t, s, "a", "ab", "sharedStyle") != 151.0 {
		t.Fatal("the timer dropped the style")
	}
	request(t, s, "PUT", path, "b", `{"style":0}`, 200)
	if chatField(t, s, "a", "ab", "sharedStyle") != 0.0 || chatField(t, s, "a", "ab", "sharedStyleRev").(float64) <= first {
		t.Fatal("it was not taken back")
	}
	if chatField(t, s, "a", "ab", "disappearing") != 86400.0 {
		t.Fatal("the style dropped the timer")
	}
	request(t, s, "POST", "/chats/ab/block", "b", "", 200)
	request(t, s, "PUT", path, "a", `{"style":7}`, 403)
}
