package main

import "net/http"

// Presence describes a connected event stream, not human activity.
func (h *eventHub) connected(id string) bool {
 h.mu.Lock()
 defer h.mu.Unlock()
 return len(h.clients[id]) > 0
}

func (s *server) chatPresence(w http.ResponseWriter, r *http.Request, u user) {
 var peer string
 if s.db.QueryRowContext(r.Context(), "SELECT CASE WHEN a=? THEN b ELSE a END FROM chats WHERE id=? AND (a=? OR b=?)", u.ID, r.PathValue("chat"), u.ID, u.ID).Scan(&peer) != nil {
  fail(w, 404, "CHAT_NOT_FOUND")
  return
 }
 w.Header().Set("Cache-Control", "no-store")
 var visible bool
 if err := s.db.QueryRowContext(r.Context(), "SELECT COALESCE((SELECT show_presence FROM user_privacy WHERE user_id=?),1)", peer).Scan(&visible); err != nil {
  fail(w, 500, "PRESENCE_FAILED")
  return
 }
 if !visible {
  send(w, 200, map[string]any{"connected": nil})
  return
 }
 send(w, 200, map[string]bool{"connected": s.events.connected(peer)})
}
