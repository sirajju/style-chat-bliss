package main

import (
	"encoding/json"
	"testing"
)

func contactOf(t *testing.T, s *server, viewer, path string, want int) map[string]any {
	t.Helper()
	w := request(t, s, "GET", path, viewer, "", want)
	var out map[string]any
	json.Unmarshal(w.Body.Bytes(), &out)
	return out
}

func TestContactProfile(t *testing.T) {
	s := fixture(t)
	request(t, s, "PUT", "/profile", "b", `{"name":"Ben","about":"Out hiking","phone":"+91 98765 43210","location":"Kochi"}`, 200)
	g := newGroup(t, s, "a", "b@example.test", "c@example.test")

	// Direct chat: defaults to the other person; info and common groups shown.
	p := contactOf(t, s, "a", "/chats/ab/profile", 200)
	if p["id"] != "b" || p["name"] != "Ben" || p["about"] != "Out hiking" || p["phone"] != "+91 98765 43210" || p["email"] != "b@example.test" || p["directChat"] != "ab" {
		t.Fatalf("profile: %v", p)
	}
	if groups, _ := p["commonGroups"].([]any); len(groups) != 1 || groups[0].(map[string]any)["id"] != g {
		t.Fatalf("common groups: %v", p["commonGroups"])
	}

	// Group: any member, by id; c has no direct chat with b.
	p = contactOf(t, s, "c", "/chats/"+g+"/profile?user=b", 200)
	if p["about"] != "Out hiking" || p["directChat"] != nil {
		t.Fatalf("group member profile: %v", p)
	}
	contactOf(t, s, "c", "/chats/"+g+"/profile", 404)        // no default in groups
	contactOf(t, s, "c", "/chats/ab/profile", 404)            // not c's chat
	contactOf(t, s, "a", "/chats/ab/profile?user=c", 404)     // c isn't in ab
	contactOf(t, s, "a", "/chats/ab/profile?user=a", 404)     // not yourself
	contactOf(t, s, "", "/chats/ab/profile", 401)

	// Group messages carry the author's id so a tap can open their profile.
	request(t, s, "POST", "/chats/"+g+"/messages", "b", `{"text":"hi all"}`, 201)
	w := request(t, s, "GET", "/chats/"+g+"/messages", "c", "", 200)
	var page []map[string]any
	json.Unmarshal(w.Body.Bytes(), &page)
	found := false
	for _, m := range page {
		if m["text"] == "hi all" && m["authorId"] == "b" {
			found = true
		}
	}
	if !found {
		t.Fatalf("authorId missing: %s", w.Body.String())
	}

	// "Nobody" hides about, email, phone and location.
	request(t, s, "PUT", "/privacy", "b", `{"infoVisibility":"everyone"}`, 400)
	if body := request(t, s, "PUT", "/privacy", "b", `{"infoVisibility":"nobody"}`, 200).Body.String(); !json.Valid([]byte(body)) {
		t.Fatal(body)
	}
	p = contactOf(t, s, "a", "/chats/ab/profile", 200)
	if p["about"] != nil || p["email"] != nil || p["phone"] != nil || p["infoHidden"] != true || p["name"] != "Ben" {
		t.Fatalf("hidden info shown: %v", p)
	}
	request(t, s, "PUT", "/privacy", "b", `{"infoVisibility":"chats"}`, 200)

	// Blocking hides the extras both ways.
	request(t, s, "POST", "/chats/ab/block", "a", "", 200)
	p = contactOf(t, s, "a", "/chats/ab/profile", 200)
	if p["blocked"] != true || p["about"] != nil {
		t.Fatalf("blocker view: %v", p)
	}
	p = contactOf(t, s, "b", "/chats/ab/profile", 200)
	if p["about"] != nil || p["avatar"] != nil {
		t.Fatalf("blocked view: %v", p)
	}
}
