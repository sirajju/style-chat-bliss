package main

import (
 "encoding/json"
 "strings"
 "testing"
)

func TestReadPrivacyHTTP(t *testing.T) {
 s := fixture(t)
 const path = "/privacy/read-receipts"
 const receipt = "/chats/ab/receipt"
 preference := func(uid, want string) {
  t.Helper()
  w := request(t,s,"GET",path,uid,"",200)
  if strings.TrimSpace(w.Body.String()) != want { t.Fatalf("preference: %s",w.Body.String()) }
 }
 unread := func(want int) {
  t.Helper()
  var chats []struct { ID string; UnreadCount int }
  w := request(t,s,"GET","/chats","b","",200)
  if err := json.Unmarshal(w.Body.Bytes(),&chats); err != nil { t.Fatal(err) }
  for _, c := range chats { if c.ID=="ab" { if c.UnreadCount!=want { t.Fatalf("unread: got %d want %d",c.UnreadCount,want) }; return } }
  t.Fatal("chat missing")
 }
 status := func(id,want string) {
  t.Helper()
  var messages []struct { ID, Status string }
  w := request(t,s,"GET","/chats/ab/messages","a","",200)
  if err := json.Unmarshal(w.Body.Bytes(),&messages); err != nil { t.Fatal(err) }
  for _, m := range messages { if m.ID==id { if m.Status!=want { t.Fatalf("message %s: got %s want %s",id,m.Status,want) }; return } }
  t.Fatal("message missing")
 }
 request(t,s,"GET",path,"","",401)
 request(t,s,"PUT",path,"",`{"enabled":false}`,401)
 preference("b",`{"enabled":true}`)
 unread(3)
 request(t,s,"PUT",receipt,"b",`{"messageId":"1","read":true}`,200)
 cursor(t,s,"ab","b",1,1)
 unread(2)
 request(t,s,"PUT",path,"b",`{"enabled":false}`,200)
 preference("a",`{"enabled":true}`)
 for _, body := range []string{`{}`,`{"enabled":null}`,`{"enabled":"false"}`,`{"enabled":true,"userId":"a"}`} {
  request(t,s,"PUT",path,"b",body,400)
 }
 preference("b",`{"enabled":false}`)
 request(t,s,"PUT",receipt,"c",`{"messageId":"5","read":true}`,404)
 request(t,s,"PUT",receipt,"b",`{"messageId":"4","read":true}`,400)
 request(t,s,"PUT",receipt,"b",`{"messageId":"5","read":true}`,200)
 request(t,s,"PUT",receipt,"b",`{"messageId":"2","read":true}`,200)
 cursor(t,s,"ab","b",5,1)
 unread(0)
 status("1","read")
 status("5","delivered")
 request(t,s,"PUT",path,"b",`{"enabled":true}`,200)
 cursor(t,s,"ab","b",5,1)
 status("5","delivered")
 unread(0)
 request(t,s,"PUT",receipt,"b",`{"messageId":"5","read":true}`,200)
 cursor(t,s,"ab","b",5,5)
 status("5","read")
 request(t,s,"POST","/auth/logout","b","",200)
 request(t,s,"GET",path,"b","",401)
}

func TestPrivateReadRollback(t *testing.T) {
 s := fixture(t)
 request(t,s,"PUT","/privacy/read-receipts","b",`{"enabled":false}`,200)
 if _,err:=s.db.Exec("CREATE TRIGGER reject_public_receipt BEFORE INSERT ON chat_receipts BEGIN SELECT RAISE(ABORT,'test failure'); END");err!=nil { t.Fatal(err) }
 request(t,s,"PUT","/chats/ab/receipt","b",`{"messageId":"5","read":true}`,500)
 var n int
 if err:=s.db.QueryRow("SELECT count(*) FROM private_reads").Scan(&n);err!=nil||n!=0 { t.Fatalf("private cursor rollback: %d %v",n,err) }
}
