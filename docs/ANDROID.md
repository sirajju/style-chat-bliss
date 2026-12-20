# Bliss Android — native migration roadmap

**Decision (December 20, 2026):** Supersede the shared React/Capacitor UI strategy. Build the Android client from scratch using Kotlin and Jetpack Compose (proposed native UI toolkit), with the current Bliss mobile UI as the exact visual and behavioral reference. The web/PWA and Go/SQLite backend remain supported. This is a documentation-only decision, not a completed migration.

> **December 20 — benchmark work paused by request.** Keep the measurements and isolated tooling, but do not spend further development cycles on N0 benchmark collection until explicitly resumed. Continue independent A2 security and existing-client feature work. The pause is not an N0 approval or permission to replace the production client, change its cryptography, or relax any media gate.

## N0 — Baseline and inventory
- Pin the reference development commit and capture actual mobile screenshots and interaction recordings for every screen, overlay, loading/error/empty state, light/dark/system theme, accent and per-chat bubble palette. Record fonts, gradients, dimensions, spacing, icons, assets, animations, keyboard behavior and accessibility. Maintain a screen/feature parity matrix; do not redesign or substitute generic Material styling.
- Inventory existing React routes, components, API calls, SSE, encryption formats, local storage, native plugins, permissions and feature gates. Extract a versioned API/protocol contract and cross-client fixtures from actual source. Preserve group-work deferral.
- Create a separate native Gradle module alongside the existing Capacitor app; do not remove the working client. Use a distinct debug application ID for side-by-side comparison. Preserve production application ID and signing continuity only at approved cutover.

## N0 decision gate — shared specifications first

Default candidate (3A): shared versioned JSON design tokens, API/protocol schemas, canonical serialization fixtures, crypto test vectors and licensed assets; generate TypeScript and Kotlin bindings. Retain browser WebCrypto/non-exportable CryptoKeys and platform-native Android crypto/Keystore adapters. Room is optional where justified. Candidate 3B (Rust/WASM/JNI or UniFFI) is an isolated feasibility experiment, not a required production dependency. Compare interoperability, key isolation, startup, binary size, CI/NDK/ABI complexity and maintenance; never export non-exportable keys or weaken isolation to share code. Adopt only with demonstrated benefit and explicit approval.

Before prototype implementation, agree on benchmark methodology and thresholds. Proposed targets: median cold startup at least 25% faster, idle total attributable PSS at least 20% lower, under 5% janky frames during a reproducible 500-message scroll, no keyboard obstruction/focus regression, no unapproved visual differences, 100% crypto vectors passing, no existing-message compatibility or battery regression; measure and justify APK size. Use equivalent release builds, same physical device/refresh rate/data/network, repeated runs and report median/tail metrics. Record current Capacitor baseline and test whether targeted plugins/fixes solve the actual gaps first. Thresholds are proposed, not measured or approved. Decide go/no-go before full rewrite; security gates are mandatory regardless of performance.

Lock authentication before porting screens: inspect actual cookie/CSRF/session and passkey contracts, BLISS_APP_ORIGINS, native session alternatives, rpId, HTTPS origin and Digital Asset Links signing fingerprints/reachability for private tailnet versus public hosts. Verify Credential Manager/provider behavior on supported devices; do not assume a private host works or requires public backend exposure. Preserve browser SameSite=Strict rules, TLS validation, revocation and account isolation. Document API-level/provider fallbacks, FCM internet/Play Services dependencies and Doze/OEM limitations. Establish explicit secure device re-link/recovery for non-exportable WebView keys and historical-message access; never assume automatic migration.

N0 deliverables: pinned reference screenshots and design tokens, protocol fixtures including negative cases, auth/passkey decision, migration threat model, native chat prototype with media/emoji/IME, benchmark report, Capacitor remediation comparison, and explicit architecture approval. Do not start full screen porting or production crypto changes before this gate. Keep A2/A3 security gates and legacy client intact.

## N1 — Native foundation and design system
- Kotlin, Compose, coroutines/Flow, ViewModels, repositories, dependency injection and lifecycle-aware state. Use native navigation, edge-to-edge insets, IME handling, system Back and accessibility. XML only where platform configuration requires it; no WebView/React runtime for application screens.
- Recreate Bliss tokens, typography, gradients, avatar treatments, original launcher branding, bubble shapes, emoji assets and pack selection with their licenses. Keep Unicode graphemes unchanged. Native layouts must match reference screenshots, not default Material widgets.
- Implement explicit server selection, validated TLS, session lifecycle and account isolation. Audit existing cookie/CSRF contracts before selecting native HTTP/session storage; do not weaken browser rules or trust spoofable app headers. Use bounded native networking, SSE reconnect/reconciliation and Room/SQLite only where justified.

## N2 — Screen and messaging parity
- Port login/register, chat list/search, profile, settings, contacts, direct and self-chat, archive/pin/star/reminders, conversation history, composer, replies, reactions, edit/delete/forward, delivery/read states, typing/presence, drafts, scroll anchoring and compact latest-message pill.
- Port emoji picker, sticker packs, formatting, media preview/viewer, audio recording, status and attachment flows. Preserve current eligibility and release gates; do not expand deferred group scope.
- Use lazy lists, stable keys, bounded caches and lifecycle-aware media decoding. Match gestures, keyboard focus, loading and failure behavior. Never fabricate acknowledgements or silently retry ambiguous writes.

## N3 — Security and interoperability
- Reimplement the existing E2EE protocol only from audited source and test vectors: exact algorithms, key formats, serialization, AAD, signatures, envelopes, device changes, recovery and encrypted media formats. Use vetted crypto providers; no plaintext fallback or new incompatible protocol. Verify web-to-native and native-to-web in both directions, including multi-device and legacy content.
- Use Android Keystore for appropriate local key protection; do not assume existing WebView keys can be exported. Design explicit secure device linking/recovery or re-enrollment and migration of drafts/preferences where safe. Never silently lose access to historical messages. Keep hardware attestation and native-only view-once disabled until existing A2/A3 server-side gates pass.
- Preserve app lock, account boundaries, privacy, mute/block, expiry, authorization and existing view-once consumption semantics. No private content in logs or backups.

## N4 — Native system integration
- Port FCM token lifecycle, permission and notification channels, privacy-safe payloads, authenticated conversation deep links and logout/server-switch cleanup. Sender/content previews must respect encryption and user privacy; never send plaintext to FCM merely to display previews.
- Native camera/gallery/document pickers, share intents, scoped storage, cancellable uploads/downloads and actual progress. Use WorkManager for deferrable work and permitted foreground services for user-visible ongoing work, respecting Android restrictions.
- Native WebRTC engine with existing signaling, audio focus/routing, Bluetooth, incoming call notifications and permitted lock-screen call UX. Verify TURN, reconnect, termination and two-device calls; do not claim guaranteed background execution.

## N5 — Acceptance and cutover
- Compare reference and native screenshots on identical devices, density, font scale, themes and states; review diffs and explicitly approve unavoidable platform differences. Test 360/390 dp widths, rotation, gesture/three-button navigation, multiple IMEs, accessibility and supported API levels (retain API 23 unless explicitly changed).
- Require unit, Compose UI, protocol/crypto, Go integration, physical-device and two-account/multi-device tests. Measure cold start, RSS, scrolling/jank, battery, network and APK size against the existing client; no unmeasured improvement claims.
- Keep Capacitor builds available until feature/security parity, signing/upgrade compatibility, safe local-data migration and rollback are verified. Test upgrades from the existing signed APK. No automatic deployment, deletion of legacy source or production cutover. Work on development only; preserve web behavior and backend compatibility.

## Execution order
N0 → N1 → N2 → N3/N4 (security foundations must precede real encrypted messaging) → N5. First implementation task: baseline inventory and native module skeleton; no feature is considered complete without evidence. Maintain this roadmap and PROJECT_STATUS.md as work progresses.

---

# Historical Capacitor implementation (superseded as target architecture)

The following sections preserve existing implementation history, configuration, security requirements and outstanding QA. They remain applicable to the legacy client and inform native parity; they are not instructions to continue expanding the WebView UI.

## Original shared-source plan (historical)

**Roadmap:** P3.7, requested December 19, 2026. Build an Android companion from the same Bliss source, extending rather than duplicating the UI. The web/PWA remains supported; do not change the current view-once behavior until the new trust and delivery model is implemented and verified.

## A1 — Shared app foundation

- Evaluate [Capacitor for Android](https://capacitorjs.com/docs/android) as the native wrapper for the existing React/Vite app. Bundle local production assets, share components, tokens, routing, validation and data models. Use an isolated platform adapter for native capabilities, with browser fallbacks for ordinary features. Keep Go/SQLite as the server.
- Add reproducible Gradle/APK builds, signed releases, emulator/device smoke tests and explicit version/capability reporting. Do not enable remote code loading or expose arbitrary native bridge calls; allow only bundled, trusted app origins. Review WebView navigation, external links, bridge input, deep links and platform storage.
- Support self-hosted and LAN installs: explicit server selection, authenticated pairing and validated TLS (trusted private CA or deliberately verified pin with rotation). Never disable TLS validation or accept arbitrary certificates. Audit current cookie/session, CSRF, origin and API-base assumptions for the Android origin; use platform-specific authentication where necessary.
- Native pickers, camera/mic permission prompts, notifications (minimal privacy-safe metadata, consent), safe areas, Android back/keyboard, foreground/background lifecycle, file sharing, and call cleanup. Test on physical phones, in airplane mode and on unstable LAN networks. No new third-party service required by default.

## A2 — Device identity and secure local storage

- Threat-model sessions, E2EE device identity, key recovery, backups and account switching before enabling native-only media. Evaluate Android Keystore non-exportable device-signing keys and [hardware-backed key attestation](https://developer.android.com/privacy-and-security/security-key-attestation). Verify attestation on the server (chain, trusted roots/revocation, app identity, fresh server challenge); not a client-provided Boolean. Keep existing E2EE interoperability and explicitly review key migration/recovery.
- Bind device capability to authenticated device/session and challenge-based proof of possession. Define capability versions, expiry, revocation and safe fallback when verification is unavailable. Investigate [Play Integrity request binding](https://developer.android.com/google/play/integrity/standard) separately: dependence on Play services, sideloading, availability, privacy and self-hosting requirements must be resolved before selecting it. Never send message bodies or encryption keys to an attestation provider.
- Secure local secrets, optionally use biometric app lock, redact private notifications and logs, prevent accidental backups/caches of sensitive payloads. A native shell alone is not proof of a trustworthy client. Do not trust user-agent strings, custom headers, app version claims or client-only UI switches as an enforcement mechanism.

## A3 — Supported-Android-only view-once media (opt-in, versioned policy)

- Make a native private viewer for a future Android-only policy. Render ephemeral decrypted content in native memory; avoid file/gallery/share/export/clipboard access and WebView exposure; clear on close, background or session loss. Use Android [FLAG_SECURE](https://developer.android.com/security/fraud-prevention/activities) for the private activity/window and test screenshots, screen recording and recents thumbnails. These are best-effort platform safeguards, **not a guarantee against external cameras, modified/rooted devices, compromised OS or older platform limitations**.
- Audit existing membership, consume and encryption paths in `backend/viewonce.go`, `backend/media_e2ee.go`, `backend/e2ee.go` and `src/lib/e2ee-client.ts`, as well as normal media, export, backup/recovery, realtime and forwarding paths. Never give web devices the protected ciphertext **and** decryption envelope/key; design new device-scoped delivery/envelopes for this policy, not just a CSS restriction. Do not downgrade encryption.
- On send, clearly mark the policy and check recipient support; warn when a recipient lacks an eligible Android device. Do not silently lose delivery or change existing messages. On receive, web/unsupported devices show “Open on a supported Android device”; they cannot fetch or consume this policy's media. Before the atomic existing per-recipient consume transition, the server validates authenticated membership and verified, non-revoked device capability, bound to the request. A refused or spoofed request must not consume the item. Handle races between eligible devices, expiry, network interruption, retry/unknown acknowledgement and revocation explicitly; preserve existing exactly-once consumption semantics.
- Keep ordinary chat/media and legacy view-once messages interoperable; do not enable the new policy for legacy items automatically. Rollout behind a versioned, disabled-by-default capability gate after review and migration tests.

## Release gates

- Shared web and Android builds from one commit; both themes, routing/back, zoom/touch, physical Android keyboard, screen rotation and accessibility; permissions/denials, calls and notifications on real devices.
- Isolated Go authorization/atomicity tests: spoofed app/UA/headers, missing/expired/replayed/revoked proof, wrong user/device/conversation, simultaneous opens, denial before consumption, successful supported-device consumption and repeat rejection; no alternative media, export, envelope, history, recovery or cache bypass. Test legacy behavior and ordinary browser media unchanged.
- Two accounts, multiple enrolled devices, web + native, self-hosted and offline/interrupted connections; independent security review and physical screenshot/recording tests. Document limitations clearly. Do not release or deploy automatically.

No Android dependency, native app, capability gate or web restriction has been implemented by adding this plan. (The Capacitor shell and its server connectivity have since been added; see below.)

## Connecting the Android app to a server (December 20, 2026)

The APK bundles the web app and runs it at the WebView origin `https://localhost`. Its Bliss server is a different site, so every API call is a cross-site, credentialed request.

**Why login failed (confirmed).** The backend had no CORS support: the preflight `OPTIONS /api/auth/login` from `https://localhost` returned 403 with no `Access-Control-Allow-Origin`, and the POST itself returned `403 CROSS_SITE_REQUEST`. Axios only saw a network error, which the login page showed as "Something went wrong". Behind that, the session cookie was `SameSite=Strict`, which a WebView never stores or sends cross-site, and Android WebView blocks third-party cookies by default. Several modules also ignored the server picked on the device, and E2EE media used `credentials: "same-origin"`. `capacitor.config.json` forced `webContentsDebuggingEnabled: false`, which hid all of this, even in debug builds.

**Design.** We keep HTTP-only cookie sessions. Tokens never go in `localStorage`, there is no native HTTP rewrite, and no remote code is loaded.

- `BLISS_APP_ORIGINS` (backend) is a comma-separated list of exact native app origins. It is empty by default (opt-in), and an invalid entry stops startup. Only a listed origin gets:
  - credentialed CORS for that exact origin (never `*`, never a reflected origin), with answered preflights;
  - an exemption from the `Sec-Fetch-Site: cross-site` refusal;
  - a session cookie with `Secure; HttpOnly; SameSite=None`, issued only over TLS.

  Every other origin keeps the original rules: cross-site writes are refused, unlisted `Origin`s are refused, and browser sessions stay `SameSite=Strict`. The `Origin` header is set by the browser engine, so a web page cannot claim an app origin. A cookie replayed by another site is still refused for writes.
- `MainActivity` accepts third-party cookies for the app's own WebView only, and calls `CookieManager.flush()` on pause so the session survives restarts.
- `src/lib/api-base.ts` is the single API base for Axios, `fetch`, `EventSource` and media/avatar URLs. On Android it uses the server saved on the device (Login/Register → *Server*, or Settings → About), else the build-time `VITE_API_BASE_URL`.
- Login and Register now show specific failures: unreachable server or certificate, timeout, origin not allowed, server error.
- In dev and in debuggable APKs, `useAxios` writes `[bliss-api] METHOD /path -> status CODE` lines. These contain no bodies, query strings, cookies or secrets.
- WebView remote debugging follows Capacitor's default: enabled for debug APKs only.

**Server configuration** (systemd user unit, alongside `BLISS_EXTRA_ORIGINS`):

```ini
Environment="BLISS_APP_ORIGINS=https://localhost"
```

Then run `systemctl --user daemon-reload && systemctl --user restart bliss`.

**Network.** The phone must reach the server name with a certificate it trusts. `tailscale serve` listens only on the tailnet address (100.x). If the phone's Tailscale VPN is off, the name can resolve to the LAN IP, where nothing listens on 443, and you get `ERR_CONNECTION_REFUSED`. Turn the phone's Tailscale on, or use an address the phone can reach with a trusted certificate.

**Build and install (Windows PowerShell):**

```powershell
# .env.android.local (git-ignored):  VITE_API_BASE_URL=https://<your-server>/api
npm ci
npm install --no-save @capacitor/core@7 @capacitor/cli@7 @capacitor/android@7
npm run build:android            # vite build --mode android --outDir backend/web
npx cap sync android
cd android; .\gradlew.bat assembleDebug; cd ..
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

**Debugging:** open `chrome://inspect/#devices` with the phone on USB (debug APK only), or run `adb logcat -s Capacitor/Console`.

**Tests:** `backend/app_origins_test.go` (preflight, CSRF matrix, cookie attributes, logout invalidation) and `tests/android-connectivity.test.mjs` (API-base resolution, error messages, log redaction, no hardcoded bases or same-origin credentials, Capacitor/Activity settings).

## Mobile-first launch and viewport pass (December 20, 2026)

- Native Android (any width), narrow web (<768 CSS px) and standalone PWA entry at / now route to the existing public session guard at /login; signed-in users reach /chat, new users can select a server/sign in, and desktop browser landing stays available. Session and E2EE behavior are unchanged.
- Mobile authentication uses an unboxed, scrollable viewport-height form; OTP cells share available width, the narrowest registration layout stacks names, and a failed native session check can return to server selection through Login.
- Explicit Capacitor 7.1+ automatic edge-to-edge margin handling and native adjustResize protect the WebView from Android 15 system bar/IME overlap. Use the normal WebView input connection rather than captureInput. The existing chat visual-viewport correction remains. Actual phone inset and keyboard behavior still needs verification.
- Physical QA: fresh install without server; reopen signed in; unavailable server recovery; 320/360/390px layout; keyboard typing/sending and OTP; rotation; gesture and three-button navigation; dark/light; mobile browser and desktop landing; native call, picker, notification, and screenshot/privacy tests. Do not infer secure view-once from the app shell. APK CI is manual and a native rebuild is required.

## A1 native Back navigation (December 20, 2026)

- Baseline e07075de7cb4f9a359529dcda7746fa2d5d42601 (Ubuntu CI green). Android's lifecycle-aware Back callback dispatches a cancelable event only into bundled https://localhost assets. An unhandled press backgrounds the task; it does not replay WebView login history or end a call. No added Capacitor package or new native bridge method.
- Overlay Escape runs first and consumes one press even if a busy dialog refuses dismissal. Lock screen cannot be bypassed. Then selection, sidebar search/archive, profile edit, conversation and panel state are handled in priority order. In-progress upload/recording/download, view-once fetch and mutations keep the current screen. Unsaved profile edits require explicit save/cancel; active calls require their existing call controls. Auth OTP/recovery screens unwind to their prior step. Desktop Escape behavior stays intact.
- Tests: prioritized handler registration/cleanup, one-layer overlay dispatch, lock guard, explicit route fallback and native bridge wiring. These are desktop Node/source tests, not physical Android evidence. Manual Android APK QA: Back with IME open (IME owns first Back), gesture and three-button navigation, open menu/emoji/media/confirmation, selection, pending send/media, profile dirty state, archive/search, OTP, locked app, active/ended calls, root background/resume and rotation. No server/auth/encryption/destructive semantic changes. No deployment.


## A1 optional native background notifications (December 20, 2026)

Settings → Notifications → Android background alerts is opt-in per installation/session. Android receives generic new-message or incoming-call notifications even when the WebView is not active, subject to Google Play Services and OS delivery restrictions. Incoming alerts only open the normal Bliss app; they do not auto-answer, wake a full-screen call activity, or bypass the session/app lock. The app checks current calls on resume. Existing Web Push and foreground alert paths remain separate. Muted/archived/blocked chat eligibility is checked by Bliss before sending. Expired alerts are dropped. No message text, sender, chat ID, session credential or encryption material is transmitted to Firebase. Google does receive a device registration token, opaque registration binding, event category, expiry and event timing. Firebase is optional and requires internet access; LAN-only messaging does not depend on it.

### Configure (optional, operator-managed)

1. In a Firebase project, register Android package `app.bliss.messenger`, enable Cloud Messaging, and download its app configuration to `android/app/google-services.json` (gitignored). Rebuild/sync the Android APK as above. Do not ship a service-account key in the APK or commit credentials.
2. Provision a dedicated service account with permission to send FCM HTTP v1 messages in the same project. Store its JSON key outside the repo and web root, readable only by the Bliss server account (mode 0600). Set `BLISS_FCM_SERVICE_ACCOUNT_FILE=/absolute/private/path/bliss-fcm-service-account.json` in the server service environment. The Go executable uses HTTPS to Google OAuth and FCM endpoints; no Node installation is needed. An absent setting disables the native transport. An invalid explicitly supplied key fails startup; correct or remove it before restarting.
3. After the new server and APK are installed, sign in, opt in to Android alerts and grant OS permission. Test local notification checks display only, not FCM, networking or background delivery. The default APK or server without matching Firebase config cannot enable alerts.

### Acceptance still required

No local tests, builds or deployment in this increment (requested). Before enabling on a real server: verify Android build and Go/frontend CI, permission denial/revocation, opt-in and disabled configurations, foreground suppression, background and process-death delivery, incoming-call expiry and resume, muted/archived/blocked chats, logout/revocation/account and server switches, token rotation, offline retry and browser Web Push regression. Force-stopped apps, OS power restrictions, devices without compatible Play Services, offline devices and network delays can prevent delivery; this does not guarantee an incoming call. Physical-device validation and a real Firebase project are outstanding.


## A1 native camera and gallery (December 20, 2026)

- Chat attachment menu and status editor use the Android system photo picker on API 33+, with the system document picker fallback. The existing browser file input remains for web and old APKs. A dedicated Camera action captures a full-sized photo with a temporary URI grant; it requests camera permission only on use. Video selection is supported, video recording is not added by this increment.
- Selected files are copied in a background thread to private transient cache; no broad gallery/storage permission, base64 bridge payload or persistable document grant. Import limits: 25 MiB/file, 30 items and 100 MiB total per native selection. Status and view-once selection are single-media. The WebView reads the cache through its local asset origin, then releases the batch and uses the normal preview, caption, validation and attachment/status send path. Cache copies are deleted after import or on a later picker invocation / plugin initialization after interruption; process death can leave private plaintext cache until cleanup. This is not secure erasure or a change to the view-once trust model.
- Cancelled selections and imports never send anything. Switching chats/unmounting or app lock during import discards the result. Existing server authorization, encryption and explicit confirmation remain authoritative.
- Native build and physical QA pending: recent and older Android, picker provider fallback, multiple media, unsupported/oversized files and batch cap, permission grant/denial, cancellation, background/rotation/process death, app lock, preview/caption and explicit send, status audience, view-once, low storage, cache cleanup, and web regression. No local tests/build or deployment requested.


## A1 Android share-to-Bliss (December 20, 2026)

- Bliss is an Android Sharesheet destination for single/multiple files, plain text and links. Cold launch and new intents enter a single five-minute, in-memory inbox. A newer unreviewed share replaces the previous one; an open review is independent. No direct URI access, remote URL fetching, app routing or sending is triggered by the incoming intent.
- In the authenticated chat panel, Review imports only explicitly granted external content URIs into the existing bounded private cache. An opaque single-use inbox ID, plain text limit (16,000 UTF-8 bytes), file MIME/size/count bounds (25 MiB/file, 30 items, 100 MiB/batch), and authority/permission checks apply. Own-provider URIs and file:// URIs from other apps are rejected; HTML is not rendered. No broad storage permission or persistent URI grant. Nonconforming providers may need to share again through Files.
- Choose one existing nonblocked conversation; shared text appends to its normal draft (including any existing reply) without sending, and files open the normal attachment preview even for documents/audio. Mixed text and attachments remain separate drafts, not an automatic media caption. User can edit, remove, cancel or explicitly send with the existing encryption, receipt and upload path. No new group-specific features.
- The review is hidden while the app is locked; locking during a claimed import discards the claimed content. Account logout, unauthorized session and server switch clear the pending native inbox. Logged-out users must sign in and share again. Plaintext file cache is transient, not secure erasure; interrupted imports may leave private cache until the next plugin initialization or picker session. The ordinary text draft uses the existing account-scoped session storage.
- Physical acceptance pending: cold/warm share, Android text/link and single/multiple files, invalid grants/oversized files, cancellation, a new share while reviewing, app lock, logout/server switching, mixed text/file, existing draft/reply, blocked and removed recipients, preview and upload failures, process death, and web regression. Requires rebuilt APK. No local tests/build or deployment requested.


## A1 native document picker and user-selected saves (December 20, 2026)

- Attachment → Document / Audio uses Android's system Files picker (Storage Access Framework) on the updated APK, with multi-selection and the same bounded temporary import used for photo/share flows (25 MiB/file, 30 items, 100 MiB total). Audio selection filters audio; all imported native documents/audio open the ordinary attachment preview and require explicit Send. No broad storage permission or persistent URI grant. Desktop and older APKs retain the existing HTML file-input behavior.
- Ordinary message/media downloads use Android's system Create Document dialog so the user chooses Downloads, removable storage or another installed/document provider. Existing authorization, encrypted-file decryption and explicit download action precede saving; view-once media and deleted/unreadable messages cannot be exported through this chat download path. No changes to the secure viewer or Android-only trust model.
- Android Capacitor bridge logging is disabled even in debug APKs to avoid logging file chunks or token/attachment metadata. Debug WebView inspection remains available as configured; do not inspect real sensitive content. This changes the earlier Logcat debugging guidance: Capacitor/Console messages may no longer be forwarded to Logcat.
- The native saver receives only the already prepared Blob's bytes in sequential 256 KiB chunks (not URLs, cookies, keys or a whole base64 file), validates offsets and declared size, and reports save completion only after flush/close. Native save cap is 600 MiB; chat export keeps its existing 500 MiB media budget. Native download progress distinguishes download, decrypt, destination selection and bytes written.
- Chat/backup ZIP, read-only imported archive attachments, sticker pack ZIP and encrypted vault backup exports reuse the same adapter. Browser/older APK anchor downloads remain supported. The destination is user-selected and may be a third-party/cloud document provider; saved normal plaintext files or chat exports are outside Bliss's private storage. Vault backups remain encrypted.
- Cancellation/failure attempts to delete only the newly created incomplete document (never an existing file chosen by an arbitrary path). If provider refuses deletion the UI reports that an incomplete file may remain. Account/session/server changes invalidate in-flight saves. Force-kill/provider interruption can leave an incomplete destination; no secure erasure or delivery guarantee. No automatic gallery save, storage permission, or automatic opening of downloaded content.
- Acceptance pending: API 23+ Files provider, local/SD/cloud destinations, multiple document/audio import, permissions/errors/oversize/cancellation, preview confirmation, encrypted media download, text, all exports, duplicate filenames, provider refusal/low storage, partial file cleanup, progress and web regressions. Verify view-once never reaches save; rebuild APK and physically test. No local tests/build/deployment requested.


## A2 optional native biometric app-lock (December 20, 2026)

- Settings → Privacy → App lock: first enable a Bliss PIN, then opt in to Biometric unlock with the current PIN and successful Android system biometric authentication. Removal also requires the current PIN. The app-lock screen offers the native prompt alongside the original PIN. Strong Android Class 3 biometrics only (compatible fingerprint or face sensor); weak face unlock and OS device-credential fallback are deliberately not accepted by this prompt. Android handles sensor retry/lockout; the Bliss PIN remains available, and biometric unlock does not bypass an active Bliss PIN lockout.
- AndroidX Biometric 1.1.0 uses a CryptoObject and per-use authentication-required Android Keystore EC signing key. Successful native authentication must complete and locally verify a random challenge signature. Enrollment is scoped to a digest of server, account and PIN generation; no plaintext PIN, PIN verifier, biometric template or signature is sent to the server. The local opt-in marker is stored separately from the existing web/PIN settings. Key invalidation after system biometric enrollment changes requires PIN and re-enrollment. Temporary OS unavailability/cancel leaves PIN fallback intact.
- This is a local convenience/privacy gate for the existing authenticated chat workspace, not server login, E2EE key protection or proof of hardware-backed attestation. It does not change the existing independent incoming-call route, notifications, browser/PWA PIN behavior, native view-once capability or server authorization. A rooted/compromised client or modified web storage can bypass a client-side screen; no server trust assertion is made.
- The lock screen uses a body portal and inert underlying workspace/portals for keyboard/focus privacy, opaque backdrop and timeout checks on visibility/resume. Stale prompt results are ignored after account, PIN config or component changes. Forgot-PIN sign-out now clears the local PIN only after server logout or an unauthorized session response; a network failure retains the lock. Turning off App lock removes the native key best-effort; future PIN generations have a different enrollment scope.
- Required physical acceptance: API 23+ supported strong biometric, no hardware/no enrollment, cancellation/nonmatch/OS lockout, app PIN lockout, new fingerprint enrollment/removed biometrics (key invalidation and re-enrollment), PIN fallback, disable/forgot PIN and offline logout, account/server boundaries, rotation/background/resume and prompt cancellation, underlying dialog/keyboard isolation, browser PIN regression, independent call route behavior. Rebuild APK and verify dependency/native compile; no local tests/build/deployment per request.


## A2 Android device key enrollment (December 20, 2026)

- Settings → About → Platform & connection → Android device enrollment: native app users may explicitly enroll; Android and web users can refresh and revoke their account's enrollments. The native app creates a new Android Keystore P-256 signing key using a fresh challenge, with a separate alias for each enrollment. The private key is never exported by this bridge. It sends a public key and ECDSA signature only; an attestation certificate chain is not transmitted or verified in this increment. No hardware trust is claimed.
- `POST /android/challenge` issues a 32-byte challenge valid for five minutes, tied to the requesting account and session hash; at most 12 outstanding/recent challenges per account within that window. `POST /android/enroll` checks the same live session and a signature over UTF-8 `bliss.android.enroll.v1:<challengeId>:<challenge>`. The transaction consumes the challenge and records the public key together, with at most 10 active enrollments per account and 30-day expiration. Replay, expired sessions and cross-account use are rejected. The existing account-scoped list/revoke endpoints remain; revocation is server-side first, with best-effort removal of a matching local key from the invoking Android app. A failed/ambiguous response can leave an untrusted enrollment or unused Keystore alias; refresh/revoke before retrying. Enrollment is not a session authorization mechanism or an E2EE device link.
- The API's `attested` and `viewOnceGate` remain false, including when the old environment flag is set. Proof-of-possession can also be produced by software keys; a native client cannot self-assert trust. Ordinary web view-once is unchanged. Do not enable Android-only media until the server independently verifies the certificate chain, trusted Google roots and revocation, challenge, secure hardware level, app signing identity, verified boot/device lock policy, and establishes fresh proof and session/E2EE-device binding. See [Android key attestation guidance](https://developer.android.com/privacy-and-security/security-key-attestation). Certificate handling needs production signing configuration, renewal/revocation policies and a supported-device QA matrix; no trust bypass for debug builds.
- Required acceptance: valid enrollment, malformed public key/signature, tampered challenge, replay, expired and different-session/account challenges, device quota and revocation, logout/account/server switches and failed responses; Android API 24+ and unavailable Keystore/attestation, browser list/revoke, old APK fallback, disabled protected-media gate regardless of configuration. No local tests or APK build run in this increment.


## Android keyboard and theme chrome regression pass (December 20, 2026)
- On Android API 30+, MainActivity handles window insets, including display cutouts, status/navigation bars and the software IME. It consumes those insets after padding its content container so the WebView has real available height. Capacitor's automatic edge-to-edge margins are disabled. API 23–29 retains the OS decor-fit and adjustResize path. The browser visual-viewport fallback is still used independently.
- A local cosmetic Capacitor bridge applies the resolved neutral app background (white in light mode, #0c1318 in dark mode), independent of the selected accent, updating system bar backgrounds and readable icons after theme changes or activity resume. On Android API 23–25, the navigation bar stays dark in light mode because dark navigation icons are unavailable. An updated APK is required; older APKs safely ignore the new bridge.
- Physical QA: ensure the composer, send/emoji actions, reply banner and picker remain within the visible window with multiple IMEs, emoji-panel focus changes, Back, rotation, gesture and three-button navigation. Verify light/dark/system and all accents both when the keyboard is open and closed. No TLS, cryptographic or server-data changes.


## Native launcher branding (December 20, 2026)
- Launcher, round launcher and system launch icon use the original `public/favicon.svg` chat-bubble/spark paths and emerald-to-teal palette. API 23 has a solid teal vector fallback; API 24–25 adds the original gradient. API 26+ uses adaptive layers, with a monochrome layer on API 33+ for optional themed launchers. The adaptive mask controls the outer icon shape. No package ID, signing identity, notification icon or app data changes.
- Rebuild and install the APK to replace the launcher icon; launcher cache may delay the refresh. Validate round/squircle masks, themed icons and the system splash on a physical device.


## A2 attestation certificate preflight

- `backend/android_attestation_preflight.go` adds the first independent, host-side preflight: bounded DER chain, explicit independently supplied CA roots (never OS trust or client anchors), standard Go X.509 validation, exact presented path, fresh revocation snapshot and every certificate serial checked (including omitted root), expected enrolled P-256 public key, challenge, root-side extension selection and hardware security levels. The result carries uninterpreted authorization lists for a subsequent verifier; it cannot grant trust. Synthetic tests cover valid and invalid certificates, roots, expiry, key/challenge binding, duplicate extensions, revocation, stale data and software attestation.
- No production endpoint invokes the preflight. It neither fetches nor embeds production roots/status, persists certificate chains nor changes existing enrollment, session authorization, E2EE or native-only view-once. `attested` and `viewOnceGate` remain false. The caller must eventually obtain trusted root and revocation data independently over authenticated transport with bounded refresh and fail-closed expiry; a valid snapshot serial is base-16, not decimal.
- This intentionally conservative preliminary implementation rejects ambiguous, expired and unsupported chains; the official [Android attestation guide](https://developer.android.com/privacy-and-security/security-key-attestation) now recommends Google's Kotlin verification library and explains modern ML-DSA roots, RKP and legacy-expiry handling. Go 1.23's X.509 support is not a complete Android attestation solution. Before production, select and review a supported complete off-device verifier, handle official root rotation and revocation freshness, parse hardware authorization/app signing identity, minimum security policy and verified boot, and bind proof to a fresh session/E2EE device. No claim that synthetic tests verify actual hardware. No new services or dependencies are installed on the server in this slice.


## A2 independently refreshed trust material

- `backend/android_attestation_trust.go` adds a host-side, dormant trust-material cache for the official `https://android.googleapis.com/attestation/root` and `/attestation/status` feeds. Exact certificate SHA-256 pins must be supplied from an independently verified operator configuration. The downloaded root list cannot add a trust anchor on its own. Overlapping reviewed pins permit rotation, and removed roots disappear on refresh; no OS root store is used for device-chain verification. Unknown unpinned roots are skipped, while unsupported pinned roots fail closed. This permits classical P-256 enrollment without silently trusting new ML-DSA anchors.
- The transport uses normal HTTPS certificate verification, fixed destinations, no redirects/cookies/credentials/proxy configuration, capped response sizes and a bounded timeout. Both feeds must contain valid cache lifetime and Date headers, with upstream Age and maximum 24-hour freshness taken into account. Missing/expired metadata, bad JSON, revoked or suspended certificates and network failures fail closed; no stale snapshot fallback. Updates are serialized, cached only in memory, with a 30-second failed-refresh backoff. Revocation parsing rejects duplicate JSON object keys and unrecognized entry fields; a duplicate cannot overwrite a blocked serial.
- This is intentionally not an automatically enabled production verifier. The current official feeds have not been queried by these tests, so actual HTTP headers, payload compatibility, trust pin configuration and endpoint reachability from the self-hosted server remain to be verified. Google documents [attestation roots, root rotation and certificate status](https://developer.android.com/privacy-and-security/security-key-attestation); its complete Kotlin verifier remains the reference for edge cases including legacy expiry and modern PQC support. No new dependency or daemon installed. A successful preflight still cannot authorize media or claim hardware trust. Next: reviewed app identity/verified boot/key authorization policy and complete independent verifier integration, followed by fresh device/session binding.


## A2 app signing identity and verified boot policy preflight

- `backend/android_attestation_policy.go` consumes the result of the certificate preflight and validates a deliberately restricted profile of Android's [KeyDescription and authorization-list schema](https://source.android.com/docs/security/features/keystore/attestation). The expected package is the actual release application ID `app.bliss.messenger` (benchmark/prototype IDs are not accepted). A single app package and signer digest are required; separately approved signer digests can support single-signer rotation. Shared UID or multi-signer sets are conservatively rejected. The operator must supply release-certificate SHA-256 digests and minimum version code from independently verified release provenance, never from a client request. No default or debug key is accepted automatically.
- Require hardware-enforced generated EC P-256 sign-only SHA-256 key, exact algorithm/curve/size/purpose/digest/origin, nonzero 32-byte boot key/hash, explicit locked bootloader and Verified boot state, supported attestation/Keymaster version pairs, and positive independently configured minimum OS/version, OS month patch, vendor day patch and boot day patch. Invalid calendar dates, future dates, missing/misplaced values, duplicate tags, trailing DER, device-unique identifiers and unsupported authorizations fail closed. Optional StrongBox-only mode requires both levels StrongBox; it is not an existing client requirement. Software-reported app identity is considered only alongside the hardware verified-boot claims. No hardware/policy results are used as session or media authorization.
- The implementation intentionally rejects older and nonmatching real-device profiles, including unsupported hash sizes and extra OEM tags. Synthetic tests cover malformed/authentication-policy rejection and a generated signed certificate chain; this is not a complete substitute for Google's reviewed Android attestation verifier, production signing provenance, live revocation/root feeds or independent real-device evidence. Do not choose operator policy defaults, persist raw attestation data, enable trust, or allow native-only media until complete verification, replay-resistant session and E2EE device binding, explicit consent and revocation lifecycle acceptance pass. No benchmark work or production server changes.
