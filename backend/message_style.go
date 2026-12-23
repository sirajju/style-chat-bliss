package main

import (
	"bytes"
	"database/sql"
	"encoding/json"
	"errors"
)

// Decorative text styles and send effects for messages in unencrypted chats.
// Encrypted chats carry the same values inside the envelope instead, so the
// server never sees them there. Only known names are accepted; the client
// draws everything.
var (
	messageStyles  = setOf("neon", "typewriter", "serif", "script", "strong", "rainbow", "outline", "retro", "glitch", "wobble", "big", "whisper", "fire", "love", "ice", "gold")
	messageEffects = setOf("confetti", "popper", "balloons", "fireworks", "hearts", "snow", "stars", "money", "bubbles", "petals", "rain", "lasers", "emoji", "kiss")
)

func setOf(names ...string) map[string]bool {
	m := make(map[string]bool, len(names))
	for _, n := range names {
		m[n] = true
	}
	return m
}

func migrateMessageStyleSchema(db *sql.DB) error {
	return addColumns(db, "messages", []struct{ name, def string }{{"fx", "TEXT"}})
}

var errInvalidStyle = errors.New("invalid style")

// checkStyle validates {"s": style?, "e": effect?, "g": gift?} and returns canonical JSON.
func checkStyle(raw json.RawMessage) (string, error) {
	var x struct {
		S string `json:"s,omitempty"`
		E string `json:"e,omitempty"`
		G bool   `json:"g,omitempty"` // gift wrap: the recipient taps to unwrap it
	}
	dec := json.NewDecoder(bytes.NewReader(raw))
	dec.DisallowUnknownFields()
	if dec.Decode(&x) != nil || dec.More() {
		return "", errInvalidStyle
	}
	if (x.S == "" && x.E == "" && !x.G) || (x.S != "" && !messageStyles[x.S]) || (x.E != "" && !messageEffects[x.E]) {
		return "", errInvalidStyle
	}
	out, err := json.Marshal(x)
	return string(out), err
}
