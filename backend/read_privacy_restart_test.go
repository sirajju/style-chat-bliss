package main

import (
 "database/sql"
 "encoding/json"
 "net/http"
 "net/http/httptest"
 "strings"
 "path/filepath"
 "testing"
 "time"
)

// Exercise the production schema and HTTP routes across a real database close.
func TestReadPrivacySurvivesRestart(t *testing.T) {
 path := filepath.Join(t.TempDir(), "bliss.db")
 open := func() *server {
  t.Helper()
  db, err := sql.Open("sqlite3", path+"?_journal_mode=WAL&_busy_timeout=5000&_foreign_keys=on")
  if err != nil { t.Fatal(err) }
  t.Cleanup(func(){ _ = db.Close() })
  db.SetMaxOpenConns(1)
  if err := schema(db); err != nil { t.Fatal(err) }
  return &server{db:db, authSlots:make(chan struct{},2)}
 }
 request := func(t *testing.T,s *server,method,path,uid,body string,status int) *httptest.ResponseRecorder {
  t.Helper()
  req:=httptest.NewRequest(method,path,strings.NewReader(body))
  req.Header.Set("Content-Type","application/json")
  req.AddCookie(&http.Cookie{Name:"bliss_session",Value:uid})
  w:=httptest.NewRecorder()
  s.routes().ServeHTTP(w,req)
  if w.Code!=status { t.Fatalf("%s %s: got %d want %d: %s",method,path,w.Code,status,w.Body.String()) }
  return w
 }
 s := open()
 for _, q := range []string{
  "INSERT INTO users VALUES('a','Alice','a@example.test',X'00'),('b','Bob','b@example.test',X'00')",
  "INSERT INTO chats VALUES('ab','a','b')",
  "INSERT INTO messages(id,chat_id,sender_id,body,created) VALUES(1,'ab','a','first',1),(2,'ab','a','second',2)",
 } {
  if _,err:=s.db.Exec(q);err!=nil { t.Fatal(err) }
 }
 for _,uid:=range []string{"a","b"} {
  if _,err:=s.db.Exec("INSERT INTO sessions VALUES(?,?,?)",digest(uid),uid,time.Now().Add(time.Hour).Unix());err!=nil { t.Fatal(err) }
 }
 request(t,s,"PUT","/chats/ab/receipt","b",`{"messageId":"1","read":true}`,200)
 request(t,s,"PUT","/privacy/read-receipts","b",`{"enabled":false}`,200)
 request(t,s,"PUT","/chats/ab/receipt","b",`{"messageId":"2","read":true}`,200)
 if err:=s.db.Close();err!=nil { t.Fatal(err) }
 s=open()
 var pref struct{ Enabled bool }
 w:=request(t,s,"GET","/privacy/read-receipts","b","",200)
 if err:=json.Unmarshal(w.Body.Bytes(),&pref);err!=nil||pref.Enabled { t.Fatalf("privacy after restart: %s (%v)",w.Body.String(),err) }
 var private,public,delivered int
 if err:=s.db.QueryRow("SELECT p.read_id,r.read_id,r.delivered FROM private_reads p JOIN chat_receipts r USING(chat_id,user_id) WHERE p.chat_id='ab' AND p.user_id='b'").Scan(&private,&public,&delivered);err!=nil||private!=2||public!=1||delivered!=2 { t.Fatalf("cursors after restart: %d %d %d (%v)",private,public,delivered,err) }
}
