package main

import (
	"crypto/ecdh"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/x509"
	"database/sql"
	"encoding/base64"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"errors"
	"io"
	"math"
	"math/big"
	"net"
	"net/http"
	"net/url"
	"os"
	"regexp"
	"strings"
	"time"
	"unicode/utf8"
)

const (
	passkeyChallengeTTL = 300 // 5 minutes
	maxPasskeysPerUser  = 10
	maxPasskeyLabelLen  = 80
	maxPasskeyCredLen   = 1024
)

var (
	passkeyFingerprintRe = regexp.MustCompile(`^([0-9A-Fa-f]{2}:){31}[0-9A-Fa-f]{2}$`)
	passkeyRPIDRe        = regexp.MustCompile(`^[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?$`)
	passkeyTransportsSet = map[string]bool{
		"usb": true, "nfc": true, "ble": true, "smart-card": true, "hybrid": true, "internal": true,
	}
	errInvalidPasskey      = errors.New("invalid passkey")
	errPasskeyIPNotAllowed = errors.New("passkey IP not allowed")
)

func migratePasskeySchema(db *sql.DB) error {
	_, err := db.Exec(`CREATE TABLE IF NOT EXISTS passkeys(
 id TEXT PRIMARY KEY,
 user_id TEXT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
 public_key BLOB NOT NULL,
 sign_count INTEGER NOT NULL DEFAULT 0,
 transports TEXT NOT NULL DEFAULT '',
 label TEXT NOT NULL DEFAULT '',
 created INTEGER NOT NULL,
 last_used INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS passkeys_user ON passkeys(user_id,created DESC);
CREATE TABLE IF NOT EXISTS passkey_challenges(
 id TEXT PRIMARY KEY,
 user_id TEXT NOT NULL DEFAULT '',
 kind TEXT NOT NULL CHECK(kind IN ('register','login')),
 challenge TEXT NOT NULL UNIQUE,
 rp_id TEXT NOT NULL,
 expires INTEGER NOT NULL,
 used INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS passkey_challenges_expires ON passkey_challenges(expires);`)
	return err
}

func parseAssetLinksCerts() (colonHex []string, apkKeyHashes []string) {
	raw := os.Getenv("BLISS_ANDROID_ASSETLINKS_SHA256")
	for _, part := range strings.Split(raw, ",") {
		fp := strings.ToUpper(strings.TrimSpace(part))
		if !passkeyFingerprintRe.MatchString(fp) {
			continue
		}
		bytes, err := hex.DecodeString(strings.ReplaceAll(fp, ":", ""))
		if err != nil || len(bytes) != 32 {
			continue
		}
		colonHex = append(colonHex, fp)
		apkKeyHashes = append(apkKeyHashes, "android:apk-key-hash:"+base64.RawURLEncoding.EncodeToString(bytes))
	}
	return colonHex, apkKeyHashes
}

func (s *server) assetLinks(w http.ResponseWriter, r *http.Request) {
	certs, _ := parseAssetLinksCerts()
	if len(certs) == 0 {
		fail(w, 404, "ASSETLINKS_NOT_CONFIGURED")
		return
	}
	pkg := strings.TrimSpace(os.Getenv("BLISS_ANDROID_PACKAGE"))
	if pkg == "" {
		pkg = "app.bliss.messenger"
	}
	w.Header().Set("Content-Type", "application/json")
	w.Header().Set("Cache-Control", "public, max-age=3600")
	w.WriteHeader(http.StatusOK)
	_ = json.NewEncoder(w).Encode([]map[string]any{
		{
			"relation": []string{
				"delegate_permission/common.handle_all_urls",
				"delegate_permission/common.get_login_creds",
			},
			"target": map[string]any{
				"namespace":                "android_app",
				"package_name":             pkg,
				"sha256_cert_fingerprints": certs,
			},
		},
	})
}

func hostWithoutPort(raw string) string {
	raw = strings.TrimSpace(raw)
	if raw == "" {
		return ""
	}
	if h, _, err := net.SplitHostPort(raw); err == nil {
		return strings.ToLower(strings.Trim(h, "[]"))
	}
	return strings.ToLower(strings.Trim(raw, "[]"))
}

func validPasskeyRPID(host string) (string, error) {
	host = strings.ToLower(strings.TrimSpace(host))
	if host == "" {
		return "", errors.New("passkey origin not configured")
	}
	if net.ParseIP(host) != nil {
		return "", errPasskeyIPNotAllowed
	}
	if !passkeyRPIDRe.MatchString(host) {
		return "", errors.New("invalid passkey rpId")
	}
	return host, nil
}

func extraOriginRPID(r *http.Request) string {
	_, extraHosts, err := extraOrigins()
	if err != nil || len(extraHosts) == 0 {
		return ""
	}
	allowed := make(map[string]bool, len(extraHosts))
	for _, h := range extraHosts {
		allowed[hostWithoutPort(h)] = true
	}
	for _, candidate := range []string{
		strings.SplitN(r.Header.Get("X-Forwarded-Host"), ",", 2)[0],
		r.Host,
	} {
		h := hostWithoutPort(candidate)
		if h != "" && allowed[h] {
			if valid, err := validPasskeyRPID(h); err == nil {
				return valid
			}
		}
	}
	return ""
}

func passkeyRPID(r *http.Request) (string, error) {
	if explicit := strings.ToLower(strings.TrimSpace(os.Getenv("BLISS_PASSKEY_RP_ID"))); explicit != "" {
		return validPasskeyRPID(explicit)
	}
	origin := strings.TrimSpace(r.Header.Get("Origin"))
	if origin != "" && allowedOrigin(origin) && !appOrigin(origin) {
		if u, err := url.Parse(origin); err == nil {
			if valid, err := validPasskeyRPID(u.Hostname()); err == nil {
				return valid, nil
			}
		}
	}
	if extra := extraOriginRPID(r); extra != "" {
		return extra, nil
	}
	if base := strings.TrimSpace(os.Getenv("BLISS_ORIGIN")); base != "" {
		if u, err := url.Parse(base); err == nil {
			return validPasskeyRPID(u.Hostname())
		}
	}
	return "", errors.New("passkey origin not configured")
}

func failPasskeyRPID(w http.ResponseWriter, err error) {
	if errors.Is(err, errPasskeyIPNotAllowed) {
		fail(w, 400, "PASSKEY_IP_NOT_ALLOWED")
		return
	}
	fail(w, 400, "PASSKEY_NOT_CONFIGURED")
}

func passkeyOriginValid(clientOrigin, rpID string) bool {
	if clientOrigin == "" || rpID == "" {
		return false
	}
	if strings.HasPrefix(clientOrigin, "android:apk-key-hash:") {
		_, hashes := parseAssetLinksCerts()
		for _, h := range hashes {
			if clientOrigin == h {
				return true
			}
		}
		return false
	}
	if !allowedOrigin(clientOrigin) {
		return false
	}
	u, err := url.Parse(clientOrigin)
	if err != nil || u.Host == "" {
		return false
	}
	host := strings.ToLower(u.Hostname())
	if u.Scheme != "https" && !(u.Scheme == "http" && (host == "localhost" || host == "127.0.0.1")) {
		return false
	}
	return host == rpID || strings.HasSuffix(host, "."+rpID)
}

func sanitizePasskeyLabel(raw string) string {
	cleaned := strings.Map(func(r rune) rune {
		if r == '\n' || r == '\r' || r == '\t' {
			return ' '
		}
		if r < 0x20 || r == 0x7f {
			return -1
		}
		return r
	}, raw)
	cleaned = strings.Join(strings.Fields(cleaned), " ")
	if utf8.RuneCountInString(cleaned) > maxPasskeyLabelLen {
		runes := []rune(cleaned)
		cleaned = string(runes[:maxPasskeyLabelLen])
	}
	return cleaned
}

func sanitizeTransports(list []string) string {
	seen := map[string]bool{}
	var out []string
	for _, item := range list {
		v := strings.ToLower(strings.TrimSpace(item))
		if passkeyTransportsSet[v] && !seen[v] {
			seen[v] = true
			out = append(out, v)
		}
	}
	return strings.Join(out, ",")
}

func (s *server) issuePasskeyChallenge(r *http.Request, userID, kind, rpID string) (id, challenge string, err error) {
	raw := make([]byte, 32)
	if _, err = rand.Read(raw); err != nil {
		return "", "", err
	}
	id = "pkc_" + token()[:20]
	challenge = base64.RawURLEncoding.EncodeToString(raw)
	now := time.Now().Unix()
	_, err = s.db.ExecContext(r.Context(), "DELETE FROM passkey_challenges WHERE expires<=?", now)
	if err != nil {
		return "", "", err
	}
	_, err = s.db.ExecContext(r.Context(),
		"INSERT INTO passkey_challenges(id,user_id,kind,challenge,rp_id,expires,used) VALUES(?,?,?,?,?,?,0)",
		id, userID, kind, challenge, rpID, now+passkeyChallengeTTL)
	return id, challenge, err
}

func (s *server) consumePasskeyChallenge(r *http.Request, id, userID, kind string) (challenge, rpID string, err error) {
	now := time.Now().Unix()
	if kind == "register" {
		err = s.db.QueryRowContext(r.Context(),
			"UPDATE passkey_challenges SET used=1 WHERE id=? AND user_id=? AND kind='register' AND used=0 AND expires>? RETURNING challenge,rp_id",
			id, userID, now).Scan(&challenge, &rpID)
	} else {
		err = s.db.QueryRowContext(r.Context(),
			"UPDATE passkey_challenges SET used=1 WHERE id=? AND kind='login' AND used=0 AND expires>? RETURNING challenge,rp_id",
			id, now).Scan(&challenge, &rpID)
	}
	return challenge, rpID, err
}

type passkeyClientData struct {
	Type      string `json:"type"`
	Challenge string `json:"challenge"`
	Origin    string `json:"origin"`
}

func parseClientData(b64 string, wantType, wantChallenge, rpID string) ([]byte, error) {
	raw, err := base64.RawURLEncoding.DecodeString(strings.TrimRight(b64, "="))
	if err != nil || len(raw) == 0 || len(raw) > 8192 {
		return nil, errInvalidPasskey
	}
	var cd passkeyClientData
	if json.Unmarshal(raw, &cd) != nil {
		return nil, errInvalidPasskey
	}
	if cd.Type != wantType || cd.Challenge != wantChallenge || !passkeyOriginValid(cd.Origin, rpID) {
		return nil, errInvalidPasskey
	}
	return raw, nil
}

// --- Minimal strict CBOR reader for WebAuthn attestationObject & COSE ES256 keys ---

type cborEntry struct {
	key any
	val any
}

func cborReadUint(data []byte, pos int, ai byte) (uint64, int, error) {
	switch {
	case ai < 24:
		return uint64(ai), pos, nil
	case ai == 24:
		if pos+1 > len(data) {
			return 0, 0, errInvalidPasskey
		}
		return uint64(data[pos]), pos + 1, nil
	case ai == 25:
		if pos+2 > len(data) {
			return 0, 0, errInvalidPasskey
		}
		return uint64(binary.BigEndian.Uint16(data[pos : pos+2])), pos + 2, nil
	case ai == 26:
		if pos+4 > len(data) {
			return 0, 0, errInvalidPasskey
		}
		return uint64(binary.BigEndian.Uint32(data[pos : pos+4])), pos + 4, nil
	case ai == 27:
		if pos+8 > len(data) {
			return 0, 0, errInvalidPasskey
		}
		return binary.BigEndian.Uint64(data[pos : pos+8]), pos + 8, nil
	default:
		return 0, 0, errInvalidPasskey
	}
}

func cborRead(data []byte, pos, depth int) (any, int, error) {
	if depth > 8 || pos >= len(data) {
		return nil, 0, errInvalidPasskey
	}
	initial := data[pos]
	pos++
	major := initial >> 5
	ai := initial & 0x1f
	if major == 7 {
		switch {
		case ai < 24:
			if ai == 20 {
				return false, pos, nil
			}
			if ai == 21 {
				return true, pos, nil
			}
			return nil, pos, nil
		case ai == 24:
			if pos+1 > len(data) {
				return nil, 0, errInvalidPasskey
			}
			return nil, pos + 1, nil
		case ai == 25:
			if pos+2 > len(data) {
				return nil, 0, errInvalidPasskey
			}
			return nil, pos + 2, nil
		case ai == 26:
			if pos+4 > len(data) {
				return nil, 0, errInvalidPasskey
			}
			return nil, pos + 4, nil
		case ai == 27:
			if pos+8 > len(data) {
				return nil, 0, errInvalidPasskey
			}
			return nil, pos + 8, nil
		default:
			return nil, 0, errInvalidPasskey
		}
	}
	n, next, err := cborReadUint(data, pos, ai)
	if err != nil {
		return nil, 0, err
	}
	pos = next
	switch major {
	case 0:
		return n, pos, nil
	case 1:
		if n > math.MaxInt64 {
			return nil, 0, errInvalidPasskey
		}
		return int64(-1 - int64(n)), pos, nil
	case 2:
		if n > 65536 || pos+int(n) > len(data) {
			return nil, 0, errInvalidPasskey
		}
		out := make([]byte, n)
		copy(out, data[pos:pos+int(n)])
		return out, pos + int(n), nil
	case 3:
		if n > 65536 || pos+int(n) > len(data) {
			return nil, 0, errInvalidPasskey
		}
		s := string(data[pos : pos+int(n)])
		if !utf8.ValidString(s) {
			return nil, 0, errInvalidPasskey
		}
		return s, pos + int(n), nil
	case 4:
		if n > 128 {
			return nil, 0, errInvalidPasskey
		}
		arr := make([]any, 0, int(n))
		for i := uint64(0); i < n; i++ {
			item, np, err := cborRead(data, pos, depth+1)
			if err != nil {
				return nil, 0, err
			}
			arr = append(arr, item)
			pos = np
		}
		return arr, pos, nil
	case 5:
		if n > 128 {
			return nil, 0, errInvalidPasskey
		}
		entries := make([]cborEntry, 0, int(n))
		for i := uint64(0); i < n; i++ {
			k, kp, err := cborRead(data, pos, depth+1)
			if err != nil {
				return nil, 0, err
			}
			v, vp, err := cborRead(data, kp, depth+1)
			if err != nil {
				return nil, 0, err
			}
			entries = append(entries, cborEntry{key: k, val: v})
			pos = vp
		}
		return entries, pos, nil
	default:
		return nil, 0, errInvalidPasskey
	}
}

func cborGetString(entries []cborEntry, key string) (any, bool) {
	for _, e := range entries {
		if ks, ok := e.key.(string); ok && ks == key {
			return e.val, true
		}
	}
	return nil, false
}

func cborGetInt(entries []cborEntry, want int64) (any, bool) {
	for _, e := range entries {
		switch k := e.key.(type) {
		case uint64:
			if want >= 0 && k == uint64(want) {
				return e.val, true
			}
		case int64:
			if k == want {
				return e.val, true
			}
		}
	}
	return nil, false
}

func coseAsInt(v any) (int64, bool) {
	switch x := v.(type) {
	case uint64:
		if x > math.MaxInt64 {
			return 0, false
		}
		return int64(x), true
	case int64:
		return x, true
	default:
		return 0, false
	}
}

func parseCOSEES256(data []byte, allowTrailing bool) ([]byte, error) {
	val, end, err := cborRead(data, 0, 0)
	if err != nil {
		return nil, err
	}
	if !allowTrailing && end != len(data) {
		return nil, errInvalidPasskey
	}
	entries, ok := val.([]cborEntry)
	if !ok {
		return nil, errInvalidPasskey
	}
	ktyV, ok1 := cborGetInt(entries, 1)
	algV, ok2 := cborGetInt(entries, 3)
	crvV, ok3 := cborGetInt(entries, -1)
	xV, ok4 := cborGetInt(entries, -2)
	yV, ok5 := cborGetInt(entries, -3)
	if !ok1 || !ok2 || !ok3 || !ok4 || !ok5 {
		return nil, errInvalidPasskey
	}
	kty, ok1 := coseAsInt(ktyV)
	alg, ok2 := coseAsInt(algV)
	crv, ok3 := coseAsInt(crvV)
	xBytes, ok4 := xV.([]byte)
	yBytes, ok5 := yV.([]byte)
	if !ok1 || !ok2 || !ok3 || !ok4 || !ok5 {
		return nil, errInvalidPasskey
	}
	if kty != 2 || alg != -7 || crv != 1 || len(xBytes) != 32 || len(yBytes) != 32 {
		return nil, errInvalidPasskey
	}
	uncompressed := make([]byte, 65)
	uncompressed[0] = 0x04
	copy(uncompressed[1:33], xBytes)
	copy(uncompressed[33:65], yBytes)
	if _, err := ecdh.P256().NewPublicKey(uncompressed); err != nil {
		return nil, errInvalidPasskey
	}
	pub := &ecdsa.PublicKey{
		Curve: elliptic.P256(),
		X:     new(big.Int).SetBytes(xBytes),
		Y:     new(big.Int).SetBytes(yBytes),
	}
	return x509.MarshalPKIXPublicKey(pub)
}

func checkRPIDHash(authData []byte, rpID string) bool {
	if len(authData) < 37 {
		return false
	}
	want := sha256.Sum256([]byte(rpID))
	for i := 0; i < 32; i++ {
		if authData[i] != want[i] {
			return false
		}
	}
	return true
}

func parseAttestation(b64, rpID, rawID string) (credID string, spki []byte, signCount uint32, err error) {
	attBytes, err := base64.RawURLEncoding.DecodeString(strings.TrimRight(b64, "="))
	if err != nil || len(attBytes) == 0 || len(attBytes) > 65536 {
		return "", nil, 0, errInvalidPasskey
	}
	obj, end, err := cborRead(attBytes, 0, 0)
	if err != nil || end != len(attBytes) {
		return "", nil, 0, errInvalidPasskey
	}
	entries, ok := obj.([]cborEntry)
	if !ok {
		return "", nil, 0, errInvalidPasskey
	}
	authDataV, ok := cborGetString(entries, "authData")
	if !ok {
		return "", nil, 0, errInvalidPasskey
	}
	authData, ok := authDataV.([]byte)
	if !ok || !checkRPIDHash(authData, rpID) {
		return "", nil, 0, errInvalidPasskey
	}
	flags := authData[32]
	if flags&0x01 == 0 || flags&0x40 == 0 {
		return "", nil, 0, errInvalidPasskey
	}
	signCount = binary.BigEndian.Uint32(authData[33:37])
	if len(authData) < 55 {
		return "", nil, 0, errInvalidPasskey
	}
	credLen := int(binary.BigEndian.Uint16(authData[53:55]))
	if credLen <= 0 || credLen > 1024 || 55+credLen > len(authData) {
		return "", nil, 0, errInvalidPasskey
	}
	cidBytes := authData[55 : 55+credLen]
	credID = base64.RawURLEncoding.EncodeToString(cidBytes)
	if rawID != "" && strings.TrimRight(rawID, "=") != credID {
		return "", nil, 0, errInvalidPasskey
	}
	if len(credID) > maxPasskeyCredLen {
		return "", nil, 0, errInvalidPasskey
	}
	spki, err = parseCOSEES256(authData[55+credLen:], flags&0x80 != 0)
	if err != nil {
		return "", nil, 0, err
	}
	return credID, spki, signCount, nil
}

// --- HTTP Handlers ---

func (s *server) passkeyRegisterOptions(w http.ResponseWriter, r *http.Request, u user) {
	rpID, err := passkeyRPID(r)
	if err != nil {
		failPasskeyRPID(w, err)
		return
	}
	var count int
	if err := s.db.QueryRowContext(r.Context(), "SELECT COUNT(*) FROM passkeys WHERE user_id=?", u.ID).Scan(&count); err != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	if count >= maxPasskeysPerUser {
		fail(w, 409, "PASSKEY_LIMIT_REACHED")
		return
	}
	rows, err := s.db.QueryContext(r.Context(), "SELECT id,transports FROM passkeys WHERE user_id=?", u.ID)
	if err != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	defer rows.Close()
	exclude := []map[string]any{}
	for rows.Next() {
		var id, transports string
		if rows.Scan(&id, &transports) != nil {
			fail(w, 500, "PASSKEY_FAILED")
			return
		}
		item := map[string]any{"type": "public-key", "id": id}
		if transports != "" {
			item["transports"] = strings.Split(transports, ",")
		}
		exclude = append(exclude, item)
	}
	if rows.Err() != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	cid, challenge, err := s.issuePasskeyChallenge(r, u.ID, "register", rpID)
	if err != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	send(w, 200, map[string]any{
		"challengeId": cid,
		"publicKey": map[string]any{
			"challenge": challenge,
			"rp":        map[string]any{"name": "Bliss", "id": rpID},
			"user": map[string]any{
				"id":          base64.RawURLEncoding.EncodeToString([]byte(u.ID)),
				"name":        u.Email,
				"displayName": u.Name,
			},
			"pubKeyCredParams": []map[string]any{
				{"type": "public-key", "alg": -7},
			},
			"timeout":            60000,
			"attestation":        "none",
			"excludeCredentials": exclude,
			"authenticatorSelection": map[string]any{
				"residentKey":      "preferred",
				"userVerification": "preferred",
			},
		},
	})
}

func decodePasskey(w http.ResponseWriter, r *http.Request, v any) bool {
	if !strings.EqualFold(strings.TrimSpace(strings.SplitN(r.Header.Get("Content-Type"), ";", 2)[0]), "application/json") {
		fail(w, 415, "JSON_REQUIRED")
		return false
	}
	d := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10))
	if d.Decode(v) != nil || d.Decode(&struct{}{}) != io.EOF {
		fail(w, 400, "INVALID_JSON")
		return false
	}
	return true
}

func (s *server) passkeyRegisterVerify(w http.ResponseWriter, r *http.Request, u user) {
	var req struct {
		ChallengeID string `json:"challengeId"`
		Label       string `json:"label"`
		ID          string `json:"id"`
		RawID       string `json:"rawId"`
		Type        string `json:"type"`
		Response    struct {
			ClientDataJSON    string   `json:"clientDataJSON"`
			AttestationObject string   `json:"attestationObject"`
			Transports        []string `json:"transports"`
		} `json:"response"`
	}
	if !decodePasskey(w, r, &req) {
		return
	}
	if req.Type != "public-key" || req.ChallengeID == "" || req.Response.ClientDataJSON == "" || req.Response.AttestationObject == "" {
		fail(w, 400, "INVALID_PASSKEY")
		return
	}
	challenge, rpID, err := s.consumePasskeyChallenge(r, req.ChallengeID, u.ID, "register")
	if err != nil {
		fail(w, 400, "INVALID_CHALLENGE")
		return
	}
	if _, err := parseClientData(req.Response.ClientDataJSON, "webauthn.create", challenge, rpID); err != nil {
		fail(w, 400, "INVALID_ORIGIN_OR_CHALLENGE")
		return
	}
	rawID := req.RawID
	if rawID == "" {
		rawID = req.ID
	}
	credID, spki, signCount, err := parseAttestation(req.Response.AttestationObject, rpID, rawID)
	if err != nil {
		fail(w, 400, "INVALID_ATTESTATION")
		return
	}
	label := sanitizePasskeyLabel(req.Label)
	if label == "" {
		label = "Passkey"
	}
	transports := sanitizeTransports(req.Response.Transports)
	now := time.Now().Unix()

	tx, err := s.db.BeginTx(r.Context(), nil)
	if err != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	defer tx.Rollback()
	var count int
	if err := tx.QueryRowContext(r.Context(), "SELECT COUNT(*) FROM passkeys WHERE user_id=?", u.ID).Scan(&count); err != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	if count >= maxPasskeysPerUser {
		fail(w, 409, "PASSKEY_LIMIT_REACHED")
		return
	}
	_, err = tx.ExecContext(r.Context(),
		"INSERT INTO passkeys(id,user_id,public_key,sign_count,transports,label,created,last_used) VALUES(?,?,?,?,?,?,?,0)",
		credID, u.ID, spki, int64(signCount), transports, label, now)
	if err != nil {
		if strings.Contains(strings.ToLower(err.Error()), "unique") || strings.Contains(strings.ToLower(err.Error()), "constraint") {
			fail(w, 409, "PASSKEY_ALREADY_EXISTS")
			return
		}
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	if tx.Commit() != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	send(w, 201, map[string]any{
		"id":       credID,
		"label":    label,
		"created":  now,
		"lastUsed": int64(0),
	})
}

func (s *server) passkeyList(w http.ResponseWriter, r *http.Request, u user) {
	rows, err := s.db.QueryContext(r.Context(),
		"SELECT id,label,created,last_used FROM passkeys WHERE user_id=? ORDER BY created DESC", u.ID)
	if err != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	defer rows.Close()
	out := []map[string]any{}
	for rows.Next() {
		var id, label string
		var created, lastUsed int64
		if rows.Scan(&id, &label, &created, &lastUsed) != nil {
			fail(w, 500, "PASSKEY_FAILED")
			return
		}
		out = append(out, map[string]any{
			"id":       id,
			"label":    label,
			"created":  created,
			"lastUsed": lastUsed,
		})
	}
	if rows.Err() != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	send(w, 200, out)
}

func (s *server) passkeyDelete(w http.ResponseWriter, r *http.Request, u user) {
	id := r.PathValue("id")
	if id == "" || len(id) > maxPasskeyCredLen {
		fail(w, 400, "INVALID_PASSKEY")
		return
	}
	res, err := s.db.ExecContext(r.Context(), "DELETE FROM passkeys WHERE id=? AND user_id=?", id, u.ID)
	if err != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	n, _ := res.RowsAffected()
	if n == 0 {
		fail(w, 404, "PASSKEY_NOT_FOUND")
		return
	}
	send(w, 200, map[string]bool{"ok": true})
}

func (s *server) passkeyLoginOptions(w http.ResponseWriter, r *http.Request) {
	rpID, err := passkeyRPID(r)
	if err != nil {
		failPasskeyRPID(w, err)
		return
	}
	cid, challenge, err := s.issuePasskeyChallenge(r, "", "login", rpID)
	if err != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	send(w, 200, map[string]any{
		"challengeId": cid,
		"publicKey": map[string]any{
			"challenge":        challenge,
			"rpId":             rpID,
			"timeout":          60000,
			"userVerification": "preferred",
		},
	})
}

func (s *server) passkeyLoginVerify(w http.ResponseWriter, r *http.Request) {
	var req struct {
		ChallengeID string `json:"challengeId"`
		ID          string `json:"id"`
		RawID       string `json:"rawId"`
		Type        string `json:"type"`
		Response    struct {
			ClientDataJSON    string `json:"clientDataJSON"`
			AuthenticatorData string `json:"authenticatorData"`
			Signature         string `json:"signature"`
			UserHandle        string `json:"userHandle"`
		} `json:"response"`
	}
	if !decodePasskey(w, r, &req) {
		return
	}
	if req.Type != "public-key" || req.ChallengeID == "" || req.Response.ClientDataJSON == "" || req.Response.AuthenticatorData == "" || req.Response.Signature == "" {
		fail(w, 400, "INVALID_PASSKEY")
		return
	}
	challenge, rpID, err := s.consumePasskeyChallenge(r, req.ChallengeID, "", "login")
	if err != nil {
		fail(w, 400, "INVALID_CHALLENGE")
		return
	}
	clientRaw, err := parseClientData(req.Response.ClientDataJSON, "webauthn.get", challenge, rpID)
	if err != nil {
		fail(w, 401, "INVALID_ASSERTION")
		return
	}
	authData, err := base64.RawURLEncoding.DecodeString(strings.TrimRight(req.Response.AuthenticatorData, "="))
	if err != nil || !checkRPIDHash(authData, rpID) || authData[32]&0x01 == 0 {
		fail(w, 401, "INVALID_ASSERTION")
		return
	}
	sig, err := base64.RawURLEncoding.DecodeString(strings.TrimRight(req.Response.Signature, "="))
	if err != nil || len(sig) == 0 || len(sig) > 256 {
		fail(w, 401, "INVALID_ASSERTION")
		return
	}
	credID := strings.TrimRight(req.RawID, "=")
	if credID == "" {
		credID = strings.TrimRight(req.ID, "=")
	}
	if credID == "" || len(credID) > maxPasskeyCredLen {
		fail(w, 401, "INVALID_ASSERTION")
		return
	}

	var uid string
	var spki []byte
	var storedCount int64
	var pwHash []byte
	var uname, uemail string
	err = s.db.QueryRowContext(r.Context(),
		`SELECT p.user_id,p.public_key,p.sign_count,u.password,u.name,u.email
		 FROM passkeys p JOIN users u ON u.id=p.user_id WHERE p.id=?`, credID).
		Scan(&uid, &spki, &storedCount, &pwHash, &uname, &uemail)
	if err != nil {
		if errors.Is(err, sql.ErrNoRows) {
			fail(w, 401, "PASSKEY_NOT_RECOGNIZED")
			return
		}
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	if req.Response.UserHandle != "" {
		uh, err := base64.RawURLEncoding.DecodeString(strings.TrimRight(req.Response.UserHandle, "="))
		if err != nil || string(uh) != uid {
			fail(w, 401, "INVALID_ASSERTION")
			return
		}
	}
	parsed, err := x509.ParsePKIXPublicKey(spki)
	if err != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	pub, ok := parsed.(*ecdsa.PublicKey)
	if !ok {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	cdHash := sha256.Sum256(clientRaw)
	signed := make([]byte, 0, len(authData)+len(cdHash))
	signed = append(signed, authData...)
	signed = append(signed, cdHash[:]...)
	digest := sha256.Sum256(signed)
	if !ecdsa.VerifyASN1(pub, digest[:], sig) {
		fail(w, 401, "INVALID_ASSERTION")
		return
	}
	newCount := int64(binary.BigEndian.Uint32(authData[33:37]))
	if (storedCount > 0 || newCount > 0) && newCount <= storedCount {
		fail(w, 401, "PASSKEY_REPLAY_DETECTED")
		return
	}
	now := time.Now().Unix()
	if _, err := s.db.ExecContext(r.Context(),
		"UPDATE passkeys SET sign_count=?,last_used=? WHERE id=?", newCount, now, credID); err != nil {
		fail(w, 500, "PASSKEY_FAILED")
		return
	}
	var gated *accountError
	if status, reason := s.accountStatus(r.Context(), uid); errors.As(accountGate(status, reason), &gated) {
		failAccount(w, gated)
		return
	} else if status == "system" {
		fail(w, 401, "PASSKEY_FAILED")
		return
	}
	if s.session(w, r, uid, pwHash) {
		send(w, 200, map[string]any{
			"code": "LOGIN_SUCCESS",
			"user": map[string]string{"id": uid, "name": uname, "email": uemail},
		})
	}
}
