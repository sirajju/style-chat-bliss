package main

import (
	"bytes"
	"context"
	"crypto/rsa"
	"database/sql"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"net/http"
	"net/url"
	"os"
	"regexp"
	"strconv"
	"strings"
	"time"

	"github.com/golang-jwt/jwt/v5"
)

// Optional native push transport. No message bodies, chat IDs, account IDs,
// session cookies, or E2EE material are sent to Firebase.
const androidPushSchema = `
CREATE TABLE IF NOT EXISTS android_push_devices(
 session TEXT PRIMARY KEY REFERENCES sessions(hash) ON DELETE CASCADE,
 token TEXT NOT NULL UNIQUE, binding TEXT NOT NULL UNIQUE
);
CREATE TABLE IF NOT EXISTS android_push_jobs(
 session TEXT NOT NULL REFERENCES android_push_devices(session) ON DELETE CASCADE,
 kind TEXT NOT NULL CHECK(kind IN ('message','call')),
 generation TEXT NOT NULL, chat TEXT NOT NULL, call_id TEXT NOT NULL DEFAULT '',
 expires INTEGER NOT NULL, retry INTEGER NOT NULL DEFAULT 0, attempts INTEGER NOT NULL DEFAULT 0,
 PRIMARY KEY(session,kind)
);
CREATE INDEX IF NOT EXISTS android_push_due ON android_push_jobs(retry,expires);
CREATE TABLE IF NOT EXISTS android_update_jobs(
 session TEXT PRIMARY KEY REFERENCES android_push_devices(session) ON DELETE CASCADE,
 code INTEGER NOT NULL, expires INTEGER NOT NULL, retry INTEGER NOT NULL DEFAULT 0, attempts INTEGER NOT NULL DEFAULT 0
);
`

var (
	fcmProjectPattern = regexp.MustCompile(`^[a-z][a-z0-9-]{4,62}$`)
	fcmTokenPattern = regexp.MustCompile(`^[A-Za-z0-9_:.~-]+$`)
	pushBindingPattern = regexp.MustCompile(`^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$`)
)

const googleTokenEndpoint = "https://oauth2.googleapis.com/token"
type fcmTransport struct {
	project, email, keyID string
	key *rsa.PrivateKey
	client *http.Client
	access string // only accessed by the single native push worker
	expires time.Time
}

func loadFCM(path string) (*fcmTransport, error) {
	if path == "" { return nil,nil }
	f,err:=os.Open(path)
	if err!=nil { return nil,errors.New("cannot open FCM service account file") }
	defer f.Close()
	var x struct {
		Type string `json:"type"`
		Project string `json:"project_id"`
		Email string `json:"client_email"`
		KeyID string `json:"private_key_id"`
		Key string `json:"private_key"`
	}
	if json.NewDecoder(io.LimitReader(f,64<<10)).Decode(&x)!=nil || x.Type!="service_account" ||
		!fcmProjectPattern.MatchString(x.Project) || !strings.HasSuffix(x.Email,".gserviceaccount.com") {
		return nil,errors.New("invalid FCM service account configuration")
	}
	key,err:=jwt.ParseRSAPrivateKeyFromPEM([]byte(x.Key))
	if err!=nil || key.N.BitLen()<2048 { return nil,errors.New("invalid FCM RSA key") }
	return &fcmTransport{project:x.Project,email:x.Email,keyID:x.KeyID,key:key,
		client:&http.Client{Timeout:8*time.Second,CheckRedirect:func(*http.Request,[]*http.Request) error{return http.ErrUseLastResponse}}},nil
}

func(f *fcmTransport) accessToken(ctx context.Context)(string,error){
	now:=time.Now()
	if f.access!="" && now.Add(time.Minute).Before(f.expires){return f.access,nil}
	j:=jwt.NewWithClaims(jwt.SigningMethodRS256,jwt.MapClaims{
		"iss":f.email,"scope":"https://www.googleapis.com/auth/firebase.messaging",
		"aud":googleTokenEndpoint,"iat":now.Unix(),"exp":now.Add(time.Hour).Unix(),
	})
	if f.keyID!=""{j.Header["kid"]=f.keyID}
	assertion,err:=j.SignedString(f.key);if err!=nil{return "",err}
	form:=url.Values{"grant_type":{"urn:ietf:params:oauth:grant-type:jwt-bearer"},"assertion":{assertion}}
	req,err:=http.NewRequestWithContext(ctx,http.MethodPost,googleTokenEndpoint,strings.NewReader(form.Encode()));if err!=nil{return "",err}
	req.Header.Set("Content-Type","application/x-www-form-urlencoded")
	r,err:=f.client.Do(req);if err!=nil{return "",err};defer r.Body.Close()
	var x struct { Access string `json:"access_token"`; Expires int `json:"expires_in"` }
	if r.StatusCode!=200 || json.NewDecoder(io.LimitReader(r.Body,64<<10)).Decode(&x)!=nil || x.Access=="" || x.Expires<=0{return "",errors.New("FCM authorization failed")}
	if x.Expires>3600{x.Expires=3600}
	f.access=x.Access;f.expires=now.Add(time.Duration(x.Expires)*time.Second)
	return f.access,nil
}

// Returns status and whether Firebase explicitly invalidated this registration.
func(f *fcmTransport) deliver(ctx context.Context, token,binding,kind string,expires int64)(int,bool){
	access,err:=f.accessToken(ctx);if err!=nil{return 0,false}
	remaining:=expires-time.Now().Unix();if remaining<=0{return 0,false}
	payload:=map[string]any{"message":map[string]any{
		"token":token,"data":map[string]string{"kind":kind,"binding":binding,"expires":strconv.FormatInt(expires,10)},
		"android":map[string]any{"priority":"high","ttl":fmt.Sprintf("%ds",remaining),"collapse_key":"bliss-"+kind},
	}}
	raw,err:=json.Marshal(payload);if err!=nil{return 0,false}
	req,err:=http.NewRequestWithContext(ctx,http.MethodPost,"https://fcm.googleapis.com/v1/projects/"+f.project+"/messages:send",bytes.NewReader(raw));if err!=nil{return 0,false}
	req.Header.Set("Authorization","Bearer "+access);req.Header.Set("Content-Type","application/json")
	r,err:=f.client.Do(req);if err!=nil{return 0,false};defer r.Body.Close()
	if r.StatusCode==401{f.access=""}
	var x struct{ Error struct{ Details []struct{ Code string `json:"errorCode"` } `json:"details"` } `json:"error"` }
	_ = json.NewDecoder(io.LimitReader(r.Body,64<<10)).Decode(&x)
	for _,d:=range x.Error.Details{if d.Code=="UNREGISTERED"{return r.StatusCode,true}}
	return r.StatusCode,false
}

func(s *server) androidPushSettings(w http.ResponseWriter,r *http.Request,u user){
	c,err:=r.Cookie("bliss_session");if err!=nil{fail(w,401,"UNAUTHORIZED");return}
	session:=digest(c.Value);ctx:=r.Context()
	switch r.Method{
	case "GET":
		var binding string
		err:=s.db.QueryRowContext(ctx,"SELECT binding FROM android_push_devices WHERE session=?",session).Scan(&binding)
		if err!=nil && err!=sql.ErrNoRows{fail(w,500,"PUSH_FAILED");return}
		send(w,200,map[string]any{"available":s.fcm!=nil,"enabled":binding!="","binding":binding})
	case "PUT":
		if s.fcm==nil{fail(w,503,"ANDROID_PUSH_UNAVAILABLE");return}
		var x struct{Token string `json:"token"`;Binding string `json:"binding"`;Refresh bool `json:"refresh"`}
		if !decode(w,r,&x){return}
		if len(x.Token)<20||len(x.Token)>4096||!fcmTokenPattern.MatchString(x.Token)||!pushBindingPattern.MatchString(x.Binding){fail(w,400,"INVALID_SUBSCRIPTION");return}
		tx,err:=s.db.BeginTx(ctx,nil);if err!=nil{fail(w,500,"PUSH_FAILED");return};defer tx.Rollback()
		if x.Refresh {
            result,err:=tx.ExecContext(ctx,"UPDATE android_push_devices SET token=? WHERE session=? AND binding=?",x.Token,session,x.Binding)
            if err!=nil{fail(w,409,"PUSH_FAILED");return}
            n,err:=result.RowsAffected();if err!=nil||n!=1{fail(w,409,"PUSH_NOT_ENROLLED");return}
            if tx.Commit()!=nil{fail(w,500,"PUSH_FAILED");return}
            send(w,200,true);return
        }
		// Re-enrolling the same installation on a new session rotates its binding.
		// Delete old routing rows, never the underlying account/session.
		if _,err=tx.ExecContext(ctx,"DELETE FROM android_push_devices WHERE token=? AND session<>?",x.Token,session);err!=nil{fail(w,500,"PUSH_FAILED");return}
		if _,err=tx.ExecContext(ctx,"DELETE FROM android_push_devices WHERE session=? AND binding<>?",session,x.Binding);err!=nil{fail(w,500,"PUSH_FAILED");return}
		if _,err=tx.ExecContext(ctx,`INSERT INTO android_push_devices(session,token,binding) VALUES(?,?,?)
ON CONFLICT(session) DO UPDATE SET token=excluded.token,binding=excluded.binding`,session,x.Token,x.Binding);err!=nil{fail(w,500,"PUSH_FAILED");return}
		if tx.Commit()!=nil{fail(w,500,"PUSH_FAILED");return}
		send(w,200,true)
	case "DELETE":
		if _,err=s.db.ExecContext(ctx,"DELETE FROM android_push_devices WHERE session=?",session);err!=nil{fail(w,500,"PUSH_FAILED");return}
		send(w,200,true)
	}
}

// The web push path is unchanged. Native jobs are coalesced independently per
// session and alert kind, so a message cannot replace a pending incoming call.
func(s *server) queueAndroidPush(chat,sender,kind,callID string,expires int64){
	if s.fcm==nil{return}
	defer s.androidPushBell.ring(kind=="call")
	_,_=s.db.Exec(`INSERT INTO android_push_jobs(session,kind,generation,chat,call_id,expires)
SELECT d.session,?,?,?,?,? FROM android_push_devices d JOIN sessions s ON s.hash=d.session
JOIN participants p ON p.user_id=s.user_id WHERE p.chat_id=? AND s.user_id<>? AND s.expires>unixepoch()
AND NOT EXISTS(SELECT 1 FROM chat_prefs cp WHERE cp.user_id=s.user_id AND cp.chat_id=p.chat_id AND `+mutedSQL+`)
ON CONFLICT(session,kind) DO UPDATE SET generation=excluded.generation,chat=excluded.chat,call_id=excluded.call_id,expires=excluded.expires,retry=0,attempts=0`,
		kind,token(),chat,callID,expires,chat,sender)
}

func(s *server) androidPushWorker(){
	// Messages and calls first: an update can wait for them.
	s.androidPushBell.serve(func()bool{return s.sendNextAndroidPush()||s.sendNextAndroidUpdate()})
}

// A release puts the new APK in place after this server has started, so the file is watched.
func(s *server) androidUpdateWatcher(){
	for {
		s.announceAndroidUpdate()
		time.Sleep(15*time.Second)
	}
}

// announceAndroidUpdate queues one "update" push per phone when a newer APK is offered.
// The push only says "look now"; the app asks GET /platform what there is.
func(s *server) announceAndroidUpdate(){
	offer:=androidDownload()
	code,_:=offer["code"].(int);if code<=0{return}
	ctx:=context.Background()
	known:=s.platformValue(ctx,"android_announced")
	last,_:=strconv.Atoi(known);if code<=last{return}
	// The first time there is nothing to compare with: what is offered now isn't news.
	if known!=""{
		if _,err:=s.db.ExecContext(ctx,`INSERT INTO android_update_jobs(session,code,expires)
SELECT d.session,?,unixepoch()+259200 FROM android_push_devices d JOIN sessions s ON s.hash=d.session WHERE s.expires>unixepoch()
ON CONFLICT(session) DO UPDATE SET code=excluded.code,expires=excluded.expires,retry=0,attempts=0`,code);err!=nil{
			log.Printf("android update %d: not queued: %v",code,err);return
		}
	}
	if err:=s.setPlatformValue(ctx,"android_announced",strconv.Itoa(code));err!=nil{log.Printf("android update %d: %v",code,err)}
}

func(s *server) sendNextAndroidUpdate()bool{
	if s.fcm==nil{return false}
	_,_=s.db.Exec("DELETE FROM android_update_jobs WHERE expires<=unixepoch() OR attempts>=6")
	var session,registration,binding string
	var code int
	var expires int64
	if s.db.QueryRow(`SELECT j.session,j.code,j.expires,d.token,d.binding FROM android_update_jobs j
JOIN android_push_devices d ON d.session=j.session JOIN sessions s ON s.hash=j.session
WHERE j.retry<=unixepoch() AND s.expires>unixepoch() ORDER BY j.retry LIMIT 1`).Scan(&session,&code,&expires,&registration,&binding)!=nil{return false}
	if _,err:=s.db.Exec("UPDATE android_update_jobs SET attempts=attempts+1,retry=unixepoch()+60*(attempts+1) WHERE session=? AND code=?",session,code);err!=nil{return false}
	ctx,cancel:=context.WithTimeout(context.Background(),10*time.Second);defer cancel()
	status,invalid:=s.fcm.deliver(ctx,registration,binding,"update",expires)
	log.Printf("android push update %d: FCM status %d",code,status)
	if invalid{_,_=s.db.Exec("DELETE FROM android_push_devices WHERE session=? AND token=? AND binding=?",session,registration,binding)}else if status>=200&&status<300{
		_,_=s.db.Exec("DELETE FROM android_update_jobs WHERE session=? AND code=?",session,code)
	}
	return true
}

func(s *server) sendNextAndroidPush()bool{
	if s.fcm==nil{return false}
	_,_=s.db.Exec("DELETE FROM android_push_jobs WHERE expires<=unixepoch() OR attempts>=4")
	var session,kind,generation,chat,callID,registration,binding,uid string
	var expires int64
	err:=s.db.QueryRow(`SELECT j.session,j.kind,j.generation,j.chat,j.call_id,j.expires,d.token,d.binding,s.user_id
FROM android_push_jobs j JOIN android_push_devices d ON j.session=d.session JOIN sessions s ON s.hash=d.session
WHERE j.retry<=unixepoch() AND j.expires>unixepoch() AND s.expires>unixepoch() AND j.attempts<4
ORDER BY CASE j.kind WHEN 'call' THEN 0 ELSE 1 END,j.retry LIMIT 1`).Scan(&session,&kind,&generation,&chat,&callID,&expires,&registration,&binding,&uid)
	if err!=nil{return false}
	remove:=func(){_,_=s.db.Exec("DELETE FROM android_push_jobs WHERE session=? AND kind=? AND generation=?",session,kind,generation)}
	ctx,cancel:=context.WithTimeout(context.Background(),10*time.Second);defer cancel()
	var eligible bool
	err=s.db.QueryRowContext(ctx,`SELECT EXISTS(SELECT 1 FROM participants p WHERE p.chat_id=? AND p.user_id=?
AND NOT EXISTS(SELECT 1 FROM chat_prefs cp WHERE cp.user_id=p.user_id AND cp.chat_id=p.chat_id AND `+mutedSQL+`))`,chat,uid).Scan(&eligible)
	if err!=nil{return false}
	if !eligible || s.blockedChat(ctx,chat,uid){log.Printf("android push %s: skipped (muted or blocked chat)",kind);remove();return true}
	if kind=="call"{
		h:=&s.calls;h.mu.Lock();h.prune(time.Now());c:=h.calls[callID]
		ringing:=c!=nil&&c.Status=="ringing"&&c.Callee==uid&&c.Chat==chat
		h.mu.Unlock()
		if !ringing{log.Printf("android push call: skipped (no longer ringing for this device)");remove();return true}
	}
	res,err:=s.db.ExecContext(ctx,`UPDATE android_push_jobs SET attempts=attempts+1,retry=unixepoch()+10*(attempts+1)
WHERE session=? AND kind=? AND generation=? AND expires>unixepoch()
AND EXISTS(SELECT 1 FROM android_push_devices d JOIN sessions s ON s.hash=d.session WHERE d.session=? AND d.token=? AND d.binding=? AND s.expires>unixepoch())`,
		session,kind,generation,session,registration,binding)
	if err!=nil{return false};n,_:=res.RowsAffected();if n==0{return true}
	status,invalid:=s.fcm.deliver(ctx,registration,binding,kind,expires)
	log.Printf("android push %s: FCM status %d",kind,status)
	if invalid{_,_=s.db.Exec("DELETE FROM android_push_devices WHERE session=? AND token=? AND binding=?",session,registration,binding)}else if status>=200&&status<300{remove()}
	return true
}
