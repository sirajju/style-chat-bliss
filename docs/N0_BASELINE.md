# N0 — Baseline Inventory, Parity Matrix & Benchmark Report

> Reference commit: `226dfc4` (`development`). Device: Vivo/iQOO `I2219` (physical device, 1080×2408, Android WebView `159.0.8154.107`).
> Default architecture: **Option 3A** (shared versioned specs + platform-native crypto). Option 3B (Rust/WASM/JNI) remains experimental only.

## 1. Deliverables Produced in N0
| Deliverable | Path | Status |
|---|---|---|
| Shared design tokens | `shared/design/{colors,bubbles,typography,spacing,animations}.json` | Complete |
| Token codegen (TS + Kotlin) | `scripts/generate-design-tokens.mjs` → `shared/generated/{bliss-tokens.ts,BlissTokens.kt}` | Complete, CI-checked |
| API / SSE / plugin / storage contract | `shared/protocol/api-contract.json` | Complete |
| Deterministic crypto test vectors (+ negative cases) | `shared/protocol/crypto-test-vectors/*.json` + `scripts/generate-crypto-vectors.mjs` | Complete, verified by `tests/n0-specs.test.mjs` |
| Auth / passkey / migration threat model | `docs/N0_AUTH_AND_MIGRATION.md` | Complete |
| Isolated Compose prototype | `native-prototype/` (`app.bliss.messenger.prototype`, consumes generated `BlissTokens.kt`, pure-Kotlin `BlissEmojiTokenizer` + JUnit tests, real Bliss Twemoji/Noto/Unicode-17 sprite atlases + licenses, byte-bounded `LruCache` + ref-counted `SingleFlight` decoding, 6 real 640×480 PNGs, shared 500-msg JSON dataset, `reportFullyDrawn()` / `BLISS_TTFD_MS`) | Locally tested (`testDebugUnitTest` + `assembleRelease`); CI workflow updated |
| Capacitor benchmark harness | `src/pages/N0Benchmark.tsx` gated via `virtual:n0-benchmark` in `vite.config.ts` (`VITE_N0_BENCHMARK=1` only; zero prod bundle leak) + `src/lib/e2ee-files.ts` build-gated `benchmarkSrc` | Locally built & isolation-verified; Capacitor APK run pending USB device |
| Shared benchmark dataset & test PNGs | `scripts/generate-benchmark-dataset.mjs` → `shared/protocol/benchmark-dataset-v1.json`, `shared/assets/benchmark-media/photo-0..5.png` | Complete, verified by `tests/n0-specs.test.mjs` |
| Automated N0 verification tests | `tests/n0-specs.test.mjs` + `tests/android-connectivity.test.mjs` + `BlissEmojiTokenizerTest.kt` | 14/14 Node + 3/3 JUnit passing locally |

## 2. Screen & Feature Parity Matrix
| Area | Web / Capacitor Reference | N0 Prototype | Native Target Phase |
|---|---|---|---|
| Entry & Auth (Login / Register / OTP / Recovery / Passkeys) | `src/pages/{Login,Register,ForgotPassword}.tsx`, `BlissPasskeyPlugin.java` | — | N2 |
| Chat list & search | `src/components/AppSidebar.tsx`, `src/components/search/LocalSearchPanel.tsx` | — | N2 |
| Conversation history, bubbles, grouped spacing, date pills | `src/components/{MessagesArea,MessageBubble}.tsx` | Implemented (500 msgs, 6 accents, light/dark) | N2 |
| Compact right-aligned `Latest messages` pill | `src/components/MessagesArea.tsx` | Implemented (`44 dp`, `wrap_content`, right-aligned) | N2 |
| Composer, keyboard/IME insets, live append | `src/components/EnhancedMessageInput.tsx`, `MainActivity.java` | Implemented (`imePadding` + `enableEdgeToEdge`) | N2 |
| Media attachment decoding | `src/components/MessageBubble.tsx` (`MediaTile` / `LoadingMediaImage`) | Real async `BitmapFactory` + `inSampleSize` + byte-bounded `LruCache` (`16 MiB` media via `allocationByteCount`) + ref-counted `SingleFlight` on 6 PNGs (71 rows) | N2 / N4 |
| Emoji picker, sticker packs, message formatting/fx | `src/components/{EmojiPicker,stickers/StickerPanel}.tsx`, `PackedEmoji.tsx` | Pure-Kotlin `BlissEmojiTokenizer` (keycaps, flags, skin tones, ZWJ, `\uFE0E`/`\uFE0F` boundaries, pack-independent `isShortEmojiOnly`), real `atlas.json` + `modern-atlas.json` WebP decoding (`16 MiB` sheet / `8 MiB` glyph byte budgets) | N2 |
| Profile, Settings, Privacy, Vault, Device Transfer, Server status | `src/components/{SettingsPanel,ProfilePanel,AccountSecurity,vault/,transfer/,server/}.tsx` | — | N2 / N3 |
| E2EE text, media, recovery key, safety numbers | `src/lib/{e2ee,e2ee-client,e2ee-files,vault}.ts` | Vectors verified in Node; Kotlin impl pending | N3 |
| Biometric app lock & PIN fallback | `BlissBiometricPlugin.java`, `src/components/security/AppLock*.tsx` | — | N3 |
| FCM push, camera/gallery/doc pickers, ShareSheet, saves | `Bliss{Notifications,MediaPicker,FileSave}Plugin.java` | — | N4 |
| WebRTC audio/video calling & history | `src/pages/VideoCall.tsx`, `src/lib/call-session.ts` | — | N4 |
| Group features (mentions, polls, invite links, admin-only, sender keys) | Deferred by user request | Out of scope | Deferred |

## 3. Benchmark Methodology & Measurements (Measured vs. Targets)
> **Rule:** Never fabricate metrics. Debug vs. Release builds must not be mixed for Go/No-Go decisions; where only a debug Capacitor APK was installed locally, that is labeled explicitly below.
> **TTID vs. TTFD criteria (equivalent on both clients):**
> - **Authoritative cross-client cold-start clock:** Android OS `am start -W` `TotalTime` (**TTID**, first window frame) and `ActivityTaskManager: Fully drawn` via `reportFullyDrawn()` (**TTFD**). Both clients report from the exact same OS launch intent start.
> - **Workload-phase diagnostic (`BLISS_TTFD_DATA_MS`):** Elapsed ms from starting dataset load to presenting a post-decode frame on both clients. Client-local diagnostics (`BLISS_TTFD_MS` from `onCreate` / document navigation start, `BLISS_TTFD_MOUNT_MS` from React mount) are logged alongside, never substituted for OS `TotalTime`/`Fully drawn`.
> - **Strict readiness gating:** Both clients verify all expected visible media (and visible Bliss emoji sprite sheets when pack ≠ `system`) are present and decode cleanly before emitting `BLISS_TTFD_MS`. Missing assets or decode failures log `BLISS_TTFD_FAILED` and do **not** report readiness. Loading placeholders are never counted.
> - **Explicit decode concurrency limits (Compose):** `MEDIA_DECODE_CONCURRENCY = 2`, `SHEET_DECODE_CONCURRENCY = 2`, `GLYPH_DECODE_CONCURRENCY = 4` (separate non-nested `Semaphore` permits inside `SingleFlight`).
> - **Capacitor harness isolation (CI-enforced):** Built exclusively with `VITE_N0_BENCHMARK=1` via the `virtual:n0-benchmark` gate in `vite.config.ts`. `scripts/verify-n0-bundle-isolation.mjs backend/web` runs automatically in `.github/workflows/ubuntu.yml` on every push.

| Metric | N0 Target (Release vs Release) | Capacitor Baseline | Native Compose Prototype | Status |
|---|---|---|---|---|
| APK size (bytes) | Measure & justify | `9,903,135` B (`9.44 MiB`, release unsigned, `minifyEnabled false`, full app + emoji + FCM/biometric/credentials); debug: `13,838,795` B (`13.20 MiB`); benchmark harness adds `6,635` B JS + `71,312` B dataset + `4,009,006` B PNGs in `VITE_N0_BENCHMARK=1` builds only | `9,810,847` B (`9.36 MiB`, R8 release, includes emoji + licenses + **4,009,006 B** of 6 bundled test PNGs; UI-only pre-assets was `1,003,768` B) | Measured — **caveat:** prototype bundles 4.0 MB test media a real app fetches over network, and lacks networking/crypto/WebRTC/FCM/credentials |
| Cold startup median (TTID + TTFD, ms, 3+ runs) | ≥25% faster | Harness implemented (`VITE_N0_BENCHMARK=1`); pending connected USB device | `reportFullyDrawn()` + `BLISS_TTFD_MS` implemented; pending connected USB device | Blocked (no USB device attached) |
| Idle & peak total PSS (KB) | ≥20% lower | Pending connected USB device | Byte-bounded caches (`16 MiB` sheet, `8 MiB` glyph, `16 MiB` media); pending connected USB device | Blocked (no USB device attached) |
| 500-msg scroll jank (`gfxinfo` %) | `<5%` janky frames | Equivalent `MessagesArea` harness implemented (`VITE_N0_BENCHMARK=1`); pending device run | Real media + Bliss emoji workload ready in prototype; pending device run | Partially ready (blocked on USB device) |
| Keyboard / IME focus & obstruction | No regression | Verified visually | Verify on device | Pending |
| Gesture & navigation parity | No regression | Capacitor Back/inset plugins active | Verify on device | Pending |
| Visual parity (360/390 dp, light/dark, 6 accents) | Zero unapproved diffs | Reference screenshots pending | Side-by-side pending | Pending |
| Crypto test vectors | 100% pass (both clients) | 6/6 passed (`tests/n0-specs.test.mjs`) | Kotlin independent vector test required (N3) | Web baseline passed |
| Historical recovery compatibility | Verified on real chats | Web recovery path live | Prove against real historical messages before cutover | Pending |
| Battery consumption (equivalent workload) | No regression | Pending | Pending | Pending |
| Native CI build reproduction | Reproducible in CI | Manual `android.yml` | `.github/workflows/native-prototype.yml` | Added |

## 4. Capacitor Remediation Notes (Check Before Rewriting)
Before declaring a rewrite necessary, track whether the actual pain points are solvable directly in Capacitor:
- Passkeys (`rpId`, `assetlinks.json`, WebAuthn Level 3 payload) — **already fixed in Capacitor + Go backend (`ff9857d`, `7466f2c`)**.
- Rich clickable in-app notification previews — **already fixed in Capacitor + Go backend (`02b9a41`)**.
- Biometrics, camera/photo/doc pickers, file save, ShareSheet, system bars, Back nav — **already implemented as native plugins in `android/`**.
- Remaining genuine native advantages to measure: cold start, idle/peak PSS, long-chat scroll latency (with real decoded media and Bliss emoji packs, not placeholders/system emoji), and future native WebRTC / A3 `FLAG_SECURE` viewer ergonomics.

## Readiness audit follow-up (post-de95e2d)
- Capacitor v1 uses the complete independent dataset ID sequence (all 500 non-virtualized rows), then checks exact per-intersecting-row media URL and packed glyph sequence against the original text and selected atlas. Revalidates the viewport after decode. One deadline bounds row discovery, decoding and frame scheduling; failed or timed-out attempts emit failure, not readiness.
- New Node tests cover sequence omissions/duplicates/order and stalled/rejected/cancelled readiness promises. Ubuntu CI now builds and checks benchmark inclusion as well as separately checking production exclusion.
- Added an opt-in/scoped-push `N0 Capacitor benchmark release` workflow: builds with `VITE_N0_BENCHMARK=1`, syncs Capacitor, assembles an unsigned release APK with `-PblissN0Benchmark=true` and checks the packaged assets. Isolated application ID `app.bliss.messenger.benchmark`; sign locally for device installation. No production Firebase setup or accounts needed.
- Added benchmark-only native `reportFullyDrawn()` bridge. It waits for Android WebView visual state and two animation callbacks after successful JS readiness, then emits `BLISS_N0_OS_READY`; verify Android `Fully drawn` log for the isolated package on a real device. Normal builds never register this bridge. The native callback is bounded independently and failure is logged separately from JS readiness.
- This is source-level instrumentation, not device evidence. Workflow execution, OS timing validation, runtime DOM/decoder fault injection and physical comparison remain pending; the N0 gate count is unchanged. The independent glyph expectation uses the same production tokenizer and atlas mapping, not an independent Unicode implementation.

## Historical recovery compatibility preflight (synthetic only)
- Added `shared/protocol/crypto-test-vectors/historical-recovery-v1.properties` generated by `scripts/generate-historical-recovery-fixture.mjs` using the existing WebCrypto envelope, recovery and media functions. It contains only generated fixture credentials, never production data. Do not regenerate on ordinary CI runs: the committed bytes are the compatibility snapshot.
- Current web tests and an independent, test-only JCA source-file probe (`native-prototype/verification/HistoricalRecoveryProbe.java`, Java 21) both passed locally. The probe derives PBKDF2 recovery keys, opens the sealed P-256 PKCS8, verifies P1363-to-DER ECDSA, unwraps via ECDH/HKDF and authenticates message and media AES-GCM. Covered historical text and media decrypt; pre-enrollment messages and messages addressed only to a different recovery key fail closed. Wrong code/owner, modified ciphertext/signed wrap, wrong chat, sender/version and mismatched recovery public key are rejected. The host probe is not an Android implementation and is not packaged in either APK.
- Run `node --test tests/n0-historical-recovery.test.mjs` and `java native-prototype/verification/HistoricalRecoveryProbe.java shared/protocol/crypto-test-vectors/historical-recovery-v1.properties`. Native CI runs the host probe; Ubuntu CI runs the web test. Real migrated historical messages, Android crypto providers, Keystore-backed storage/account scoping, server-linked recovery and v2 chunked-video decryption remain unverified. Old saved keys can still decrypt messages encrypted to them: rotation does not retroactively revoke historic ciphertext. No actual recovery or account mutation performed.
- Previous `cb25a66e` Ubuntu CI succeeded; Capacitor benchmark release failed before compilation because setup-android defaulted to obsolete SDK package `tools`. Pin the same explicit SDK 35 package list used by passing Compose CI; rerun packaging. New workflow outcome pending.

## Runtime fault-injection and measurement preparation
- Previous Capacitor run `518610c`: explicit SDK setup, browser bundle build and inclusion check, and Capacitor sync passed; wrapper launch failed with exit 126 (`Permission denied`). Use `bash ./gradlew` in Linux Android workflows. APK/native compilation outcome remains pending.
- Isolated Chromium test (`tests/n0-faults.browser.mjs`): one healthy control plus missing final row, missing packed glyphs, invalid PNG bytes, invalid WebP sheet bytes, and never-settling decode promises. Uses a loopback static server with external requests blocked, isolated browser contexts and service workers disabled. Asserts failure with no ready marker. Runs independently of APK packaging in the scoped N0 workflow.
- Compose prototype validates the 500 independent ordered IDs, actual visible LazyColumn keys, decoded assets and composed row/media/glyph markers, then revalidates on subsequent frames. A single 10-second workload deadline (including dataset initialization) rejects stalled loading, decode and rendering. These markers establish composed Image nodes, not proof of GPU scan-out; physical OS timing remains required.
- Compose-only `n0_fault` launch extra supports `missing-row`, `missing-glyph`, `corrupt-media`, `corrupt-sheet`, `stall-decode` (actual invalid bytes supplied to BitmapFactory; stalled suspending decoders). No fault controls in the production package.
- Device measurement runner: with the two isolated release APKs installed, screen unlocked, keyboard closed, same default Twemoji/theme and device thermal conditions, run `python scripts/n0-device-benchmark.py --serial SERIAL --runs 5 --faults --out n0-run-01`. On Windows, `py -3` works in place of `python`. It alternates cold launches, reads logcat without clearing it, requires OS Fully drawn and the app readiness marker, saves raw launch and main-process meminfo, and rejects missing/failed timing. Faults require an explicit failure and no ready marker over 25 seconds. It only force-stops the two benchmark application IDs; no installation, production app operations, server access or data deletion. Main-process PSS is diagnostic, not total WebView-process PSS or equivalently measured peak PSS. Scroll, battery, visual, and keyboard protocols remain pending.
- CI browser execution and native fault/device runs must still pass before closing a gate. No physical benchmark values inferred.

## Device scrolling and attributed-process memory protocol
- At `ae1d1a4`: Ubuntu and Compose CI passed; the isolated Capacitor release job passed SDK setup, Gradle compile, APK asset verification and artifact upload (unsigned APK **13,922,802 bytes**, [artifact from run 50633233799](https://github.com/sirajju/style-chat-bliss/actions/runs/50633233799/artifacts/17368972829)). The separate browser job did **not** execute tests: Playwright 1.57 rejected Ubuntu 26.04. Pin its runner to Ubuntu 24.04; rerun pending. The previously measured non-benchmark APK size remains a different workload.
- New edge telemetry in the isolated clients emits only top/bottom transitions when the actual first/last message intersects the viewport (IDs 1 and 500, scroll boundary reached), including pack, theme and accent. Native WebView bridge exposes the event only in the benchmark APK. The runner refuses a swipe if the target package is not the current focused window or the main PID has changed. Use portrait, screen unlocked, keyboard closed, fresh benchmark apps on Twemoji + Emerald, matching light/dark theme. Keep the phone untouched during the run.
- `py -3 scripts/n0-device-benchmark.py --serial SERIAL --runs 3 --scroll --faults --out n0-run-02` (or `python3` on Linux). Use freshly rebuilt APKs with the edge telemetry. Each successful cold launch waits 5 seconds for idle sampling, then performs bottom→top→bottom via 300 ms normalized touchscreen swipes. Both endpoints must be observed, within a bounded swipe count; record swipes, duration, raw package-specific gfxinfo before/after and janky-frame delta. A separate identical traversal samples memory at start, every eight swipes and endpoints to avoid mixing memory-dump overhead with frame metrics. Gesture/geometry differences and foreground checks between swipes affect the workload; this is a repeatable device comparison, not a controlled GPU trace. Main-process Android gfxinfo is not a full WebView renderer/compositor frame trace.
- Memory includes exact host and named auxiliary processes, plus isolated WebView renderer PIDs only if the package-scoped ActivityManager process record explicitly identifies this benchmark package and its PID/name matches current ps and meminfo. No generic WebView renderer guessing. If the OEM output omits ownership or any attributed PSS is unavailable, total is null and comparison is incomplete; main-process PSS remains diagnostic. Maximum sampled total PSS is **not** a continuous peak measurement; system GPU/provider footprints are excluded. Compare only matching configurations and complete runs. Raw per-owned-PID memory dumps are saved locally; no phone log buffer clearing, no production app interactions.
- Four host parser tests (`python3 tests/n0-device-metrics.test.py`) passed locally: frame deltas, PSS identity, owner matching and edge/foreground checks. CI runs them with existing Ubuntu tests. Android/browser builds and hardware measurements remain pending on this revision; do not close a physical gate from instrumentation alone.

## 5. Remaining N0 Acceptance Gates (2/11 Closed, 3 Partial)
- [x] Equivalent Capacitor release APK *(unsigned `app-release-unsigned.apk` built cleanly: `9,903,135` B; debug-key signing locally only if installing side-by-side)*
- [ ] Native and Capacitor cold-start measurements (TTID + TTFD, 3+ repeated runs, median + tail) — *instrumentation implemented on both; blocked on USB device*
- [ ] Idle and peak PSS measurements (identical dataset & workload) — *blocked on USB device*
- [~] 500-message scrolling and frame-jank comparison — *both Compose prototype and `VITE_N0_BENCHMARK=1` Capacitor harness implemented & locally build-verified; physical `gfxinfo` runs blocked on USB device*
- [~] Actual media decoding and Bliss emoji-pack workload in prototype — *implemented, JUnit-tested (`3/3`), clean-sync release-built locally; CI verification of this commit & physical scroll/visual checks pending*
- [ ] Keyboard and gesture navigation acceptance — *blocked on USB device*
- [ ] Reference screenshots and visual parity review — *blocked on USB device*
- [ ] Battery consumption comparison — *blocked on USB device*
- [x] Finalize native authentication contract *(selected in `docs/N0_AUTH_AND_MIGRATION.md`: Keystore-encrypted OkHttp `CookieJar`, 7 mandatory security rules recorded)*
- [~] Verify secure recovery and historical-message compatibility — synthetic WebCrypto/JCA compatibility verified; real historical messages, Android provider and migration lifecycle acceptance pending
- [ ] Final Go/No-Go architecture approval
