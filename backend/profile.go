package main

import (
 "net/http"
 "strings"
)

type profileData struct {
 Name string `json:"name"`
 Email string `json:"email"`
 About string `json:"about"`
 Phone string `json:"phone"`
 Location string `json:"location"`
}

func(s *server) profile(w http.ResponseWriter,r *http.Request,u user) {
 ctx:=r.Context()
 if r.Method=="PUT" {
  var x struct { Name, About, Phone, Location string }
  if !decode(w,r,&x){return}
  x.Name=strings.TrimSpace(x.Name);x.About=strings.TrimSpace(x.About);x.Phone=strings.TrimSpace(x.Phone);x.Location=strings.TrimSpace(x.Location)
  if len(x.Name)==0||len(x.Name)>120||len(x.About)>500||len(x.Phone)>64||len(x.Location)>200 {fail(w,400,"INVALID_PROFILE");return}
  tx,err:=s.db.BeginTx(ctx,nil);if err!=nil{fail(w,500,"PROFILE_FAILED");return};defer tx.Rollback()
  if _,err=tx.ExecContext(ctx,"UPDATE users SET name=? WHERE id=?",x.Name,u.ID);err!=nil{fail(w,500,"PROFILE_FAILED");return}
  if _,err=tx.ExecContext(ctx,"INSERT INTO user_profiles(user_id,about,phone,location) VALUES(?,?,?,?) ON CONFLICT(user_id) DO UPDATE SET about=excluded.about,phone=excluded.phone,location=excluded.location",u.ID,x.About,x.Phone,x.Location);err!=nil{fail(w,500,"PROFILE_FAILED");return}
  if tx.Commit()!=nil{fail(w,500,"PROFILE_FAILED");return}
  send(w,200,profileData{Name:x.Name,Email:u.Email,About:x.About,Phone:x.Phone,Location:x.Location});return
 }
 var p profileData
 if s.db.QueryRowContext(ctx,"SELECT u.name,u.email,COALESCE(p.about,''),COALESCE(p.phone,''),COALESCE(p.location,'') FROM users u LEFT JOIN user_profiles p ON p.user_id=u.id WHERE u.id=?",u.ID).Scan(&p.Name,&p.Email,&p.About,&p.Phone,&p.Location)!=nil{fail(w,500,"PROFILE_FAILED");return}
 send(w,200,p)
}
