package main

import (
 "strings"
 "testing"
)

func TestHiddenMessageReceipt(t *testing.T) {
 for _, tc := range []struct {
  name string
  body string
 }{
  {"delivery", `{"messageId":"1","read":false}`},
  {"read", `{"messageId":"1","read":true}`},
 } {
  t.Run(tc.name, func(t *testing.T) {
   s := fixture(t)
   if _, err := s.db.Exec("INSERT INTO message_hidden(user_id,message_id) VALUES('b',1)"); err != nil { t.Fatal(err) }
   snapshot := func() [3]int64 {
    t.Helper()
    var v [3]int64
    err := s.db.QueryRow(`SELECT COALESCE((SELECT delivered FROM chat_receipts WHERE chat_id='ab' AND user_id='b'),0),
     COALESCE((SELECT read_id FROM chat_receipts WHERE chat_id='ab' AND user_id='b'),0),
     COALESCE((SELECT read_id FROM private_reads WHERE chat_id='ab' AND user_id='b'),0)`).Scan(&v[0], &v[1], &v[2])
    if err != nil { t.Fatal(err) }
    return v
   }
   before := snapshot()
   w := request(t,s,"PUT","/chats/ab/receipt","b",tc.body,400)
   if !strings.Contains(w.Body.String(),"INVALID_RECEIPT") { t.Fatal(w.Body.String()) }
   if after := snapshot(); after != before { t.Fatalf("hidden receipt changed cursors: %v -> %v",before,after) }
   if _, err := s.db.Exec("DELETE FROM message_hidden WHERE user_id='b' AND message_id=1"); err != nil { t.Fatal(err) }
   request(t,s,"PUT","/chats/ab/receipt","b",tc.body,200)
   after := snapshot()
   if after[0] < 1 { t.Fatal("visible delivery did not advance",after) }
   if tc.name == "read" && (after[1] < 1 || after[2] < 1) { t.Fatal("visible read did not advance",after) }
  })
 }
}
