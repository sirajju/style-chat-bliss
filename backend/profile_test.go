package main

import (
 "encoding/json"
 "strings"
 "testing"
)

func TestProfileAuthorizationAndPersistence(t *testing.T) {
 s := fixture(t)
 const path = "/profile"
 read := func(uid string) profileData {
  t.Helper()
  w := request(t,s,"GET",path,uid,"",200)
  var p profileData
  if err := json.Unmarshal(w.Body.Bytes(), &p); err != nil { t.Fatal(err) }
  return p
 }
 request(t,s,"GET",path,"","",401)
 request(t,s,"PUT",path,"",`{"name":"intruder"}`,401)
 original := profileData{Name:"a",Email:"a@example.test"}
 if got := read("a"); got != original { t.Fatalf("default profile: %+v",got) }
 body := `{"name":" Alice ","about":" hello ","phone":" 123 ","location":" here "}`
 request(t,s,"PUT",path,"a",body,200)
 want := profileData{Name:"Alice",Email:"a@example.test",About:"hello",Phone:"123",Location:"here"}
 if got := read("a"); got != want { t.Fatalf("saved profile: %+v",got) }
 if got := read("b"); got != (profileData{Name:"b",Email:"b@example.test"}) { t.Fatalf("peer profile changed: %+v",got) }
 request(t,s,"PUT",path,"a",`{"name":"Other","email":"b@example.test"}`,400)
 request(t,s,"PUT",path,"a",`{"name":"Other","userId":"b"}`,400)
 request(t,s,"PUT",path,"a",`{"name":" "}`,400)
 request(t,s,"PUT",path,"a",`{"name":"Other","about":"`+strings.Repeat("x",501)+`"}`,400)
 if got := read("a"); got != want { t.Fatalf("invalid update changed profile: %+v",got) }
 w := request(t,s,"GET","/auth/get-session","a","",200)
 var u user
 if err := json.Unmarshal(w.Body.Bytes(), &u); err != nil || u.Name != want.Name || u.Email != want.Email { t.Fatalf("session identity: %+v %v",u,err) }
 request(t,s,"POST","/auth/logout","a","",200)
 request(t,s,"GET",path,"a","",401)
 request(t,s,"PUT",path,"a",body,401)
}

func TestProfileAtomicRollback(t *testing.T) {
 s := fixture(t)
 request(t,s,"PUT","/profile","a",`{"name":"Alice","about":"original"}`,200)
 if _,err := s.db.Exec("CREATE TRIGGER reject_profile BEFORE UPDATE ON user_profiles BEGIN SELECT RAISE(ABORT,'test failure'); END"); err != nil { t.Fatal(err) }
 request(t,s,"PUT","/profile","a",`{"name":"Changed","about":"changed"}`,500)
 w := request(t,s,"GET","/profile","a","",200)
 var p profileData
 if err := json.Unmarshal(w.Body.Bytes(), &p); err != nil || p.Name != "Alice" || p.About != "original" { t.Fatalf("rollback: %+v %v",p,err) }
}
