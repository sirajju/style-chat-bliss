package main

import "time"

// How long a push worker rests. Retries become due by the clock, so it also looks without being asked.
var pushRest = 2 * time.Second

// pushBell wakes a push worker as soon as there is something to send, where it used to look every two seconds.
type pushBell struct{ any, urgent chan struct{} }

func newPushBell() pushBell {
	return pushBell{make(chan struct{}, 1), make(chan struct{}, 1)}
}

// ring never blocks. Urgent is for a call: it doesn't wait for the rest after a send.
func (b pushBell) ring(urgent bool) {
	c := b.any
	if urgent {
		c = b.urgent
	}
	select {
	case c <- struct{}{}:
	default:
	}
}

// serve sends until nothing is left. After a send it rests, so a quick row of messages still becomes one push:
// every push wakes a phone, and Google holds back an app that gets too many.
func (b pushBell) serve(next func() bool) {
	for {
		b.round(next)
	}
}

func (b pushBell) round(next func() bool) {
	sent := false
	for next() {
		sent = true
	}
	rest := time.NewTimer(pushRest)
	defer rest.Stop()
	quiet := b.any
	if sent {
		quiet = nil
	}
	select {
	case <-quiet:
	case <-b.urgent:
	case <-rest.C:
	}
}
