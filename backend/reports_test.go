package main

import (
	"context"
	"database/sql"
	"path/filepath"
	"encoding/json"
	"strings"
	"testing"
)

func TestReportPrivacy(t *testing.T) {
	s := fixture(t)
	path := "/chats/ab/messages/1/report"
	body := `{"reason":"Spam","text":"one"}`
	request(t, s, "POST", path, "c", body, 404)
	request(t, s, "POST", path, "a", body, 404)
	request(t, s, "POST", path, "b", `{"reason":"Other","text":"stale"}`, 404)
	request(t, s, "POST", path, "b", `{"reason":"bogus","text":"one"}`, 400)
	for i := 0; i < 2; i++ {
		request(t, s, "POST", path, "b", body, 200)
	}
	request(t, s, "GET", "/groups/ab/reports", "b", "", 403)
	ctx := context.Background()
	reports, err := s.pendingReports(ctx, "", "")
	if err != nil || len(reports) != 1 || reports[0].Text != "one" {
		t.Fatal(err, reports)
	}
	if err = s.decideReport(ctx, "", "", reports[0].ID, "dismiss"); err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(request(t, s, "GET", "/chats/ab/messages", "b", "", 200).Body.String(), "one") {
		t.Fatal("dismiss removed message")
	}
}
func TestGroupReview(t *testing.T) {
	s := fixture(t)
	var group, post struct{ ID string }
	w := request(t, s, "POST", "/groups", "a", `{"name":"Club","emails":["b@example.test","c@example.test"]}`, 200)
	if err := json.Unmarshal(w.Body.Bytes(), &group); err != nil {
		t.Fatal(err)
	}
	path := "/groups/" + group.ID
	messages := "/chats/" + group.ID + "/messages"
	w = request(t, s, "POST", messages, "b", `{"text":"initial"}`, 201)
	if err := json.Unmarshal(w.Body.Bytes(), &post); err != nil {
		t.Fatal(err)
	}
	item := messages + "/" + post.ID
	request(t, s, "POST", item+"/report", "c", `{"reason":"Spam","text":"initial"}`, 200)
	request(t, s, "GET", path+"/reports", "c", "", 403)
	get := func() string {
		w := request(t, s, "GET", path+"/reports", "a", "", 200)
		var items []reportItem
		if json.Unmarshal(w.Body.Bytes(), &items) != nil || len(items) != 1 || strings.Contains(w.Body.String(), "reporter") {
			t.Fatal(w.Body.String())
		}
		return path + "/reports/" + items[0].ID
	}
	report := get()
	request(t, s, "PATCH", path, "a", `{"action":"promote","target":"b"}`, 200)
	action := `{"action":"remove"}`
	request(t, s, "POST", report, "b", action, 404)
	request(t, s, "POST", report, "c", action, 403)
	request(t, s, "PATCH", item, "b", `{"text":"edited"}`, 200)
	request(t, s, "POST", report, "a", action, 404)
	report = get()
	request(t, s, "POST", report, "a", action, 200)
	request(t, s, "POST", report, "a", action, 404)
	// The removed message remains only as a tombstone marked as an admin removal.
	if body := request(t, s, "GET", messages, "b", "", 200).Body.String(); !strings.Contains(body, `"removedByAdmin":true`) || strings.Contains(body, "edited") {
		t.Fatalf("message still present: %s", body)
	}
}

func TestReportPendingQuota(t *testing.T) {
 s := fixture(t)
 // Seed distinct messages and pending reports directly to avoid the HTTP rate limiter.
 for i := 0; i < 100; i++ {
  res, err := s.db.Exec("INSERT INTO messages(chat_id,sender_id,body,created) VALUES('ab','a','quota',1)")
  if err != nil { t.Fatal(err) }
  id, err := res.LastInsertId()
  if err != nil { t.Fatal(err) }
  if _, err = s.db.Exec("INSERT INTO reports(id,message_id,reporter,reason) VALUES(lower(hex(randomblob(8))),?,'b','Spam')", id); err != nil { t.Fatal(err) }
 }
 request(t,s,"POST","/chats/ab/messages/1/report","b",`{"reason":"Spam","text":"one"}`,429)
 if _, err := s.db.Exec("DELETE FROM reports WHERE reporter='b' AND message_id=(SELECT min(message_id) FROM reports WHERE reporter='b')"); err != nil { t.Fatal(err) }
 request(t,s,"POST","/chats/ab/messages/1/report","b",`{"reason":"Spam","text":"one"}`,200)
 request(t,s,"POST","/chats/ab/messages/1/report","b",`{"reason":"Spam","text":"one"}`,200)
}

func TestReportGlobalQuota(t *testing.T) {
 s := fixture(t)
 // Seed a backlog belonging to another reporter, bypassing the HTTP quota.
 if _, err := s.db.Exec(`WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM n WHERE i<10000)
 INSERT INTO messages(chat_id,sender_id,body,created) SELECT 'ac','a','global quota',1 FROM n`); err != nil { t.Fatal(err) }
 if _, err := s.db.Exec(`INSERT INTO reports(id,message_id,reporter,reason)
 SELECT 'global-'||id,id,'c','Spam' FROM messages WHERE body='global quota'`); err != nil { t.Fatal(err) }
 path := "/chats/ab/messages/1/report"
 body := `{"reason":"Spam","text":"one"}`
 request(t,s,"POST",path,"b",body,429)
 request(t,s,"POST",path,"c",body,404)
 request(t,s,"POST",path,"a",body,404)
 request(t,s,"POST",path,"b",`{"reason":"Spam","text":"stale"}`,404)
 if _, err := s.db.Exec("DELETE FROM reports WHERE id=(SELECT min(id) FROM reports)"); err != nil { t.Fatal(err) }
 request(t,s,"POST",path,"b",body,200)
 request(t,s,"POST",path,"b",body,200)
 var count int
 if err := s.db.QueryRow("SELECT count(*) FROM reports").Scan(&count); err != nil || count != 10000 { t.Fatal(count,err) }
}

func TestReportConversationQuota(t *testing.T) {
 s := fixture(t)
 if _, err := s.db.Exec(`WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM n WHERE i<500)
 INSERT INTO messages(chat_id,sender_id,body,created) SELECT 'ab','a','chat quota',1 FROM n`); err != nil { t.Fatal(err) }
 if _, err := s.db.Exec(`INSERT INTO reports(id,message_id,reporter,reason)
 SELECT 'chat-'||id,id,'b','Spam' FROM messages WHERE body='chat quota'`); err != nil { t.Fatal(err) }
 // Seeded backlog exceeds the reporter cap too; use a different eligible reporter.
 if _, err := s.db.Exec("UPDATE reports SET reporter='a' WHERE id LIKE 'chat-%'"); err != nil { t.Fatal(err) }
 path := "/chats/ab/messages/1/report"
 body := `{"reason":"Spam","text":"one"}`
 request(t,s,"POST",path,"b",body,429)
 request(t,s,"POST",path,"c",body,404)
 request(t,s,"POST","/chats/ac/messages/4/report","c",`{"reason":"Spam","text":"private"}`,200)
 if _, err := s.db.Exec("DELETE FROM reports WHERE id=(SELECT min(id) FROM reports WHERE id LIKE 'chat-%')"); err != nil { t.Fatal(err) }
 request(t,s,"POST",path,"b",body,200)
 request(t,s,"POST",path,"b",body,200)
}

func TestReportSchemaMigration(t *testing.T) {
	s := fixture(t)
	request(t, s, "POST", "/chats/ab/messages/1/report", "b", `{"reason":"Spam","text":"one"}`, 200)
	before, err := s.pendingReports(context.Background(), "", "")
	if err != nil || len(before) != 1 {
		t.Fatal(err, before)
	}
	if _, err = s.db.Exec("DROP INDEX reports_by_date_id; CREATE INDEX reports_by_date ON reports(created)"); err != nil {
		t.Fatal(err)
	}
	for i := 0; i < 2; i++ {
		if _, err = s.db.Exec(reportSchema); err != nil {
			t.Fatal(err)
		}
		var count int
		if err = s.db.QueryRow("SELECT count(*) FROM sqlite_master WHERE type='index' AND name='reports_by_date'").Scan(&count); err != nil || count != 0 {
			t.Fatal("legacy index", count, err)
		}
		if err = s.db.QueryRow("SELECT count(*) FROM pragma_index_info('reports_by_date_id') WHERE (seqno=0 AND name='created') OR (seqno=1 AND name='id')").Scan(&count); err != nil || count != 2 {
			t.Fatal("replacement index", count, err)
		}
		after, err := s.pendingReports(context.Background(), "", "")
		if err != nil || len(after) != 1 || after[0] != before[0] {
			t.Fatal("migration changed report", err, after)
		}
	}
}

func TestReportRestart(t *testing.T) {
 path := filepath.Join(t.TempDir(), "bliss.db")
 open := func() *sql.DB {
  db, err := sql.Open("sqlite3", path+"?_journal_mode=WAL&_busy_timeout=5000&_foreign_keys=on")
  if err != nil { t.Fatal(err) }
  t.Cleanup(func(){ db.Close() })
  db.SetMaxOpenConns(1)
  if err = schema(db); err != nil { t.Fatal(err) }
  return db
 }
 db := open()
 if _, err := db.Exec(`INSERT INTO users VALUES('a','Alice','a@example.test','x'),('b','Bob','b@example.test','x');
 INSERT INTO chats VALUES('ab','a','b');
 INSERT INTO messages(id,chat_id,sender_id,body,created) VALUES(1,'ab','a','one',1);
 INSERT INTO reports(id,message_id,reporter,reason,created) VALUES('report-1',1,'b','Spam',2);
 DROP INDEX reports_by_date_id;
 CREATE INDEX reports_by_date ON reports(created);`); err != nil { t.Fatal(err) }
 if err := db.Close(); err != nil { t.Fatal(err) }
 db = open()
 s := &server{db:db}
 ctx := context.Background()
 items, err := s.pendingReports(ctx,"","")
 if err != nil || len(items)!=1 || items[0] != (reportItem{ID:"report-1",Author:"Alice",Text:"one",Reason:"Spam",Created:2}) { t.Fatal(items,err) }
 if err = s.decideReport(ctx,"","","report-1","dismiss"); err != nil { t.Fatal(err) }
 if err = db.Close(); err != nil { t.Fatal(err) }
 db = open()
 s = &server{db:db}
 items, err = s.pendingReports(ctx,"","")
 if err != nil || len(items)!=0 { t.Fatal(items,err) }
 var body string
 if err = db.QueryRow("SELECT body FROM messages WHERE id=1 AND deleted=0").Scan(&body); err != nil || body!="one" { t.Fatal(body,err) }
}

func TestHiddenMessageReport(t *testing.T) {
	s := fixture(t)
	path := "/chats/ab/messages/1/report"
	body := `{"reason":"Spam","text":"one"}`
	if _, err := s.db.Exec("INSERT INTO message_hidden(user_id,message_id) VALUES('b',1)"); err != nil {
		t.Fatal(err)
	}
	request(t, s, "POST", path, "b", body, 404)
	var count int
	if err := s.db.QueryRow("SELECT count(*) FROM reports").Scan(&count); err != nil || count != 0 {
		t.Fatal(count, err)
	}
	if _, err := s.db.Exec("DELETE FROM message_hidden WHERE user_id='b' AND message_id=1"); err != nil {
		t.Fatal(err)
	}
	request(t, s, "POST", path, "b", body, 200)
}
