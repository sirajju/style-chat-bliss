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
| Isolated Compose prototype | `native-prototype/` (`app.bliss.messenger.prototype`, consumes generated `BlissTokens.kt`) | Built alongside `android/` |
| Automated N0 verification tests | `tests/n0-specs.test.mjs` | Complete |

## 2. Screen & Feature Parity Matrix
| Area | Web / Capacitor Reference | N0 Prototype | Native Target Phase |
|---|---|---|---|
| Entry & Auth (Login / Register / OTP / Recovery / Passkeys) | `src/pages/{Login,Register,ForgotPassword}.tsx`, `BlissPasskeyPlugin.java` | — | N2 |
| Chat list & search | `src/components/AppSidebar.tsx`, `src/components/search/LocalSearchPanel.tsx` | — | N2 |
| Conversation history, bubbles, grouped spacing, date pills | `src/components/{MessagesArea,MessageBubble}.tsx` | Implemented (500 msgs, 6 accents, light/dark) | N2 |
| Compact right-aligned `Latest messages` pill | `src/components/MessagesArea.tsx` | Implemented (`44 dp`, `wrap_content`, right-aligned) | N2 |
| Composer, keyboard/IME insets, live append | `src/components/EnhancedMessageInput.tsx`, `MainActivity.java` | Implemented (`imePadding` + `enableEdgeToEdge`) | N2 |
| Media attachment card placeholder | `src/components/MessageBubble.tsx` | Placeholder card only | N2 / N4 |
| Emoji picker, sticker packs, message formatting/fx | `src/components/{EmojiPicker,stickers/StickerPanel}.tsx` | Emoji text rendering only | N2 |
| Profile, Settings, Privacy, Vault, Device Transfer, Server status | `src/components/{SettingsPanel,ProfilePanel,AccountSecurity,vault/,transfer/,server/}.tsx` | — | N2 / N3 |
| E2EE text, media, recovery key, safety numbers | `src/lib/{e2ee,e2ee-client,e2ee-files,vault}.ts` | Vectors verified in Node; Kotlin impl pending | N3 |
| Biometric app lock & PIN fallback | `BlissBiometricPlugin.java`, `src/components/security/AppLock*.tsx` | — | N3 |
| FCM push, camera/gallery/doc pickers, ShareSheet, saves | `Bliss{Notifications,MediaPicker,FileSave}Plugin.java` | — | N4 |
| WebRTC audio/video calling & history | `src/pages/VideoCall.tsx`, `src/lib/call-session.ts` | — | N4 |
| Group features (mentions, polls, invite links, admin-only, sender keys) | Deferred by user request | Out of scope | Deferred |

## 3. Benchmark Measurements (Measured vs. Targets)
> **Rule:** Never fabricate metrics. Debug vs. Release builds must not be mixed for Go/No-Go decisions; where only a debug Capacitor APK was installed locally, that is labeled explicitly below.

| Metric | N0 Target (Release vs Release) | Capacitor Baseline | Native Compose Prototype | Status |
|---|---|---|---|---|
| APK size (bytes) | Measure & justify | `13,838,795` B (`13.20 MiB`, debug, includes web/emoji/FCM/credentials/biometric) | `1,003,768` B (`0.96 MiB`, R8 release, UI-only — no network/crypto/WebRTC/FCM/emoji assets yet) | Measured (not apples-to-apples yet — Capacitor release APK pending) |
| Cold startup median (ms, 3 runs) | ≥25% faster | Pending equivalent release APK + device | Pending device run | Pending |
| Idle & peak total PSS (KB) | ≥20% lower | Pending equivalent release APK + device | Pending device run | Pending |
| 500-msg scroll jank (`gfxinfo` %) | `<5%` janky frames | Pending real media + Bliss emoji workload | Pending real media + Bliss emoji workload | Pending |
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

## 5. Remaining N0 Acceptance Gates (0/11 Closed)
- [ ] Equivalent Capacitor release APK (debug-key signed locally for benchmark parity)
- [ ] Native and Capacitor cold-start measurements (3+ repeated runs, median + tail)
- [ ] Idle and peak PSS measurements (identical dataset & workload)
- [ ] 500-message scrolling and frame-jank comparison
- [ ] Actual media decoding and Bliss emoji-pack workload in prototype
- [ ] Keyboard and gesture navigation acceptance
- [ ] Reference screenshots and visual parity review
- [ ] Battery consumption comparison
- [ ] Finalize native authentication contract *(selected in `docs/N0_AUTH_AND_MIGRATION.md` — confirm sign-off)*
- [ ] Verify secure recovery and historical-message compatibility
- [ ] Final Go/No-Go architecture approval
