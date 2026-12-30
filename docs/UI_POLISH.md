# Bliss native Android — UI polish audit

Scope: the Kotlin/Jetpack Compose client (`native-android/`). This is a **refinement**
pass, not a redesign — keep the existing WhatsApp-style identity and the teal brand,
and make the screens feel *intentional and quiet* instead of busy or placeholder-y.

Basis for this audit: the committed Paparazzi snapshots in
`native-android/app/src/test/snapshots/images/` (the real rendered screens — chat list,
conversation, profile, privacy, notifications, linked devices, contact card, forward
notice, pre-link note, last-seen) plus a read of the Compose source. Date: 2026-12-30.

## Principles for this pass

- **No slop.** No decorative gradients, colored glows, or glassmorphism. The fixes below
  are about consistency, decluttering, and finishing placeholders.
- **One accent.** The app's accent is teal/emerald. Blue (`0xff53bdeb`) is WhatsApp's
  *read-receipt* colour and is legitimate for read ticks only — it must not leak into
  action buttons or links.
- **Keep the identity.** Bubbles, nav, and settings layouts are fine; don't replace them.

## Verification loop

Any change to these screens shifts the snapshots. After a change, run
`./gradlew :app:recordPaparazziDebug` (Windows: `gradlew.bat :app:recordPaparazziDebug`)
to regenerate `app/src/test/snapshots/images/` and review the before/after PNGs. CI runs
`verifyPaparazziDebug`, so the regenerated snapshots must be committed with the change.

---

## Tier 1 — Objective inconsistencies (just wrong; fix first, no taste risk)

### 1.1 Off-brand blue on cards and links
The shared contact/place card and the event card use WhatsApp's read-blue for *actions*,
while the rest of the app (e.g. Notifications' "Test" links, the retry link) is teal.

- `CardSharing.kt:192` — `val ink = Color(0xff53bdeb)` colours the **Message** / **Copy**
  actions (`:195`, `:201`) blue. Use the teal accent (`0xff00a884`, matching
  `MainActivity.kt:499`).
- `N58Ui.kt:304-305` — "Add to calendar" glyph and label are `0xff53bdeb`. Use teal.
- Leave `0xff53bdeb` where it means **read**: `Albums.kt:166` (read timestamp),
  `DetailSheets.kt:420` (ReceiptRow "Read"), and `Color(palette.read)` on ticks.

### 1.2 Off-brand slate avatar on the contact card
- `CardSharing.kt:180` — the card avatar circle is `Color(0xff64748b)` (slate) with white
  initials, unlike every other avatar (teal-tinted). Match `Avatar()`'s fill
  (`Profile.kt:81`) so the card's avatar is on-brand.

### 1.3 Low-contrast card subtitle
- `CardSharing.kt:186-187` — the card details/email render at
  `LocalContentColor.current.copy(alpha = .75f)` with no explicit card surface behind
  them; in the dark theme this reads as near-invisible grey-on-dark (the contact card's
  `person@example.com` in the snapshot). Give the compact card an explicit surface and a
  muted token that clears ~4.5:1, or raise the alpha.

## Tier 2 — Declutter (reduce busy-ness)

### 2.1 Outgoing bubble meta "soup"
In the conversation snapshot, outgoing bubbles pack **star + pin + "Edited" +
disappearing-timer + time + ticks** onto one footer line
("I'll bring the documents 📌 Edited 8:05 PM ✓✓"). The pre-link-note screen, which has no
marks, looks markedly cleaner — confirming the clutter is the marks, not the layout.

- `Conversation.kt:1372-1374` — `TimedMessage(body, …"Edited  $time"…, status, read,
  marks, …)` renders `marks` (star/pin/timer) inline with time + ticks.
- Recommendation: keep **time + ticks** (and read colour) on the footer; collapse
  star/pin/timer into a single quiet corner indicator (or surface them only in the
  message's long-press / info sheet). Show "Edited" as a subtle muted prefix, not a
  labelled run competing with the marks.

### 2.2 Reply / edit preview reads as a separate inset card
The composer's reply/edit quote is already inside the composer column, but it renders as a
bordered inset block above the input line, so it reads as a detached card rather than part
of the field. Tighten it visually so the quote feels like one element with the input
(reduce its border/background weight; align it to the input's inner padding).

## Tier 3 — Finish placeholders

### 3.1 Avatars fall back to a generic person glyph
Every photo-less avatar (chat list, conversation header, profile) shows the same
`ic_userround` glyph — the most "unfinished" tell in the app.

- `Profile.kt:94` — `else Glyph(R.drawable.ic_userround, name, size / 2, ink)`.
- An `initials(name)` helper already exists (`Profile.kt:98`) and is already used
  elsewhere (`Calls.kt:473`). Change the fallback to render `initials(name)` on the tinted
  circle.
- Better: derive a **deterministic hue per name** (stable hash → one of a small, muted,
  on-theme palette) so the list has variety instead of a wall of identical teal circles.
  This flows through `Home.kt:606 PresenceAvatar` and `CardSharing.kt:74` automatically.

### 3.2 Chat wallpaper legibility
- `Conversation.kt:115` — the doodle dim defaults to `30` (user-adjustable 0–80). The
  default is a touch light; raising it to ~40 improves text contrast without removing the
  texture. Low priority — it's already configurable.

## Optional — taste calls (not wrong; decide deliberately)

- **Light snackbar on a dark app.** `MainActivity.kt:494` intentionally uses a light
  surface in dark mode (`Color(0xffe9edef)`), mimicking WhatsApp. It's cohesive with
  WhatsApp but clashes with Bliss's otherwise fully-dark identity. Option: switch to a dark
  surface (e.g. the popover token) for cohesion. Keep only if the WhatsApp echo is wanted.
- **Voice-note waveform colour.** `Conversation.kt:1306` uses blue for outgoing and teal
  for incoming. Minor inconsistency; consider unifying on teal (reserving blue for read).

## Fine as-is (do not touch)

Privacy, Notifications, Last-seen, Linked devices, the Profile layout, and the bottom nav
are clean, on-brand, and well-spaced. No changes recommended.

## Suggested order of work

1. Tier 1 (1.1, 1.2, 1.3) — small, unarguable, one commit.
2. Tier 3.1 (initial avatars) — high visible impact, low risk, reuses `initials()`.
3. Tier 2 (2.1 meta declutter, 2.2 reply block) — a focused pass on the bubble footer.
4. Tier 3.2 and the optional items last.

Each step: change, `recordPaparazziDebug`, eyeball the regenerated snapshot, commit the
code + snapshots together.
