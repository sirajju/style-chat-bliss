package main
import (
 "testing"
 "encoding/json"
)
func TestAttachmentAccess(t *testing.T){
 s:=fixture(t)
 p:="/chats/ab/attachments?name=hello.txt"
 request(t,s,"POST",p,"c","hello",404)
 request(t,s,"POST",p,"a","",400)
 w:=request(t,s,"POST",p,"a","hello",201)
 var out struct{ID string};if json.Unmarshal(w.Body.Bytes(),&out)!=nil||out.ID==""{t.Fatal("missing attachment message")}
 path:="/chats/ab/messages/"+out.ID+"/attachment"
 if got:=request(t,s,"GET",path,"b","",200);got.Body.String()!="hello"||got.Header().Get("Content-Type")!="application/octet-stream"{t.Fatal("unexpected download")}
 request(t,s,"GET",path,"c","",404)
 request(t,s,"GET","/chats/ac/messages/"+out.ID+"/attachment","a","",404)
 request(t,s,"DELETE","/chats/ab/messages/"+out.ID,"a","",200)
 request(t,s,"GET",path,"b","",404)
}
