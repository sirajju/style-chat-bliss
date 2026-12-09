package main
import ("net/http";"strconv")
func(s *server) receipt(w http.ResponseWriter,r *http.Request,u user){
 id:=r.PathValue("chat")
 if !s.member(r.Context(),id,u.ID){fail(w,404,"CHAT_NOT_FOUND");return}
 var x struct{MessageID string;Read bool}
 if !decode(w,r,&x){return}
 mid,err:=strconv.ParseInt(x.MessageID,10,64)
 if err!=nil||mid<=0{fail(w,400,"INVALID_RECEIPT");return}
 var found int
 if s.db.QueryRowContext(r.Context(),"SELECT 1 FROM messages WHERE id=? AND chat_id=? AND sender_id<>? AND deleted=0",mid,id,u.ID).Scan(&found)!=nil{fail(w,400,"INVALID_RECEIPT");return}
 read:=int64(0);if x.Read{read=mid}
 res,err:=s.db.ExecContext(r.Context(),`INSERT INTO chat_receipts(chat_id,user_id,delivered,read_id) VALUES(?,?,?,?) ON CONFLICT(chat_id,user_id) DO UPDATE SET delivered=max(delivered,excluded.delivered),read_id=max(read_id,excluded.read_id) WHERE delivered<excluded.delivered OR read_id<excluded.read_id`,id,u.ID,mid,read)
 if err!=nil{fail(w,500,"RECEIPT_FAILED");return}
 n,err:=res.RowsAffected();if err!=nil{fail(w,500,"RECEIPT_FAILED");return};if n>0{s.notifyChat(r.Context(),id)}
 send(w,200,map[string]bool{"ok":true})
}
