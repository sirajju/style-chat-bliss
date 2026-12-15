package main

import (
 "context"
 "fmt"
 "net/http"
 "sync"
 "time"
)

// Coalesced invalidations, not message payloads. A slow subscriber never blocks a writer.
type eventHub struct {
 mu sync.Mutex
 clients map[string]map[chan struct{}]struct{}
 total int
}
func(h *eventHub) subscribe(id string)(chan struct{},func(),bool){
 h.mu.Lock();defer h.mu.Unlock()
 if h.total>=512||len(h.clients[id])>=4{return nil,nil,false}
 if h.clients==nil{h.clients=make(map[string]map[chan struct{}]struct{})}
 if h.clients[id]==nil{h.clients[id]=make(map[chan struct{}]struct{})}
 c:=make(chan struct{},1);h.clients[id][c]=struct{}{};h.total++
 var once sync.Once
 return c,func(){once.Do(func(){h.mu.Lock();defer h.mu.Unlock();delete(h.clients[id],c);h.total--;if len(h.clients[id])==0{delete(h.clients,id)}})},true
}
func(h *eventHub) notify(ids ...string){
 h.mu.Lock();defer h.mu.Unlock()
 for _,id:=range ids{for c:=range h.clients[id]{select{case c<-struct{}{}:default:}}}
}
func(s *server) notifyChat(ctx context.Context,id string){
 rows,err:=s.db.QueryContext(ctx,"SELECT user_id FROM participants WHERE chat_id=?",id)
 if err!=nil{return};defer rows.Close()
 for rows.Next(){var uid string;if rows.Scan(&uid)==nil{s.events.notify(uid)}}
}
func(s *server) stream(w http.ResponseWriter,r *http.Request,u user){
 c,release,ok:=s.events.subscribe(u.ID);if !ok{fail(w,429,"STREAM_LIMIT");return};defer release()
 rc:=http.NewResponseController(w)
 if rc.SetWriteDeadline(time.Now().Add(10*time.Second))!=nil{fail(w,500,"STREAM_UNAVAILABLE");return}
 w.Header().Set("Content-Type","text/event-stream");w.Header().Set("Cache-Control","no-store");w.Header().Set("X-Accel-Buffering","no")
 write:=func(body string)bool{
  if rc.SetWriteDeadline(time.Now().Add(10*time.Second))!=nil{return false}
  if _,err:=fmt.Fprint(w,body);err!=nil{return false};return rc.Flush()==nil
 }
 if !write("retry: 3000\nevent: change\ndata: {}\n\n"){return}
 heartbeat:=time.NewTicker(20*time.Second);defer heartbeat.Stop()
 lifetime:=time.NewTimer(10*time.Minute);defer lifetime.Stop()
 for{select{
 case <-r.Context().Done():return
 case <-lifetime.C:return
 case <-heartbeat.C:
  if _,err:=s.current(r);err!=nil{return}
  if !write(": heartbeat\n\n"){return}
 case <-c:
  if _,err:=s.current(r);err!=nil{return}
  if !write("event: change\ndata: {}\n\n"){return}
 }}
}
