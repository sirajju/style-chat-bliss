package main

import (
	"context"
	"encoding/json"
	"fmt"
	"strings"
	"testing"
	"time"
)

func TestScheduledMessages(t *testing.T) {
	s:=fixture(t)
	ctx:=context.Background()
	da,db:=addDevice(t,s,"a",201),addDevice(t,s,"b",201)
	env:=fakeEnvelope(da,da,db)
	due:=time.Now().Unix()+3600
	id:="00000000-0000-4000-8000-000000000001"
	path:="/chats/ab/scheduled"
	body:=fmt.Sprintf(`{"id":%q,"due":%d,"e2ee":%s}`,id,due,env)
	execute:=func(q string,args ...any){t.Helper();if _,err:=s.db.Exec(q,args...);err!=nil{t.Fatal(err)}}
	state:=func(want string) {t.Helper();var v string;if err:=s.db.QueryRow("SELECT state FROM scheduled_messages WHERE owner='a' AND id=?",id).Scan(&v);err!=nil||v!=want{t.Fatalf("state %q want %q: %v",v,want,err)}}
	deliver:=func(at int64){t.Helper();if err:=s.deliverSchedule(ctx,"a",id,at);err!=nil{t.Fatal(err)}}
	request(t,s,"GET",path,"","",401)
	request(t,s,"POST",path,"c",body,404)
	request(t,s,"POST",path,"a",fmt.Sprintf(`{"id":%q,"due":%d,"text":"plaintext"}`,id,due),400)
	request(t,s,"POST",path,"a",fmt.Sprintf(`{"id":%q,"due":%d,"e2ee":%s}`,id,due,fakeEnvelope(da,da)),409)
	request(t,s,"POST",path,"a",body,201)
	request(t,s,"POST",path,"a",body,200)
	state("pending")
	if got:=strings.TrimSpace(request(t,s,"GET",path,"b","",200).Body.String());got!="[]"{t.Fatalf("recipient saw queue: %s",got)}
	request(t,s,"PUT",path+"/"+id,"b",fmt.Sprintf(`{"revision":1,"due":%d,"e2ee":%s}`,due,env),404)
	request(t,s,"DELETE",path+"/"+id,"b",`{"revision":1}`,404)
	before:=due-100
	deliver(before);state("pending")
	newDue:=due+1800
	edited:=fakeEnvelope(da,da,db)
	request(t,s,"PUT",path+"/"+id,"a",fmt.Sprintf(`{"revision":1,"due":%d,"e2ee":%s}`,newDue,edited),200)
	request(t,s,"DELETE",path+"/"+id,"a",`{"revision":1}`,409)
	deliver(due);state("pending")
	// Deliberately fail final state update: the new message must roll back.
	execute(`CREATE TRIGGER reject_schedule BEFORE UPDATE ON scheduled_messages WHEN NEW.state='sent' BEGIN SELECT RAISE(ABORT,'injected failure'); END`)
	if err:=s.deliverSchedule(ctx,"a",id,newDue);err==nil{t.Fatal("expected transaction failure")}
	state("pending")
	var count int
	if err:=s.db.QueryRow("SELECT COUNT(*) FROM messages WHERE e2ee=?",edited).Scan(&count);err!=nil||count!=0{t.Fatalf("partial delivery: %d %v",count,err)}
	execute("DROP TRIGGER reject_schedule")
	execute("INSERT INTO chat_settings(chat_id,disappear_seconds) VALUES('ab',86400)")
	// A fresh server object over the same durable DB can resume the work.
	resumed:=&server{db:s.db,events:eventHub{}}
	if err:=resumed.runScheduled(ctx,newDue);err!=nil{t.Fatal(err)}
	deliver(newDue+1);state("sent")
	var storedBody string;var created,expires int64
	if err:=s.db.QueryRow("SELECT body,created,expires_at FROM messages WHERE e2ee=?",edited).Scan(&storedBody,&created,&expires);err!=nil||storedBody!=""||created!=newDue||expires!=newDue+86400{t.Fatalf("invalid delivered message: %q %d %d %v",storedBody,created,expires,err)}
	if err:=s.db.QueryRow("SELECT COUNT(*) FROM messages WHERE e2ee=?",edited).Scan(&count);err!=nil||count!=1{t.Fatalf("duplicate delivery: %d %v",count,err)}
	var item scheduledItem
	w:=request(t,s,"POST",path,"a",body,200)
	if json.Unmarshal(w.Body.Bytes(),&item)!=nil||item.State!="sent"||len(item.Envelope)!=0||item.MessageID==""{t.Fatalf("bad idempotent response: %s",w.Body.String())}
	request(t,s,"DELETE",path+"/"+id,"a",`{"revision":3}`,409)
	request(t,s,"POST","/chats/ab/messages","a",`{"text":"downgrade"}`,400)
}

func TestScheduledCancellationAndDeliveryReview(t *testing.T){
	for _,scenario:=range []string{"cancelled","blocked","new-device","revoked","missed"}{
		t.Run(scenario,func(t *testing.T){
			s:=fixture(t);da,db:=addDevice(t,s,"a",201),addDevice(t,s,"b",201)
			id:="00000000-0000-4000-8000-000000000002";due:=time.Now().Unix()+3600;env:=fakeEnvelope(da,da,db)
			path:="/chats/ab/scheduled";body:=fmt.Sprintf(`{"id":%q,"due":%d,"e2ee":%s}`,id,due,env)
			request(t,s,"POST",path,"a",body,201)
			wantState,wantReason,at:="review","",due
			switch scenario {
			case "cancelled":request(t,s,"DELETE",path+"/"+id,"a",`{"revision":1}`,200);wantState="cancelled"
			case "blocked":request(t,s,"POST","/chats/ab/block","b","",200);wantReason="BLOCKED"
			case "new-device":addDevice(t,s,"b",201);wantReason="DEVICE_REVIEW"
			case "revoked":request(t,s,"DELETE","/devices/"+db,"b","",200);wantReason="DEVICE_REVIEW"
			case "missed":at+=86401;wantReason="MISSED_WINDOW"
			}
			if err:=s.runScheduled(context.Background(),at);err!=nil{t.Fatal(err)}
			var state,reason string;var count int
			if err:=s.db.QueryRow("SELECT state,reason FROM scheduled_messages WHERE owner='a' AND id=?",id).Scan(&state,&reason);err!=nil||state!=wantState||reason!=wantReason{t.Fatalf("%s/%s: %v",state,reason,err)}
			if err:=s.db.QueryRow("SELECT COUNT(*) FROM messages WHERE e2ee=?",env).Scan(&count);err!=nil||count!=0{t.Fatalf("unexpected send: %d %v",count,err)}
		})
	}
}

func TestScheduledCanBeSwitchedOff(t *testing.T){
	t.Setenv("BLISS_SCHEDULED","0")
	s:=fixture(t)
	w:=request(t,s,"GET","/scheduled/capability","a","",200)
	if !strings.Contains(w.Body.String(),`"enabled":false`){t.Fatal(w.Body.String())}
	request(t,s,"GET","/chats/ab/scheduled","a","",404)
	request(t,s,"GET","/scheduled","a","",404)
}

func TestScheduledWaiting(t *testing.T){
	s:=fixture(t);da,db:=addDevice(t,s,"a",201),addDevice(t,s,"b",201)
	id:="00000000-0000-4000-8000-000000000003";due:=time.Now().Unix()+3600
	list:=func(uid string)string{t.Helper();return strings.TrimSpace(request(t,s,"GET","/scheduled",uid,"",200).Body.String())}
	request(t,s,"GET","/scheduled","","",401)
	request(t,s,"POST","/chats/ab/scheduled","a",fmt.Sprintf(`{"id":%q,"due":%d,"e2ee":%s}`,id,due,fakeEnvelope(da,da,db)),201)
	if got:=list("a");!strings.Contains(got,`"chatId":"ab"`)||!strings.Contains(got,`"state":"pending"`)||!strings.Contains(got,`"e2ee"`){t.Fatal(got)}
	if got:=list("b");got!="[]"{t.Fatalf("recipient saw it: %s",got)}
	// The other person links a device: it waits for the sender's app, which seals it again.
	dc:=addDevice(t,s,"b",201)
	if err:=s.runScheduled(context.Background(),due);err!=nil{t.Fatal(err)}
	if got:=list("a");!strings.Contains(got,`"reason":"DEVICE_REVIEW"`)||!strings.Contains(got,`"revision":2`){t.Fatal(got)}
	request(t,s,"PUT","/chats/ab/scheduled/"+id,"a",fmt.Sprintf(`{"revision":2,"due":%d,"e2ee":%s}`,due+60,fakeEnvelope(da,da,db,dc)),200)
	if err:=s.runScheduled(context.Background(),due+60);err!=nil{t.Fatal(err)}
	if got:=list("a");got!="[]"{t.Fatalf("still waiting: %s",got)}
}
