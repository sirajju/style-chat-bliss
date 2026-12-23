package main

import (
	"bytes"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func testCBORHead(buf *bytes.Buffer, major byte, n uint64) {
	prefix := major << 5
	switch {
	case n < 24:
		buf.WriteByte(prefix | byte(n))
	case n < 256:
		buf.WriteByte(prefix | 24)
		buf.WriteByte(byte(n))
	case n < 65536:
		buf.WriteByte(prefix | 25)
		var b [2]byte
		binary.BigEndian.PutUint16(b[:], uint16(n))
		buf.Write(b[:])
	default:
		buf.WriteByte(prefix | 26)
		var b [4]byte
		binary.BigEndian.PutUint32(b[:], uint32(n))
		buf.Write(b[:])
	}
}

func testCBORText(buf *bytes.Buffer, s string) {
	testCBORHead(buf, 3, uint64(len(s)))
	buf.WriteString(s)
}

func testCBORBytes(buf *bytes.Buffer, b []byte) {
	testCBORHead(buf, 2, uint64(len(b)))
	buf.Write(b)
}

func testCOSEKey(pub *ecdsa.PublicKey) []byte {
	var buf bytes.Buffer
	testCBORHead(&buf, 5, 5)
	// 1: 2 (EC2)
	testCBORHead(&buf, 0, 1)
	testCBORHead(&buf, 0, 2)
	// 3: -7 (ES256)
	testCBORHead(&buf, 0, 3)
	testCBORHead(&buf, 1, 6)
	// -1: 1 (P-256)
	testCBORHead(&buf, 1, 0)
	testCBORHead(&buf, 0, 1)
	// -2: x
	x := make([]byte, 32)
	pub.X.FillBytes(x)
	testCBORHead(&buf, 1, 1)
	testCBORBytes(&buf, x)
	// -3: y
	y := make([]byte, 32)
	pub.Y.FillBytes(y)
	testCBORHead(&buf, 1, 2)
	testCBORBytes(&buf, y)
	return buf.Bytes()
}

func testAttestationObject(rpID string, credID []byte, pub *ecdsa.PublicKey, signCount uint32) string {
	var auth bytes.Buffer
	h := sha256.Sum256([]byte(rpID))
	auth.Write(h[:])
	auth.WriteByte(0x41) // UP | AT
	var cnt [4]byte
	binary.BigEndian.PutUint32(cnt[:], signCount)
	auth.Write(cnt[:])
	auth.Write(make([]byte, 16)) // AAGUID
	var cl [2]byte
	binary.BigEndian.PutUint16(cl[:], uint16(len(credID)))
	auth.Write(cl[:])
	auth.Write(credID)
	auth.Write(testCOSEKey(pub))

	var att bytes.Buffer
	testCBORHead(&att, 5, 3)
	testCBORText(&att, "fmt")
	testCBORText(&att, "none")
	testCBORText(&att, "attStmt")
	testCBORHead(&att, 5, 0)
	testCBORText(&att, "authData")
	testCBORBytes(&att, auth.Bytes())
	return base64.RawURLEncoding.EncodeToString(att.Bytes())
}

func testClientData(typ, challenge, origin string) (b64 string, raw []byte) {
	raw, _ = json.Marshal(map[string]string{
		"type":      typ,
		"challenge": challenge,
		"origin":    origin,
	})
	return base64.RawURLEncoding.EncodeToString(raw), raw
}

func testSignAssertion(t *testing.T, key *ecdsa.PrivateKey, rpID string, signCount uint32, clientRaw []byte) (authB64, sigB64 string) {
	t.Helper()
	var auth bytes.Buffer
	h := sha256.Sum256([]byte(rpID))
	auth.Write(h[:])
	auth.WriteByte(0x01) // UP
	var cnt [4]byte
	binary.BigEndian.PutUint32(cnt[:], signCount)
	auth.Write(cnt[:])
	cdHash := sha256.Sum256(clientRaw)
	signed := append(append([]byte{}, auth.Bytes()...), cdHash[:]...)
	digest := sha256.Sum256(signed)
	sig, err := ecdsa.SignASN1(rand.Reader, key, digest[:])
	if err != nil {
		t.Fatal(err)
	}
	return base64.RawURLEncoding.EncodeToString(auth.Bytes()), base64.RawURLEncoding.EncodeToString(sig)
}

func passkeyReq(t *testing.T, s *server, method, path, uid, origin, body string, want int) *httptest.ResponseRecorder {
	t.Helper()
	r := httptest.NewRequest(method, path, strings.NewReader(body))
	r.Header.Set("Content-Type", "application/json")
	if origin != "" {
		r.Header.Set("Origin", origin)
	}
	if uid != "" {
		r.AddCookie(&http.Cookie{Name: "bliss_session", Value: uid})
	}
	w := httptest.NewRecorder()
	s.routes().ServeHTTP(w, r)
	if w.Code != want {
		t.Fatalf("%s %s as %s: got %d want %d: %s", method, path, uid, w.Code, want, w.Body.String())
	}
	return w
}

func TestPasskeysWebAndAndroid(t *testing.T) {
	const webOrigin = "https://chat.example.test"
	const rpID = "chat.example.test"
	const certFP = "01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF:01:23:45:67:89:AB:CD:EF"
	certRaw, _ := hex.DecodeString(strings.ReplaceAll(certFP, ":", ""))
	androidOrigin := "android:apk-key-hash:" + base64.RawURLEncoding.EncodeToString(certRaw)

	t.Setenv("BLISS_ORIGIN", webOrigin)
	t.Setenv("BLISS_ANDROID_ASSETLINKS_SHA256", "")
	s := fixture(t)
	if err := migratePasskeySchema(s.db); err != nil {
		t.Fatalf("repeat migration: %v", err)
	}

	// assetlinks.json is disabled until configured.
	passkeyReq(t, s, "GET", "/.well-known/assetlinks.json", "", "", "", 404)
	t.Setenv("BLISS_ANDROID_ASSETLINKS_SHA256", certFP)
	al := passkeyReq(t, s, "GET", "/.well-known/assetlinks.json", "", "", "", 200)
	if !strings.Contains(al.Body.String(), certFP) || !strings.Contains(al.Body.String(), "delegate_permission/common.get_login_creds") {
		t.Fatalf("unexpected assetlinks: %s", al.Body.String())
	}

	// Auth boundaries.
	passkeyReq(t, s, "POST", "/auth/passkey/register/options", "", webOrigin, "{}", 401)
	passkeyReq(t, s, "GET", "/auth/passkey/list", "", webOrigin, "", 401)
	passkeyReq(t, s, "DELETE", "/auth/passkey/nope", "", webOrigin, "", 401)

	// Register a passkey for user a on Web.
	optW := passkeyReq(t, s, "POST", "/auth/passkey/register/options", "a", webOrigin, "{}", 200)
	var opt struct {
		ChallengeID string `json:"challengeId"`
		PublicKey   struct {
			Challenge string `json:"challenge"`
			RP        struct {
				ID string `json:"id"`
			} `json:"rp"`
		} `json:"publicKey"`
	}
	if err := json.Unmarshal(optW.Body.Bytes(), &opt); err != nil {
		t.Fatal(err)
	}
	if opt.PublicKey.RP.ID != rpID || opt.ChallengeID == "" || opt.PublicKey.Challenge == "" {
		t.Fatalf("unexpected register options: %+v", opt)
	}
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	credBytes := []byte("bliss-test-credential-1")
	credID := base64.RawURLEncoding.EncodeToString(credBytes)
	cdB64, _ := testClientData("webauthn.create", opt.PublicKey.Challenge, webOrigin)
	attB64 := testAttestationObject(rpID, credBytes, &key.PublicKey, 1)

	regBody, _ := json.Marshal(map[string]any{
		"challengeId": opt.ChallengeID,
		"label":       "Laptop\nPasskey",
		"id":          credID,
		"rawId":       credID,
		"type":        "public-key",
		"response": map[string]any{
			"clientDataJSON":     cdB64,
			"attestationObject":  attB64,
			"transports":         []string{"internal", "bogus"},
			"authenticatorData":  "ignored-by-server",
			"publicKey":          "ignored-by-server",
			"publicKeyAlgorithm": -7,
		},
	})
	regW := passkeyReq(t, s, "POST", "/auth/passkey/register/verify", "a", webOrigin, string(regBody), 201)
	if !strings.Contains(regW.Body.String(), "Laptop Passkey") {
		t.Fatalf("label sanitization failed: %s", regW.Body.String())
	}
	// Replaying the same registration challenge must fail.
	passkeyReq(t, s, "POST", "/auth/passkey/register/verify", "a", webOrigin, string(regBody), 400)

	// User isolation on list & delete.
	if listA := passkeyReq(t, s, "GET", "/auth/passkey/list", "a", webOrigin, "", 200).Body.String(); !strings.Contains(listA, credID) {
		t.Fatalf("user a missing passkey: %s", listA)
	}
	if listB := passkeyReq(t, s, "GET", "/auth/passkey/list", "b", webOrigin, "", 200).Body.String(); strings.Contains(listB, credID) {
		t.Fatalf("user b leaked passkey: %s", listB)
	}
	passkeyReq(t, s, "DELETE", "/auth/passkey/"+credID, "b", webOrigin, "", 404)

	// Wrong origin rejected during login.
	lOptW := passkeyReq(t, s, "POST", "/auth/passkey/login/options", "", webOrigin, "{}", 200)
	var lOpt struct {
		ChallengeID string `json:"challengeId"`
		PublicKey   struct {
			Challenge string `json:"challenge"`
		} `json:"publicKey"`
	}
	if err := json.Unmarshal(lOptW.Body.Bytes(), &lOpt); err != nil {
		t.Fatal(err)
	}
	badCDB64, badCDRaw := testClientData("webauthn.get", lOpt.PublicKey.Challenge, "https://evil.example.test")
	badAuth, badSig := testSignAssertion(t, key, rpID, 2, badCDRaw)
	badBody, _ := json.Marshal(map[string]any{
		"challengeId": lOpt.ChallengeID,
		"id":          credID,
		"rawId":       credID,
		"type":        "public-key",
		"response": map[string]any{
			"clientDataJSON":    badCDB64,
			"authenticatorData": badAuth,
			"signature":         badSig,
		},
	})
	passkeyReq(t, s, "POST", "/auth/passkey/login/verify", "", webOrigin, string(badBody), 401)

	// Successful Web login issues a usable bliss_session cookie.
	lOptW2 := passkeyReq(t, s, "POST", "/auth/passkey/login/options", "", webOrigin, "{}", 200)
	if err := json.Unmarshal(lOptW2.Body.Bytes(), &lOpt); err != nil {
		t.Fatal(err)
	}
	cd2B64, cd2Raw := testClientData("webauthn.get", lOpt.PublicKey.Challenge, webOrigin)
	auth2, sig2 := testSignAssertion(t, key, rpID, 5, cd2Raw)
	okBody, _ := json.Marshal(map[string]any{
		"challengeId": lOpt.ChallengeID,
		"id":          credID,
		"rawId":       credID,
		"type":        "public-key",
		"response": map[string]any{
			"clientDataJSON":    cd2B64,
			"authenticatorData": auth2,
			"signature":         sig2,
			"userHandle":        base64.RawURLEncoding.EncodeToString([]byte("a")),
		},
	})
	loginW := passkeyReq(t, s, "POST", "/auth/passkey/login/verify", "", webOrigin, string(okBody), 200)
	if len(loginW.Result().Cookies()) == 0 || loginW.Result().Cookies()[0].Name != "bliss_session" {
		t.Fatalf("expected bliss_session cookie, got %+v", loginW.Result().Cookies())
	}

	// Sign-count replay rejected (count 3 <= stored 5).
	lOptW3 := passkeyReq(t, s, "POST", "/auth/passkey/login/options", "", webOrigin, "{}", 200)
	if err := json.Unmarshal(lOptW3.Body.Bytes(), &lOpt); err != nil {
		t.Fatal(err)
	}
	cd3B64, cd3Raw := testClientData("webauthn.get", lOpt.PublicKey.Challenge, androidOrigin)
	auth3, sig3 := testSignAssertion(t, key, rpID, 3, cd3Raw)
	replayBody, _ := json.Marshal(map[string]any{
		"challengeId": lOpt.ChallengeID,
		"id":          credID,
		"rawId":       credID,
		"type":        "public-key",
		"response": map[string]any{
			"clientDataJSON":    cd3B64,
			"authenticatorData": auth3,
			"signature":         sig3,
		},
	})
	passkeyReq(t, s, "POST", "/auth/passkey/login/verify", "", webOrigin, string(replayBody), 401)

	// Valid Android apk-key-hash origin accepted with incremented sign_count.
	lOptW4 := passkeyReq(t, s, "POST", "/auth/passkey/login/options", "", webOrigin, "{}", 200)
	if err := json.Unmarshal(lOptW4.Body.Bytes(), &lOpt); err != nil {
		t.Fatal(err)
	}
	cd4B64, cd4Raw := testClientData("webauthn.get", lOpt.PublicKey.Challenge, androidOrigin)
	auth4, sig4 := testSignAssertion(t, key, rpID, 6, cd4Raw)
	androidBody, _ := json.Marshal(map[string]any{
		"challengeId": lOpt.ChallengeID,
		"id":          credID,
		"rawId":       credID,
		"type":        "public-key",
		"response": map[string]any{
			"clientDataJSON":    cd4B64,
			"authenticatorData": auth4,
			"signature":         sig4,
		},
	})
	passkeyReq(t, s, "POST", "/auth/passkey/login/verify", "", webOrigin, string(androidBody), 200)

	// Delete removes credential cleanly and subsequent login fails.
	passkeyReq(t, s, "DELETE", "/auth/passkey/"+credID, "a", webOrigin, "", 200)
	lOptW5 := passkeyReq(t, s, "POST", "/auth/passkey/login/options", "", webOrigin, "{}", 200)
	if err := json.Unmarshal(lOptW5.Body.Bytes(), &lOpt); err != nil {
		t.Fatal(err)
	}
	cd5B64, cd5Raw := testClientData("webauthn.get", lOpt.PublicKey.Challenge, webOrigin)
	auth5, sig5 := testSignAssertion(t, key, rpID, 7, cd5Raw)
	delBody, _ := json.Marshal(map[string]any{
		"challengeId": lOpt.ChallengeID,
		"id":          credID,
		"rawId":       credID,
		"type":        "public-key",
		"response": map[string]any{
			"clientDataJSON":    cd5B64,
			"authenticatorData": auth5,
			"signature":         sig5,
		},
	})
	passkeyReq(t, s, "POST", "/auth/passkey/login/verify", "", webOrigin, string(delBody), 401)
}

func TestChatsIncludeLastSenderName(t *testing.T) {
	s := fixture(t)
	w := request(t, s, "GET", "/chats", "a", "", 200)
	var rows []map[string]any
	if err := json.Unmarshal(w.Body.Bytes(), &rows); err != nil {
		t.Fatal(err)
	}
	found := false
	for _, c := range rows {
		if c["id"] == "ab" {
			found = true
			if got, _ := c["lastSenderName"].(string); got != "a" {
				t.Fatalf("expected lastSenderName 'a' for ab, got %q", got)
			}
		}
	}
	if !found {
		t.Fatalf("chat ab missing from /chats: %s", w.Body.String())
	}
}

func TestPasskeyRPIDUsesExtraOriginForAndroidAndRejectsIP(t *testing.T) {
	t.Setenv("BLISS_ORIGIN", "https://192.168.1.230")
	t.Setenv("BLISS_EXTRA_ORIGINS", "https://chat.example.test")
	t.Setenv("BLISS_APP_ORIGINS", "https://localhost")
	t.Setenv("BLISS_PASSKEY_RP_ID", "")
	s := fixture(t)

	// Android calling through the extra HTTPS domain must receive that domain as rpId.
	r := httptest.NewRequest("POST", "/auth/passkey/login/options", strings.NewReader("{}"))
	r.Host = "chat.example.test"
	r.Header.Set("Content-Type", "application/json")
	r.Header.Set("Origin", "https://localhost")
	w := httptest.NewRecorder()
	s.routes().ServeHTTP(w, r)
	if w.Code != 200 || !strings.Contains(w.Body.String(), `"rpId":"chat.example.test"`) {
		t.Fatalf("expected rpId chat.example.test via Host, got %d: %s", w.Code, w.Body.String())
	}

	// X-Forwarded-Host matching BLISS_EXTRA_ORIGINS also works behind a proxy.
	r2 := httptest.NewRequest("POST", "/auth/passkey/login/options", strings.NewReader("{}"))
	r2.Host = "127.0.0.1:8090"
	r2.Header.Set("X-Forwarded-Host", "chat.example.test")
	r2.Header.Set("Content-Type", "application/json")
	r2.Header.Set("Origin", "https://localhost")
	w2 := httptest.NewRecorder()
	s.routes().ServeHTTP(w2, r2)
	if w2.Code != 200 || !strings.Contains(w2.Body.String(), `"rpId":"chat.example.test"`) {
		t.Fatalf("expected rpId chat.example.test via X-Forwarded-Host, got %d: %s", w2.Code, w2.Body.String())
	}

	// Bare IP origin without a domain must fail cleanly instead of issuing an invalid rpId.
	r3 := httptest.NewRequest("POST", "/auth/passkey/login/options", strings.NewReader("{}"))
	r3.Host = "192.168.1.230"
	r3.Header.Set("Content-Type", "application/json")
	r3.Header.Set("Origin", "https://localhost")
	w3 := httptest.NewRecorder()
	s.routes().ServeHTTP(w3, r3)
	if w3.Code != 400 || !strings.Contains(w3.Body.String(), "PASSKEY_IP_NOT_ALLOWED") {
		t.Fatalf("expected 400 PASSKEY_IP_NOT_ALLOWED, got %d: %s", w3.Code, w3.Body.String())
	}
}
