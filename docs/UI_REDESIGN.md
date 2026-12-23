# Bliss cohesive UI — implementation and verification
## Read-only preflight (2026-12-19)
- Development: `c77e5a3ff02c75dc6279364782382fe8edf9ec23`; main: `3dd3cb5d82630af54ffed04c97a608a0f54306cd`. GitHub compare in both directions: main ahead by five, development ahead by zero; only added file on main is binary `bliss`. No branch sync or binary edits.
- 180 frontend/config/test/doc files and 10 public assets retrieved from the pinned development revision and checked against Git blob SHAs. Direct Git checkout unavailable (authentication); this is an exact source snapshot, not the live executable. Ubuntu build workflow uses embedded Vite assets, but no mapping from the user's running executable to a commit is verified.
- The reported ~1024×576 screenshot is not a measured CSS viewport. Local verification uses explicitly measured viewport dimensions; no live site or account was opened.
- Chat menu inventory: Select messages; Encryption (On/Pending); Wallpaper; Disappearing messages (current timer); Mute (8h/1 week/Always) or Unmute; Archive/Unarchive (Undo toast); Export; Clear; direct-only Block/Unblock (loading-disabled, existing native confirmation for block). List-only Pin/Unpin and Mark read/unread remain in the list menu. Preview guards, timers, callbacks, statuses and conditions remain unchanged.
- Clear is enabled, not disabled; empty chat toasts, nonempty captures last message ID, opens existing confirmation, then sends account-only scope with captured through ID. Cancel, dismiss and busy behavior preserved; no live action tested.
- Audited all 37 source files containing destructive usage, including shared button, badge, toast, alert and form variants, standalone error text, missed calls, message actions, group actions and confirmation actions. Existing destructive tokens remain unchanged; add separate text/action/focus colors. No broad shared token migration.
- Baseline: frontend build and TypeScript pass; all 18 existing Node tests pass; lint already has 7 errors and 28 warnings. No backend change or live data.
- Local baseline Chromium preview measured `innerWidth=1024, innerHeight=576, devicePixelRatio=1` in both themes, isolated with API requests blocked. Clear chat computed foreground: rgb(239,68,68) on white in light; rgb(127,29,29) on rgb(34,45,48) in dark. Block computed separately (rgb(220,38,38) / rgb(248,113,113)). Menu inventory confirmed by rendered DOM. Baseline screenshots captured locally. These are local measurements, not evidence of the actual live CSS viewport.

## Implementation
- Menus: one grouped conversation/preferences/management menu with readable action status, separate danger colors, 40px rows, focus outlines and a portalled Mute submenu; narrow layouts reserve room for it. Preserve shared list-only actions and preference mutations.
- Appearance: one mode model for the header radio menu and Settings native radio groups; selected state follows the preference (System remains System when OS appearance changes). Accent and size controls now use native keyboard navigation. Wallpaper preview reflects chosen text size, retains all existing wallpaper actions, and the global Theme dialog uses two columns when space permits plus a scrollable body with fixed title/close control.
- Contact: single flat sheet with a visible title and persistent 44px close button, lighter scrim, identity and integrated details/media/security/safety sections. Copy, media, verify, member navigation, block and photo handlers remain.
- Profile and settings: consistent flat panel headers, responsive identity and field grid, integrated edit footer, visible labels, settings rows and track contrast. Chat sidebar/search/header/composer and message metadata use the same visual hierarchy; default doodle is quieter and media bubbles keep unified padding. Accent mappings and persistence, permissions, encryption, network contracts, and server source remain unchanged.

## Phase 1 acceptance checklist
- [x] Exact development/main refs and divergence recorded, source blobs verified; no main/binary changes.
- [x] All chat/header/list action conditions and clear-confirmation path audited; Mute and Archive included. No shared destructive token changes.
- [x] Local Chromium measured 1024×576 and 390×640 CSS px (DPR 1), tested light/dark; menus and Mute submenu fit; screenshots inspected. These are not the live viewport.
- [x] Clear text contrast: baseline 3.76:1 light / 1.41:1 dark; redesign 7.34:1 / 8.38:1. Focused 6.37:1 / 7.47:1; focus outline vs focused fill 4.86:1 / 7.81:1. Clear button white on solid danger 7.34:1 / 6.56:1 (hover 9.36:1 / 8.07:1). Selected mode treatment: 6.82:1 / 8.88:1. These values are per tested surfaces, not a site-wide WCAG certification.
- [x] Keyboard theme radio selection, System reaction to OS scheme, settings arrows/space, submenu arrows, confirm Tab/Shift+Tab, Escape, Cancel focus return. Existing clear enabled/empty and block disabled conditions remain.
- [x] Isolated authenticated fixture validates Block cancellation and accept/unblock, Mute/Unmute, Archive/Undo, group menu, contact sheet, profile cancel/save, Clear Cancel/accept/empty/busy (Escape while busy does not close) and exact clear request `{scope:"clear",through:"11"}`. No production requests; existing frontend privacy/encryption code was not modified.
- [x] Vite production frontend build, TypeScript and existing Node tests (18/18) pass. Lint has the same baseline 7 errors/28 warnings. No new package dependencies.
- [ ] Live CSS viewport, executable-to-source provenance, OS/browser matrix, real two-account integration, backend Go/SQLite suite and full app accessibility audit remain pending. Go compiler is not available in this environment. Build output not deployed/replaced; no live API/data access.

## Reproduce isolated browser checks
1. `npm ci`
2. Start the dev server at a loopback address: `VITE_API_BASE_URL=/api npm run dev -- --host 127.0.0.1 --port 4183 --strictPort`.
3. With Playwright and Chromium installed in a separate tools directory, run:
   ```sh
   PLAYWRIGHT_MODULE=/absolute/path/to/node_modules/playwright/index.mjs \
   CHROMIUM_EXECUTABLE=/path/to/chromium \
   BLISS_UI_URL=http://127.0.0.1:4183 \
   BLISS_UI_SCREENSHOTS=/tmp/bliss-ui-checks \
   node tests/ui-redesign.browser.mjs
   ```
   Executable and screenshot overrides are optional with normal Playwright setup. The script rejects non-loopback URLs, aborts external requests, blocks API access for preview, and mocks API traffic for authenticated fixtures. Use a disposable browser context only. Optional `BLISS_UI_PART=preview`, `fixture` or `media` runs one part.


## Media timestamp follow-up
- Regular photos, videos and GIFs now render a compact timestamp/status badge **inside** the media frame. Albums use one badge on their last visible tile, representing the last message in the existing album group. No separate timestamp-only footer; retain the thin Bliss bubble border and the message action hierarchy.
- White text on an 80%-opaque black badge yields at least 12.63:1 contrast against even pure-white media. Delivery ticks retain their existing colors and have accessible names; pinned, starred, restored and edited indicators are retained for individual media messages. The badge is not interactive and does not intercept the media viewer.
- Video duration and file size remain accessible in the thumbnail. On inline playback the timestamp moves above the native controls, leaving the fullscreen control unobstructed. Album viewer behavior and view-once privacy, attachment loading/decryption, stickers, text, audio and documents are unchanged.
- Media checks use mocked local fixtures for bright/dark photos, a locally generated video, GIF, an album with hidden items, status and flags, and view-once placeholders. Assert no footer, responsive bounds, contrast, click-through behavior, playback/control clearance, and no page errors. Run with `BLISS_UI_PART=media` and the isolated browser command above.
- Verification: isolated full redesign suite passed, including preview and authenticated action regression. Media suite passed at 1024×576 light/dark, 390×640 dark and 320×568 light; screenshots inspected. TypeScript, Vite build and 18 Node tests passed. Existing global lint debt and real-backend/live build limitations remain.

## Compact message metadata (text and other message types)
- Replace the fixed, separate timestamp footer with inline metadata following the message text; keep the trailing text and timestamp together when possible. Short messages share one visual line. Long text, long links, larger fonts, multiple flags and constrained layouts wrap naturally instead of overflowing or covering content. A line break is allowed only when there is genuinely insufficient space.
- Voice notes/audio use the existing duration row with the timestamp and receipts; document cards reuse their file-details row, and view-once cards reuse their label row. Contact cards keep the time in the identity row; location cards place it on the map illustration. Stickers use the same noninteractive overlay as media. Deleted-message notices keep Restore and the time inline. Call records already share a row; system notices stay unchanged.
- Shared metadata preserves restored/edited, pinned/starred indicators and sent/delivered/read receipts; improve incoming text contrast on muted card surfaces, lighten the read tick for the amber accent, and retain the one-time media, download, clipboard, playback, location and contact behaviors. All original API contracts and encryption/privacy behavior remain unchanged.
- The isolated fixture checks short text stays one line, long URLs/words keep time next to content, flags remain visible, timestamps and ticks meet contrast targets in all six accents, no overlaps, document and view-once controls retain accessible names, and audio playback/speed/keyboard seek work. Desktop 1024×576 light/dark, 390×640 dark and 320×568 light with large text. `BLISS_UI_PART=media` runs these checks alongside the earlier media fixtures; `BLISS_UI_WIDTH=320` may narrow that run to one size.
- Deployment note: the prior commit `60b8b40` was reported running on the LAN server after the user's source-bundle update and successful standalone Go tests. This follow-up is source only, not installed on that server.
- Verification: complete isolated browser regression (preview and authenticated menu/confirmation/profile checks) passed; compact/media suite rerun across all four viewport/theme combinations after the final layout adjustment. TypeScript, Vite production build and all 18 Node tests passed; changed files lint clean, pre-existing repository-wide lint debt remains (7 errors/28 warnings).
