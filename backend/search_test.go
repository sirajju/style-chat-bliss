package main

import (
	"encoding/json"
	"testing"
)

func TestSearchMessages(t *testing.T) {
	s := fixture(t)
	const path = "/chats/ab/search"
	const q = `{"query":"ONE"}`
	request(t, s, "POST", path, "", q, 401)
	request(t, s, "POST", path, "c", q, 404)
	request(t, s, "POST", path, "a", `{"query":" "}`, 400)
	request(t, s, "POST", path, "a", `{"around":"4"}`, 404)
	request(t, s, "POST", path, "a", `{"around":"01"}`, 400)
	request(t, s, "POST", path, "a", `{"around":"+1"}`, 400)
	request(t, s, "POST", path, "a", `{"around":"2","query":"one"}`, 400)
	search := func(body string, want int, more bool) []searchHit {
		t.Helper()
		response := request(t, s, "POST", path, "b", body, 200)
		var result struct {
			Hits []searchHit
			More bool
		}
		if err := json.Unmarshal(response.Body.Bytes(), &result); err != nil || len(result.Hits) != want || result.More != more {
			t.Fatal(response.Body.String())
		}
		return result.Hits
	}
	if hit := search(q, 1, false)[0]; hit.ID != "1" || hit.IsOwn {
		t.Fatal(hit)
	}
	search(`{"query":"private"}`, 0, false)
	if _, err := s.db.Exec("INSERT INTO message_attachments(message_id,name,data) VALUES(2,'Invoice.PDF',X'00')"); err != nil {
		t.Fatal(err)
	}
	if hit := search(`{"query":"invoice.pdf"}`, 1, false)[0]; hit.ID != "2" {
		t.Fatal(hit)
	}
	search(`{"around":"2"}`, 4, false)
	if _, err := s.db.Exec("UPDATE messages SET deleted=1 WHERE id=1"); err != nil {
		t.Fatal(err)
	}
	search(q, 0, false)
	request(t, s, "POST", path, "a", `{"around":"1"}`, 404)
	for i := 0; i < 31; i++ {
		if _, err := s.db.Exec("INSERT INTO messages(chat_id,sender_id,body,created) VALUES('ab','a','100%_done',1)"); err != nil {
			t.Fatal(err)
		}
	}
	hits := search(`{"query":"%_"}`, 30, true)
	search(`{"query":"%_","before":"`+hits[29].ID+`"}`, 1, false)
}
