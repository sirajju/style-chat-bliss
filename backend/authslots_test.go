package main

import (
	"net/http"
	"net/http/httptest"
	"testing"
	"time"
)

func TestAuthSlotsWaitForAFreeSlot(t *testing.T) {
	s := fixture(t)
	s.authSlots = make(chan struct{}, 1)
	s.authSlots <- struct{}{} // the only slot is busy
	go func() { time.Sleep(300 * time.Millisecond); <-s.authSlots }()
	served := false
	h := s.authBound(func(w http.ResponseWriter, r *http.Request) { served = true; w.WriteHeader(204) })
	w := httptest.NewRecorder()
	h(w, httptest.NewRequest("POST", "/auth/login", nil))
	if !served || w.Code != 204 {
		t.Fatalf("a request should wait for the slot, got %d", w.Code)
	}
}
