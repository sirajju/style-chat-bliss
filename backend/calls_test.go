package main
import("encoding/json";"testing";"time")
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
 request(t,s,"POST",p+"/signals","a",`{"kind":"offer","data":{"sdp":"test"}}`,200)
 request(t,s,"POST",p+"/signals","c",`{"kind":"ice","data":{}}`,404)
 w=request(t,s,"GET",p,"b","",200)
 var result struct{Signals []callSignal};if err:=json.Unmarshal(w.Body.Bytes(),&result);err!=nil||len(result.Signals)!=1||result.Signals[0].Kind!="offer"{t.Fatal("missing offer",err)}
 request(t,s,"POST",p+"/signals","b",`{"kind":"end"}`,200)
 request(t,s,"POST",p+"/signals","a",`{"kind":"offer","data":{}}`,409)
 request(t,s,"POST","/chats/ac/calls","a",`{"mode":"audio"}`,201)
}

func TestCallIdleExpiry(t *testing.T){
 now:=time.Now()
 c:=&callState{ID:"call",Caller:"a",Callee:"b",Status:"accepted",Expires:now.Add(2*time.Hour),CallerSeen:now,CalleeSeen:now}
 h:=callHub{calls:map[string]*callState{"call":c},active:map[string]string{"a":"call","b":"call"}}
 c.touch("a",now.Add(60*time.Second))
 h.prune(now.Add(89*time.Second))
 if h.calls["call"]==nil{t.Fatal("expired early")}
 h.prune(now.Add(90*time.Second))
 if len(h.calls)!=0||len(h.active)!=0{t.Fatal("abandoned call retained")}
}
func TestCallBothParticipantsKeepAlive(t *testing.T){
 now:=time.Now()
 c:=&callState{ID:"call",Caller:"a",Callee:"b",Status:"accepted",Expires:now.Add(2*time.Hour),CallerSeen:now,CalleeSeen:now}
 h:=callHub{calls:map[string]*callState{"call":c},active:map[string]string{"a":"call","b":"call"}}
 c.touch("a",now.Add(time.Minute));c.touch("b",now.Add(time.Minute))
 h.prune(now.Add(100*time.Second))
 if h.calls["call"]==nil{t.Fatal("active call expired")}
 h.prune(now.Add(2*time.Hour))
 if len(h.calls)!=0{t.Fatal("absolute expiry not enforced")}
}

func TestCallRangWhenCalleeFetches(t *testing.T){
 s:=fixture(t)
 w:=request(t,s,"POST","/chats/ab/calls","a",`{"mode":"audio"}`,201)
 var c callState;if err:=json.Unmarshal(w.Body.Bytes(),&c);err!=nil||c.Rang{t.Fatal("a new call is not ringing yet",err)}
 rang:=func()bool{var r struct{Call callState};json.Unmarshal(request(t,s,"GET","/calls/"+c.ID,"a","",200).Body.Bytes(),&r);return r.Call.Rang}
 if rang(){t.Fatal("the caller fetching its own call must not mark it ringing")}
 request(t,s,"GET","/calls","b","",200)
 if !rang(){t.Fatal("callee fetching the call should mark it ringing")}
}
