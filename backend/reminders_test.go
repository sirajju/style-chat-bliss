package main

import (
	"encoding/json"
	"fmt"
	"testing"
	"time"
)

func reminderRows(t *testing.T, s *server, uid string) []messageReminder {
	t.Helper()
	w := request(t,s,"GET","/reminders",uid,"",200)
	var rows []messageReminder
	if err := json.Unmarshal(w.Body.Bytes(), &rows); err != nil { t.Fatal(err) }
	return rows
}

func reminderBody(due, previous int64) string {
	return fmt.Sprintf(`{"due":%d,"previousDue":%d}`,due,previous)
}

func TestReminderPrivacyAndConcurrency(t *testing.T) {
	s:=fixture(t)
	now:=time.Now().Unix()
	due:=now+3600
	path:="/chats/ab/messages/1/reminder"
	request(t,s,"GET","/reminders","","",401)
	request(t,s,"PUT",path,"",reminderBody(due,0),401)
	request(t,s,"PUT",path,"c",reminderBody(due,0),404)
	request(t,s,"PUT","/chats/ab/messages/4/reminder","a",reminderBody(due,0),404)
	request(t,s,"PUT",path,"a",reminderBody(now,0),400)
	request(t,s,"PUT",path,"a",reminderBody(now+366*86400,0),400)
	request(t,s,"PUT",path,"a",fmt.Sprintf(`{"due":%d,"text":"private"}`,due),400)
	request(t,s,"PUT",path,"a",reminderBody(due,0),200)
	request(t,s,"PUT",path,"a",reminderBody(due,0),200)
	rows:=reminderRows(t,s,"a")
	if len(rows)!=1 || rows[0]!=(messageReminder{"ab","1",due}) {t.Fatalf("bad reminders: %+v",rows)}
	if len(reminderRows(t,s,"b"))!=0 || len(reminderRows(t,s,"c"))!=0 {t.Fatal("private reminder leaked")}
	request(t,s,"PUT",path,"b",reminderBody(due+60,0),200)
	request(t,s,"PUT",path,"a",reminderBody(due+120,0),409)
	request(t,s,"PUT",path,"a",reminderBody(due+120,due),200)
	request(t,s,"DELETE",path,"a",reminderBody(0,due),409)
	request(t,s,"DELETE",path,"a",reminderBody(0,due+120),200)
	request(t,s,"DELETE",path,"a",reminderBody(0,due+120),200)
	if len(reminderRows(t,s,"a"))!=0 || len(reminderRows(t,s,"b"))!=1 {t.Fatal("owner isolation failed")}
	var messages,receipts int
	if err:=s.db.QueryRow("SELECT count(*) FROM messages").Scan(&messages);err!=nil || messages!=5 {t.Fatal("messages changed",messages,err)}
	if err:=s.db.QueryRow("SELECT count(*) FROM chat_receipts").Scan(&receipts);err!=nil || receipts!=0 {t.Fatal("reminder created receipt",receipts,err)}
}

func TestReminderUnavailableMessageCleanup(t *testing.T) {
	s:=fixture(t)
	due:=time.Now().Unix()+3600
	exec:=func(q string,args ...any){t.Helper();if _,err:=s.db.Exec(q,args...);err!=nil {t.Fatal(err)}}
	for _,owner:=range []string{"a","b"}{
		request(t,s,"PUT","/chats/ab/messages/1/reminder",owner,reminderBody(due,0),200)
		request(t,s,"PUT","/chats/ab/messages/2/reminder",owner,reminderBody(due,0),200)
	}
	request(t,s,"DELETE","/chats/ab/messages/1?scope=me","a","",200)
	if len(reminderRows(t,s,"a"))!=1 || len(reminderRows(t,s,"b"))!=2 {t.Fatal("hidden reminder cleanup was not private")}
	request(t,s,"PUT","/chats/ab/messages/1/reminder","a",reminderBody(due,0),404)
	exec("UPDATE messages SET deleted=1 WHERE id=2")
	exec("UPDATE messages SET deleted=0 WHERE id=2")
	if len(reminderRows(t,s,"a"))!=0 || len(reminderRows(t,s,"b"))!=1 {t.Fatal("deleted reminder reappeared on restore")}
	exec("UPDATE messages SET expires_at=unixepoch()+60 WHERE id=3")
	request(t,s,"PUT","/chats/ab/messages/3/reminder","a",reminderBody(due,0),404)
	exec("UPDATE messages SET system='notice' WHERE id=5")
	request(t,s,"PUT","/chats/ab/messages/5/reminder","a",reminderBody(due,0),404)
	exec("INSERT INTO message_attachments(message_id,name,data,view_once) VALUES(4,'photo',X'01',1)")
	request(t,s,"PUT","/chats/ac/messages/4/reminder","a",reminderBody(due,0),404)
	request(t,s,"PUT","/chats/ab/messages/1/reminder","c",reminderBody(due,0),404)
}

func TestReminderBoundAndNoGroupSupport(t *testing.T) {
	s:=fixture(t)
	due:=time.Now().Unix()+3600
	for i:=int64(6);i<107;i++ {
		if _,err:=s.db.Exec("INSERT INTO messages(id,chat_id,sender_id,body,created) VALUES(?,'ab','a','fixture',unixepoch())",i);err!=nil {t.Fatal(err)}
		want:=200
		if i==106 {want=429}
		request(t,s,"PUT",fmt.Sprintf("/chats/ab/messages/%d/reminder",i),"a",reminderBody(due,0),want)
	}
	if len(reminderRows(t,s,"a"))!=100 {t.Fatal("unexpected reminder limit")}
	request(t,s,"DELETE","/chats/ab/messages/6/reminder","a",reminderBody(0,due),200)
	request(t,s,"PUT","/chats/ab/messages/106/reminder","a",reminderBody(due,0),200)
	// The direct-only predicate rejects group conversations even for a member.
	if _,err:=s.db.Exec("INSERT INTO chats(id) VALUES('group-fixture'); INSERT INTO groups_meta VALUES('group-fixture','fixture group'); INSERT INTO group_members VALUES('group-fixture','a',1); INSERT INTO group_members VALUES('group-fixture','b',0); INSERT INTO messages(id,chat_id,sender_id,body,created) VALUES(200,'group-fixture','a','fixture',unixepoch())");err!=nil {t.Fatal(err)}
	request(t,s,"PUT","/chats/group-fixture/messages/200/reminder","a",reminderBody(due,0),404)
}
