package main

import (
	"context"
	"database/sql"
	"testing"
)

// Exercise the real review query with a sparse group inside a full global backlog.
func BenchmarkPendingGroupReports(b *testing.B) {
	for _, tc := range []struct { name string; dense bool }{{"sparse", false}, {"dense_history", true}} {
		b.Run(tc.name, func(b *testing.B) { benchmarkPendingGroupReports(b, tc.dense) })
	}
}

func benchmarkPendingGroupReports(b *testing.B, dense bool) {
	db, err := sql.Open("sqlite3", ":memory:")
	if err != nil { b.Fatal(err) }
	defer db.Close()
	db.SetMaxOpenConns(1)
	if err = schema(db); err != nil { b.Fatal(err) }
	if _, err = db.Exec(`
INSERT INTO users VALUES('a','Admin','a@example.test','x'),('b','Author','b@example.test','x'),('c','Reporter','c@example.test','x');
INSERT INTO chats(id,a,b) VALUES('other','b','c');
INSERT INTO chats(id) VALUES('target');
INSERT INTO groups_meta VALUES('target','Target');
INSERT INTO group_members VALUES('target','a',1),('target','b',0),('target','c',0);
WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i+1 FROM n WHERE i<10000)
INSERT INTO messages(id,chat_id,sender_id,body,created)
SELECT i,CASE WHEN i>9950 THEN 'target' ELSE 'other' END,'b','reported',1 FROM n;
INSERT INTO reports(id,message_id,reporter,reason,created)
SELECT printf('%08d',id),id,'c','Spam',1 FROM messages;
`); err != nil { b.Fatal(err) }
	if dense {
		// Unreported messages must not affect review ordering or authorization.
		if _, err = db.Exec(`
WITH RECURSIVE n(i) AS (SELECT 10001 UNION ALL SELECT i+1 FROM n WHERE i<110000)
INSERT INTO messages(id,chat_id,sender_id,body,created)
SELECT i,'target','b','unreported',2 FROM n;
`); err != nil {
			b.Fatal(err)
		}
	}
	s := &server{db: db}
	ctx := context.Background()
	items, err := s.pendingReports(ctx, "target", "a")
	if err != nil || len(items) != 50 || items[0].ID != "00009951" || items[49].ID != "00010000" {
		b.Fatalf("unexpected review results: %v, %v", items, err)
	}
	items, err = s.pendingReports(ctx, "target", "c")
	if err != nil || len(items) != 0 { b.Fatalf("nonadmin results: %v, %v", items, err) }
	b.ReportAllocs()
	b.ResetTimer()
	for i := 0; i < b.N; i++ {
		items, err := s.pendingReports(ctx, "target", "a")
		if err != nil || len(items) != 50 { b.Fatal(len(items), err) }
	}
}
