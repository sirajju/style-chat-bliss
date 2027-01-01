package main

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"log"
	"net/http"
	"os"
	"regexp"
	"strconv"
	"time"
)

// Encrypted direct-chat text only. On unless the operator sets BLISS_SCHEDULED=0.
func scheduledEnabled() bool { return os.Getenv("BLISS_SCHEDULED") != "0" }

const scheduledSchema = `
CREATE TABLE IF NOT EXISTS scheduled_messages(
 owner TEXT NOT NULL REFERENCES users(id), id TEXT NOT NULL,
 chat_id TEXT NOT NULL REFERENCES chats(id), due INTEGER NOT NULL,
 envelope TEXT, state TEXT NOT NULL CHECK(state IN ('pending','review','sent','cancelled')),
 reason TEXT NOT NULL DEFAULT '', revision INTEGER NOT NULL DEFAULT 1,
 updated INTEGER NOT NULL, message_id INTEGER,
 PRIMARY KEY(owner,id),
 CHECK((state IN ('pending','review') AND envelope IS NOT NULL) OR
       (state IN ('sent','cancelled') AND envelope IS NULL))
);
CREATE INDEX IF NOT EXISTS scheduled_due ON scheduled_messages(due,owner,id) WHERE state='pending';
CREATE INDEX IF NOT EXISTS scheduled_owner_chat ON scheduled_messages(owner,chat_id,due);
`

var scheduleID = regexp.MustCompile(`^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$`)

type scheduledItem struct {
	ID string `json:"id"`
	Due int64 `json:"due"`
	State string `json:"state"`
	Reason string `json:"reason,omitempty"`
	Revision int64 `json:"revision"`
	Envelope json.RawMessage `json:"e2ee,omitempty"`
	MessageID string `json:"messageId,omitempty"`
}

type scheduleRequest struct {
	ID string `json:"id,omitempty"`
	Due int64 `json:"due"`
	Revision int64 `json:"revision,omitempty"`
	Envelope json.RawMessage `json:"e2ee"`
}

func scanScheduled(row interface{ Scan(...any) error }) (scheduledItem, error) {
	var m scheduledItem
	var env sql.NullString
	var mid sql.NullInt64
	err := row.Scan(&m.ID, &m.Due, &m.State, &m.Reason, &m.Revision, &env, &mid)
	if env.Valid { m.Envelope = json.RawMessage(env.String) }
	if mid.Valid { m.MessageID = strconv.FormatInt(mid.Int64, 10) }
	return m, err
}

const scheduleColumns = "id,due,state,reason,revision,envelope,message_id"

// Every authorization check and delivery mutation uses the same transaction.
// The DB has one connection; never query s.db while holding tx.
func directScheduleMember(ctx context.Context, q rowQuerier, chat, owner string) (bool, error) {
	var ok bool
	err := q.QueryRowContext(ctx, `SELECT EXISTS(SELECT 1 FROM chats c
 WHERE c.id=? AND (c.a=? OR c.b=?) AND c.a IS NOT NULL AND c.b IS NOT NULL
 AND NOT EXISTS(SELECT 1 FROM groups_meta g WHERE g.chat_id=c.id))`, chat, owner, owner).Scan(&ok)
	return ok, err
}

func scheduleAllowed(ctx context.Context, tx *sql.Tx, chat, owner string, raw json.RawMessage) (string, string, error) {
	member, err := directScheduleMember(ctx, tx, chat, owner)
	if err != nil { return "", "", err }
	if !member { return "", "CHAT_NOT_FOUND", nil }
	var blocked bool
	err = tx.QueryRowContext(ctx, `SELECT EXISTS(SELECT 1 FROM chats c JOIN user_blocks b
 ON (b.blocker=c.a AND b.blocked=c.b) OR (b.blocker=c.b AND b.blocked=c.a) WHERE c.id=?)`, chat).Scan(&blocked)
	if err != nil { return "", "", err }
	if blocked { return "", "BLOCKED", nil }

	// The existing validator checks sender ownership, revoked devices and every
	// wrapped recipient. Require both participants to have an active normal device
	// and require the envelope to cover the exact current set (including recovery).
	env, err := checkEnvelope(ctx, tx, chat, owner, raw)
	if err != nil { return "", "DEVICE_REVIEW", nil }
	var decoded envelope
	if json.Unmarshal([]byte(env), &decoded) != nil { return "", "DEVICE_REVIEW", nil }
	var active, ordinaryUsers int
	err = tx.QueryRowContext(ctx, `SELECT COUNT(*),COUNT(DISTINCT CASE WHEN d.backup=0 THEN d.user_id END)
 FROM participants p JOIN user_devices d ON d.user_id=p.user_id AND d.revoked=0 WHERE p.chat_id=?`, chat).Scan(&active,&ordinaryUsers)
	if err != nil { return "", "", err }
	if active != len(decoded.K) || ordinaryUsers != 2 { return "", "DEVICE_REVIEW", nil }
	return env, "", nil
}

func (s *server) scheduledCapability(w http.ResponseWriter, r *http.Request, u user) {
	send(w, 200, map[string]bool{"enabled": scheduledEnabled()})
}

// Everything of yours that still has to go out, across chats: a client shows it and
// seals a message again when somebody's devices changed since it was written.
func (s *server) scheduledWaiting(w http.ResponseWriter, r *http.Request, u user) {
	if !scheduledEnabled() { fail(w,404,"SCHEDULING_DISABLED"); return }
	rows, err := s.db.QueryContext(r.Context(),"SELECT chat_id,"+scheduleColumns+" FROM scheduled_messages WHERE owner=? AND state IN ('pending','review') ORDER BY due,id LIMIT 100",u.ID)
	if err != nil { fail(w,500,"SCHEDULE_FAILED"); return }
	defer rows.Close()
	type waiting struct {
		Chat string `json:"chatId"`
		scheduledItem
	}
	out := []waiting{}
	for rows.Next() {
		var m waiting
		var env sql.NullString
		var mid sql.NullInt64
		if rows.Scan(&m.Chat,&m.ID,&m.Due,&m.State,&m.Reason,&m.Revision,&env,&mid) != nil { fail(w,500,"SCHEDULE_FAILED"); return }
		if env.Valid { m.Envelope = json.RawMessage(env.String) }
		out = append(out,m)
	}
	if rows.Err() != nil { fail(w,500,"SCHEDULE_FAILED"); return }
	send(w,200,out)
}

func (s *server) scheduledMessages(w http.ResponseWriter, r *http.Request, u user) {
	if !scheduledEnabled() { fail(w,404,"SCHEDULING_DISABLED"); return }
	s.scheduledRequestHandler(w,r,u)
}

// Kept separate so isolated handler tests can exercise the actual implementation
// without altering the process-wide feature flag.
func (s *server) scheduledRequestHandler(w http.ResponseWriter, r *http.Request, u user) {
	ctx, chat := r.Context(), r.PathValue("chat")
	now := time.Now().Unix()
	member, err := directScheduleMember(ctx,s.db,chat,u.ID)
	if err != nil { fail(w,500,"SCHEDULE_FAILED"); return }
	if !member { fail(w,404,"CHAT_NOT_FOUND"); return }
	if r.Method == "GET" {
		rows, err := s.db.QueryContext(ctx,"SELECT "+scheduleColumns+" FROM scheduled_messages WHERE owner=? AND chat_id=? ORDER BY CASE WHEN state IN ('pending','review') THEN 0 ELSE 1 END,due DESC LIMIT 200",u.ID,chat)
		if err != nil { fail(w,500,"SCHEDULE_FAILED"); return }
		defer rows.Close()
		out := []scheduledItem{}
		for rows.Next() { m,err := scanScheduled(rows); if err != nil { fail(w,500,"SCHEDULE_FAILED"); return }; out=append(out,m) }
		if rows.Err()!=nil { fail(w,500,"SCHEDULE_FAILED"); return }
		send(w,200,out); return
	}

	var x scheduleRequest
	if !decode(w,r,&x) { return }
	id := r.PathValue("scheduled")
	if r.Method=="POST" { id=x.ID }
	if !scheduleID.MatchString(id) || (r.Method!="POST" && x.Revision<1) || (r.Method=="POST" && x.Revision!=0) {
		fail(w,400,"INVALID_SCHEDULE"); return
	}
	tx, err := s.db.BeginTx(ctx,nil)
	if err != nil { fail(w,500,"SCHEDULE_FAILED"); return }
	defer tx.Rollback()
	current, err := scanScheduled(tx.QueryRowContext(ctx,"SELECT "+scheduleColumns+" FROM scheduled_messages WHERE owner=? AND chat_id=? AND id=?",u.ID,chat,id))
	found := err==nil
	if err!=nil && !errors.Is(err,sql.ErrNoRows) { fail(w,500,"SCHEDULE_FAILED"); return }

	// POST is idempotent even if the first HTTP response was lost. Never
	// overwrite an existing schedule with a different request.
	if r.Method=="POST" && found {
		send(w,200,current); return
	}
	if r.Method!="POST" && !found { fail(w,404,"SCHEDULE_NOT_FOUND"); return }
	if found && (current.State=="sent" || current.State=="cancelled" || current.Revision!=x.Revision) {
		fail(w,409,"SCHEDULE_CHANGED"); return
	}
	if r.Method=="DELETE" {
		if _,err=tx.ExecContext(ctx,`UPDATE scheduled_messages SET state='cancelled',envelope=NULL,reason='',revision=revision+1,updated=? WHERE owner=? AND id=?`,now,u.ID,id); err!=nil { fail(w,500,"SCHEDULE_FAILED"); return }
	} else {
		// Do not accept immediate, past or unbounded future requests.
		if x.Due<now+30 || x.Due>now+365*86400 || len(x.Envelope)==0 { fail(w,400,"INVALID_SCHEDULE_TIME"); return }
		env,reason,err:=scheduleAllowed(ctx,tx,chat,u.ID,x.Envelope)
		if err!=nil { fail(w,500,"SCHEDULE_FAILED"); return }
		if reason!="" { fail(w,409,reason); return }
		if r.Method=="POST" {
			var total, pending int
			err=tx.QueryRowContext(ctx,`SELECT COUNT(*),COUNT(CASE WHEN state IN ('pending','review') THEN 1 END) FROM scheduled_messages WHERE owner=?`,u.ID).Scan(&total,&pending)
			if err!=nil { fail(w,500,"SCHEDULE_FAILED"); return }
			if pending>=100 || total>=2000 { fail(w,429,"SCHEDULE_LIMIT"); return }
			_,err=tx.ExecContext(ctx,`INSERT INTO scheduled_messages(owner,id,chat_id,due,envelope,state,updated) VALUES(?,?,?,?,?,'pending',?)`,u.ID,id,chat,x.Due,env,now)
		} else {
			_,err=tx.ExecContext(ctx,`UPDATE scheduled_messages SET due=?,envelope=?,state='pending',reason='',revision=revision+1,updated=? WHERE owner=? AND id=?`,x.Due,env,now,u.ID,id)
		}
		if err!=nil { fail(w,500,"SCHEDULE_FAILED"); return }
	}
	out,err:=scanScheduled(tx.QueryRowContext(ctx,"SELECT "+scheduleColumns+" FROM scheduled_messages WHERE owner=? AND id=?",u.ID,id))
	if err!=nil || tx.Commit()!=nil { fail(w,500,"SCHEDULE_FAILED"); return }
	s.events.notify(u.ID)
	status:=200; if r.Method=="POST" { status=201 }
	send(w,status,out)
}

// Insertion and transition are atomic and retried after temporary DB errors.
// Delivery timestamps and disappearing timers start at actual send time.
func (s *server) deliverSchedule(ctx context.Context, owner,id string, now int64) error {
	tx,err:=s.db.BeginTx(ctx,nil); if err!=nil { return err }; defer tx.Rollback()
	var chat,env string
	var due int64
	err=tx.QueryRowContext(ctx,`SELECT chat_id,due,envelope FROM scheduled_messages WHERE owner=? AND id=? AND state='pending' AND due<=?`,owner,id,now).Scan(&chat,&due,&env)
	if errors.Is(err,sql.ErrNoRows) { return nil }
	if err!=nil { return err }
	checked,reason,err:=scheduleAllowed(ctx,tx,chat,owner,json.RawMessage(env))
	if err!=nil { return err }
	if reason=="" && now-due>86400 { reason="MISSED_WINDOW" }
	if reason!="" {
		if _,err=tx.ExecContext(ctx,`UPDATE scheduled_messages SET state='review',reason=?,revision=revision+1,updated=? WHERE owner=? AND id=?`,reason,now,owner,id);err!=nil { return err }
		if err=tx.Commit();err!=nil{return err};s.events.notify(owner);return nil
	}
	if _,err=tx.ExecContext(ctx,`INSERT INTO chat_e2ee(chat_id,since) VALUES(?,?) ON CONFLICT DO NOTHING`,chat,now);err!=nil{return err}
	res,err:=tx.ExecContext(ctx,`INSERT INTO messages(chat_id,sender_id,body,created,e2ee) VALUES(?,?,'',?,?)`,chat,owner,now,checked)
	if err!=nil{return err}; mid,err:=res.LastInsertId();if err!=nil{return err}
	if _,err=tx.ExecContext(ctx,`UPDATE scheduled_messages SET state='sent',envelope=NULL,reason='',message_id=?,revision=revision+1,updated=? WHERE owner=? AND id=?`,mid,now,owner,id);err!=nil{return err}
	if err=tx.Commit();err!=nil{return err}
	s.publishMessage(ctx,chat,mid,"new")
	s.events.notify(owner)
	s.queuePush(chat,owner)
	return nil
}

func (s *server) runScheduled(ctx context.Context, now int64) error {
	rows,err:=s.db.QueryContext(ctx,`SELECT owner,id FROM scheduled_messages WHERE state='pending' AND due<=? ORDER BY due,owner,id LIMIT 50`,now)
	if err!=nil{return err}
	type job struct{ owner,id string }
	var jobs []job
	for rows.Next(){ var j job; if err=rows.Scan(&j.owner,&j.id);err!=nil{rows.Close();return err};jobs=append(jobs,j) }
	err=rows.Err();rows.Close();if err!=nil{return err}
	for _,j:=range jobs{ if err=s.deliverSchedule(ctx,j.owner,j.id,now);err!=nil{log.Printf("scheduled delivery retry: %v",err)} }
	// Keep idempotency tombstones for 90 days. Never retain sent/cancelled content.
	_,err=s.db.ExecContext(ctx,`DELETE FROM scheduled_messages WHERE state IN ('sent','cancelled') AND updated<?`,now-90*86400)
	return err
}
func(s *server) scheduledWorker(){
	tick:=time.NewTicker(10*time.Second);defer tick.Stop()
	for {ctx,cancel:=context.WithTimeout(context.Background(),8*time.Second);if err:=s.runScheduled(ctx,time.Now().Unix());err!=nil{log.Printf("scheduled worker: %v",err)};cancel();<-tick.C}
}
