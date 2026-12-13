package main

import (
 "strings"
 "testing"
)

func TestPrivacyAuthorizationAndPresence(t *testing.T) {
 s := fixture(t)
 const path = "/privacy"
 check := func(method, path, uid, body, want string) {
  t.Helper()
  w := request(t,s,method,path,uid,body,200)
  if strings.TrimSpace(w.Body.String()) != want { t.Fatalf("%s %s as %s: %s",method,path,uid,w.Body.String()) }
  if w.Header().Get("Cache-Control") != "no-store" { t.Fatal("missing cache protection") }
 }
 request(t,s,"GET",path,"","",401)
 request(t,s,"PUT",path,"",`{"showPresence":false}`,401)
 check("GET",path,"b","",`{"showPresence":true}`)
 _,release,ok := s.events.subscribe("b")
 if !ok { t.Fatal("subscribe") }
 defer release()
 check("GET","/chats/ab/presence","a","",`{"connected":true}`)
 check("PUT",path,"b",`{"showPresence":false}`,`{"showPresence":false}`)
 check("GET",path,"b","",`{"showPresence":false}`)
 check("GET",path,"a","",`{"showPresence":true}`)
 check("GET","/chats/ab/presence","a","",`{"connected":null}`)
 request(t,s,"GET","/chats/ab/presence","c","",404)
 for _,body := range []string{`{}`,`{"showPresence":null}`,`{"showPresence":"true"}`,`{"showPresence":true,"userId":"a"}`} {
  request(t,s,"PUT",path,"b",body,400)
 }
 check("GET",path,"b","",`{"showPresence":false}`)
 var visible bool
 if err := s.db.QueryRow("SELECT show_presence FROM user_privacy WHERE user_id='b'").Scan(&visible); err != nil || visible { t.Fatalf("stored preference: %v %v",visible,err) }
 check("PUT",path,"b",`{"showPresence":true}`,`{"showPresence":true}`)
 check("GET","/chats/ab/presence","a","",`{"connected":true}`)
 release()
 check("GET","/chats/ab/presence","a","",`{"connected":false}`)
 request(t,s,"POST","/auth/logout","b","",200)
 request(t,s,"GET",path,"b","",401)
 request(t,s,"PUT",path,"b",`{"showPresence":false}`,401)
}
