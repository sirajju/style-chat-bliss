package main

import (
 "encoding/json"
 "bytes"
 "net/http"
 "sync"
 "time"
)

// Ephemeral signaling only. Media never passes through this service.
type callSignal struct {
 Seq uint64 `json:"seq"`
 From string `json:"from"`
 Kind string `json:"kind"`
 Data json.RawMessage `json:"data,omitempty"`
}
type callState struct {
 ID string `json:"id"`
 Chat string `json:"chatId"`
 Caller string `json:"caller"`
 CallerName string `json:"callerName"`
 Callee string `json:"callee"`
 CalleeName string `json:"calleeName"`
 Mode string `json:"mode"`
 Status string `json:"status"`
 // Rang: the callee's device has the call, so the caller shows "Ringing…" instead of "Calling…".
 Rang bool `json:"rang"`
 Expires time.Time `json:"expires"`
 Signals []callSignal `json:"-"`
 CallerSeen time.Time `json:"-"`
 CalleeSeen time.Time `json:"-"`
}
type callHub struct { mu sync.Mutex; calls map[string]*callState; active map[string]string }
const callIdleTimeout = 90*time.Second
func(c *callState) touch(id string, now time.Time) {
 if c.Status!="accepted"{return};if id==c.Caller{c.CallerSeen=now}else if id==c.Callee{c.CalleeSeen=now}
}
func(h *callHub) prune(now time.Time) {
 for id,c:=range h.calls { if !now.Before(c.Expires)||(c.Status=="accepted"&&(now.Sub(c.CallerSeen)>=callIdleTimeout||now.Sub(c.CalleeSeen)>=callIdleTimeout)) {delete(h.calls,id);if h.active[c.Caller]==id{delete(h.active,c.Caller)};if h.active[c.Callee]==id{delete(h.active,c.Callee)}} }
}
func(s *server) startCall(w http.ResponseWriter,r *http.Request,u user){
 var x struct{Mode string};if !decode(w,r,&x){return}
 if x.Mode!="audio"&&x.Mode!="video"{fail(w,400,"INVALID_MODE");return}
 chat:=r.PathValue("chat");var a,b string
 if s.db.QueryRowContext(r.Context(),"SELECT a,b FROM chats WHERE id=? AND (a=? OR b=?)",chat,u.ID,u.ID).Scan(&a,&b)!=nil{fail(w,404,"CHAT_NOT_FOUND");return}
 peer:=a;if peer==u.ID{peer=b}
 var peerName string
 if s.db.QueryRowContext(r.Context(),"SELECT name FROM users WHERE id=?",peer).Scan(&peerName)!=nil{fail(w,404,"CONTACT_NOT_FOUND");return}
 h:=&s.calls;h.mu.Lock();h.prune(time.Now())
 if len(h.calls)>=256||h.active[u.ID]!=""||h.active[peer]!=""{h.mu.Unlock();fail(w,409,"CALL_BUSY");return}
 if h.calls==nil{h.calls=make(map[string]*callState);h.active=make(map[string]string)}
 c:=&callState{ID:token(),Chat:chat,Caller:u.ID,CallerName:u.Name,Callee:peer,CalleeName:peerName,Mode:x.Mode,Status:"ringing",Expires:time.Now().Add(time.Minute)}
 // Unanswered calls remain missed across timeouts and service restarts.
 if _,err:=s.db.ExecContext(r.Context(),"INSERT INTO call_history VALUES(?,?,?,?,?,unixepoch(),'missed')",c.ID,chat,u.ID,peer,c.Mode);err!=nil{h.mu.Unlock();fail(w,500,"CALL_FAILED");return}
 h.calls[c.ID]=c;h.active[u.ID]=c.ID;h.active[peer]=c.ID;out:=*c;h.mu.Unlock()
 s.events.notify(u.ID,peer);s.queueAndroidPush(chat,u.ID,"call",out.ID,out.Expires.Unix());send(w,201,out)
}
// rang records that the callee's device fetched a ringing call: it is ringing there now.
func(c *callState) rang(id string) bool {
 if c.Status!="ringing"||id!=c.Callee||c.Rang{return false};c.Rang=true;return true
}
func(s *server) listCalls(w http.ResponseWriter,r *http.Request,u user){
 h:=&s.calls;h.mu.Lock();h.prune(time.Now());out:=[]callState{};tell:=""
 if c:=h.calls[h.active[u.ID]];c!=nil{if c.rang(u.ID){tell=c.Caller};out=append(out,*c)};h.mu.Unlock()
 if tell!=""{s.events.notify(tell)};send(w,200,out)
}
func(s *server) getCall(w http.ResponseWriter,r *http.Request,u user){
 h:=&s.calls;h.mu.Lock();h.prune(time.Now());c:=h.calls[r.PathValue("call")]
 if c==nil||(c.Caller!=u.ID&&c.Callee!=u.ID){h.mu.Unlock();fail(w,404,"CALL_NOT_FOUND");return}
 tell:=c.rang(u.ID)
 c.touch(u.ID,time.Now());out:=*c;signals:=[]callSignal{};for _,v:=range c.Signals{if v.From!=u.ID{signals=append(signals,v)}};h.mu.Unlock()
 if tell{s.events.notify(out.Caller)};send(w,200,map[string]any{"call":out,"signals":signals})
}
func(s *server) signalCall(w http.ResponseWriter,r *http.Request,u user){
 var x struct{Kind string;Data json.RawMessage};if !decode(w,r,&x){return}
 if len(x.Data)>16384{fail(w,400,"SIGNAL_TOO_LARGE");return}
 h:=&s.calls;h.mu.Lock();h.prune(time.Now());c:=h.calls[r.PathValue("call")]
 if c==nil||(c.Caller!=u.ID&&c.Callee!=u.ID){h.mu.Unlock();fail(w,404,"CALL_NOT_FOUND");return}
 valid:=false
 switch x.Kind {
 case "accept":valid=c.Status=="ringing"&&u.ID==c.Callee
 case "decline":valid=c.Status=="ringing"&&u.ID==c.Callee
 case "end":valid=c.Status=="ringing"||c.Status=="accepted"
 case "offer":valid=c.Status=="accepted"&&u.ID==c.Caller&&len(x.Data)>0
 case "answer":valid=c.Status=="accepted"&&u.ID==c.Callee&&len(x.Data)>0
 case "ice":valid=c.Status=="accepted"&&len(x.Data)>0
 }
 if c.Status=="ended"&&x.Kind=="end"{out:=*c;h.mu.Unlock();send(w,200,out);return}
 if !valid{h.mu.Unlock();fail(w,409,"INVALID_CALL_STATE");return}
 if x.Kind=="offer"||x.Kind=="answer"||x.Kind=="ice"{
 for _,v:=range c.Signals{if v.From==u.ID&&v.Kind==x.Kind&&bytes.Equal(v.Data,x.Data){c.touch(u.ID,time.Now());out:=*c;h.mu.Unlock();send(w,200,out);return}}
 }
 if x.Kind=="accept"||x.Kind=="decline" {
 outcome:="answered";if x.Kind=="decline"{outcome="declined"}
 if _,err:=s.db.ExecContext(r.Context(),"UPDATE call_history SET outcome=? WHERE id=?",outcome,c.ID);err!=nil{h.mu.Unlock();fail(w,500,"CALL_FAILED");return}
 }
 if x.Kind=="accept"{c.Status="accepted";now:=time.Now();c.Expires=now.Add(2*time.Hour);c.CallerSeen=now;c.CalleeSeen=now}
 if x.Kind=="decline"||x.Kind=="end"{c.Status="ended";c.Expires=time.Now().Add(time.Minute);delete(h.active,c.Caller);delete(h.active,c.Callee);c.Signals=nil
 }else if x.Kind!="accept"{
 // Bound total retained payload per call to 256 KiB and 128 signals.
 size:=len(x.Data);for _,v:=range c.Signals{size+=len(v.Data)}
 if len(c.Signals)>=128||size>256<<10{h.mu.Unlock();fail(w,429,"SIGNAL_LIMIT");return}
 c.Signals=append(c.Signals,callSignal{Seq:uint64(len(c.Signals)+1),From:u.ID,Kind:x.Kind,Data:x.Data})
 }
 c.touch(u.ID,time.Now());a,b:=c.Caller,c.Callee;out:=*c;h.mu.Unlock();s.events.notify(a,b);send(w,200,out)
}
