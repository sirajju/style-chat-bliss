package main

import (
	"net/http"
	"time"
)

// Sessions stay signed in like WhatsApp: a session lasts sessionLifetime from its
// last use, not from sign-in. Phones keep chats and media in a store tied to the
// session, so an expiring session would sign the person out and wipe everything
// saved on the phone. Renewal keeps the same cookie value and only moves the expiry.
const (
	sessionLifetime = 180 * 24 * time.Hour
	sessionRenewal  = 24 * time.Hour // renew at most once a day per session
)

// renewSession pushes a valid session's expiry forward and refreshes the cookie's
// lifetime. It is called only after the session was accepted.
func (s *server) renewSession(w http.ResponseWriter, r *http.Request) {
	c, err := r.Cookie("bliss_session")
	if err != nil || c.Value == "" {
		return
	}
	now := time.Now()
	expires := now.Add(sessionLifetime)
	res, err := s.db.ExecContext(r.Context(), "UPDATE sessions SET expires=? WHERE hash=? AND expires>? AND expires<?",
		expires.Unix(), digest(c.Value), now.Unix(), expires.Add(-sessionRenewal).Unix())
	if err != nil {
		return
	}
	if n, _ := res.RowsAffected(); n != 1 {
		return
	}
	http.SetCookie(w, &http.Cookie{Name: "bliss_session", Value: c.Value, Path: "/", HttpOnly: true, Secure: s.secure,
		SameSite: s.sessionSameSite(r), Expires: expires, MaxAge: int(sessionLifetime / time.Second)})
}
