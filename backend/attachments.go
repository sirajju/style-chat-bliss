package main

import (
 "io"
 "mime"
 "net/http"
 "strings"
 "strconv"
 "time"
 "unicode"
)

const maxAttachment = 25 << 20
const maxUserAttachments = 512 << 20

// Shared process-wide limit for buffered attachment transfers.
var attachmentSlots = make(chan struct{}, 2)

func acquireAttachment(w http.ResponseWriter) bool {
 select {
 case attachmentSlots <- struct{}{}: return true
 default: fail(w,429,"ATTACHMENT_BUSY"); return false
 }
}
func releaseAttachment(){ <-attachmentSlots }

// Store small attachments atomically with their message. Never serve user content inline.
func(s *server) uploadAttachment(w http.ResponseWriter,r *http.Request,u user){
 chat:=r.PathValue("chat")
 if !s.member(r.Context(),chat,u.ID){fail(w,404,"CHAT_NOT_FOUND");return}
 if !acquireAttachment(w){return};defer releaseAttachment()
 name:=strings.TrimSpace(r.URL.Query().Get("name"))
 if name==""||len(name)>200||strings.ContainsAny(name,"/\\")||strings.IndexFunc(name,unicode.IsControl)>=0{fail(w,400,"INVALID_FILENAME");return}
 rc:=http.NewResponseController(w);_=rc.SetReadDeadline(time.Now().Add(3*time.Minute));_=rc.SetWriteDeadline(time.Now().Add(4*time.Minute))
 r.Body=http.MaxBytesReader(w,r.Body,maxAttachment)
 data,err:=io.ReadAll(r.Body)
 if err!=nil{fail(w,413,"ATTACHMENT_TOO_LARGE");return}
 if len(data)==0{fail(w,400,"EMPTY_ATTACHMENT");return}
 tx,err:=s.db.BeginTx(r.Context(),nil);if err!=nil{fail(w,500,"ATTACHMENT_FAILED");return};defer tx.Rollback()
 var used int64
 if tx.QueryRowContext(r.Context(),"SELECT COALESCE(SUM(length(a.data)),0) FROM message_attachments a JOIN messages m ON m.id=a.message_id WHERE m.sender_id=?",u.ID).Scan(&used)!=nil{fail(w,500,"ATTACHMENT_FAILED");return}
 if used+int64(len(data))>maxUserAttachments{fail(w,413,"ATTACHMENT_QUOTA");return}
 now:=time.Now().Unix()
 res,err:=tx.ExecContext(r.Context(),"INSERT INTO messages(chat_id,sender_id,body,created) VALUES(?,?,?,?)",chat,u.ID,"Attachment: "+name,now)
 if err!=nil{fail(w,500,"ATTACHMENT_FAILED");return}
 id,err:=res.LastInsertId();if err!=nil{fail(w,500,"ATTACHMENT_FAILED");return}
 if _,err=tx.ExecContext(r.Context(),"INSERT INTO message_attachments VALUES(?,?,?)",id,name,data);err!=nil{fail(w,500,"ATTACHMENT_FAILED");return}
 if tx.Commit()!=nil{fail(w,500,"ATTACHMENT_FAILED");return}
 s.notifyChat(r.Context(),chat)
 s.queuePush(chat,u.ID)
 send(w,201,map[string]any{"id":strconv.FormatInt(id,10),"attachment":map[string]any{"name":name,"size":len(data)}})
}

func(s *server) downloadAttachment(w http.ResponseWriter,r *http.Request,u user){
 chat:=r.PathValue("chat")
 if !s.member(r.Context(),chat,u.ID){fail(w,404,"CHAT_NOT_FOUND");return}
 if !acquireAttachment(w){return};defer releaseAttachment()
 var name string;var data []byte
 if s.db.QueryRowContext(r.Context(),"SELECT a.name,a.data FROM message_attachments a JOIN messages m ON m.id=a.message_id WHERE m.id=? AND m.chat_id=? AND m.deleted=0",r.PathValue("message"),chat).Scan(&name,&data)!=nil{fail(w,404,"ATTACHMENT_NOT_FOUND");return}
 _=http.NewResponseController(w).SetWriteDeadline(time.Now().Add(3*time.Minute))
 w.Header().Set("Content-Type","application/octet-stream")
 w.Header().Set("Content-Disposition",mime.FormatMediaType("attachment",map[string]string{"filename":name}))
 w.Header().Set("Cache-Control","no-store")
 w.Header().Set("Content-Length",strconv.Itoa(len(data)))
 _,_=w.Write(data)
}
