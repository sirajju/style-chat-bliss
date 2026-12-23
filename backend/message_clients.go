package main

import (
	"context"
	"database/sql"
	"regexp"
)

// Idempotent sending. A client gives each new message its own clientId; the
// server remembers it per sender, so a retry after an uncertain send (a lost
// response, a timeout) returns the message already stored instead of posting
// it twice.
var clientIDPattern = regexp.MustCompile(`^[A-Za-z0-9_-]{8,64}$`)

func migrateMessageClientSchema(db *sql.DB) error {
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS message_clients(user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE, client_id TEXT NOT NULL, message_id INTEGER NOT NULL REFERENCES messages(id), PRIMARY KEY(user_id,client_id));
CREATE INDEX IF NOT EXISTS message_clients_message ON message_clients(message_id)`)
	return err
}

// existingClientMessage finds the message a sender already stored under clientID in chat.
func existingClientMessage(ctx context.Context, q interface {
	QueryRowContext(context.Context, string, ...any) *sql.Row
}, uid, chat, clientID string) (id, created int64, ok bool) {
	err := q.QueryRowContext(ctx, "SELECT m.id,m.created FROM message_clients mc JOIN messages m ON m.id=mc.message_id WHERE mc.user_id=? AND mc.client_id=? AND m.chat_id=?", uid, clientID, chat).Scan(&id, &created)
	return id, created, err == nil
}
