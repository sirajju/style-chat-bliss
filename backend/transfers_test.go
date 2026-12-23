package main

import (
	"fmt"
	"strings"
	"testing"
)

func TestDeviceTransfers(t *testing.T) {
	s := fixture(t)
	if err := migrateTransferSchema(s.db); err != nil {
		t.Fatalf("repeat migration: %v", err)
	}
	request(t, s, "GET", "/transfers", "", "", 401)

	salt := b64Of(16)
	nonce := b64Of(12)
	ct := b64Of(64)
	sum := strings.Repeat("a", 64)
	body := fmt.Sprintf(`{"id":"tr_0123456789abcdef","salt":"%s","iterations":300000,"nonce":"%s","ciphertext":"%s","sha256":"%s"}`, salt, nonce, ct, sum)

	// Invalid hash rejected.
	request(t, s, "POST", "/transfers", "a", fmt.Sprintf(`{"id":"tr_badhash00000001","salt":"%s","iterations":300000,"nonce":"%s","ciphertext":"%s","sha256":"nope"}`, salt, nonce, ct), 400)

	// Create transfer for user a.
	request(t, s, "POST", "/transfers", "a", body, 201)
	// Duplicate ID rejected.
	request(t, s, "POST", "/transfers", "a", body, 409)

	// Owner isolation: user b cannot read or revoke user a's transfer.
	request(t, s, "GET", "/transfers/tr_0123456789abcdef", "b", "", 404)
	request(t, s, "DELETE", "/transfers/tr_0123456789abcdef", "b", "", 404)
	request(t, s, "GET", "/transfers/tr_0123456789abcdef", "a", "", 200)

	// Revoke removes transfer immediately.
	request(t, s, "DELETE", "/transfers/tr_0123456789abcdef", "a", "", 200)
	request(t, s, "GET", "/transfers/tr_0123456789abcdef", "a", "", 404)

	// Active transfer cap enforced.
	for i := 0; i < maxActiveTransfers; i++ {
		_, _ = s.db.Exec("INSERT INTO device_transfers(id,user_id,salt,iterations,nonce,ciphertext,sha256,created,expires) VALUES(?,?,?,?,?,?,?,?,unixepoch()+600)",
			fmt.Sprintf("tr_cap_%010d", i), "c", salt, 300000, nonce, ct, sum, i)
	}
	request(t, s, "POST", "/transfers", "c", fmt.Sprintf(`{"id":"tr_cap_overflow01","salt":"%s","iterations":300000,"nonce":"%s","ciphertext":"%s","sha256":"%s"}`, salt, nonce, ct, sum), 409)
}
