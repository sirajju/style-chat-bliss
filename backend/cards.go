package main

import (
	"database/sql"
	"encoding/json"
	"errors"
	"math"
	"regexp"
	"strings"
	"unicode/utf8"
)

// Cards: a shared location or a contact, sent as a message. In encrypted
// chats the card travels inside the envelope and the server never sees it;
// in other chats it is validated and stored in messages.card as canonical
// JSON (no unknown fields), with an optional caption in the body.

func migrateCardsSchema(db *sql.DB) error {
	return addColumns(db, "messages", []struct{ name, def string }{{"card", "TEXT"}})
}

type messageCard struct {
	Type  string   `json:"type"`
	Lat   *float64 `json:"lat,omitempty"`
	Lng   *float64 `json:"lng,omitempty"`
	Acc   float64  `json:"acc,omitempty"`
	Label string   `json:"label,omitempty"`
	Name  string   `json:"name,omitempty"`
	Phone string   `json:"phone,omitempty"`
	Email string   `json:"email,omitempty"`
}

var (
	errInvalidCard = errors.New("invalid card")
	phonePattern   = regexp.MustCompile(`^\+?[0-9 ()\-.]{3,40}$`)
)

// checkCard validates a card and returns its canonical JSON.
func checkCard(raw json.RawMessage) (string, error) {
	var c messageCard
	dec := json.NewDecoder(strings.NewReader(string(raw)))
	dec.DisallowUnknownFields()
	if dec.Decode(&c) != nil {
		return "", errInvalidCard
	}
	c.Label, c.Name, c.Phone, c.Email = strings.TrimSpace(c.Label), strings.TrimSpace(c.Name), strings.TrimSpace(c.Phone), strings.TrimSpace(strings.ToLower(c.Email))
	switch c.Type {
	case "location":
		if c.Lat == nil || c.Lng == nil || math.IsNaN(*c.Lat) || math.IsNaN(*c.Lng) || *c.Lat < -90 || *c.Lat > 90 || *c.Lng < -180 || *c.Lng > 180 ||
			c.Acc < 0 || c.Acc > 100000 || utf8.RuneCountInString(c.Label) > 200 || c.Name != "" || c.Phone != "" || c.Email != "" {
			return "", errInvalidCard
		}
		// Seven decimals is about a centimetre; more only adds bytes.
		lat, lng := math.Round(*c.Lat*1e7)/1e7, math.Round(*c.Lng*1e7)/1e7
		c.Lat, c.Lng, c.Acc = &lat, &lng, math.Round(c.Acc)
	case "contact":
		if c.Name == "" || utf8.RuneCountInString(c.Name) > 100 || c.Lat != nil || c.Lng != nil || c.Acc != 0 || c.Label != "" ||
			c.Phone != "" && !phonePattern.MatchString(c.Phone) ||
			c.Email != "" && (len(c.Email) > 254 || !strings.Contains(c.Email, "@") || strings.ContainsAny(c.Email, " <>\"")) ||
			c.Phone == "" && c.Email == "" {
			return "", errInvalidCard
		}
	default:
		return "", errInvalidCard
	}
	out, err := json.Marshal(c)
	return string(out), err
}

// cardPreview is the SQL for a message's list preview: its body, or a label
// for a card with no caption. m is the messages table alias.
func cardPreview(m string) string {
	return "CASE WHEN " + m + ".fx IS NOT NULL AND json_extract(" + m + ".fx,'$.g')=1 THEN '🎁 Gift' WHEN " + m + ".body='' AND " + m + ".card IS NOT NULL THEN CASE json_extract(" + m + ".card,'$.type') WHEN 'location' THEN '📍 '||COALESCE(NULLIF(json_extract(" + m + ".card,'$.label'),''),'Location') ELSE '👤 '||json_extract(" + m + ".card,'$.name') END ELSE " + m + ".body END"
}
