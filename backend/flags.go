package main

import (
 "net/http"
 "strconv"
)

// Pins are shared within a conversation; bookmarks belong only to their owner.
func (s *server) messageFlags(w http.ResponseWriter,r *http.Request,u user) {
 chat:=r.PathValue("chat")
 if !s.member(r.Context(),chat,u.ID){fail(w,404,"CHAT_NOT_FOUND");return}
 id,err:=strconv.ParseInt(r.PathValue("message"),10,64)
 if err!=nil||id<1{fail(w,400,"INVALID_MESSAGE");return}
 var x struct{Pinned *bool; Bookmarked *bool}
 if !decode(w,r,&x){return}
 if (x.Pinned==nil)==(x.Bookmarked==nil){fail(w,400,"INVALID_FLAGS");return}
 tx,err:=s.db.BeginTx(r.Context(),nil)
 if err!=nil{fail(w,500,"FLAGS_FAILED");return};defer tx.Rollback()
 var exists int
 if tx.QueryRowContext(r.Context(),"SELECT 1 FROM messages WHERE id=? AND chat_id=? AND deleted=0",id,chat).Scan(&exists)!=nil{fail(w,404,"MESSAGE_NOT_FOUND");return}
 if x.Pinned!=nil {
  if *x.Pinned {_,err=tx.ExecContext(r.Context(),"INSERT INTO message_pins VALUES(?) ON CONFLICT DO NOTHING",id)} else {_,err=tx.ExecContext(r.Context(),"DELETE FROM message_pins WHERE message_id=?",id)}
 } else {
  if *x.Bookmarked {_,err=tx.ExecContext(r.Context(),"INSERT INTO message_bookmarks VALUES(?,?) ON CONFLICT DO NOTHING",u.ID,id)} else {_,err=tx.ExecContext(r.Context(),"DELETE FROM message_bookmarks WHERE user_id=? AND message_id=?",u.ID,id)}
 }
 if err!=nil{fail(w,500,"FLAGS_FAILED");return}
 if tx.Commit()!=nil{fail(w,500,"FLAGS_FAILED");return}
 if x.Pinned!=nil{s.notifyChat(r.Context(),chat)}else{s.events.notify(u.ID)}
 send(w,200,map[string]bool{"ok":true})
}
