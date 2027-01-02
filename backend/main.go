package main

import (
 "context"
 "crypto/rand"
 "crypto/sha256"
 "database/sql"
 "encoding/hex"
 "encoding/json"
 "errors"
 "log"
 "net/http";"io"
 "net/mail"
 "os"
 "strings"
 "strconv"
 "time"
 "runtime"

 _ "github.com/mattn/go-sqlite3"
 "golang.org/x/crypto/bcrypt"
)

type server struct { db *sql.DB; mediaDir string; secure bool; authSlots chan struct{}; events eventHub; calls callHub; typing typingHub; platform platformCache; admin adminSessions; fcm *fcmTransport; androidEvidenceVerifier androidEnrollmentEvidenceVerifier; webPushBell,androidPushBell pushBell }
type user struct { ID string `json:"id"`; Name string `json:"name"`; Email string `json:"email"` }
func token() string { b:=make([]byte,32); if _,err:=rand.Read(b);err!=nil{panic(err)};return hex.EncodeToString(b) }
func digest(s string) string { h:=sha256.Sum256([]byte(s));return hex.EncodeToString(h[:]) }
func send(w http.ResponseWriter,status int,v any){w.Header().Set("Content-Type","application/json");w.Header().Set("Cache-Control","no-store");w.WriteHeader(status);_ = json.NewEncoder(w).Encode(v)}
func fail(w http.ResponseWriter,status int,code string){send(w,status,map[string]string{"code":code,"message":code})}
func decode(w http.ResponseWriter,r *http.Request,v any) bool {
 if !strings.EqualFold(strings.TrimSpace(strings.SplitN(r.Header.Get("Content-Type"),";",2)[0]),"application/json"){fail(w,415,"JSON_REQUIRED");return false}
 d:=json.NewDecoder(http.MaxBytesReader(w,r.Body,64<<10));d.DisallowUnknownFields()
 if d.Decode(v)!=nil||d.Decode(&struct{}{})!=io.EOF{fail(w,400,"INVALID_JSON");return false};return true
}
func schema(db *sql.DB) error { _,err:=db.Exec(`
CREATE TABLE IF NOT EXISTS users(id TEXT PRIMARY KEY,name TEXT NOT NULL,email TEXT NOT NULL UNIQUE,password BLOB NOT NULL);
CREATE TABLE IF NOT EXISTS verified(user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE);
CREATE TABLE IF NOT EXISTS recovery(user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,hash TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS challenges(email TEXT,purpose TEXT,challenge TEXT UNIQUE,hash TEXT,expires INTEGER,attempts INTEGER,PRIMARY KEY(email,purpose));
CREATE TABLE IF NOT EXISTS auth_limits(bucket TEXT PRIMARY KEY,hits INTEGER,expires INTEGER);
CREATE TABLE IF NOT EXISTS profile_photos(user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,version TEXT UNIQUE NOT NULL,data BLOB NOT NULL);
CREATE TABLE IF NOT EXISTS user_profiles(user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,about TEXT NOT NULL DEFAULT '',phone TEXT NOT NULL DEFAULT '',location TEXT NOT NULL DEFAULT '');
CREATE TABLE IF NOT EXISTS user_privacy(user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,show_presence INTEGER NOT NULL CHECK(show_presence IN (0,1)));
CREATE TABLE IF NOT EXISTS sessions(hash TEXT PRIMARY KEY,user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,expires INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS vapid(id INTEGER PRIMARY KEY,private TEXT,public TEXT);
CREATE TABLE IF NOT EXISTS push_devices(session TEXT PRIMARY KEY REFERENCES sessions(hash) ON DELETE CASCADE,endpoint TEXT UNIQUE,auth TEXT,p256dh TEXT,pending TEXT DEFAULT '',retry INTEGER DEFAULT 0,attempts INTEGER DEFAULT 0);
CREATE INDEX IF NOT EXISTS session_expiry ON sessions(expires);
CREATE TABLE IF NOT EXISTS chats(id TEXT PRIMARY KEY,a TEXT NOT NULL REFERENCES users(id),b TEXT NOT NULL REFERENCES users(id),UNIQUE(a,b),CHECK(a<b));
CREATE TABLE IF NOT EXISTS messages(id INTEGER PRIMARY KEY,chat_id TEXT NOT NULL REFERENCES chats(id),sender_id TEXT NOT NULL REFERENCES users(id),body TEXT NOT NULL,created INTEGER NOT NULL,edited INTEGER NOT NULL DEFAULT 0,deleted INTEGER NOT NULL DEFAULT 0);
CREATE INDEX IF NOT EXISTS messages_chat ON messages(chat_id,id);
CREATE TABLE IF NOT EXISTS chat_receipts(chat_id TEXT NOT NULL REFERENCES chats(id),user_id TEXT NOT NULL REFERENCES users(id),delivered INTEGER NOT NULL DEFAULT 0,read_id INTEGER NOT NULL DEFAULT 0,PRIMARY KEY(chat_id,user_id));
CREATE TABLE IF NOT EXISTS read_privacy(user_id TEXT PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,enabled INTEGER NOT NULL CHECK(enabled IN (0,1)));
CREATE TABLE IF NOT EXISTS private_reads(chat_id TEXT NOT NULL REFERENCES chats(id),user_id TEXT NOT NULL REFERENCES users(id),read_id INTEGER NOT NULL,PRIMARY KEY(chat_id,user_id));
CREATE TABLE IF NOT EXISTS message_pins(message_id INTEGER PRIMARY KEY REFERENCES messages(id));
CREATE TABLE IF NOT EXISTS message_bookmarks(user_id TEXT NOT NULL REFERENCES users(id),message_id INTEGER NOT NULL REFERENCES messages(id),PRIMARY KEY(user_id,message_id));
CREATE TABLE IF NOT EXISTS message_attachments(message_id INTEGER PRIMARY KEY REFERENCES messages(id),name TEXT NOT NULL,data BLOB NOT NULL);
CREATE TABLE IF NOT EXISTS message_replies(message_id INTEGER PRIMARY KEY REFERENCES messages(id), reply_id INTEGER NOT NULL REFERENCES messages(id));
`);if err!=nil{return err};if err=groupSchema(db);err!=nil{return err};if err=migratePlatformSchema(db);err!=nil{return err};if err=migrateSelfChatSchema(db);err!=nil{return err};if _,err=db.Exec(reportSchema+callSchema+updateSchema);err!=nil{return err};if err=migrateMediaSchema(db);err!=nil{return err};if err=migrateMediaMetaSchema(db);err!=nil{return err};if err=migrateLinkPreviewSchema(db);err!=nil{return err};if err=migratePhotoSchema(db);err!=nil{return err};if err=migrateAppearanceSchema(db);err!=nil{return err};if err=migrateReactionSchema(db);err!=nil{return err};if err=migrateStickerSchema(db);err!=nil{return err};if err=migrateStickerPackSchema(db);err!=nil{return err};if err=migrateVaultSchema(db);err!=nil{return err};if err=migrateTransferSchema(db);err!=nil{return err};if err=migratePasskeySchema(db);err!=nil{return err};if err=migrateBlockSchema(db);err!=nil{return err};if err=migrateViewOnceSchema(db);err!=nil{return err};if err=migrateDisappearSchema(db);err!=nil{return err};if err=migrateSharedStyleSchema(db);err!=nil{return err};if err=migrateCountdownSchema(db);err!=nil{return err};if err=migrateDeletionSchema(db);err!=nil{return err};if err=migrateE2EESchema(db);err!=nil{return err};if err=migrateAndroidSchema(db);err!=nil{return err};if err=migrateRecoverySchema(db);err!=nil{return err};if err=migrateContactSchema(db);err!=nil{return err};if err=migrateChatPrefsSchema(db);err!=nil{return err};if err=migrateMsgInfoSchema(db);err!=nil{return err};if err=migrateCardsSchema(db);err!=nil{return err};if err=migrateStickerReactionSchema(db);err!=nil{return err};if err=migrateMessageStyleSchema(db);err!=nil{return err};if err=migrateMessageClientSchema(db);err!=nil{return err};_,err=db.Exec(callTimelineSchema+scheduledSchema+outboxSchema+reminderSchema+androidPushSchema+resetSchema);return err }
func(s *server) session(w http.ResponseWriter,r *http.Request,id string,hash []byte) bool{
 raw:=token(); expires:=time.Now().Add(sessionLifetime)
 var issued string
 if err:=s.db.QueryRowContext(r.Context(),"INSERT INTO sessions SELECT ?,id,? FROM users WHERE id=? AND password=? RETURNING user_id",digest(raw),expires.Unix(),id,hash).Scan(&issued);err!=nil{fail(w,500,"SESSION_FAILED");return false}
 http.SetCookie(w,&http.Cookie{Name:"bliss_session",Value:raw,Path:"/",HttpOnly:true,Secure:s.secure,SameSite:s.sessionSameSite(r),Expires:expires,MaxAge:int(sessionLifetime/time.Second)});return true
}
func(s *server) current(r *http.Request)(user,error){
 var u user;c,err:=r.Cookie("bliss_session");if err!=nil{return u,err}
 var status,reason string
 err=s.db.QueryRowContext(r.Context(),"SELECT u.id,u.name,u.email,COALESCE(a.status,''),COALESCE(a.reason,'') FROM users u JOIN sessions s ON s.user_id=u.id LEFT JOIN account_status a ON a.user_id=u.id WHERE s.hash=? AND s.expires>?",digest(c.Value),time.Now().Unix()).Scan(&u.ID,&u.Name,&u.Email,&status,&reason)
 if err==nil{err=accountGate(status,reason)};if err!=nil{return user{},err};return u,nil
}
func(s *server) authenticated(h func(http.ResponseWriter,*http.Request,user)) http.HandlerFunc{return func(w http.ResponseWriter,r *http.Request){u,err:=s.current(r);var gated *accountError;if errors.As(err,&gated){failAccount(w,gated);return};if err==nil&&!s.platformGate(w,r,u){return};if err!=nil{if !errors.Is(err,sql.ErrNoRows)&&!errors.Is(err,http.ErrNoCookie){fail(w,500,"SESSION_FAILED");return};fail(w,401,"UNAUTHORIZED");return};s.renewSession(w,r);h(w,r,u)}}
func(s *server) authBound(h http.HandlerFunc) http.HandlerFunc{return func(w http.ResponseWriter,r *http.Request){ip:=clientIP(r);if s.limited(w,r,"ip"+ip+r.URL.Path,30,900){return};wait:=time.NewTimer(5*time.Second);defer wait.Stop();select{case s.authSlots<-struct{}{}:defer func(){<-s.authSlots}();h(w,r);case <-wait.C:fail(w,429,"TRY_AGAIN_LATER");case <-r.Context().Done():}}}
func(s *server) register(w http.ResponseWriter,r *http.Request){
 var x struct{FirstName string;LastName string;Challenge,Code string;Email string;Password string}
 if !decode(w,r,&x){return};x.Email=strings.ToLower(strings.TrimSpace(x.Email));name:=strings.TrimSpace(x.FirstName+" "+x.LastName)
 a,err:=mail.ParseAddress(x.Email);if err!=nil||a.Address!=x.Email||len(x.Email)>254||len(name)==0||len(name)>120||len(x.Password)<8||len(x.Password)>72||strings.HasSuffix(x.Email,".invalid")||!plainName(name){fail(w,400,"INVALID_REGISTRATION");return}
 if weakPassword(x.Password,x.Email){fail(w,400,"WEAK_PASSWORD");return}
 if s.registrationsFull(r.Context()){fail(w,429,"REGISTRATIONS_PAUSED");return}
 verify:=mailSettings().Host!=""
 if verify {
 if x.Challenge==""{s.issue(w,r,x.Email,"register",true);return}
 if !s.consume(x.Email,"register",x.Challenge,x.Code){fail(w,400,"INVALID_CODE");return}
 }
 if _,m:=s.platformState(r.Context());m!=nil{failMaintenance(w,m);return}
 pw,err:=bcrypt.GenerateFromPassword([]byte(x.Password),12);if err!=nil{fail(w,500,"REGISTRATION_FAILED");return}
 id:=token();if _,err=s.db.ExecContext(r.Context(),"INSERT INTO users VALUES(?,?,?,?)",id,name,x.Email,pw);err!=nil{fail(w,409,"REGISTRATION_FAILED");return}
 if verify {if _,err=s.db.Exec("INSERT INTO verified VALUES(?)",id);err!=nil{fail(w,500,"VERIFY_FAILED");return}}
 // Everyone after the platform's first account waits for the owner's approval.
 if pending,err:=s.admitRegistration(r.Context(),id,name,x.Email);err!=nil{fail(w,500,"REGISTRATION_FAILED");return}else if pending{send(w,202,map[string]string{"code":"REGISTER_PENDING"});return}
 if s.session(w,r,id,pw){send(w,201,map[string]string{"code":"REGISTER_SUCCESS"})}
}
func(s *server) login(w http.ResponseWriter,r *http.Request){
 var x struct{Email string;Password string};if !decode(w,r,&x){return};if len(x.Password)>72{fail(w,401,"INVALID_EMAIL_OR_PASSWORD");return}
 loginKey:="login"+strings.ToLower(strings.TrimSpace(x.Email));if s.limited(w,r,loginKey+"|"+clientIP(r),10,900)||s.limited(w,r,loginKey,100,900){return}
 var id string;var hash []byte;err:=s.db.QueryRowContext(r.Context(),"SELECT id,password FROM users WHERE email=?",strings.ToLower(strings.TrimSpace(x.Email))).Scan(&id,&hash)
 if err!=nil{if !errors.Is(err,sql.ErrNoRows){fail(w,500,"LOGIN_FAILED");return};hash=[]byte("$2a$12$LQv3c1yqBWVHxkd0LHAkCOYz6TtxavcZlXIfmCqB7C/5o6ZP3Xj8K")}
 valid:=bcrypt.CompareHashAndPassword(hash,[]byte(x.Password))==nil
 if err!=nil||!valid{fail(w,401,"INVALID_EMAIL_OR_PASSWORD");return}
 // The password is right, so it is safe to say why the account can't sign in.
 var gated *accountError;if status,reason:=s.accountStatus(r.Context(),id);errors.As(accountGate(status,reason),&gated){failAccount(w,gated);return}else if status=="system"{fail(w,401,"INVALID_EMAIL_OR_PASSWORD");return}
 _,_=s.db.Exec("DELETE FROM auth_limits WHERE bucket IN (?,?)",digest(loginKey),digest(loginKey+"|"+clientIP(r)))
 if s.session(w,r,id,hash){send(w,200,map[string]string{"code":"LOGIN_SUCCESS"})}
}
func(s *server) logout(w http.ResponseWriter,r *http.Request,u user){
 c,_:=r.Cookie("bliss_session");if _,err:=s.db.ExecContext(r.Context(),"DELETE FROM sessions WHERE hash=?",digest(c.Value));err!=nil{fail(w,500,"LOGOUT_FAILED");return}
 http.SetCookie(w,&http.Cookie{Name:"bliss_session",Path:"/",MaxAge:-1,HttpOnly:true,Secure:s.secure,SameSite:s.sessionSameSite(r)});send(w,200,map[string]string{"code":"LOGOUT_SUCCESS"})
}
func(s *server) member(ctx context.Context,id,uid string) bool{var n int;return s.db.QueryRowContext(ctx,"SELECT 1 FROM participants WHERE chat_id=? AND user_id=?",id,uid).Scan(&n)==nil}
func(s *server) createChat(w http.ResponseWriter,r *http.Request,u user){
 var x struct{Email string};if !decode(w,r,&x){return};var peer string
 if s.db.QueryRowContext(r.Context(),"SELECT id FROM users WHERE email=? AND id NOT IN (SELECT user_id FROM account_status)",strings.ToLower(strings.TrimSpace(x.Email))).Scan(&peer)!=nil||peer==u.ID{fail(w,404,"CONTACT_NOT_FOUND");return}
 a,b:=u.ID,peer;if a>b{a,b=b,a};id:=token()
 if _,err:=s.db.ExecContext(r.Context(),"INSERT INTO chats VALUES(?,?,?) ON CONFLICT(a,b) DO NOTHING",id,a,b);err!=nil{fail(w,500,"CHAT_FAILED");return}
 if s.db.QueryRowContext(r.Context(),"SELECT id FROM chats WHERE a=? AND b=?",a,b).Scan(&id)!=nil{fail(w,500,"CHAT_FAILED");return};if _,err:=s.db.ExecContext(r.Context(),"DELETE FROM chat_removals WHERE user_id=? AND chat_id=?",u.ID,id);err!=nil{fail(w,500,"CHAT_FAILED");return};s.events.notify(a,b);send(w,200,map[string]string{"id":id})
}
func(s *server) chats(w http.ResponseWriter,r *http.Request,u user){
 ringing:=s.ringingMessage(u.ID)
 rows,err:=s.db.QueryContext(r.Context(),`SELECT c.id,COALESCE(g.name,p.name),g.chat_id IS NOT NULL,COALESCE((SELECT CASE WHEN lm.system=?2 THEN replace(lm.body,'· missed','· ringing') WHEN lm.body='' AND lm.card IS NULL AND lm.e2ee IS NULL THEN COALESCE((SELECT '📎 '||ma.name FROM message_attachments ma WHERE ma.message_id=lm.id),'') ELSE `+cardPreview("lm")+` END FROM messages lm WHERE lm.chat_id=c.id AND lm.deleted=0 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.user_id=?1 AND h.message_id=lm.id) AND COALESCE(lm.system,'') NOT LIKE 'security:%' ORDER BY lm.id DESC LIMIT 1),''),COALESCE((SELECT created FROM messages WHERE chat_id=c.id AND deleted=0 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.user_id=?1 AND h.message_id=messages.id) AND COALESCE(messages.system,'') NOT LIKE 'security:%' ORDER BY id DESC LIMIT 1),0),(SELECT COUNT(*) FROM messages m WHERE m.chat_id=c.id AND m.sender_id<>?1 AND m.deleted=0 AND (m.expires_at IS NULL OR m.expires_at>unixepoch()) AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.user_id=?1 AND h.message_id=m.id) AND m.id>max(COALESCE((SELECT read_id FROM chat_receipts WHERE chat_id=c.id AND user_id=?1),0),COALESCE((SELECT read_id FROM private_reads WHERE chat_id=c.id AND user_id=?1),0))) ,COALESCE((SELECT MAX(id) FROM messages WHERE chat_id=c.id AND sender_id<>?1 AND deleted=0 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.user_id=?1 AND h.message_id=messages.id)),0),COALESCE((SELECT delivered FROM chat_receipts WHERE chat_id=c.id AND user_id=?1),0),COALESCE((SELECT version FROM profile_photos pp WHERE pp.user_id=p.id AND `+photoVisibleSQL("p.id")+`),''),COALESCE((SELECT version FROM group_photos WHERE chat_id=c.id),''),COALESCE((SELECT disappear_seconds FROM chat_settings WHERE chat_id=c.id),0),EXISTS(SELECT 1 FROM user_blocks ub WHERE ub.blocker=?1 AND ub.blocked=p.id),COALESCE((SELECT e2ee FROM messages WHERE chat_id=c.id AND deleted=0 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.user_id=?1 AND h.message_id=messages.id) AND COALESCE(messages.system,'') NOT LIKE 'security:%' ORDER BY id DESC LIMIT 1),''),EXISTS(SELECT 1 FROM chat_e2ee WHERE chat_id=c.id),COALESCE(cp.pinned,0) AS pin_ts,COALESCE(cp.archived,0),CASE WHEN cp.muted_until=-1 OR cp.muted_until>unixepoch() THEN cp.muted_until ELSE 0 END,COALESCE(cp.marked_unread,0),sc.owner IS NOT NULL,COALESCE((SELECT u.name FROM messages lm JOIN users u ON u.id=lm.sender_id WHERE lm.chat_id=c.id AND lm.deleted=0 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.user_id=?1 AND h.message_id=lm.id) AND COALESCE(lm.system,'') NOT LIKE 'security:%' ORDER BY lm.id DESC LIMIT 1),''),COALESCE((SELECT lm.sender_id=?1 FROM messages lm WHERE lm.chat_id=c.id AND lm.deleted=0 AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.user_id=?1 AND h.message_id=lm.id) AND COALESCE(lm.system,'') NOT LIKE 'security:%' ORDER BY lm.id DESC LIMIT 1),0),COALESCE((SELECT style FROM chat_settings WHERE chat_id=c.id),0),COALESCE((SELECT style_rev FROM chat_settings WHERE chat_id=c.id),0),`+countdownSQL+` FROM chats c LEFT JOIN self_chats sc ON sc.chat_id=c.id LEFT JOIN groups_meta g ON g.chat_id=c.id LEFT JOIN chat_prefs cp ON cp.chat_id=c.id AND cp.user_id=?1 LEFT JOIN users p ON p.id=COALESCE(sc.owner,CASE WHEN c.a=?1 THEN c.b ELSE c.a END) WHERE (sc.owner=?1 OR c.a=?1 OR c.b=?1 OR c.id IN (SELECT chat_id FROM group_members WHERE user_id=?1)) AND NOT `+chatRemovedSQL+` ORDER BY pin_ts>0 DESC,pin_ts DESC,sc.owner IS NOT NULL DESC,5 DESC LIMIT 200`,u.ID,ringing,u.ID,u.ID)
 if err!=nil{fail(w,500,"CHAT_FAILED");return};defer rows.Close();out:=[]map[string]any{}
 for rows.Next(){var group,self bool;var id,name,last,lastSender,photo,groupPhoto string;var ts,unread,incoming,delivered,disappear,style,styleRev,countdown,countdownWho int64;var blocked,encrypted,archived,markedUnread bool;var pinTs,mutedUntil int64;var lastEnv string;var lastOwn bool;if rows.Scan(&id,&name,&group,&last,&ts,&unread,&incoming,&delivered,&photo,&groupPhoto,&disappear,&blocked,&lastEnv,&encrypted,&pinTs,&archived,&mutedUntil,&markedUnread,&self,&lastSender,&lastOwn,&style,&styleRev,&countdown,&countdownWho)!=nil{fail(w,500,"CHAT_FAILED");return};out=append(out,map[string]any{"id":id,"name":name,"group":group,"self":self,"avatar":func()string{if group{return groupPhotoPath(groupPhoto)};return photoPath(photo)}(),"lastMessage":last,"lastSenderName":lastSender,"lastOwn":lastOwn,"official":strings.HasPrefix(id,"bliss-"),"timestamp":ts,"unreadCount":unread,"lastIncomingId":strconv.FormatInt(incoming,10),"pendingDelivery":func()string{if incoming>delivered{return strconv.FormatInt(incoming,10)};return ""}(),"isOnline":false,"disappearing":disappear,"sharedStyle":style,"sharedStyleRev":styleRev,"countdown":strconv.FormatInt(countdown,10),"countdownWho":countdownWho,"blocked":blocked,"encrypted":encrypted,"pinned":pinTs>0,"archived":archived,"mutedUntil":mutedUntil,"markedUnread":markedUnread,"lastE2ee":func()any{if lastEnv==""{return nil};return json.RawMessage(lastEnv)}()})};if rows.Err()!=nil{fail(w,500,"CHAT_FAILED");return};send(w,200,out)
}
func(s *server) messages(w http.ResponseWriter,r *http.Request,u user){
 id:=r.PathValue("chat");if !s.member(r.Context(),id,u.ID){fail(w,404,"CHAT_NOT_FOUND");return}
 before:=int64(9223372036854775807);if q:=r.URL.Query().Get("before");q!=""{var err error;before,err=strconv.ParseInt(q,10,64);if err!=nil||before<1{fail(w,400,"INVALID_CURSOR");return}}
 out,err:=s.loadMessages(r.Context(),u.ID,id,before,0,100);if err!=nil{fail(w,500,"MESSAGE_FAILED");return}
 for i,j:=0,len(out)-1;i<j;i,j=i+1,j-1{out[i],out[j]=out[j],out[i]};send(w,200,out)
}
func(s *server) writeMessage(w http.ResponseWriter,r *http.Request,u user){
 id:=r.PathValue("chat");if !s.member(r.Context(),id,u.ID){fail(w,404,"CHAT_NOT_FOUND");return};var x struct{Text string;ReplyID string;E2EE json.RawMessage `json:"e2ee"`;Media *encryptedMedia `json:"media"`;Card json.RawMessage `json:"card"`;Fx json.RawMessage `json:"fx"`;ClientID string `json:"clientId"`;AllDevices bool `json:"allDevices"`};if !decode(w,r,&x){return};if x.ClientID!=""&&!clientIDPattern.MatchString(x.ClientID){fail(w,400,"INVALID_MESSAGE");return};x.Text=strings.TrimSpace(x.Text);encrypted:=len(x.E2EE)>0;hasCard:=len(x.Card)>0&&string(x.Card)!="null";if encrypted&&(x.Text!=""||hasCard)||!encrypted&&(len(x.Text)==0&&!hasCard||len(x.Text)>16000)||x.Media!=nil&&(!encrypted||!x.Media.valid())||hasCard&&x.Media!=nil{fail(w,400,"INVALID_MESSAGE");return};if x.Media!=nil&&x.Media.ViewOnce&&strings.HasPrefix(id,"self-"){fail(w,400,"SELF_VIEW_ONCE_UNAVAILABLE");return};var cardText sql.NullString;if hasCard{c,err:=checkCard(x.Card);if err!=nil{fail(w,400,"INVALID_CARD");return};cardText=sql.NullString{String:c,Valid:true}};var fxText sql.NullString;if len(x.Fx)>0&&string(x.Fx)!="null"{if encrypted{fail(w,400,"INVALID_MESSAGE");return};f,err:=checkStyle(x.Fx);if err!=nil{fail(w,400,"INVALID_STYLE");return};fxText=sql.NullString{String:f,Valid:true}}
 tx,err:=s.db.BeginTx(r.Context(),nil);if err!=nil{fail(w,500,"MESSAGE_FAILED");return};defer tx.Rollback();var env any;var envText sql.NullString;if encrypted{e,err:=checkEnvelope(r.Context(),tx,id,u.ID,x.E2EE);if err!=nil{fail(w,400,"INVALID_ENVELOPE");return};if x.AllDevices&&!coversDevices(r.Context(),tx,id,e){fail(w,409,"DEVICES_CHANGED");return};envText=sql.NullString{String:e,Valid:true};env=json.RawMessage(e);if _,err=tx.ExecContext(r.Context(),"INSERT INTO chat_e2ee(chat_id,since) VALUES(?,unixepoch()) ON CONFLICT DO NOTHING",id);err!=nil{fail(w,500,"MESSAGE_FAILED");return}}else if chatEncrypted(r.Context(),tx,id){fail(w,400,"E2EE_REQUIRED");return};var rid int64;if x.ReplyID!=""{rid,err=strconv.ParseInt(x.ReplyID,10,64);var found int;if err!=nil||tx.QueryRowContext(r.Context(),"SELECT 1 FROM messages WHERE id=? AND chat_id=? AND deleted=0",rid,id).Scan(&found)!=nil{fail(w,400,"INVALID_REPLY");return}}
 if x.ClientID!=""{if old,created,ok:=existingClientMessage(r.Context(),tx,u.ID,id,x.ClientID);ok{send(w,200,map[string]any{"id":strconv.FormatInt(old,10),"timestamp":created,"isOwn":true,"status":"sent","clientId":x.ClientID,"duplicate":true});return}};now:=time.Now().Unix();res,err:=tx.ExecContext(r.Context(),"INSERT INTO messages(chat_id,sender_id,body,created,e2ee,card,fx) VALUES(?,?,?,?,?,?,?)",id,u.ID,x.Text,now,envText,cardText,fxText);if err!=nil{fail(w,500,"MESSAGE_FAILED");return};mid,err:=res.LastInsertId();if err!=nil{fail(w,500,"MESSAGE_FAILED");return};if rid!=0{if _,err=tx.ExecContext(r.Context(),"INSERT INTO message_replies VALUES(?,?)",mid,rid);err!=nil{fail(w,500,"MESSAGE_FAILED");return}};if x.ClientID!=""{if _,err=tx.ExecContext(r.Context(),"INSERT INTO message_clients(user_id,client_id,message_id) VALUES(?,?,?)",u.ID,x.ClientID,mid);err!=nil{tx.Rollback();if old,created,ok:=existingClientMessage(r.Context(),s.db,u.ID,id,x.ClientID);ok{send(w,200,map[string]any{"id":strconv.FormatInt(old,10),"timestamp":created,"isOwn":true,"status":"sent","clientId":x.ClientID,"duplicate":true});return};fail(w,500,"MESSAGE_FAILED");return}};if x.Media!=nil{if attachEncryptedMedia(r.Context(),tx,mid,u.ID,x.Media)!=nil{fail(w,400,"INVALID_MEDIA");return}};if tx.Commit()!=nil{fail(w,500,"MESSAGE_FAILED");return};s.publishMessage(r.Context(),id,mid,"new");s.queuePush(id,u.ID);out:=map[string]any{"id":strconv.FormatInt(mid,10),"text":x.Text,"timestamp":now,"isOwn":true,"status":"sent"};if env!=nil{out["e2ee"]=env};if cardText.Valid{out["card"]=json.RawMessage(cardText.String)};if fxText.Valid{out["fx"]=json.RawMessage(fxText.String)};if x.ClientID!=""{out["clientId"]=x.ClientID};send(w,201,out)
}
func(s *server) mutateMessage(w http.ResponseWriter,r *http.Request,u user){
 id:=r.PathValue("chat");if !s.member(r.Context(),id,u.ID){fail(w,404,"CHAT_NOT_FOUND");return};mid,err:=strconv.ParseInt(r.PathValue("message"),10,64);if err!=nil{fail(w,400,"INVALID_MESSAGE");return}
 var res sql.Result
 if r.Method=="DELETE"{s.deleteMessage(w,r,u,id,mid);return};{var x struct{Text string;E2EE json.RawMessage `json:"e2ee"`};if !decode(w,r,&x){return};x.Text=strings.TrimSpace(x.Text);encrypted:=len(x.E2EE)>0;if encrypted&&x.Text!=""||!encrypted&&(len(x.Text)==0||len(x.Text)>16000){fail(w,400,"INVALID_MESSAGE");return};if encrypted{e,cerr:=checkEnvelope(r.Context(),s.db,id,u.ID,x.E2EE);if cerr!=nil{fail(w,400,"INVALID_ENVELOPE");return};res,err=s.db.ExecContext(r.Context(),"UPDATE messages SET body='',e2ee=?,edited=1 WHERE id=? AND chat_id=? AND sender_id=? AND deleted=0 AND system IS NULL",e,mid,id,u.ID)}else if chatEncrypted(r.Context(),s.db,id){fail(w,400,"E2EE_REQUIRED");return}else{res,err=s.db.ExecContext(r.Context(),"UPDATE messages SET body=?,edited=1 WHERE id=? AND chat_id=? AND sender_id=? AND deleted=0 AND system IS NULL AND e2ee IS NULL",x.Text,mid,id,u.ID)}}
 if err!=nil{fail(w,500,"MESSAGE_FAILED");return};n,_:=res.RowsAffected();if n==0{fail(w,404,"MESSAGE_NOT_FOUND");return};s.publishMessage(r.Context(),id,mid,"edit");send(w,200,map[string]bool{"ok":true})
}
func(s *server) routes() http.Handler{
 m:=http.NewServeMux();m.HandleFunc("GET /health",func(w http.ResponseWriter,r *http.Request){if s.db.PingContext(r.Context())!=nil{fail(w,503,"DATABASE_UNAVAILABLE");return};send(w,200,map[string]bool{"ok":true})})
 for _,method:=range []string{"GET","POST","DELETE"}{m.HandleFunc(method+" /updates",s.authenticated(s.updates))};m.HandleFunc("POST /updates/blob",s.authenticated(s.uploadStatusBlob));m.HandleFunc("GET /updates/media/{media}",s.authenticated(s.statusMedia));m.HandleFunc("GET /updates/views",s.authenticated(s.statusViews));m.HandleFunc("POST /updates/views",s.authenticated(s.statusViews))
 m.HandleFunc("GET /call-history",s.authenticated(s.callHistory))
 m.HandleFunc("GET /ice-servers",s.authenticated(s.iceServers))
 for _,method:=range []string{"GET","PUT","DELETE"}{m.HandleFunc(method+" /push",s.authenticated(s.pushSettings));m.HandleFunc(method+" /android/push",s.authenticated(s.androidPushSettings))}
 m.HandleFunc("GET /outbox/capability",s.authenticated(s.outboxCapability))
 for _,method:=range []string{"GET","POST","DELETE"}{m.HandleFunc(method+" /outbox/{owner}/{chat}/{operation}",s.authenticated(s.outboxRequest))}
 m.HandleFunc("GET /scheduled",s.authenticated(s.scheduledWaiting));m.HandleFunc("GET /scheduled/capability",s.authenticated(s.scheduledCapability))
 for _,method:=range []string{"GET","POST"}{m.HandleFunc(method+" /chats/{chat}/scheduled",s.authenticated(s.scheduledMessages))}
 for _,method:=range []string{"PUT","DELETE"}{m.HandleFunc(method+" /chats/{chat}/scheduled/{scheduled}",s.authenticated(s.scheduledMessages))}
 m.HandleFunc("POST /chats/{chat}/messages/{message}/report",s.authenticated(s.reportMessage))
 m.HandleFunc("POST /chats/{chat}/messages/{message}/restore",s.authenticated(s.restoreMessage))
 m.HandleFunc("GET /groups/{chat}/reports",s.authenticated(s.groupReports))
 m.HandleFunc("POST /groups/{chat}/reports/{report}",s.authenticated(s.groupReports))
 m.HandleFunc("POST /groups",s.authenticated(s.group))
 m.HandleFunc("GET /groups/{chat}",s.authenticated(s.group))
 m.HandleFunc("PATCH /groups/{chat}",s.authenticated(s.group))
 m.HandleFunc("GET /platform",s.platformInfo)
 m.HandleFunc("GET /platform/requests",s.authenticated(s.platformRequests))
 m.HandleFunc("POST /platform/requests/{user}",s.authenticated(s.platformRequests))
 m.HandleFunc("POST /auth/forgot",s.authBound(s.recoverAccount))
 m.HandleFunc("POST /auth/reset",s.authBound(s.recoverAccount))
 m.HandleFunc("GET /security",s.authenticated(s.security))
 m.HandleFunc("POST /security/verify",s.authBound(s.authenticated(s.security)))
 m.HandleFunc("POST /security/recovery",s.authBound(s.authenticated(s.security)))
 m.HandleFunc("POST /account/reset",s.authBound(s.authenticated(s.resetAccount)))
 m.HandleFunc("GET /profile/photos/{version}",s.authenticated(s.profilePhoto));m.HandleFunc("GET /group-photos/{version}",s.authenticated(s.groupPhotoFile));m.HandleFunc("PUT /groups/{chat}/photo",s.authenticated(s.setGroupPhoto));m.HandleFunc("GET /appearance",s.authenticated(s.appearance));m.HandleFunc("PUT /chats/{chat}/messages/{message}/reaction",s.authenticated(s.unblocked(s.react)));m.HandleFunc("GET /stickers",s.authenticated(s.stickers));m.HandleFunc("POST /stickers",s.authenticated(s.stickers));m.HandleFunc("GET /stickers/{id}",s.authenticated(s.sticker));m.HandleFunc("GET /reaction-stickers/{key}",s.authenticated(s.reactionSticker));m.HandleFunc("DELETE /stickers/{id}",s.authenticated(s.sticker));m.HandleFunc("POST /stickers/{id}/top",s.authenticated(s.stickerToTop));m.HandleFunc("GET /sticker-packs",s.authenticated(s.stickerPacks));m.HandleFunc("POST /sticker-packs",s.authenticated(s.stickerPacks));m.HandleFunc("PATCH /sticker-packs/{id}",s.authenticated(s.stickerPack));m.HandleFunc("DELETE /sticker-packs/{id}",s.authenticated(s.stickerPack));m.HandleFunc("POST /sticker-packs/{id}/stickers",s.authenticated(s.stickerPackAdd));m.HandleFunc("DELETE /sticker-packs/{id}/stickers/{sticker}",s.authenticated(s.stickerPackRemove));m.HandleFunc("GET /vault",s.authenticated(s.vault));m.HandleFunc("DELETE /vault",s.authenticated(s.vault));m.HandleFunc("PUT /vault/{id}",s.authenticated(s.vaultNote));m.HandleFunc("DELETE /vault/{id}",s.authenticated(s.vaultNote));m.HandleFunc("GET /transfers",s.authenticated(s.transfers));m.HandleFunc("POST /transfers",s.authenticated(s.transfers));m.HandleFunc("GET /transfers/{id}",s.authenticated(s.transfer));m.HandleFunc("DELETE /transfers/{id}",s.authenticated(s.transfer));m.HandleFunc("GET /server/status",s.authenticated(s.serverStatus));m.HandleFunc("POST /android/challenge",s.authenticated(s.androidChallenge));m.HandleFunc("POST /android/enroll",s.authenticated(s.androidEnroll));m.HandleFunc("GET /android/devices",s.authenticated(s.androidDevices));m.HandleFunc("POST /android/session-proof/challenge",s.authenticated(s.androidSessionProofChallenge));m.HandleFunc("POST /android/session-proof/verify",s.authenticated(s.androidSessionProofVerify));m.HandleFunc("POST /android/pairing/challenge",s.authenticated(s.androidPairingChallenge));m.HandleFunc("POST /android/pairing/verify",s.authenticated(s.androidPairingVerify));m.HandleFunc("GET /android/devices/{id}",s.authenticated(s.androidDeviceStatus));m.HandleFunc("DELETE /android/devices/{id}",s.authenticated(s.androidDevice));m.HandleFunc("GET /android/release",s.authenticated(s.androidRelease));m.HandleFunc("POST /chats/{chat}/stickers",s.authenticated(s.unblocked(s.sendSticker)));m.HandleFunc("POST /chats/{chat}/messages/{message}/sticker",s.authenticated(s.saveSticker));m.HandleFunc("GET /gifs/status",s.authenticated(s.gifStatus));m.HandleFunc("GET /blocks",s.authenticated(s.blocks));m.HandleFunc("GET /chats/{chat}/profile",s.authenticated(s.contactProfile));m.HandleFunc("PUT /chats/{chat}/prefs",s.authenticated(s.chatPrefsUpdate));m.HandleFunc("GET /starred",s.authenticated(s.starred));m.HandleFunc("GET /reminders",s.authenticated(s.listReminders));m.HandleFunc("PUT /chats/{chat}/messages/{message}/reminder",s.authenticated(s.changeReminder));m.HandleFunc("DELETE /chats/{chat}/messages/{message}/reminder",s.authenticated(s.changeReminder));m.HandleFunc("GET /chats/{chat}/messages/{message}/info",s.authenticated(s.messageInfo));m.HandleFunc("POST /chats/{chat}/blobs",s.authenticated(s.unblocked(s.uploadBlob)));m.HandleFunc("GET /gifs/file",s.authenticated(s.gifFile));m.HandleFunc("POST /devices",s.authenticated(s.registerDevice));m.HandleFunc("GET /devices",s.authenticated(s.devices));m.HandleFunc("GET /e2ee/recovery",s.authenticated(s.recovery));m.HandleFunc("PUT /e2ee/recovery",s.authenticated(s.recovery));m.HandleFunc("DELETE /e2ee/recovery",s.authenticated(s.recovery));m.HandleFunc("DELETE /devices/{device}",s.authenticated(s.revokeDevice));m.HandleFunc("GET /chats/{chat}/devices",s.authenticated(s.chatDevices));m.HandleFunc("POST /chats/{chat}/block",s.authenticated(s.block));m.HandleFunc("DELETE /chats/{chat}/block",s.authenticated(s.block));m.HandleFunc("PUT /chats/{chat}/disappearing",s.authenticated(s.unblocked(s.setDisappearing)));m.HandleFunc("PUT /chats/{chat}/style",s.authenticated(s.unblocked(s.setSharedStyle)));m.HandleFunc("PUT /chats/{chat}/countdown",s.authenticated(s.unblocked(s.setCountdown)));m.HandleFunc("POST /chats/{chat}/messages/{message}/view",s.authenticated(s.openViewOnce));m.HandleFunc("GET /gifs/search",s.authenticated(s.gifSearch));m.HandleFunc("GET /gifs/preview",s.authenticated(s.gifPreview));m.HandleFunc("POST /chats/{chat}/gifs",s.authenticated(s.unblocked(s.sendGif)));m.HandleFunc("PUT /appearance",s.authenticated(s.appearance));m.HandleFunc("GET /appearance/wallpapers",s.authenticated(s.wallpapers));m.HandleFunc("POST /appearance/wallpapers",s.authenticated(s.wallpapers));m.HandleFunc("GET /appearance/wallpapers/{id}",s.authenticated(s.wallpaper));m.HandleFunc("DELETE /appearance/wallpapers/{id}",s.authenticated(s.wallpaper))
 m.HandleFunc("POST /chats/{chat}/search",s.authenticated(s.searchMessages))
 m.HandleFunc("GET /.well-known/assetlinks.json",s.assetLinks)
 m.HandleFunc("POST /auth/passkey/register/options",s.authenticated(s.passkeyRegisterOptions))
 m.HandleFunc("POST /auth/passkey/register/verify",s.authenticated(s.passkeyRegisterVerify))
 m.HandleFunc("GET /auth/passkey/list",s.authenticated(s.passkeyList))
 m.HandleFunc("DELETE /auth/passkey/{id}",s.authenticated(s.passkeyDelete))
 m.HandleFunc("POST /auth/passkey/login/options",s.authBound(s.passkeyLoginOptions))
 m.HandleFunc("POST /auth/passkey/login/verify",s.authBound(s.passkeyLoginVerify))
 m.HandleFunc("POST /auth/register",s.authBound(s.register));m.HandleFunc("POST /auth/login",s.authBound(s.login));m.HandleFunc("GET /auth/get-session",s.authenticated(func(w http.ResponseWriter,r *http.Request,u user){send(w,200,u)}));m.HandleFunc("GET /privacy/read-receipts",s.authenticated(s.readPrivacy));m.HandleFunc("PUT /privacy/read-receipts",s.authenticated(s.readPrivacy));m.HandleFunc("GET /privacy",s.authenticated(s.privacy));m.HandleFunc("PUT /privacy",s.authenticated(s.privacy));m.HandleFunc("GET /profile",s.authenticated(s.profile));m.HandleFunc("PUT /profile",s.authenticated(s.profile));m.HandleFunc("POST /auth/logout",s.authenticated(s.logout));m.HandleFunc("PUT /chats/{chat}/messages/{message}/flags",s.authenticated(s.messageFlags));m.HandleFunc("PUT /chats/{chat}/receipt",s.authenticated(s.receipt));m.HandleFunc("PUT /receipts/delivery",s.authenticated(s.batchDelivery));m.HandleFunc("POST /chats/{chat}/delete-messages",s.authenticated(s.bulkDelete));m.HandleFunc("POST /chats/{chat}/calls",s.authenticated(s.unblocked(s.startCall)));m.HandleFunc("GET /calls",s.authenticated(s.listCalls));m.HandleFunc("GET /calls/{call}",s.authenticated(s.getCall));m.HandleFunc("POST /calls/{call}/signals",s.authenticated(s.signalCall));m.HandleFunc("GET /events",s.authenticated(s.stream));m.HandleFunc("GET /chats/{chat}/presence",s.authenticated(s.presenceUnlessBlocked(s.chatPresence)));m.HandleFunc("GET /chats/{chat}/typing",s.authenticated(s.chatTyping));m.HandleFunc("PUT /chats/{chat}/typing",s.authenticated(s.unblocked(s.chatTyping)));m.HandleFunc("GET /chats",s.authenticated(s.chats));m.HandleFunc("POST /chats",s.authenticated(s.createChat));m.HandleFunc("POST /chats/self",s.authenticated(s.createSelfChat));m.HandleFunc("POST /chats/{chat}/attachments",s.authenticated(s.unblocked(s.uploadAttachment)));m.HandleFunc("GET /chats/{chat}/messages/{message}/attachment",s.authenticated(s.downloadAttachment));m.HandleFunc("GET /chats/{chat}/messages/{message}/media",s.authenticated(s.serveInlineMedia));m.HandleFunc("POST /chats/{chat}/thumbnails",s.authenticated(s.unblocked(s.uploadThumbnail)));m.HandleFunc("GET /chats/{chat}/messages/{message}/link-preview",s.authenticated(s.linkPreview));m.HandleFunc("GET /sync/messages",s.authenticated(s.syncMessages));m.HandleFunc("GET /chats/{chat}/messages",s.authenticated(s.messages));m.HandleFunc("POST /chats/{chat}/messages",s.authenticated(s.unblocked(s.writeMessage)));m.HandleFunc("PATCH /chats/{chat}/messages/{message}",s.authenticated(s.mutateMessage));m.HandleFunc("DELETE /chats/{chat}/messages/{message}",s.authenticated(s.mutateMessage))
 return originPolicy(sessionSlots(m))
}
func serve(start func(*http.Server,*server) error){
 if _,err:=parseAppOrigins();err!=nil{log.Fatal(err)}
 verifier,err:=newAndroidDiagnosticFromEnv();if err!=nil{log.Fatal("Android diagnostic configuration: ",err)}
 path:=os.Getenv("BLISS_DB");if path==""{path="bliss.db"};db,err:=sql.Open("sqlite3",path+"?_journal_mode=WAL&_busy_timeout=5000&_foreign_keys=on&_secure_delete=on");if err!=nil{log.Fatal(err)};defer db.Close();db.SetMaxOpenConns(1);if err=schema(db);err!=nil{log.Fatal(err)}
 s:=&server{db:db,webPushBell:newPushBell(),androidPushBell:newPushBell(),mediaDir:mediaDirFor(path),secure:os.Getenv("BLISS_DEV_INSECURE_COOKIE")!="1",authSlots:make(chan struct{},max(2,runtime.NumCPU())),androidEvidenceVerifier:verifier}
 if err:=s.migrateMedia(context.Background());err!=nil{log.Fatalf("media migration: %v",err)}
 if err:=s.ensureBlissPhoto(context.Background());err!=nil{log.Printf("bliss photo: %v",err)}
 fcm,err:=loadFCM(os.Getenv("BLISS_FCM_SERVICE_ACCOUNT_FILE"));if err!=nil{log.Fatal(err)};s.fcm=fcm
 go s.janitor()
 go s.adminServe()
 if scheduledEnabled(){go s.scheduledWorker()}
 go s.pushWorker()
 if fcm!=nil{go s.androidPushWorker();go s.androidUpdateWatcher()}
 go func(){t:=time.NewTicker(time.Hour);defer t.Stop();for range t.C{_,_=db.Exec("DELETE FROM call_history WHERE started<unixepoch()-7776000;DELETE FROM challenges WHERE expires<=unixepoch();DELETE FROM auth_limits WHERE expires<=unixepoch();DELETE FROM passkey_challenges WHERE expires<=unixepoch();DELETE FROM android_challenges WHERE expires<=unixepoch();DELETE FROM android_session_proof_challenges WHERE expires<=unixepoch();DELETE FROM android_pairing_challenges WHERE expires<=unixepoch()");_,_=db.Exec("DELETE FROM sessions WHERE expires<=?",time.Now().Unix())}}()
 addr:=os.Getenv("BLISS_ADDR");if addr==""{addr="127.0.0.1:8090"};log.Printf("bliss listening on %s",addr);if err:=start(&http.Server{Addr:addr,Handler:s.routes(),ReadHeaderTimeout:5*time.Second,ReadTimeout:15*time.Second,WriteTimeout:15*time.Second,IdleTimeout:60*time.Second,MaxHeaderBytes:16<<10},s);err!=nil{log.Fatal(err)}
}
