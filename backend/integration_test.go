package main

import (
 "database/sql"
 "net/http"
 "net/http/httptest"
 "strings"
 "testing"
 "time"
)

func fixture(t *testing.T) *server {
 t.Helper()
 db,err:=sql.Open("sqlite3",":memory:?_foreign_keys=on")
 if err!=nil{t.Fatal(err)}
 db.SetMaxOpenConns(1)
 t.Cleanup(func(){db.Close()})
 if err=schema(db);err!=nil{t.Fatal(err)}
 s:=&server{db:db,mediaDir:t.TempDir(),authSlots:make(chan struct{},2)}
 exec:=func(q string,args ...any){t.Helper();if _,err:=db.Exec(q,args...);err!=nil{t.Fatal(err)}}
 for _,id:=range []string{"a","b","c"}{
  exec("INSERT INTO users VALUES(?,?,?,?)",id,id,id+"@example.test",[]byte("unused"))
  exec("INSERT INTO sessions VALUES(?,?,?)",digest(id),id,time.Now().Add(time.Hour).Unix())
 }
 exec("INSERT INTO chats VALUES('ab','a','b'),('ac','a','c')")
 exec("INSERT INTO messages(id,chat_id,sender_id,body,created) VALUES(1,'ab','a','one',1),(2,'ab','a','two',2),(3,'ab','b','own',3),(4,'ac','a','private',4),(5,'ab','a','five',5)")
 return s
}

func request(t *testing.T,s *server,method,path,uid,body string,want int)*httptest.ResponseRecorder{
 t.Helper()
 r:=httptest.NewRequest(method,path,strings.NewReader(body))
 r.Header.Set("Content-Type","application/json")
 if uid!=""{r.AddCookie(&http.Cookie{Name:"bliss_session",Value:uid})}
 w:=httptest.NewRecorder();s.routes().ServeHTTP(w,r)
 if w.Code!=want{t.Fatalf("%s %s as %s: got %d want %d: %s",method,path,uid,w.Code,want,w.Body.String())}
 return w
}

func cursor(t *testing.T,s *server,chat,uid string,delivered,read int64){
 t.Helper();var d,r int64
 err:=s.db.QueryRow("SELECT delivered,read_id FROM chat_receipts WHERE chat_id=? AND user_id=?",chat,uid).Scan(&d,&r)
 if err!=nil||d!=delivered||r!=read{t.Fatalf("cursor %s/%s: %d,%d err=%v want %d,%d",chat,uid,d,r,err,delivered,read)}
}

func TestBatchDeliveryAuthorizationAndMonotonicity(t *testing.T){
 s:=fixture(t)
 path:="/receipts/delivery"
 request(t,s,"PUT",path,"",`{"receipts":[{"chatId":"ab","messageId":"2"}]}`,401)
 request(t,s,"PUT",path,"b",`{"receipts":[]}`,400)
 request(t,s,"PUT",path,"b",`{"receipts":[{"chatId":"ab","messageId":"2"},{"chatId":"ab","messageId":"1"},{"chatId":"ab","messageId":"3"},{"chatId":"ac","messageId":"4"},{"chatId":"ab","messageId":"4"}]}`,200)
 cursor(t,s,"ab","b",2,0)
 var n int
 if err:=s.db.QueryRow("SELECT count(*) FROM chat_receipts").Scan(&n);err!=nil||n!=1{t.Fatalf("unexpected receipts: %d %v",n,err)}
 request(t,s,"PUT","/chats/ab/receipt","b",`{"messageId":"2","read":true}`,200)
 request(t,s,"PUT",path,"b",`{"receipts":[{"chatId":"ab","messageId":"1"},{"chatId":"ab","messageId":"5"}]}`,200)
 cursor(t,s,"ab","b",5,2)
}

func TestBatchDeliveryRollback(t *testing.T){
 s:=fixture(t)
 if _,err:=s.db.Exec("CREATE TRIGGER reject_receipt BEFORE UPDATE ON chat_receipts WHEN NEW.delivered=5 BEGIN SELECT RAISE(ABORT,'test failure'); END");err!=nil{t.Fatal(err)}
 request(t,s,"PUT","/receipts/delivery","b",`{"receipts":[{"chatId":"ab","messageId":"2"},{"chatId":"ab","messageId":"5"}]}`,500)
 var n int
 if err:=s.db.QueryRow("SELECT count(*) FROM chat_receipts").Scan(&n);err!=nil||n!=0{t.Fatalf("rollback failed: %d %v",n,err)}
}

func TestMessageAuthorizationAndPrivateFlags(t *testing.T){
 s:=fixture(t)
 request(t,s,"GET","/chats/ab/messages","c","",404)
 request(t,s,"POST","/chats/ab/messages","c",`{"text":"intrusion"}`,404)
 request(t,s,"PATCH","/chats/ab/messages/1","b",`{"text":"intrusion"}`,404)
 request(t,s,"DELETE","/chats/ab/messages/1","b","",404)
 request(t,s,"PUT","/chats/ab/messages/4/flags","b",`{"pinned":true}`,404)
 request(t,s,"PUT","/chats/ab/messages/1/flags","c",`{"pinned":true}`,404)
 request(t,s,"PUT","/chats/ab/messages/1/flags","b",`{"bookmarked":true}`,200)
 request(t,s,"PUT","/chats/ab/messages/1/flags","b",`{"pinned":true}`,200)
 var n int
 if err:=s.db.QueryRow("SELECT count(*) FROM message_bookmarks WHERE user_id='b' AND message_id=1").Scan(&n);err!=nil||n!=1{t.Fatalf("bookmark missing: %d %v",n,err)}
 if err:=s.db.QueryRow("SELECT count(*) FROM message_bookmarks WHERE user_id='a'").Scan(&n);err!=nil||n!=0{t.Fatalf("bookmark leaked: %d %v",n,err)}
 request(t,s,"PUT","/chats/ab/messages/1/flags","a",`{"pinned":false}`,200)
 if err:=s.db.QueryRow("SELECT count(*) FROM message_pins").Scan(&n);err!=nil||n!=0{t.Fatalf("shared pin not removed: %d %v",n,err)}
}

func TestExpiredAndRevokedSessions(t *testing.T){
 s:=fixture(t)
 request(t,s,"GET","/auth/get-session","a","",200)
 request(t,s,"POST","/auth/logout","a","",200)
 request(t,s,"GET","/auth/get-session","a","",401)
 if _,err:=s.db.Exec("UPDATE sessions SET expires=0 WHERE user_id='b'");err!=nil{t.Fatal(err)}
 request(t,s,"GET","/chats","b","",401)
}


func TestTypingHTTPAuthorizationAndIsolation(t *testing.T) {
 s := fixture(t)
 path := "/chats/ab/typing"
 expect := func(chat, uid string, want bool) {
  t.Helper()
  w := request(t,s,"GET","/chats/"+chat+"/typing",uid,"",200)
  expected := "{\"activity\":\"\",\"typing\":false}"
  if want { expected = "{\"activity\":\"typing\",\"typing\":true}" }
  if strings.TrimSpace(w.Body.String()) != expected { t.Fatalf("typing %s/%s: %s",chat,uid,w.Body.String()) }
 }
 request(t,s,"GET",path,"","",401)
 request(t,s,"PUT",path,"",`{"typing":true}`,401)
 request(t,s,"GET",path,"c","",404)
 request(t,s,"PUT",path,"c",`{"typing":true}`,404)
 request(t,s,"PUT",path,"a",`{}`,400)
 request(t,s,"PUT",path,"a",`{"typing":null}`,400)
 expect("ab","b",false)
 request(t,s,"PUT",path,"a",`{"typing":true}`,200)
 request(t,s,"PUT",path,"a",`{"typing":true,"activity":"dancing"}`,400)
 request(t,s,"PUT",path,"a",`{"typing":true,"activity":"recording"}`,200)
 if w:=request(t,s,"GET",path,"b","",200); !strings.Contains(w.Body.String(),`"activity":"recording"`) { t.Fatalf("recording not reported: %s",w.Body.String()) }
 request(t,s,"PUT",path,"a",`{"typing":true}`,200)
 expect("ab","b",true)
 expect("ab","a",false)
 expect("ac","c",false)
 request(t,s,"PUT",path,"c",`{"typing":false}`,404)
 expect("ab","b",true)
 request(t,s,"PUT",path,"b",`{"typing":false}`,200)
 expect("ab","b",true)
 request(t,s,"PUT",path,"a",`{"typing":false}`,200)
 expect("ab","b",false)
 request(t,s,"POST","/auth/logout","a","",200)
 request(t,s,"PUT",path,"a",`{"typing":true}`,401)
 expect("ab","b",false)
}


func TestChatPresenceAuthorizationAndMultipleStreams(t *testing.T) {
 s := fixture(t)
 path := "/chats/ab/presence"
 expect := func(uid string, want bool) {
  t.Helper()
  w := request(t,s,"GET",path,uid,"",200)
  expected := "{\"connected\":false}"
  if want { expected = "{\"connected\":true}" }
  if strings.TrimSpace(w.Body.String()) != expected { t.Fatalf("presence: %s",w.Body.String()) }
 }
 request(t,s,"GET",path,"","",401)
 request(t,s,"GET",path,"c","",404)
 expect("a",false)
 _,release,ok := s.events.subscribe("b", false)
 if !ok { t.Fatal("subscribe") }
 defer release()
 _,release2,ok := s.events.subscribe("b", false)
 if !ok { t.Fatal("subscribe second") }
 defer release2()
 expect("a",true)
 expect("b",false)
 release()
 expect("a",true)
 release2()
 expect("a",false)
}
