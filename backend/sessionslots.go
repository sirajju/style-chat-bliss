package main

import (
	"net/http"
	"strconv"
	"strings"
)

// Several accounts in one browser (N58 §5). Slot 0 is the usual
// bliss_session cookie; slots 1-4 keep their session in bliss_session_1 …
// bliss_session_4. A request picks a slot with the X-Bliss-Account header, or
// the bliss_account query parameter where it can't set headers (<img>,
// <video>, EventSource, downloads). This one wrapper swaps the slot's cookie
// in as bliss_session before routing and renames bliss_session Set-Cookie
// headers back on the way out, so nothing else in the server knows about slots.

const (
	sessionCookieName = "bliss_session"
	sessionSlotHeader = "X-Bliss-Account"
	sessionSlotQuery  = "bliss_account"
	maxSessionSlot    = 4
)

// sessionSlot reads the requested slot; missing means 0.
func sessionSlot(r *http.Request) (int, bool) {
	v := r.Header.Get(sessionSlotHeader)
	if v == "" {
		v = r.URL.Query().Get(sessionSlotQuery)
	}
	if v == "" {
		return 0, true
	}
	if len(v) != 1 || v[0] < '0' || v[0] > '0'+maxSessionSlot {
		return 0, false
	}
	return int(v[0] - '0'), true
}

func sessionSlots(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		slot, ok := sessionSlot(r)
		if !ok {
			fail(w, 400, "INVALID_ACCOUNT_SLOT")
			return
		}
		if slot == 0 {
			next.ServeHTTP(w, r)
			return
		}
		name := sessionCookieName + "_" + strconv.Itoa(slot)
		cookies := r.Cookies()
		r = r.Clone(r.Context())
		r.Header.Del("Cookie")
		found := false
		for _, c := range cookies {
			switch {
			case c.Name == sessionCookieName:
				// Slot 0's session must not stand in for this slot.
			case c.Name == name:
				if !found {
					found = true
					r.AddCookie(&http.Cookie{Name: sessionCookieName, Value: c.Value})
				}
			default:
				r.AddCookie(c)
			}
		}
		sw := &slotWriter{ResponseWriter: w, name: name}
		next.ServeHTTP(sw, r)
		sw.rename() // a handler that never wrote still sends its headers after this
	})
}

// slotWriter renames the session Set-Cookie to the slot's cookie, keeping
// every attribute, just before the headers go out.
type slotWriter struct {
	http.ResponseWriter
	name string
}

func (w *slotWriter) rename() {
	h := w.ResponseWriter.Header()
	list := h["Set-Cookie"]
	for i, v := range list {
		if strings.HasPrefix(v, sessionCookieName+"=") {
			list[i] = w.name + v[len(sessionCookieName):]
		}
	}
}

func (w *slotWriter) WriteHeader(code int) {
	w.rename()
	w.ResponseWriter.WriteHeader(code)
}

func (w *slotWriter) Write(b []byte) (int, error) {
	w.rename()
	return w.ResponseWriter.Write(b)
}

func (w *slotWriter) Flush() {
	w.rename()
	_ = http.NewResponseController(w.ResponseWriter).Flush()
}

// Unwrap lets http.ResponseController reach the connection (write deadlines).
func (w *slotWriter) Unwrap() http.ResponseWriter { return w.ResponseWriter }
