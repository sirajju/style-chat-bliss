package main

import (
	"encoding/json"
	"fmt"
	"testing"
)

func TestOutboxAtomicReceipt(t *testing.T) {
	t.Setenv("BLISS_EXPERIMENTAL_OUTBOX","1")
	s:=fixture(t)
	da,db:=addDevice(t,s,"a",201),addDevice(t,s,"b",201)
	env:=fakeEnvelope(da,da,db)
	body:=fmt.Sprintf(`{"e2ee":%s,"replyId":"3"}`,env)
	id:="00000000-0000-4000-8000-000000000031"
	path:="/outbox/a/ab/"+id
	exec:=func(q string,args ...any){t.Helper();if _,err:=s.db.Exec(q,args...);err!=nil{t.Fatal(err)}}
	exec("INSERT INTO chat_e2ee(chat_id,since) VALUES('ab',1)")
	request(t,s,"GET",path,"","",401)
	request(t,s,"GET",path,"b","",404)
	request(t,s,"POST",path,"a",`{"text":"plaintext"}`,400)
	request(t,s,"GET",path,"a","",404)
	request(t,s,"POST",path,"a",fmt.Sprintf(`{"e2ee":%s}`,fakeEnvelope(da,da)),409)
	exec("CREATE TRIGGER reject_outbox BEFORE INSERT ON outbox_outcomes BEGIN SELECT RAISE(ABORT,'test failure'); END")
	request(t,s,"POST",path,"a",body,500)
	var count int
	if err:=s.db.QueryRow("SELECT COUNT(*) FROM messages WHERE e2ee=?",env).Scan(&count);err!=nil||count!=0{t.Fatalf("partial send %d %v",count,err)}
	exec("DROP TRIGGER reject_outbox")
	first:=request(t,s,"POST",path,"a",body,201).Body.String()
	var result struct { State string `json:"state"`; ID string `json:"id"`; Timestamp int64 `json:"timestamp"` }
	if json.Unmarshal([]byte(first),&result)!=nil||result.State!="sent"||result.ID==""||result.Timestamp<=0{t.Fatalf("unexpected %s",first)}
	// Replays even with a new envelope must not insert a second message.
	for _,method:=range []string{"POST","GET","DELETE"} {
		b:="";if method=="POST"{b=fmt.Sprintf(`{"e2ee":%s}`,fakeEnvelope(da,da,db))}
		if got:=request(t,s,method,path,"a",b,200).Body.String();got!=first{t.Fatalf("different outcome %s != %s",got,first)}
	}
	if err:=s.db.QueryRow("SELECT COUNT(*) FROM messages WHERE chat_id='ab' AND body='' AND e2ee IS NOT NULL").Scan(&count);err!=nil||count!=1{t.Fatalf("duplicate %d %v",count,err)}
	request(t,s,"POST","/outbox/a/ac/"+id,"a",body,409)
	exec("INSERT INTO message_hidden(user_id,message_id) VALUES('a',?)",result.ID)
	request(t,s,"POST",path,"a",body,200)
}

func TestOutboxCancellationAndReview(t *testing.T) {
	t.Setenv("BLISS_EXPERIMENTAL_OUTBOX","1")
	s:=fixture(t)
	da,db:=addDevice(t,s,"a",201),addDevice(t,s,"b",201)
	body:=fmt.Sprintf(`{"e2ee":%s}`,fakeEnvelope(da,da,db))
	if _,err:=s.db.Exec("INSERT INTO chat_e2ee(chat_id,since) VALUES('ab',1)");err!=nil{t.Fatal(err)}
	cancelled:="/outbox/a/ab/00000000-0000-4000-8000-000000000032"
	request(t,s,"DELETE",cancelled,"a","",200)
	res:=request(t,s,"POST",cancelled,"a",body,200)
	var outcome map[string]string
	if json.Unmarshal(res.Body.Bytes(),&outcome)!=nil||outcome["state"]!="cancelled"{t.Fatal(res.Body.String())}
	path:="/outbox/a/ab/00000000-0000-4000-8000-000000000033"
	if _,err:=s.db.Exec("INSERT INTO user_blocks(blocker,blocked,created) VALUES('b','a',1)");err!=nil{t.Fatal(err)}
	request(t,s,"POST",path,"a",body,409)
	if _,err:=s.db.Exec("DELETE FROM user_blocks");err!=nil{t.Fatal(err)}
	addDevice(t,s,"b",201)
	request(t,s,"POST",path,"a",body,409)
	request(t,s,"GET",path,"a","",404)
	t.Setenv("BLISS_EXPERIMENTAL_OUTBOX","")
	request(t,s,"POST",path,"a",body,404)
}
