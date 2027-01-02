package main

import (
 "database/sql"
 "errors"
 "net/http"
 "strconv"
)

// Batch delivery is atomic for database errors. Stale or unauthorized entries
// are ignored independently, so a deleted message cannot block other chats.
func(s *server) batchDelivery(w http.ResponseWriter,r *http.Request,u user){
 var x struct{ Receipts []struct{ChatID string; MessageID string} }
 if !decode(w,r,&x){return}
 if len(x.Receipts)==0||len(x.Receipts)>200{fail(w,400,"INVALID_RECEIPTS");return}
 tx,err:=s.db.BeginTx(r.Context(),nil)
 if err!=nil{fail(w,500,"RECEIPT_FAILED");return}
 defer tx.Rollback()
 changed:=map[string]bool{}
 for _,entry:=range x.Receipts{
  mid,err:=strconv.ParseInt(entry.MessageID,10,64)
  if err!=nil||mid<=0||len(entry.ChatID)>128{continue}
  var found int
  err=tx.QueryRowContext(r.Context(),`SELECT 1 FROM messages m JOIN participants c ON c.chat_id=m.chat_id WHERE m.id=? AND c.chat_id=? AND c.user_id=? AND m.sender_id<>? AND m.deleted=0`,mid,entry.ChatID,u.ID,u.ID).Scan(&found)
  if errors.Is(err,sql.ErrNoRows){continue}
  if err!=nil{fail(w,500,"RECEIPT_FAILED");return}
  res,err:=tx.ExecContext(r.Context(),`INSERT INTO chat_receipts(chat_id,user_id,delivered,read_id) VALUES(?,?,?,0) ON CONFLICT(chat_id,user_id) DO UPDATE SET delivered=max(delivered,excluded.delivered) WHERE delivered<excluded.delivered`,entry.ChatID,u.ID,mid)
  if err!=nil{fail(w,500,"RECEIPT_FAILED");return}
  n,err:=res.RowsAffected();if err!=nil{fail(w,500,"RECEIPT_FAILED");return}
  if n>0{if err=logReceipt(r.Context(),tx,entry.ChatID,u.ID,"d",mid);err!=nil{fail(w,500,"RECEIPT_FAILED");return}}
  if n>0{changed[entry.ChatID]=true}
 }
 if tx.Commit()!=nil{fail(w,500,"RECEIPT_FAILED");return}
 for id:=range changed{s.publishReceipt(r.Context(),id,u.ID)}
 send(w,200,map[string]bool{"ok":true})
}
