package main

import (
	"database/sql"
	"encoding/json"
	"errors"
	"net/http"
	"os"
	"regexp"
	"strconv"
	"time"
)

// Release gate: only enable after the Go integration suite and real-device
// offline/reconnect/account-isolation checks pass.
func outboxEnabled() bool { return os.Getenv("BLISS_EXPERIMENTAL_OUTBOX") == "1" }

var outboxID = regexp.MustCompile(`^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$`)

// Durable outcome only: never duplicate ciphertext or plaintext here. Keep the
// outcome even if a message is cleared, deleted, purged or expires. Expiring
// this ledger while an old client can replay an ID would permit duplicate sends.
const outboxSchema = `
CREATE TABLE IF NOT EXISTS outbox_outcomes(
 owner TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 operation TEXT NOT NULL, chat_id TEXT NOT NULL,
 state TEXT NOT NULL CHECK(state IN ('sent','cancelled')),
 message_id INTEGER, created INTEGER NOT NULL,
 PRIMARY KEY(owner,operation),
 CHECK((state='sent' AND message_id IS NOT NULL) OR (state='cancelled' AND message_id IS NULL))
);
`

func (s *server) outboxCapability(w http.ResponseWriter, r *http.Request, u user) {
	send(w, 200, map[string]any{"enabled": outboxEnabled(), "version": 1})
}

func outboxOutcome(w http.ResponseWriter, status int, state string, mid sql.NullInt64, created int64) {
	body := map[string]any{"state": state}
	if mid.Valid { body["id"] = strconv.FormatInt(mid.Int64, 10);body["timestamp"]=created }
	send(w, status, body)
}

// POST, GET and DELETE share a transaction-scoped ledger. Cancellation is a
// barrier, not a promise made locally after an ambiguous HTTP result.
func (s *server) outboxRequest(w http.ResponseWriter, r *http.Request, u user) {
	if !outboxEnabled() { fail(w, 404, "OUTBOX_DISABLED"); return }
	owner, chat, id := r.PathValue("owner"), r.PathValue("chat"), r.PathValue("operation")
	if owner != u.ID { fail(w, 404, "OUTBOX_NOT_FOUND"); return }
	if !outboxID.MatchString(id) { fail(w, 400, "INVALID_OUTBOX_ID"); return }
	var x struct {
		E2EE json.RawMessage `json:"e2ee"`
		ReplyID string `json:"replyId"`
	}
	if r.Method == http.MethodPost {
		if !decode(w, r, &x) { return }
		if len(x.E2EE) == 0 || string(x.E2EE) == "null" { fail(w, 400, "E2EE_REQUIRED"); return }
	}
	ctx := r.Context()
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil { fail(w, 500, "OUTBOX_FAILED"); return }
	defer tx.Rollback()
	member, err := directScheduleMember(ctx, tx, chat, owner)
	if err != nil { fail(w, 500, "OUTBOX_FAILED"); return }
	if !member { fail(w, 404, "CHAT_NOT_FOUND"); return }

	var state, existingChat string
	var mid sql.NullInt64
	var created int64
	err = tx.QueryRowContext(ctx, "SELECT chat_id,state,message_id,created FROM outbox_outcomes WHERE owner=? AND operation=?", owner,id).Scan(&existingChat,&state,&mid,&created)
	if err == nil {
		if existingChat != chat { fail(w, 409, "OUTBOX_ID_CONFLICT"); return }
		// A replay gets the same outcome, including after blocking or deletion.
		outboxOutcome(w, 200, state, mid, created); return
	}
	if !errors.Is(err, sql.ErrNoRows) { fail(w, 500, "OUTBOX_FAILED"); return }
	if r.Method == http.MethodGet { fail(w, 404, "OUTBOX_NOT_FOUND"); return }
	now := time.Now().Unix()
	if r.Method == http.MethodDelete {
		if _,err=tx.ExecContext(ctx,"INSERT INTO outbox_outcomes(owner,operation,chat_id,state,created) VALUES(?,?,?,'cancelled',?)",owner,id,chat,now); err!=nil { fail(w,500,"OUTBOX_FAILED");return }
		if err=tx.Commit();err!=nil {fail(w,500,"OUTBOX_FAILED");return}
		outboxOutcome(w,200,"cancelled",sql.NullInt64{},now);return
	}

	// This path is only for already encrypted, direct-chat text. Reuse the
	// existing exact-recipient/blocked/member rules from scheduled delivery,
	// but never consult or modify scheduled jobs.
	if !chatEncrypted(ctx,tx,chat) { fail(w,409,"DEVICE_REVIEW");return }
	env,reason,err:=scheduleAllowed(ctx,tx,chat,owner,x.E2EE)
	if err!=nil { fail(w,500,"OUTBOX_FAILED");return }
	if reason!="" { fail(w,409,reason);return }
	var reply int64
	if x.ReplyID!="" {
		reply,err=strconv.ParseInt(x.ReplyID,10,64)
		var found int
		if err!=nil || reply<1 || tx.QueryRowContext(ctx,`SELECT 1 FROM messages m WHERE m.id=? AND m.chat_id=? AND m.deleted=0
 AND (m.expires_at IS NULL OR m.expires_at>?) AND NOT EXISTS(SELECT 1 FROM message_hidden h WHERE h.user_id=? AND h.message_id=m.id)`,reply,chat,now,owner).Scan(&found)!=nil {
			fail(w,400,"INVALID_REPLY");return
		}
	}
	res,err:=tx.ExecContext(ctx,"INSERT INTO messages(chat_id,sender_id,body,created,e2ee) VALUES(?,?,'',?,?)",chat,owner,now,env)
	if err!=nil { fail(w,500,"OUTBOX_FAILED");return }
	message,err:=res.LastInsertId()
	if err!=nil { fail(w,500,"OUTBOX_FAILED");return }
	if reply!=0 {
		if _,err=tx.ExecContext(ctx,"INSERT INTO message_replies VALUES(?,?)",message,reply);err!=nil { fail(w,500,"OUTBOX_FAILED");return }
	}
	if _,err=tx.ExecContext(ctx,"INSERT INTO outbox_outcomes(owner,operation,chat_id,state,message_id,created) VALUES(?,?,?,'sent',?,?)",owner,id,chat,message,now);err!=nil { fail(w,500,"OUTBOX_FAILED");return }
	if err=tx.Commit();err!=nil { fail(w,500,"OUTBOX_FAILED");return }
	s.publishMessage(ctx,chat,message,"new")
	s.queuePush(chat,owner)
	outboxOutcome(w,201,"sent",sql.NullInt64{Int64:message,Valid:true},now)
}
