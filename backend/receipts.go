package main
import ("net/http";"strconv")
func(s *server) receipt(w http.ResponseWriter,r *http.Request,u user){
 id:=r.PathValue("chat")
 if !s.member(r.Context(),id,u.ID){fail(w,404,"CHAT_NOT_FOUND");return}
 var x struct{MessageID string;Read bool}
 if !decode(w,r,&x){return}
 mid,err:=strconv.ParseInt(x.MessageID,10,64)
 if err!=nil||mid<=0{fail(w,400,"INVALID_RECEIPT");return}
 read:=int64(0);if x.Read{read=mid}
 tx,err:=s.db.BeginTx(r.Context(),nil)
 if err!=nil{fail(w,500,"RECEIPT_FAILED");return};defer tx.Rollback()
 var found int
 if tx.QueryRowContext(r.Context(),"SELECT 1 FROM messages m WHERE m.id=? AND m.chat_id=? AND m.sender_id<>? AND m.deleted=0 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.message_id=m.id AND h.user_id=?)",mid,id,u.ID,u.ID).Scan(&found)!=nil{fail(w,400,"INVALID_RECEIPT");return}
 if x.Read {
  if _,err=tx.ExecContext(r.Context(),"INSERT INTO private_reads(chat_id,user_id,read_id) VALUES(?,?,?) ON CONFLICT(chat_id,user_id) DO UPDATE SET read_id=max(read_id,excluded.read_id)",id,u.ID,mid);err!=nil{fail(w,500,"RECEIPT_FAILED");return}
  var enabled bool
  if err=tx.QueryRowContext(r.Context(),"SELECT COALESCE((SELECT enabled FROM read_privacy WHERE user_id=?),1)",u.ID).Scan(&enabled);err!=nil{fail(w,500,"RECEIPT_FAILED");return}
  if !enabled{read=0}
  if _,err=tx.ExecContext(r.Context(),"UPDATE chat_prefs SET marked_unread=0 WHERE user_id=? AND chat_id=? AND marked_unread=1",u.ID,id);err!=nil{fail(w,500,"RECEIPT_FAILED");return}
 }
 res,err:=tx.ExecContext(r.Context(),`INSERT INTO chat_receipts(chat_id,user_id,delivered,read_id) VALUES(?,?,?,?) ON CONFLICT(chat_id,user_id) DO UPDATE SET delivered=max(delivered,excluded.delivered),read_id=max(read_id,excluded.read_id) WHERE delivered<excluded.delivered OR read_id<excluded.read_id`,id,u.ID,mid,read)
 if err!=nil{fail(w,500,"RECEIPT_FAILED");return}
 if err=logReceipt(r.Context(),tx,id,u.ID,"d",mid);err!=nil{fail(w,500,"RECEIPT_FAILED");return}
 if read>0{if err=logReceipt(r.Context(),tx,id,u.ID,"r",read);err!=nil{fail(w,500,"RECEIPT_FAILED");return}}
 n,err:=res.RowsAffected();if err!=nil{fail(w,500,"RECEIPT_FAILED");return};if tx.Commit()!=nil{fail(w,500,"RECEIPT_FAILED");return};if n>0{s.publishReceipt(r.Context(),id,u.ID)}else if x.Read{s.events.notify(u.ID)}
 send(w,200,map[string]bool{"ok":true})
}

func(s *server) readPrivacy(w http.ResponseWriter,r *http.Request,u user){
 var x struct{ Enabled *bool `json:"enabled"` }
 if r.Method=="PUT"{
  if !decode(w,r,&x){return};if x.Enabled==nil{fail(w,400,"INVALID_PRIVACY");return}
  if _,err:=s.db.ExecContext(r.Context(),"INSERT INTO read_privacy(user_id,enabled) VALUES(?,?) ON CONFLICT(user_id) DO UPDATE SET enabled=excluded.enabled",u.ID,*x.Enabled);err!=nil{fail(w,500,"PRIVACY_FAILED");return}
 }else{
  var enabled bool
  if err:=s.db.QueryRowContext(r.Context(),"SELECT COALESCE((SELECT enabled FROM read_privacy WHERE user_id=?),1)",u.ID).Scan(&enabled);err!=nil{fail(w,500,"PRIVACY_FAILED");return};x.Enabled=&enabled
 }
 send(w,200,x)
}
