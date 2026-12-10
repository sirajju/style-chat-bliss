package main
import("encoding/json";"testing")
func TestCallSignalingAuthorization(t *testing.T){
 s:=fixture(t)
 request(t,s,"POST","/chats/ab/calls","c",`{"mode":"video"}`,404)
 w:=request(t,s,"POST","/chats/ab/calls","a",`{"mode":"video"}`,201)
 var c callState;if err:=json.Unmarshal(w.Body.Bytes(),&c);err!=nil||c.ID==""{t.Fatal("missing call",err)}
 p:="/calls/"+c.ID
 request(t,s,"GET",p,"c","",404)
 request(t,s,"POST",p+"/signals","a",`{"kind":"accept"}`,409)
 request(t,s,"POST",p+"/signals","b",`{"kind":"accept"}`,200)
 request(t,s,"POST",p+"/signals","a",`{"kind":"offer","data":{"sdp":"test"}}`,200)
 request(t,s,"POST",p+"/signals","c",`{"kind":"ice","data":{}}`,404)
 w=request(t,s,"GET",p,"b","",200)
 var result struct{Signals []callSignal};if err:=json.Unmarshal(w.Body.Bytes(),&result);err!=nil||len(result.Signals)!=1||result.Signals[0].Kind!="offer"{t.Fatal("missing offer",err)}
 request(t,s,"POST",p+"/signals","b",`{"kind":"end"}`,200)
 request(t,s,"POST",p+"/signals","a",`{"kind":"offer","data":{}}`,409)
 request(t,s,"POST","/chats/ac/calls","a",`{"mode":"audio"}`,201)
}
