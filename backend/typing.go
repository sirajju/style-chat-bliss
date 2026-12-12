package main

import (
 "net/http"
 "sync"
 "time"
)

const typingTTL = 6*time.Second
const typingLimit = 1024

type typingKey struct { chat, user string }
type typingHub struct {
 mu sync.Mutex
 entries map[typingKey]time.Time
}

// Expired entries are never visible and are reclaimed on writes.
func(h *typingHub) set(key typingKey, active bool, now time.Time) bool {
 h.mu.Lock()
 defer h.mu.Unlock()
 for k, expiry := range h.entries { if !now.Before(expiry) { delete(h.entries,k) } }
 if !active { delete(h.entries,key); return true }
 if _, exists := h.entries[key]; !exists && len(h.entries)>=typingLimit { return false }
 if h.entries==nil { h.entries=make(map[typingKey]time.Time) }
 h.entries[key]=now.Add(typingTTL)
 return true
}
func(h *typingHub) active(key typingKey, now time.Time) bool {
 h.mu.Lock()
 defer h.mu.Unlock()
 return now.Before(h.entries[key])
}
func(s *server) chatTyping(w http.ResponseWriter,r *http.Request,u user) {
 id:=r.PathValue("chat")
 var peer string
 if s.db.QueryRowContext(r.Context(),"SELECT CASE WHEN a=? THEN b ELSE a END FROM chats WHERE id=? AND (a=? OR b=?)",u.ID,id,u.ID,u.ID).Scan(&peer)!=nil { fail(w,404,"CHAT_NOT_FOUND");return }
 now:=time.Now()
 if r.Method=="GET" { send(w,200,map[string]bool{"typing":s.typing.active(typingKey{id,peer},now)});return }
 var x struct { Typing *bool }
 if !decode(w,r,&x) { return }
 if x.Typing==nil { fail(w,400,"TYPING_REQUIRED");return }
 if !s.typing.set(typingKey{id,u.ID},*x.Typing,now) { fail(w,429,"TYPING_LIMIT");return }
 send(w,200,map[string]bool{"ok":true})
}
