# N0 — Auth, Passkeys, Crypto Interop & Migration Contract

> **Direction update (December 20, 2026):** This is a historical N0 reference, not an active performance gate. The user approved immediate native Kotlin/Compose development and paused benchmarking. Follow [ANDROID.md](ANDROID.md) for the binding N1-first implementation plan; retain the security/interoperability requirements. No full benchmark acceptance is claimed.

> Reference commit: `226dfc4` (`development`). Architecture default: **Option 3A** (shared specs + platform-native crypto). No production encryption or backend behavior is changed in N0.

## 1. Session, Cookie & CSRF Contract
- **Web (same-origin `/api`)**: `HttpOnly; Secure; SameSite=Strict` cookie `bliss_session` (7-day TTL). `originPolicy` refuses `Sec-Fetch-Site: cross-site` and unlisted `Origin` headers.
- **Capacitor Android (`https://localhost`)**: Opt-in via `BLISS_APP_ORIGINS=https://localhost`. Server responds with credentialed CORS for that exact origin and issues `HttpOnly; Secure; SameSite=None` cookies over TLS. `MainActivity` enables third-party cookies for its own WebView only and flushes `CookieManager` on pause.
- **Future native Kotlin/Compose client (Option 3A) — SELECTED CONTRACT**:
  - Use an **OkHttp `CookieJar` bound strictly to the user-selected HTTPS server origin**, reusing the existing `bliss_session` `HttpOnly; Secure` cookie contract over validated TLS (no `Sec-Fetch-Site: cross-site` header is sent by native OkHttp; do not spoof browser headers or trust arbitrary `User-Agent`/custom app headers).
  - Persist cookies encrypted on disk using an Android Keystore AES-256-GCM key, scoped per server origin and cleared completely on logout, `401`, or server switch.
  - **Explicitly rejected for N1**: introducing a parallel bearer-token/JWT session API. It duplicates session revocation, expiry, and security auditing without improving security over the existing server-validated `bliss_session` table.
  - Browser `SameSite=Strict` and CSRF defenses remain completely untouched.
  - **Mandatory N1 OkHttp + Keystore implementation checklist**:
    - Never forward session cookies to another origin on redirects.
    - Enforce cookie expiration, domain, and path restrictions strictly.
    - Generate a unique AES-256-GCM nonce per encryption write.
    - Exclude encrypted session storage from Android backups (`android:allowBackup="false"` / explicit backup exclusion rules).
    - Clear both in-memory and persisted cookies on logout, `401`, or server switch.
    - Handle Keystore key invalidation cleanly by requiring fresh authentication.
    - Verify server-side session revocation after logout.

## 2. Passkey & Digital Asset Links Contract
- **Algorithm**: WebAuthn ES256 (ECDSA P-256, COSE `-7`), discoverable-friendly (`residentKey: "preferred"`), max 10 passkeys/user, 5-minute single-use challenges.
- **`rpId` resolution** (`backend/passkeys.go`):
  1. `BLISS_PASSKEY_RP_ID` (non-IP hostname or `localhost`)
  2. Request `Origin` if allowed web origin (non-app)
  3. `X-Forwarded-Host` / `Host` if strictly matching `BLISS_EXTRA_ORIGINS`
  4. `BLISS_ORIGIN` hostname (rejected with `400 PASSKEY_IP_NOT_ALLOWED` if bare IP)
- **WebAuthn Level 3 compatibility**: `decodePasskey()` allows extra response fields (`publicKey`, `publicKeyAlgorithm`, `authenticatorData`, etc.) while keeping `application/json`, 64 KiB max body, and single JSON document checks.
- **Digital Asset Links (`GET /.well-known/assetlinks.json`)**:
  - Exposed at **root** in `backend/standalone.go` (not only under `/api/`).
  - Controlled by `BLISS_ANDROID_ASSETLINKS_SHA256` (comma-separated colon-hex SHA-256 fingerprints) and optional `BLISS_ANDROID_PACKAGE` (default `app.bliss.messenger`).
  - **Live `.230` caveat**: `sirajju.tail7dc29c.ts.net` is currently **(tailnet only)** via `tailscale serve`. Google Play Services' remote Digital Asset Links verifier cannot fetch a tailnet-only host from the public internet; validate on-device Credential Manager behavior and document whether a public HTTPS domain (Funnel/tunnel) is required for production APKs.
- **API-level fallback**: Credential Manager requires API 28+ (`minSdk 23` keeps email/password fallback on API 23–27 and unsupported devices).

## 3. E2EE Interoperability Traps (Must Match in Kotlin N3)
Generated vectors live in `shared/protocol/crypto-test-vectors/` and are verified against actual web code by `tests/n0-specs.test.mjs`:
1. **ECDSA signature encoding mismatch**: WebCrypto (`src/lib/e2ee.ts`) emits/verifies **IEEE P1363 raw `r || s` (64 bytes)**. Android/JCA `Signature.getInstance("SHA256withECDSA")` emits/verifies **ASN.1 DER**. Kotlin N3 **must** convert strictly between DER and fixed 64-byte P1363 (zero-padding `r` and `s` to 32 bytes each) on every sign/verify.
2. **Base64 dialect differences**:
   - `e2ee.ts` (`b64`/`unb64`): **base64url without padding** (`-`, `_`, no `=`).
   - `e2ee-files.ts` and `vault.ts`: **standard base64 with padding** (`+`, `/`, `=`).
3. **Exact AAD & HKDF strings**:
   - Message content AES-256-GCM AAD: `bliss-e2ee-v1|<chatId>|<senderDeviceId>`
   - Key-wrap HKDF-SHA256: `salt = epkRaw65 || recipientEncPubRaw65`, `info = "bliss-e2ee-v1 wrap"`
   - Key-wrap AES-256-GCM AAD: `<recipientDeviceId>`
   - Signed input: `bliss-e2ee-v1|<chatId>|<s>|<epk>|<iv>|<ct>|<sorted d.iv.w joined by ,>`
   - Recovery key sealing AAD: `bliss-e2ee-v1 recovery|<userId>` (PBKDF2-SHA256, 300,000 iterations, Crockford base32 normalized 24-char code)
   - Media file AES-256-GCM AAD: `bliss-e2ee-v1 media`
   - Bliss Vault AES-256-GCM AAD: `bliss-vault-v1:<ownerId>:<noteId>` (PBKDF2-SHA256, 300,000 iterations)
4. **Safety numbers**: 1024 iterations of `SHA-512(h || utf8(userId))`, deterministic sorting of device `sig` public keys and `userId` ordering.

## 4. Non-Exportable WebView Key Migration Threat Model
- Existing Capacitor/WebView E2EE device keys are created non-extractable in IndexedDB (`bliss-e2ee` DB, `devices` store).
- **No silent export exists or should be added.** Exporting private keys weakens browser key isolation.
- **Approved migration path on upgrade from Capacitor → Native**:
  1. New native install enrolls a **new** device key pair in Android Keystore (keeping distinct device ID; old WebView device stays visible in Linked Devices until user revokes it).
  2. Historical encrypted messages are decrypted using the user's **existing Recovery Key** (`PUT/GET /e2ee/recovery`, 24-char Crockford code entered once by the user) — never transmitted in plaintext to the server.
  3. Non-secret local UI prefs (`appearance`, `chat-accents`, `quick-reaction`, `emoji-pack`, `server-origin`) may be migrated explicitly if same package/signing key at N5 cutover; secrets/PIN verifiers are re-confirmed cleanly rather than scraped blindly.
- **A2/A3 gates remain OFF**: Hardware attestation verification and native-only view-once enforcement stay disabled until server-side attestation chain verification is implemented and tested.


### Historical-recovery compatibility preflight
The N0 host-only probe and web fixture test now verify existing v1 recovery-to-message and authenticated media decryption with synthetic records, including pre-enrollment and rotated-key exclusions. See [N0 baseline](N0_BASELINE.md#historical-recovery-compatibility-preflight-synthetic-only). This does not authorize the migration or a production cryptographic implementation. Device-based recovery, secure native storage, real historical compatibility and chunked video must be verified independently. Recovery availability depends on the original message including that recovery recipient; rotation does not grant access to earlier envelopes or invalidate already retained keys.
