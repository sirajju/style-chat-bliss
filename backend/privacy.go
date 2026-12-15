package main

import "net/http"

func (s *server) privacy(w http.ResponseWriter, r *http.Request, u user) {
 type preferences struct { ShowPresence *bool `json:"showPresence"` }
 var x preferences
 if r.Method == "PUT" {
  if !decode(w,r,&x) { return }
  if x.ShowPresence == nil { fail(w,400,"INVALID_PRIVACY"); return }
  if _,err := s.db.ExecContext(r.Context(),"INSERT INTO user_privacy(user_id,show_presence) VALUES(?,?) ON CONFLICT(user_id) DO UPDATE SET show_presence=excluded.show_presence",u.ID,*x.ShowPresence); err != nil {
   fail(w,500,"PRIVACY_FAILED"); return
  }
 } else {
  var visible bool
  if err := s.db.QueryRowContext(r.Context(),"SELECT COALESCE((SELECT show_presence FROM user_privacy WHERE user_id=?),1)",u.ID).Scan(&visible); err != nil {
   fail(w,500,"PRIVACY_FAILED"); return
  }
  x.ShowPresence = &visible
 }
 send(w,200,x)
}
