package main

import (
	"encoding/json"
	"strings"
	"testing"
)

func TestServerStatus(t *testing.T) {
	s := fixture(t)
	request(t, s, "GET", "/server/status", "", "", 401)

	w := request(t, s, "GET", "/server/status", "a", "", 200)
	body := w.Body.String()
	// Ensure no sensitive data or filesystem paths leak.
	for _, forbidden := range []string{"password", "bliss.db", "session", "secret", "@"} {
		if strings.Contains(strings.ToLower(body), forbidden) {
			t.Fatalf("status leaked %q: %s", forbidden, body)
		}
	}
	var resp serverStatusResponse
	if err := json.Unmarshal(w.Body.Bytes(), &resp); err != nil {
		t.Fatalf("decode status: %v", err)
	}
	if !resp.OK || resp.MediaQuotaBytes != maxUserAttachments || resp.StickerQuota != maxStickers || resp.VaultQuota != maxVaultNotes {
		t.Fatalf("unexpected status response: %+v", resp)
	}
}
