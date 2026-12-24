package main

import (
 "net/http"
 "sync"
 "time"
)

const typingTTL = 6*time.Second
const typingLimit = 1024

type typingKey struct { chat, user string }
type typingEntry struct { expiry time.Time; kind string }
type typingHub struct {
 mu sync.Mutex
 entries map[typingKey]typingEntry
}

// What a person is doing in a chat: typing text or recording a voice note (WhatsApp's "recording audio…").
var typingKinds = map[string]bool{"typing": true, "recording": true}

// Expired entries are never visible and are reclaimed on writes.
func(h *typingHub) set(key typingKey, active bool, now time.Time) bool { return h.setKind(key, active, "typing", now) }
func(h *typingHub) setKind(key typingKey, active bool, kind string, now time.Time) bool {
 h.mu.Lock()
 defer h.mu.Unlock()
 for k, e := range h.entries { if !now.Before(e.expiry) { delete(h.entries,k) } }
 if !active { delete(h.entries,key); return true }
 if _, exists := h.entries[key]; !exists && len(h.entries)>=typingLimit { return false }
 if h.entries==nil { h.entries=make(map[typingKey]typingEntry) }
 h.entries[key]=typingEntry{now.Add(typingTTL), kind}
 return true
}
func(h *typingHub) active(key typingKey, now time.Time) bool { return h.activity(key, now) != "" }
// The current activity, or "" when none.
func(h *typingHub) activity(key typingKey, now time.Time) string {
 h.mu.Lock()
 defer h.mu.Unlock()
 e := h.entries[key]
 if !now.Before(e.expiry) { return "" }
 return e.kind
}
func(s *server) chatTyping(w http.ResponseWriter,r *http.Request,u user) {
 id:=r.PathValue("chat")
 var peer string
 if s.db.QueryRowContext(r.Context(),"SELECT CASE WHEN a=? THEN b ELSE a END FROM chats WHERE id=? AND (a=? OR b=?)",u.ID,id,u.ID,u.ID).Scan(&peer)!=nil { fail(w,404,"CHAT_NOT_FOUND");return }
 now:=time.Now()
 if r.Method=="GET" {
  kind:=s.typing.activity(typingKey{id,peer},now)
  send(w,200,map[string]any{"typing":kind!="","activity":kind})
  return
 }
 var x struct { Typing *bool; Activity string }
 if !decode(w,r,&x) { return }
 if x.Typing==nil { fail(w,400,"TYPING_REQUIRED");return }
 kind:=x.Activity
 if kind=="" { kind="typing" }
 if !typingKinds[kind] { fail(w,400,"ACTIVITY_INVALID");return }
 if !s.typing.setKind(typingKey{id,u.ID},*x.Typing,kind,now) { fail(w,429,"TYPING_LIMIT");return }
 send(w,200,map[string]bool{"ok":true})
}
