package main

import (
	"encoding/base64"
	"fmt"
	"strings"
	"testing"
)

func b64Of(n int) string {
	return base64.StdEncoding.EncodeToString(make([]byte, n))
}

func TestVault(t *testing.T) {
	s := fixture(t)

	// Repeat migration must be safe.
	if err := migrateVaultSchema(s.db); err != nil {
		t.Fatalf("repeat migration: %v", err)
	}

	// Unauthenticated denied.
	request(t, s, "GET", "/vault", "", "", 401)

	salt := b64Of(16)
	nonce := b64Of(12)
	ct := b64Of(48)
	payload := fmt.Sprintf(`{"salt":"%s","iterations":300000,"nonce":"%s","ciphertext":"%s"}`, salt, nonce, ct)

	// Validation: bad id, too few iterations, invalid base64.
	request(t, s, "PUT", "/vault/bad", "a", payload, 400)
	request(t, s, "PUT", "/vault/vn_0123456789abcdef", "a", fmt.Sprintf(`{"salt":"%s","iterations":1000,"nonce":"%s","ciphertext":"%s"}`, salt, nonce, ct), 400)
	request(t, s, "PUT", "/vault/vn_0123456789abcdef", "a", `{"salt":"!!!","iterations":300000,"nonce":"`+nonce+`","ciphertext":"`+ct+`"}`, 400)

	// Create encrypted note for user a.
	request(t, s, "PUT", "/vault/vn_0123456789abcdef", "a", payload, 201)

	// Owner isolation: user b cannot read, overwrite, or delete user a's note.
	if listA := request(t, s, "GET", "/vault", "a", "", 200).Body.String(); !strings.Contains(listA, "vn_0123456789abcdef") {
		t.Fatalf("user a missing note: %s", listA)
	}
	if listB := request(t, s, "GET", "/vault", "b", "", 200).Body.String(); strings.Contains(listB, "vn_0123456789abcdef") {
		t.Fatalf("user b leaked note: %s", listB)
	}
	request(t, s, "PUT", "/vault/vn_0123456789abcdef", "b", payload, 404)
	request(t, s, "DELETE", "/vault/vn_0123456789abcdef", "b", "", 404)

	// Update existing note returns 200.
	request(t, s, "PUT", "/vault/vn_0123456789abcdef", "a", payload, 200)

	// Delete single note.
	request(t, s, "DELETE", "/vault/vn_0123456789abcdef", "a", "", 200)
	request(t, s, "DELETE", "/vault/vn_0123456789abcdef", "a", "", 404)

	// Quota enforcement.
	for i := 0; i < maxVaultNotes; i++ {
		_, _ = s.db.Exec("INSERT INTO vault_notes(id,user_id,salt,iterations,nonce,ciphertext,created,updated) VALUES(?,?,?,?,?,?,?,?)",
			fmt.Sprintf("vn_fill_%04d", i), "c", salt, 300000, nonce, ct, i, i)
	}
	request(t, s, "PUT", "/vault/vn_overflow_0001", "c", payload, 409)

	// Wipe vault clears only caller's notes.
	request(t, s, "PUT", "/vault/vn_keep_user_b_1", "b", payload, 201)
	request(t, s, "DELETE", "/vault", "c", "", 200)
	if listC := request(t, s, "GET", "/vault", "c", "", 200).Body.String(); listC != "[]\n" && listC != "[]" {
		t.Fatalf("expected empty vault for c, got %q", listC)
	}
	if listB := request(t, s, "GET", "/vault", "b", "", 200).Body.String(); !strings.Contains(listB, "vn_keep_user_b_1") {
		t.Fatalf("wipe affected user b: %s", listB)
	}
}
