# Bliss: project status

> **Binding development direction — December 20, 2026:** The user has explicitly selected a real Kotlin/Jetpack Compose Android application. Native development is active, using shared Option 3A specifications and platform-native crypto. N0 benchmark completion is no longer a prerequisite for implementation; collection is paused, and results remain incomplete. This replaces the previous N0 architecture gate and legacy-client priority.

> **Android status:** `native-prototype/` is an isolated experimental benchmark, not the actual messenger. `android/` is the old Capacitor client, retained for essential maintenance and rollback only. New Android client work lives in [native-android](../native-android/README.md) with no WebView/React runtime or test dataset. N1 provides HTTPS authentication and chat browsing. The N2 debug client adds encrypted direct and self-chat text on Android 12+, device review, recovery of covered history, replies, reactions and foreground updates. N3 adds encrypted attachments, older history and foreground read receipts. N4 adds profile photos, theme selection, voice drafts, playback, deletion and forwarding. N5 adds search, stars, privacy controls, encryption device management, foreground WebRTC calls and optional Firebase alerts. N6 adds chat customization, emoji, stickers, GIFs, legacy view-once media, call history and encrypted offline text snapshots. N7 adds optional device authentication, encrypted text edits, shared pins, blocking and reporting, media filters, offline storage controls and an ongoing microphone service for connected calls. N8 adds encrypted group messaging and member administration, single-item Android sharing, camera photos, on-demand thumbnails, transfer progress and Android 12+ call audio routing. N9 adds disappearing timers, in-app reminders, group photos and moderation, chat filters and draft previews. Scheduled encrypted text and the foreground retry queue use the existing opt-in server capabilities. N10 adds swipe replies, a selection toolbar, full-screen photos and videos, direct-chat typing and presence, personal chat preferences and theme refinements. N11 adds multi-message forwarding between direct and self chats, contact and receipt details, jumps to quoted messages, media navigation and attachment previews. N12 extends encrypted forwarding to and from groups, with member review before confirmation and membership checks before each group send. N13 adds network-aware Firebase token refresh retries, channel settings and local notification tests, plus elapsed time and mute controls for ongoing calls. N14 adds encrypted contact and one-time location cards with a review step, optional captions and locally drawn location tiles. Android-to-web and physical location permission checks remain pending. N15 adds 24-hour encrypted text, photo and video status updates, explicit audiences of up to ten direct contacts, on-demand viewing and deletion. See the [native status checks](../native-android/README.md#n15-encrypted-status-updates). N16 adds single-chat ZIP export, all-chat backups and a separate passphrase-protected, read-only [private archive](../native-android/README.md#n16-chat-exports-and-private-archive). Exported ZIPs are plaintext. N17 adds [grouped message alerts](../native-android/README.md#n17-message-alerts), per-chat controls and an authenticated direct-chat Reply action that opens the composer for review. N18 adds [call recovery and routing](../native-android/README.md#n18-call-recovery-and-routing), authenticated incoming alert checks and live audio device updates on Android 12+. N19 adds [offline search and delivery recovery](../native-android/README.md#n19-offline-search-and-delivery-recovery), independent outbox retries and one in-memory resume attempt for interrupted encrypted attachment downloads. N20 adds [attachment controls and storage management](../native-android/README.md#n20-attachment-controls-and-storage), including transfer cancellation, manual retry, size sorting and removal of selected offline copies. N21 adds [cross-chat search](../native-android/README.md#n21-cross-chat-search) with on-device matching, sender and date filters, and jumps to verified results. N22 brings [mobile web layouts and artwork](../native-android/README.md#n22-mobile-ui) to the main Compose screens. N23 integrates conversation navigation, inline previews, search highlights and the web-style selection toolbar. N24 aligns [group settings and moderation](../native-android/README.md#n24-group-settings-and-moderation) with the web client. N25 revises the [signed-in layouts](../native-android/README.md#n25-signed-in-ui) for the list, conversation, details, composer, settings, status, backup and offline history. It adds message styles, effects and web wallpaper presets. N26 begins [rendered comparisons](../native-android/README.md#n26-rendered-comparison) for chat rows, conversation layout and contact details on an Android 14 emulator. N27 revises [signed-in panels](../native-android/README.md#n27-signed-in-panels) for profile, settings, call history, status and group administration. N28 updates [chat actions and archives](../native-android/README.md#n28-chat-actions-and-archives), including attachment selection, backup, offline reading and deletion confirmation. N29 adds [message interactions](../native-android/README.md#n29-message-interactions), reaction choices, forwarding review, inline recording and attachment previews. N30 adds [ordered media review](../native-android/README.md#n30-attachment-review), local video playback, a 60-second recorder and revised conversation popovers. N31 adds [chat continuity](../native-android/README.md#n31-chat-continuity), immediate outgoing text bubbles, cached avatars, offline downloads and floating navigation. N32 adds [resumable history sync](../native-android/README.md#n32-offline-history), offline startup, stored preferences, stable message rows, tap-to-reveal actions, effect previews and adaptive call controls. Full visual parity, motion and physical-device acceptance remain open. Live push requires a configured build and server. Device acceptance is pending. Preserve the React web/PWA, cryptography and existing server compatibility. No deployment or production-app replacement without verified parity and approval; native-only protected media remains disabled. See [ANDROID.md](ANDROID.md).

Phase 8 (messaging polish) is the latest server deployment. It was built from `development`, so it also puts Phases 7g–7j and the device verification safeguards live.

Bliss is being turned into a private, self-hosted alternative to WhatsApp. It's one Go binary (standard-library HTTP server, SQLite) with the React UI embedded. This file records what has been built phase by phase, how it's built, tested and deployed, what it does and doesn't protect against, and what's left to do.

For older notes from before the phased roadmap, see [DEVELOPMENT.md](DEVELOPMENT.md). For server configuration, see [backend/README.md](../backend/README.md).

---

## Where we are now

- **Production branch: `main` (January 2, 2027).** Builds, releases and deploys run only for `main`; `development` is for work in progress and deploys nothing. Where older notes below say a merge to development releases, read `main`. Nothing changed on the server: its runner takes jobs from the whole repository. A deploy waits for the web tests, and for the Android tests when there is a new app version.
- **N71: automatic releases and deploys (`.github/workflows/release.yml`, `scripts/deploy-server.sh`).** On every merge to development the `android` job (GitHub-hosted) builds the signed release APKs when `versionName` has no GitHub release yet, checks package, version and signer, and publishes a pre-release with per-ABI APKs and SHA256SUMS. Signing key, its passwords and google-services.json live only in GitHub encrypted secrets (`BLISS_KEYSTORE_B64`, `BLISS_KEYSTORE_PASSWORD`, `BLISS_KEY_ALIAS`, `BLISS_KEY_PASSWORD`, `BLISS_GOOGLE_SERVICES_B64`). The `server` job builds the web app into the Go binary and runs the tests on GitHub; the `deploy` job runs on the server's own runner (label `bliss-server`, outbound connection only) once the repo variable `BLISS_DEPLOY` is `on` and builds nothing: download, back up binary and database, swap, health check through the public URL (rolls back if unhealthy), integrity check, keep only the newest deploy backup, publish the new APK to in-app updates. Releasing = bump the version and merge. The runner is not installed yet.
- **N70 (web, Android 1.0.22 (66)): notifications with sender and text, delivered ticks from Android, readable previews, uncropped video.** Android never confirmed delivery (no call to `PUT /receipts/delivery`): it now does from the delivery loop whenever the chat list shows `pendingDelivery`, and on every message push and background sync, so senders get the second tick as soon as the message reaches the phone. On a message push the phone now fetches the newest page of each chat with unread messages (up to 4 chats, 7 s), decrypts it with its own keys, saves it, and shows a WhatsApp-style notification (sender, messages; groups show who wrote) instead of "New message"; the push itself still carries nothing readable, and the notification is private on the lock screen. Chat list previews of encrypted chats refresh when messages are saved in the background (the warm copy was older than the chat, so it showed "Encrypted message" until the chat was opened). Video calls: the other person's video is shown whole (`object-contain` on web) and the self tile takes the camera's own shape instead of a 3:4 crop, on web and Android.
- **N69 (server, web, Android 1.0.21 (65)): every chat kept on the device like WhatsApp; unread badge fix; whole-picture video calls.** Server: `GET /sync/messages?after=<id>&limit<=500` returns every message after a cursor across the viewer's chats (same row shape as per-chat history, plus `chat`), with `next` and `remaining` for progress; message ids are global, so the first download and catch-up are the same call. Web: on load, a "Loading your chats" screen with real progress downloads everything once into IndexedDB (`bliss-messages-v1`, each row AES-GCM encrypted with a per-account non-extractable key); later loads show stored chats at once and catch up in the background (blocking only for >300 new); live events are stored for every chat; chats open from local data with no skeleton (newest 150 rendered, grows on scroll); older server → falls back to per-chat loading. Android: the per-chat sync moved to `syncChatHistory` (resumes unfinished history instead of restarting when a new message arrives) and also runs in `HistorySyncJob` — right after a message push (expedited) and every 6 h on unmetered networks with battery not low — so new messages are on the phone before Bliss opens; it stands down while Bliss is on screen. Opening: 48 recent chats are kept warm in memory (refreshed, not dropped, on sync), a cold chat is read from the store outside the network lock, and the spinner only appears after 0.7 s; system notes are stored so they don't pop in. Unread: Android now marks groups read, finds the newest message inside a photo album, clears the badge at once (also offline, sending the receipt when back online); the server no longer counts expired disappearing messages. Video calls on Android show the whole picture (fit, 16:9 capture) instead of a cropped zoom.
- **N68 (Android 1.0.20 (64), server logging): calls ring like a phone call; calls no longer crash.** Incoming calls with Bliss closed now ring like WhatsApp: the call push starts `IncomingCallService` (a `shortService` foreground service, allowed by the high-priority push), which posts a CallStyle notification (Answer/Decline, caller name) on the new `calls-ring` channel, with the phone's ringtone on loop (`FLAG_INSISTENT`) and vibration, plus a full-screen intent that wakes a locked phone and shows the call screen over the lock screen (`setShowWhenLocked`/`setTurnScreenOn` only for the call). It checks the call every 2 s and stops ringing when the caller hangs up, it is answered elsewhere, or declined; Decline signals the server without opening the app; Answer opens Bliss and answers at once. Manifest: `USE_FULL_SCREEN_INTENT`, `VIBRATE`; on Android 14+ Bliss asks to allow full-screen notifications if they are off. After a call that opened Bliss (from the lock screen or notification), Bliss steps back to wherever the person was instead of showing the chats. Crash fix: release builds killed the app the moment any call connected (SIGTRAP in `org.webrtc.NativeLibrary.initialize`), because R8 removed `org.jni_zero.JniInit`, which WebRTC 144 loads by name; now kept in `proguard-rules.pro`. Video: the other person's video rendered behind the call dialog's opaque window (a SurfaceView draws under its window); it now sits above the window with the self preview on top. A camera blocked by Android's camera privacy switch is retried every 2 s, so video starts once it is unblocked. Diagnostics: logcat `BlissPush` (push received and why it does or doesn't ring) and `BlissCall` (why the call screen closed); server logs each Android push's FCM status or why it was skipped. Found while testing: on the test phone, Google Play services' push connection had been failing for an hour (pushes for every app silently lost) through the Tailscale VPN, plus AdGuard on .230 handed out IPv6 (AAAA) answers on a network without IPv6; AdGuard now has IPv6 resolving disabled, and restarting Tailscale restored the push connection.
- **N67 (web, Android 1.0.19 (63)): notifications on by default; read ticks you can tell apart.** Notifications: web and Android now ask each time Bliss opens (a page load or cold start, or coming back after 10+ minutes away; not on rotation or after a photo picker) until notifications are allowed. "Not now" lasts only until the next open, replacing the 3-day snooze. Once allowed, the web subscribes to Web Push by itself with no prompt (`ensureWebPush`), and Android registers alerts on every return to the front (covers permission granted later in Android settings). Where the browser has blocked notifications, the dialog says how to allow them from the address bar's lock icon. Where Android won't show its prompt any more (refused twice, notifications switched off for the app, or Android 12 and older), the dialog's button opens Bliss's notification settings; a prompt Android answers instantly without showing also falls back to those settings. Switching Web Push off in Settings (`bliss.push-off`) or alerts off on Android stops both the asking and the automatic turn-on. In-app alerts on the web now default to on (browser alerts where push isn't available). Ticks: delivered and read were both double ticks in near-identical colours (dark teal vs dark blue, or pale green vs pale blue in dark mode). Now like WhatsApp: grey for sent and delivered, bright blue (#0b93e0 light, #53bdeb dark) for read, whatever the chat colour. Web ticks are slightly larger, with a Sent/Delivered/Read tooltip; on Android the ticks on photos turn blue when read. The release is the universal APK only.
- **N66 (web, Android 1.0.18 (62)): asks for notifications on open, permission dialogs with an arrow, new doodle, per-processor APKs.** Web: a few seconds after opening, if the browser hasn't been asked yet, a "Turn on notifications" dialog (Not now = ask again in 3 days); whenever the browser shows its own permission prompt (notifications, camera, microphone) the page dims and a white arrow points at it with a card saying what to click, like WhatsApp Web. Push setup moved to `src/lib/web-push.ts`, shared by Settings and the dialog. Android: Bliss's own dialog explains before Android's notification prompt (shown once signed in, snoozed 3 days on Not now; alerts switch on as soon as it's allowed) and before the camera/microphone prompt for calls. Doodle: a 360-unit tile with 53 icons (10 new) scattered by `scripts/generate-doodle.mjs` (Poisson-disc on a torus, mixed sizes and tilts, no seams), neutral ink on WhatsApp-like backgrounds (#efeae2 light, #0b141a dark), same on Android. Release builds with `-PblissAbiSplits` also produce one APK per processor (arm64-v8a, armeabi-v7a, x86_64, x86) for GitHub releases; the universal APK, which in-app updates use, is unchanged. Only branches fully merged into development were deleted (76 remote); branches with unmerged work were kept.
- **N65 (web, Android 1.0.17): push setup.** Web Push: if subscribing fails (usually an old subscription made with another server key), the old one is dropped and it tries once more; failures now say which step failed (background worker, the browser's push service — e.g. Brave's "Use Google services for push messaging" — or the server) with the browser's error name, instead of one generic line. Android: production builds now include the Firebase client config (`google-services.json` kept with the release key in `~/.bliss-release/`, copied in only for the build, never committed); message alerts turn on by themselves once Firebase works and Android allows notifications, unless switched off in Settings (that choice is kept apart from the binding sign-out clears). The server already had its FCM service account. Old server backups pruned to the latest (`~/bliss-backups`: 3.6 GB → 40 MB; the signing-key copy kept).
- **N64 (web, server, Android 1.0.17 (61)): calls connect across networks; ":" emoji search; effect icons; visible doodle.** Calls stayed on "Connecting media…": the web build had no STUN (`stun:void 0`) and the server had no TURN configured, so browsers and phones offered only their local addresses, which only connect on the same network. `/ice-servers` now always returns public STUN (Cloudflare and Google, override with `BLISS_STUN_URLS`), with empty `username`/`credential` so Android 1.0.16 and older still parse it; web and Android also add STUN themselves if the server sends none. Optional Cloudflare Realtime TURN (`BLISS_CF_TURN_KEY_ID` + `BLISS_CF_TURN_TOKEN`, credentials cached for an hour) relays calls where STUN alone can't connect (mobile carriers with strict NAT). Typing `:` and 2+ letters shows matching emoji above the box like WhatsApp (web: arrows, Enter/Tab, Escape; Android: tap); names come from the web catalogue (`assets/emoji-names.tsv` on Android, no skin tones), plus everyday words like lol, ok, love. Effect icons: 🫧 and 🪩 (Unicode 13/14) drew as empty shapes on Windows 10 and older Android; now 🧼 and 🔦, and the web picker draws them with the bundled emoji artwork. The doodle wallpaper is 9.5% instead of 4.5% in dark mode (7% in light).
- **N63 Android 1.0.16 (60): instant tab switch; type right away in a new chat.** Going back to Chats from Updates or Calls no longer shows the old tab for a moment: the chat list stays built (laid out but not placed) under the other tabs, so it appears at once, without the 150 ms crossfade or a rebuild. The message box no longer waits for the server: it was disabled while any request ran (starting a new chat runs three: create, reload chats, load), and `editDraft` dropped what was typed while busy. Typing and emoji now always work; a send tapped while the chat is still loading goes out as soon as loading ends (it stays in the box if the security code needs a review first).
- **N62 Android 1.0.15 (59): no flicker after sending; albums; sharp photos; landscape.** Sending no longer makes every bubble fade out and back in: the list now jumps to the new message in the same frame the message is added (`requestScrollToItem`) instead of a frame later (`scrollToItem` reset the item animator, so all items replayed their fade-in). Checked with screen recordings and per-frame brightness, keyboard up and down: no dip (before: 44 → 13). Photos and videos sent together (same sender, within a minute, no caption/reply/reactions) now show as one album like the web and WhatsApp: a 2-column grid, a wide first tile for 3, "+N" on the 4th, time and ticks on the last; tap opens that item, long-press selects (selection shows them separately). Albums had only ever existed on the web. Bubble photos are now centre-cropped at the bubble's real pixel size instead of a 384 px decode stretched up. Landscape: the chat list puts search and filters in the title row, and the chat header steps aside while the keyboard is up.
- **N61 Android 1.0.14 (December 26, 2026): no flicker when sending offline, tested with screen recordings.** Checked with `adb screenrecord` and frame-by-frame diffs (a change that reverts within 250 ms counts as a flicker) instead of screenshots. Fixed: a send that found the server unreachable removed its bubble before adding it to the outbox (one blank frame), now outbox first and the sending list and outbox never show the same id twice; that fallback now uses the offline outbox instead of the old envelope queue, whose delivered messages vanished until the next reload. Queued photos/files become the sent bubble in the same frame (same list key via `bubbleKeys`), queued cards are acknowledged in place like texts, and the sending photo frame matches the sent one (220 dp, 1.2 ratio; GIFs keep their shape). A changed security code no longer gives every queued message its own failure row: they keep their clock behind the one "Tap to review" bar and go out after the review (1.0.13 failures are migrated back to waiting). Offline, Send no longer opens the security dialog. The launch window follows night mode (`Theme.Bliss`, dark `#0C1318`), so cold start no longer flashes white. Recorded on the phone: online send, server unreachable with network on (firewall rule for the app only, removed after), airplane mode, photo queued offline and sent on reconnect, star/react offline and synced, cold start offline, chats/Updates/Calls/search walk-through: no flicker found. Known: a sent message shows the server's time after reload (1:58 → 1:59).
- **N60 Android 1.0.13 (December 26, 2026): full offline use, like WhatsApp.** A persistent outbox (`OfflineOps.kt`, encrypted list in the local library, attachment bytes AES-GCM in `no_backup/outbox*`) holds texts (with effects and replies), photos, videos, files, voice notes and cards, plus star, react, pin, edit, delete, reminders and forward. Offline, a chat gets a stand-in device check (`OfflineSecurity`) so the full composer and message menu work; messages show at once with a clock (queued photos show their picture, X removes), actions apply instantly. On reconnect the outbox replays in order through the normal send path (trust on first use, then a real device check); a changed security code fails the message with a note, and reviewing the code sends it by itself. Queued items survive restarts; signing out erases them. Updates now download without asking on any connection. Battery: server probe backs off 8 s→60 s, typing/presence polling pauses offline, replay cools down 15–30 s after failures; only real connection failures (refused/unreachable/DNS/connect timeout) or a tunnel's 502/504/52x count as offline. Verified on the phone in airplane mode: cold start, queued text with clock survived a restart, star and reaction applied offline and reached the server on reconnect. Not queued: stickers/GIFs (they wait in memory), group forwards, reports.
- **N59 Android (December 26, 2026): offline-first, like WhatsApp.** Saved chats are always on (no "Offline history" toggle, no "Saving chats offline" bar, no "Offline sync paused" notice); Storage keeps the size and Clear. An unreachable server (connection failure, or a tunnel's 502/504/52x) counts as offline like no network (`Reach` in BlissApi.kt, probed every 8 s); chats open from the phone and the open chat refreshes when the server answers. Without network and without a saved home, the splash keeps trying (spinner after 2.5 s) instead of sticking. Own sent media is stored with its message, so it never downloads back. Recent media is fetched ahead in the background (photos, voice, stickers, GIFs up to 3 MB on any network; up to 25 MB on Wi-Fi; newest 40 chats). Call history, starred messages (from saved messages), the status list and viewed status photos/videos (newest 60) are kept on the phone. Offline sends wait instead of failing: the text outbox is on by default; stickers/GIFs and attachments/voice/cards show as sending and go out on reconnect. Pending: account security page and the contact list still need a connection; signing out (or a revoked session) still erases the phone's copy, as designed.
- **N59 server (December 26, 2026): rolling sessions.** Sign-ins last 180 days from last use (renewed at most daily, same cookie value), so phones are no longer signed out and wiped after 7 days. `backend/sessionrenew.go`.
- **N58 Android (December 25, 2026): status replies, text size, events, photo quality, several accounts, account reset.** Others' statuses have a reply field and six reactions (the status pauses while you type or send, then shows "Sent"); replies arrive as a status card with a tiny JPEG thumbnail that opens the status while it lasts. Settings › Chats › Text size (Small to Extra large) and Chat font (System, Rounded, Serif, Monospace) with a live preview; they apply to message text, quotes and the message box only. Events in direct and self chats (date/time pickers, all day, end, place, note) with Going / Maybe / Can't go (latest answer per person wins; RSVPs show as a small centred line), "Add to calendar" and "Ended". Photos are re-encoded as JPEG at Standard (1600 px, q80) or HD (4096 px, q92) with EXIF removed; default in Settings › Storage and data, HD switch in the photo preview, an HD badge on bubbles. Up to five accounts on one phone, each with its own session cookie, device keys, offline history, outbox, sticker cache and prefs; Settings › Accounts adds, switches (never showing the previous account's chats) and signs out; notifications follow the account on screen. Settings › Account › Reset account calls `POST /account/reset`, wipes this account's local data except its device keys and shows "Your account was reset"; a `reset` event reloads other devices. Unknown or malformed cards now show the message text instead of hiding it.
- **N58 web (December 25, 2026): status replies, text size, events, photo quality, several accounts, reset (web client).** Status viewer: reply field and six quick reactions under others' statuses; replies go to the owner's direct chat as an encrypted `status` card (quote block "Status" / "You · Status", big emoji for reactions, tap opens the status or says it expired). Settings › Chats › Text size (0.875/1/1.15/1.3) and Chat font (System/Rounded/Serif/Monospace) with a live preview, stored per device (`bliss:text-size`, `bliss:chat-font`), scaling message text, quotes, captions and the composer. Attach menu › Event (direct and self chats): `event` card bubble with date/time in the viewer's locale, place, note, Going/Maybe/Can't go (`rsvp` cards, latest answer per person wins, shown as a small centred line), counts, "Ended", and Add to calendar (.ics). Photo upload quality Standard (1600 px, q80) / HD (4096 px, q92) in Settings › Storage and data plus an HD toggle in the send preview; EXIF stripped, GIFs/transparent pictures/documents kept as they are; `hd` in the encrypted media info shows an HD badge. Settings › Accounts: up to five accounts in one browser (list with photo and unread badge, add, switch, sign out each); every request carries `X-Bliss-Account` and media/EventSource URLs `bliss_account`; switching reloads the page so no other account's data renders. Settings › Account › Reset account page (password + type RESET) calling `POST /account/reset`, then wiping this account's local data (keeping device keys) and reopening an empty chat list with "Your account was reset"; a `reset` event from another session does the same. N58 cards are validated strictly; unknown or invalid cards show the message text. Tests: `tests/n58-web.test.mjs`.
- **N58 server (December 25, 2026): several accounts and account reset.** Session slots (`backend/sessionslots.go`): one wrapper around the API mux picks slot 1–4 from the `X-Bliss-Account` header or `bliss_account` query parameter, swaps cookie `bliss_session_<n>` in as `bliss_session` and renames the session Set-Cookie on the way out; slot 0 is unchanged, invalid slots get 400 `INVALID_ACCOUNT_SLOT`, CORS allows the header. `POST /account/reset` (`backend/reset.go`, body `{"password","confirm":"RESET"}`, 204, sign-in rate-limit buckets, 403 `WRONG_PASSWORD`, 400 `CONFIRM_REQUIRED`): hides every chat's messages for the caller and takes the chat off their list (new table `chat_removals`; a newer message or starting the chat again lists it again), deletes a direct or self chat for good only when every other member already removed it, never leaves or deletes groups; deletes the caller's statuses, stickers and packs, vault, stars, reactions, reminders, scheduled, outbox, chat prefs, blocks, appearance, wallpapers, reports, transfers, private reads, recovery key, about and photo; hides their call history (`call_history_cleared`, a call row goes once both sides cleared it); keeps user, password, passkeys, recovery code, status, sessions and devices; sweeps orphaned media and sends a `reset` event. Tests in `sessionslots_test.go` and `reset_test.go`.
- **N57 (December 25, 2026): designed emails.** Every email the server sends (sign-up, verification and password-reset codes; the owner's "new request"; approved; declined) now uses one shared layout in `backend/mailtemplate.go`: Bliss logo and wordmark, a white card with a green accent, the code in a large dashed box, label/value rows for requests, a button that also renders in Outlook (VML), a safety line ("Never share this code…"), and a footer explaining why the email was sent. Table layout with inline styles, preview text, dark-mode colours, and mobile sizing. Each email is multipart/alternative (plain text + HTML), base64-encoded so no line exceeds SMTP's limit, with Date, Message-ID, Auto-Submitted and an encoded UTF-8 subject. All text is escaped by html/template. Links and the logo use `BLISS_PUBLIC_URL`, else the passkey domain, else `BLISS_ORIGIN` when it is HTTPS; without one, emails have no links. Tests: escaping, line lengths, both parts, codes, no non-HTTPS links, header injection refused.
- **N56 (December 25, 2026): Android polish (1.0.10).** Recovery "Set up" no longer opens the recovery code and key dialogs together or closes them by itself: the steps are decided once when tapped and drawn by one host at the top of the app (code, then after "I've saved it" the key, then "You're all set"); the card that launched it can disappear without closing the dialog. Opening the app shows the Bliss logo until the saved session is read, instead of flashing the sign-in form. Spinners on Sign in, Save server, Get code, Send code / Verify email, Create recovery key, Chat, and on the send button while a file or location goes out. A round spinner shows while a chat opens with nothing saved yet. Sending a photo, video, GIF, sticker, voice note or location shows its own preview at once (thumbnail, voice length or card) with a progress ring and X; after sending, the uploaded ciphertext is stored as the phone's saved copy and the still frame / GIF bytes are kept, so the bubble never downloads its own file back or shows a file name first. GIFs and your own media always load by themselves; a spinner replaces the "GIF" label while the animation loads. Composer buttons (attach, stickers, mic, send) now line up with the message box centre.
- **N55 (December 25, 2026): reliable self-update (Android 1.0.9).** "Couldn't update" came from the download being tied to the screen (leaving Bliss cancelled it and it was reported as a failure) and from a new build being published mid-download. Now the download runs in a process scope, resumes with HTTP Range after an interruption, retries (3 s, 15 s, 60 s), restarts with the server's current build if the fingerprint changes, waits for Wi-Fi unless asked (mobile data shows "Download (51 MB)"), and installs only while Bliss is on screen so Android's prompt can't be blocked. Leftover install sessions are abandoned first; failures show the reason with Try again. Update files are deleted after a successful install, after a failed one, and at start-up for anything not newer than the installed version (kept only when the person taps "not now", so the next open installs without downloading again). Battery check (batterystats since charge): Bliss's own use was ~2 mAh CPU and ~8 mAh Wi-Fi in 6.5 h, mostly today's repeated 51 MB update downloads; 103 mAh was screen time while it was open. The event stream and delivery loop already stop when Bliss leaves the screen.
- **N54 (December 25, 2026): stickers queue and open fast (Android 1.0.8).** Tapping several stickers or GIFs quickly queues them: each gets its own "Sending" bubble with its own X and they go out in order (`BlissModel.pendingStickers`, `drainStickers`; before, a tap while one was sending was dropped). The sticker tab shows the saved list from last time at once and refreshes it in the background; sticker images are kept in memory and in app-private storage (`noBackupFilesDir/stickers`), all wiped on sign-out.
- **N52–N53 (December 25, 2026): Bliss chat polish, recovery reminders, web/Android parity (Android 1.0.7).** The system account has the Bliss logo as its profile photo (`backend/bliss-avatar.jpg`, set at start-up); both apps show "Only Bliss can send messages." instead of the message box in the Bliss chat and for READ_ONLY_CHAT. New members get a "Keep a way back in" note; `GET /security` reports `recoveryCode`/`recoveryKey`, and both apps show a reminder card (Set up / Later for 7 days) until both are saved. Web gained Approve/Decline buttons on account requests, Unread and Groups chat filters, recovery-code status. Android gained recovery-code creation, recovery-key create/replace/turn off (byte-compatible with the web, tested against WebCrypto vectors), passkey list/remove, email verification, tappable links and link previews (unencrypted messages only, as on web). Still web-only: sticker packs, Vault, device transfer, voice transcripts, accent colour/text size/emoji pack, global wallpaper, notification sounds. Still Android-only: encrypted offline history cache, update check.
- **N51 (December 25, 2026): stickers and GIFs send like messages; faster composer (Android 1.0.6).** Tapping a sticker or GIF shows "Send this sticker?" with a large preview (Send, Cancel, and Delete for saved stickers); Settings › Chats › Confirm stickers and GIFs turns it off. A "Sending" bubble appears in the chat at once, before the sticker is fetched, with an X that stops it (`BlissModel.pendingSticker`, `stopSending`). The sticker tab has Recent and Most used sections, kept per account on the phone and wiped on sign-out (`StickerUsage.kt`). Opening a chat now shows the full composer at once (emoji, stickers, effects, typing); only Send, attach and voice wait for the encryption check.
- **N49 (December 25, 2026): update check and Android passkeys.** Settings → App updates shows the installed version and checks the server on tap (production builds). The Android login has "Sign in with a passkey" and Settings → Account → Passkeys saves one through Android's Credential Manager. Server config (`~/.config/systemd/user/bliss.service.d/passkeys.conf`): `BLISS_PASSKEY_RP_ID=chat.sirajudheen.dev` and `BLISS_ANDROID_ASSETLINKS_SHA256` = the release key; passkeys therefore work on chat.sirajudheen.dev and in the app, not on the Tailscale address. Released as 1.0.4 (48).
- **N48 (December 25, 2026): sign-in capacity and password strength.** Password checks (bcrypt cost 12) get one slot per CPU (4 on the server) instead of 2, and a request waits up to 5 s for a free slot instead of failing at once, so a flood no longer shuts everyone out. Sign-up and password reset refuse easily guessed passwords (`backend/passwords.go`: a list of the most common ones, a repeated character, simple sequences, the email's own name), answering `WEAK_PASSWORD`. Guessing limits stay: 10 wrong passwords per account per visitor and 100 per account per 15 minutes, 30 sign-in requests per visitor (IPv6 per /64) per 15 minutes; a per-account daily cap was left out on purpose because it would let a stranger lock an account for a day.
- **N47 (December 25, 2026): the Android app updates itself.** Each time the production app comes to the front (at most every 30 minutes) it reads `GET /api/platform`, and if the server offers a higher version code it downloads `/download/bliss.apk` in the background, checks its size and SHA-256 against what the server announced, and installs it with Android's PackageInstaller (`Updater.kt`, bar at the top while it works). Android refuses an update signed with a different key. The first update asks the person to allow "Install unknown apps" for Bliss and to confirm; after that Bliss is the installer of record, so on Android 12+ updates install without a prompt. Dev builds (`AUTO_UPDATE=false`) never update themselves. Installs of 1.0.0 have no updater: install 1.0.1 or newer once by hand.
  - **Releasing:** bump `versionCode`/`versionName` in `native-android/app/build.gradle.kts`, build with `./gradlew.bat :app:assembleRelease -PblissProduction` (needs `native-android/keystore.properties`), then `scripts/publish-android.sh native-android/app/build/outputs/apk/release/app-release.apk`. The script checks the package and the signing key, uploads to `~/bliss/bliss.apk` and writes `~/bliss/bliss.apk.version` as `"<name> <code>"`; the server adds the code and SHA-256 to `/platform`.
- **N46 (PR #45, deployed December 25, 2026): sign-up fixes and security hardening.** A reload during sign-up returns to the code step (the password is asked again, never stored); asking again within a minute continues with the code already sent; code emails retry once with a 20 s deadline, and failures are logged with a masked address. Hardening from two code reviews (access control, input handling): login and reset limits per email and visitor, so strangers cannot lock accounts; the Bliss chat is read-only by allow-list; passkey sign-in refuses waiting and banned accounts; groups cannot add waiting, banned or system accounts; registration refuses `.invalid` addresses and names with control or bidi characters and pauses at 25 waiting requests; code emails are capped per address per day and per hour overall; IPv6 visitors are counted per /64; link previews never fetch this machine's own addresses.
  - **Known, not fixed:** the 2 shared sign-in slots and 2 attachment slots can be kept busy by a determined attacker (denial of service, no data exposure); Cloudflare sends `Strict-Transport-Security: max-age=0` (turn HSTS on in the Cloudflare dashboard); the old quick-tunnel service `bliss-tunnel` still runs but its address is refused by Bliss; several other services (homebase, Memos, wabot, signalhunter, AdGuard) listen on the LAN; MQTT requires a password.
- **N45 (PRs #42 and #43, deployed December 25, 2026): real visitor addresses behind the tunnel, and a new landing page.**
  - Rate limits (sign-in, registration, reset, admin login) now use `CF-Connecting-IP` (`backend/clientip.go`), trusted only for requests from this machine (the tunnel or Tailscale serve), so one visitor can no longer lock out everyone on the public address. Requests from other machines keep their own address.
  - `/` shows the landing page in phone browsers (it used to jump to sign-in on any narrow screen); only the Android app and installed web apps skip it (`skipsLanding` in `src/lib/platform.ts`).
  - Landing redesign (`src/pages/Landing.tsx`): download-first hero with an animated phone preview, features, privacy, how joining works (owner approval), a download section with a QR code for desktop visitors, FAQ and footer. Checked on the phone at chat.sirajudheen.dev.
- **N44 (PR #40, deployed December 25, 2026): production Android app 1.0.0 and a download on the landing page.**
  - Build: `./gradlew.bat :app:assembleRelease -PblissProduction` (run in `native-android`). App id `app.bliss.messenger`, version 1.0.0 (code 44), R8 on, the server `https://chat.sirajudheen.dev` built in, so a fresh install opens straight to sign-in. Without `-PblissProduction` the build stays the dev copy.
  - Signing: RSA 4096 key valid to 2056, SHA-256 `2D:20:11:FD:A7:E1:68:1C:9C:36:8C:9B:CA:F5:38:A9:D4:C6:C9:16:58:58:09:1D:FD:C9:BA:4B:E0:64:76:9C`. It lives outside the repo in `C:\Users\munna\.bliss-release\` (copy `keystore.properties` into `native-android/` to build), backed up in `~/bliss-backups/android-signing/` on the server. Every future update must be signed with this key, or Android refuses to install it over the old one. A production build with no key fails on purpose.
  - Download: put the APK at `~/bliss/bliss.apk` and the version in `~/bliss/bliss.apk.version`. The server serves it at `/download/bliss.apk` (never cached), `GET /platform` reports it, and the landing page shows "Download for Android" only when it is there.
  - Latency measured live: through the domain (Cloudflare, Kannur) about 300 ms for a cold connection and about 21 ms per request once connected; Tailscale 60 ms / 5 ms; LAN 21 ms / 2 ms. The 51.5 MB app downloads in about 13 s.
  - Open: passkeys still bound to the Tailscale host; assetlinks still lists the debug key and the dev package (`BLISS_ANDROID_PACKAGE`, `BLISS_ANDROID_ASSETLINKS_SHA256`); push notifications need a Firebase client for `app.bliss.messenger`; no TURN relay for calls.
- **Public address (December 25, 2026): `https://chat.sirajudheen.dev`.** A Cloudflare named tunnel `bliss` runs on the server as the user unit `bliss-domain.service` (`cloudflared tunnel run --token-file ~/bliss/tunnel-token`); nothing on the router, no static IP needed. Cloudflare routes the hostname to `https://192.168.1.230:8090`. The origin is allowed in `~/.config/systemd/user/bliss.service.d/zz-bliss-origins.conf` (previous copy in `~/bliss-backups/`). The record is on the `sirajudheen.dev` zone; its other records are untouched. Tailscale and the old quick tunnel are unchanged.
  - **Open:** passkeys are still bound to the Tailscale host (`BLISS_PASSKEY_RP_ID`); sign-in rate limits see every tunnel visitor as one address (the server reads `RemoteAddr`, not `CF-Connecting-IP`); calls have no TURN relay; the Android build still defaults to the Tailscale address.
- **N43 (branch `feature/n43-platform`, PR #38, December 25, 2026; NOT deployed yet): platform owner, approval, bans, maintenance.**
  - **Owner:** the first account on the server owns the platform (on the live server that is the earliest existing account; the others stay active). Stored in the new `platform` table.
  - **Approval:** every later registration is `pending` (table `account_status`; no row means active). The owner gets the request in the read-only **Bliss** chat with Approve / Decline (Android), on the admin page, and by email when mail is set up. A declined account is removed so the email can ask again. The person gets a "Welcome to Bliss" note in their own Bliss chat, and an email.
  - **What a blocked account sees:** `403 ACCOUNT_PENDING` or `403 ACCOUNT_BANNED` (with the owner's reason) on every signed-in route and at login. Android shows one full page (`Platform.kt` `GatePage`); the web uses `/banned` for both.
  - **Maintenance mode:** `503 MAINTENANCE` with a message and optional end time for everyone but the owner; `GET /platform` is public. Android and web show a maintenance page that re-checks every 20 s and returns by itself.
  - **Admin service:** a second listener in the same process, `BLISS_ADMIN_ADDR` (default `127.0.0.1:8091`, `off` disables). Owner email + password only. Approvals, ban / restore with a reason, maintenance on / off. Reach it with `ssh -L 8091:127.0.0.1:8091 sirajju@192.168.1.230`, then open `http://localhost:8091`.
  - **Email:** `~/bliss/bliss-mail.json` (`Host`, `Port`, `From`, `Username`, `Password`). Note: while this file exists, registration requires an emailed code, so wrong credentials block sign-ups. On December 25 Gmail rejected the supplied app password (535), so the file is parked as `bliss-mail.json.disabled`.
  - **Not done yet:** Approve / Decline buttons in the web chat (the web shows the request as a system line; use the admin page); owner transfer; a Bliss-chat broadcast to everyone; checking the Bliss chat and the three pages on the phone, which needs the deploy.
- **N42 (PR #37, merged December 25, 2026): fewer loaders.** Settings, Notifications and Profile open from the saved copy at once and refresh quietly. After the chat list loads and nothing heavy is running, settings, profile and status updates are preloaded. Updates keeps its last list. Progress bars appear only after about 450 ms (`SlowLoader`).

- **N41 (branch `android/n41-smooth`, December 25, 2026): speed and motion.**
  - **R8 is on for release builds** (`native-android/app/proguard-rules.pro`). Libraries are optimised; the app's own classes are kept as written because the offline cache stores them by field name. Measured on the Xiaomi M2101K7AI: cold start 1747 → 720 ms; opening a chat, worst 1% of frames 150 → 36 ms; chat scroll worst 1% 57 → 42 ms; APK 57.6 → 51.5 MB. Checked after the change: login session, encrypted send, a voice call ringing and ending, Updates, Calls, Settings, stickers.
  - **Page transitions** (`Motion.kt`): going into a chat, Settings, Profile or Backup slides the page in from the right; Back slides it away while the previous page eases back in. The three bottom tabs cross-fade.
  - **Lists:** chat rows glide to their new position when a chat moves up; a new message fades in (bubbles never move on their own, so the keyboard can't make them drift).
  - **Small motion:** the send button, the jump-to-latest button and unread badges pop in; the line under the chat name cross-fades between online, "Typing…" and "Recording audio…"; a light haptic tick on send.
  - **Fix:** a sticker or GIF as the last message now previews as "Sticker" / "GIF" in the chat list and in forwarding, not "📷 Photo".
  - **Still open:** Back to the chat list still has one or two slow frames (about 80 ms) while the list is rebuilt. The emoji panel still appears without a slide, on purpose: animating it fought the keyboard hand-off.

- **N40 (branch `android/n40-server`, December 25, 2026; needs the N40 server):**
  - **GIFs** play by themselves, muted, once each time the bubble comes on screen (WhatsApp's rule). When one ends it rests on its last frame with a "GIF" badge, and tapping the badge plays it again. Scrolling away and back plays it again. The cache is cleared on logout.
  - **"Recording audio…":** while you record a voice note, the other person's header (Android and web) says "Recording audio…" instead of "Typing…". The server's `PUT /chats/{chat}/typing` takes an optional `"activity": "typing"|"recording"`, and `GET` returns `activity`. Older clients still work.
  - **Call previews:** the chat list now sends `lastOwn` (whether the last message is yours), so call previews always know whether you missed the call or placed it. The old guess from `incoming` is kept as a fallback for older servers.
  - **Text status colours and fonts:** in the composer, "T" cycles 5 fonts and the palette button cycles 10 backgrounds. They are stored inside the encrypted status payload as `bg` and `f` (indexes shared with the web, `src/lib/status-media.ts`), so no server change was needed. Older clients show the default look.
  - **Import stickers from WhatsApp:** Stickers tab › "Import from WhatsApp" opens the system folder picker at `Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers`. Every `.webp`/`.png` is converted to a PNG of 64–512 px and saved to your library. Animated stickers are kept as their first frame (the server stores only static PNGs). Duplicates are skipped and the 120-sticker limit is respected. A summary line reports the result, for example "Imported 6 stickers · 2 already saved". Tested on the phone with sample stickers (WhatsApp isn't installed there).
  - **Remove a saved sticker:** long-press it, then Remove.
  - **Typing-indicator setting:** checked in the code. With it off, typing is never sent, and the setting is read each time a chat opens.
  - **Still to check (needs the second account or incoming media):** incoming document cards and caption/time alignment, landscape on the attachment preview, view-once and media viewers, and real video thumbnails.

- **Native Android N34 (branch `android/n34-ux`, December 24, 2026):** WhatsApp-style pages, built and checked with Paparazzi screenshot tests because no phone or emulator was available. **Nothing in N34 has been tried on a phone yet.**
  - **Chat list:** green "Bliss" title with a ⋮ menu (New chat, Starred, Reminders, Switch conversation, Settings); a pill search bar; All / Unread N / Groups chips; long-press for chat options (the row chevron is gone); a new-chat FAB.
  - **Bottom tabs:** Chats (unread count) / Updates / Calls. Updates and Calls now show in place as tabs instead of floating panels. The "Status updates" row in the list is gone.
  - **Profile:** 150dp photo with a green camera badge (Gallery / Remove sheet); Name, About, Phone, Location rows with a pencil. Each opens a bottom sheet that saves straight away. Email is read-only.
  - **Privacy:** "Who can see my personal info" rows (Last seen and online, Profile photo, About), each opening a My chats / Nobody page. Also: Read receipts and Typing indicator switches; Blocked contacts list (tap to unblock); App lock; Linked devices page with Unlink; and Storage on this phone (offline history) as a sub-page.
  - **Notifications:** Background alerts switch with a plain explanation; Messages and Calls sections of channel rows with descriptions and a Test button.
  - **Conversation:**
    - Opens at the first unread message under an "N unread messages" divider.
    - The reply quote and the edit header sit inside the input pill.
    - Starred messages show a filled star; disappearing messages show a timer icon beside the time.
    - The effects menu no longer jumps when "Clear" appears.
  - **N35 (same day):** notices are a floating snackbar that hides after 4 seconds (8 with a Retry button) and no longer push the page down. Chat list dates read Yesterday, the weekday, then a short date. Contact info has a "Starred messages" row and a full-screen photo viewer. Unused `SettingsHeading`, `QuickPreference`, `StatusShortcut` and `ProfileValue` are removed.
  - **N36–N37 (December 24):**
    - CI icon check fixed.
    - Sign-out now clears decrypted previews, effect and gift history, recent emoji and leftover media files.
    - The phone links its encryption keys automatically at sign-in.
    - Pre-link messages fold into one note.
    - "Forwarded" works on the web, in both directions.
    - Full-page Message info, Send contact, group-forward review, Server and Contact-notifications pages.
  - **N39 (December 24, voice notes and GIFs, tested on the same Xiaomi):**
    - **Voice notes work like WhatsApp's.**
      - Hold the mic to record and release to send. It sends at once; there is no "Send recording" step.
      - Slide left to cancel. Slide up onto the lock to record hands-free, with a live waveform, Discard, Pause/Resume and Send.
      - A quick tap shows "Hold to record, release to send"; anything under 0.7 s is discarded.
      - The limit is 15 minutes (it was 60 seconds).
      - The mic is excluded from the system back swipe. If the system takes the touch, the recording is discarded, never sent.
      - Playing a voice note keeps the mic available, and recording stops playback.
    - **Voice bubble**
      - Layout: play/pause, a real waveform that fills as it plays (tap or drag to seek), the length, which turns into the position while playing, and the time and ticks on the same line.
      - The sender's photo carries a mic badge. While playing, a 1× / 1.5× / 2× speed pill takes its place.
      - Shared audio files get a headphones badge instead.
    - **Web parity:** Android now reads and writes the envelope's `d` (duration in ms) and `wf` (64-bar base64url waveform), the same fields the web client uses, so voice notes look the same on both. Forwarding keeps them. Malformed values are ignored, not fatal. Voice notes are named `voice-YYYYMMDD-HHMMSS.m4a`.
    - **GIFs are on:** a GIPHY key is configured on the server in `~/bliss/bliss-gif.json` (mode 600, not in the repo). Trending, search-as-you-type and send work on the phone.
    - **Panel fixes**
      - The GIF search box no longer closes the panel when its keyboard opens.
      - The panel keeps the keyboard's full height. Before this, a frame of the keyboard's closing animation could leave it a few pixels tall.
      - The panel is capped at 45% of the screen (36% in landscape), so the chat stays visible.
  - **N38 (December 24, tested on a rooted Xiaomi M2101K7AI, Android 15):**
    - Back from Profile, Privacy, Notifications, Backup and Offline history returns to Settings (and to the Settings sub-page you came from), not to the chat list.
    - Account → Linked devices opens straight on the device list; Back returns to Account. Devices are listed with "This phone" first, then by last use.
    - The profile photo sheet has a Camera option; it asks for the camera permission, and the capture is deleted after upload.
    - Call events read like WhatsApp: "Missed video call", "Video call · No answer", "Incoming voice call". In a chat they show as a row with an icon (red when missed) and the time.
    - Calls tab looks like WhatsApp's: photo, name (red for a call you missed), a green or red arrow for the direction, "Yesterday, 10:57 PM" times, a plain call-again icon, and All/Missed chips instead of a second ⋮ menu.
    - Updates tab rebuilt like WhatsApp's: "My status" with a + badge (a green ring while live), "Recent updates" with ringed photos and times, and pencil/camera buttons. Posting happens in a full-screen composer (coloured page for text, photo with a caption bar) with "Choose who can see it" and a round send button. Updates open full screen with a 5-second progress bar, the poster's photo and time, and Delete on your own.
    - The reminders/outbox notice is a quiet row ("1 reminder due · View") in the chat list only, with correct plurals. It no longer shows on every page.
  - **Screenshot tests:** `./gradlew.bat --no-daemon -q :app:recordPaparazziDebug` renders `app/src/test/java/app/bliss/mobile/snap/*` to `app/src/test/snapshots/images/*.png` (profile, privacy ×3, notifications, chat list, conversation, contact card). `BlissModel.preview(screen)` sets state for these tests only.
- **Native Android N33 (branch `android/n33-ux`, December 23, 2026):** a WhatsApp-parity pass, tested on a real phone (Xiaomi, Android 15) against the live server.
  - **Composer:** the emoji, GIF and sticker panel docks where the keyboard is and stays open across picks. Editing happens in the composer under an "Edit message" bar.
  - **Messages:**
    - 1–3 emoji show large; stickers send on tap with no bubble.
    - Gift messages unwrap, and effects can play automatically.
    - Long-press opens the selection bar and a floating reaction bar.
    - WhatsApp-style quotes, document and contact cards, and a "Forwarded" label (an encrypted `fw` payload flag).
    - "Edited", pin and star marks sit beside the time.
    - "You deleted this message"; messages sent before this phone was linked show as a quiet note.
  - **Attachments:** a WhatsApp-style attachment sheet, the system photo picker, and a full-screen preview with caption and multi-send.
  - **Actions:** WhatsApp's delete dialog; a full-page "Forward to" with several chats (the current chat included); "Pin message?" and a pinned banner under the header.
  - **Pages:** Message info and Contact info are full pages (centred photo, Audio/Video/Search tiles, media strip). Settings is rebuilt as Account / Privacy / Chats / Notifications / Storage and data / Lists.
  - **Fixes:** read receipts are sent for messages this phone can't decrypt, so unread badges clear. The Privacy page no longer fails on servers without `/api/android/push`. Long-pressing a document no longer opens Save.
  - **Server merge (deployed):** merge commit 90578c2 brings `phase8b-effects-gifts` into this branch, keeping `development`'s durable outbox and `clientId` validation. Deployed to 192.168.1.230 on December 23, 2026 (backup `~/bliss-backups/20261223-172301-pre-n33-merge`).
  - **Still to do (full checklist under [Pending work](#pending-work)):**
    - (Done in N39) Voice notes tested; GIFs enabled.
    - Not yet tested: view once, in-chat video playback, camera, location, calls, receiving a gift.
    - The Profile page and the remaining Privacy sub-pages need WhatsApp-style restyling.
    - Chat list bottom tabs (Chats, Updates, Calls) and filter chips.
    - Link new phones automatically on first login.
    - Message info and the forward picker could show more WhatsApp detail.
    - The fx menu moves when "Clear" appears.

- **Native Android:** [N32](../native-android/README.md#n32-offline-history) includes encrypted messaging, groups, calls, status, media, backups and search. Emulator comparisons include the list, conversation, contact details, profile, settings, call history, status and group administration. Keyboard behavior, physical-device acceptance, additional states and production release remain pending.

- **Live:** everything on `development` through Phase 8 runs on `192.168.1.230:8090` and over Tailscale. Every phase PR through #24 is merged into `development`.
- **Done so far:** hosting; deletion; media and albums; themes; reactions and stickers; blocking, disappearing and view once messages; end-to-end encryption for text and media with a recovery key; contact info; archive, mute, pin and unread; starred messages and message info; location and contact cards; chat export and backup.
- **Last deployed:** Phase 8 (PR #24) added message formatting and Markdown, 16 text styles and 14 send effects (party popper included), sticker reactions, WhatsApp sticker imports, right-click message menus, time and ticks at the end of the last line, a multiline composer with a compact attach menu, and a deeper dark theme.
- **Before that:** Phase 7f polished the UI: Bliss branding everywhere (the old "Whatsapp" name and logo are gone), an honest landing page, a welcome screen with a getting-started checklist, and tidier phone layouts (PR #22).
- **Earlier fix:** a view once photo sent within a minute of other photos was pulled into an album and showed as a broken image. It now always gets its own "Tap to view" bubble (PR #21).
- **New in source:** installable app shell and offline reconnect, notification badges and a local display test, call history and optional TURN credentials, 24-hour encrypted text updates, passphrase-protected read-only ZIP imports, QR safety numbers and device-change checks. See [setup and limitations](../backend/README.md).
- **Before deployment:** configure the optional TURN relay and backup destination, test on real phones and verify provider delivery. The scheduled backup is opt-in. ZIP imports never add messages to the live conversation.
- **On hold (by request):** group features: mentions, polls, invite links, admin-only messaging, member approval, group calls, sender keys.
- **Needs you:** testing on real phones, and deciding if and when `development` should be promoted (`main` is left untouched).

---

## At a glance

| Phase | Theme | PR | Status |
|---|---|---|---|
| Hosting | Serve behind Tailscale HTTPS, start on boot | #5 | Merged, live |
| 0 | Foundation: typed live events, attachments on disk | #6 | Merged, live |
| 1 | Delete for everyone / for me, 24 h restore, purge | #7 | Merged, live |
| 2 | Inline photos, videos, voice notes, albums, viewer, link previews | #8 | Merged, live |
| 3 | Themes, accent colours, wallpapers, photo privacy, group photos | #9 | Merged, live |
| 4 | Reactions, stickers, GIFs | #10 | Merged; reactions and stickers live, external GIF search on hold |
| 5 | Blocking, disappearing messages, view once | #11 | Merged, live |
| 5 polish | Phase 5 UI matched to the app after a browser review | #12 | Merged, live |
| 6 | End-to-end encrypted message text | #13 | Merged, live |
| 6b | End-to-end encrypted media | #14 | Merged, live |
| 6c | Recovery key for older messages, verified badge | #15 | Merged, live |
| 7a | Contact info (view a friend's profile) | #16 | Merged, live |
| 7b | Archive, mute, pin, mark unread | #17 | Merged, live |
| 7c | Starred messages, message info | #18 | Merged, live |
| 7d | Share a location or contact card | #19 | Merged, live |
| 7e | Chat export and backup | #20 | Merged, live |
| Fix | View once media no longer joins albums | #21 | Merged, live |
| 7f | UI polish, branding, welcome | #22 | Merged, live |
| 8 | Messaging polish: formatting, text styles and effects, sticker reactions and imports, dark theme | #24 | Merged, live |
| 7 | WhatsApp feature parity | — | Planned |

All work goes to the `development` branch. `main` is kept as the original design reference and is never pushed to.

---

## Where it runs (last documented deployment)

- **Server:** Ubuntu machine on the LAN (`192.168.1.230`), running as a systemd **user** service `bliss` that restarts automatically and starts on boot.
  - Binary: `~/bliss/bliss`
  - Database: `~/bliss/bliss.db` (SQLite, WAL mode)
  - Media files: `~/bliss/media/`
- **Access:** HTTPS on port 8090, on the LAN address and through `tailscale serve`. Extra allowed origins come from `BLISS_EXTRA_ORIGINS` (PR #5).
- **Source build tree on the server:** `~/bliss-src`. Go (`/usr/local/go/bin`) and Node 22 (`~/.local/opt/node/bin`) are installed only there.
- **Backups:** `~/bliss-backups/<timestamp>-pre-<phase>/` contains the old binary and `bliss.db*`. One is taken before every deploy with the service stopped:

| Backup | Taken before |
|---|---|
| `20261218-062513-pre-phase0` | Phase 0 |
| `20261218-072702-pre-phase1` | Phase 1 |
| `20261218-080619-pre-phase2` | Phase 2 |
| `20261218-090812-pre-phase3` | Phase 3 (copied while running; integrity check passed) |
| `20261218-092649-pre-phase4` | Phase 4 |
| `20261218-095537-pre-phase5` | Phase 5 |
| `20261218-101222-pre-phase5-polish` | Phase 5 polish |
| `20261218-103052-pre-phase6` | Phase 6 |
| `20261218-110131-pre-phase6b` | Phase 6b |
| `20261218-112312-pre-phase6c` | Phase 6c |
| `20261218-114354-pre-phase7a` | Phase 7a |
| `20261218-115927-pre-phase7b` | Phase 7b |
| `20261218-121015-pre-phase7c` | Phase 7c |
| `20261218-122613-pre-phase7d` | Phase 7d |
| `20261218-124004-pre-phase7e` | Phase 7e |
| `20261218-124852-pre-fix-viewonce-album` | View once album fix |
| `20261218-140446-pre-phase7f` | Phase 7f |
| `20261219-132238-pre-phase8` | Phase 8 (also first deploy of 7g–7j) |

**Rolling back:**
1. `systemctl --user stop bliss`
2. Copy `bliss` and `bliss.db*` back from the backup folder into `~/bliss/`.
3. `systemctl --user start bliss`

Database migrations only ever add things, but an older binary won't know about the new columns.

---

## What each phase delivered

### Hosting (PR #5)
- `BLISS_EXTRA_ORIGINS`: a comma-separated list of extra exact origins, so the app works behind a TLS reverse proxy such as `tailscale serve`.
- Invalid entries stop startup (fail closed).
- `BLISS_APP_ORIGINS` (December 20): exact native app origins, e.g. the Capacitor Android app `https://localhost`. These get credentialed CORS and `SameSite=None` session cookies; it is opt-in and fails closed. See `docs/ANDROID.md`.
- The systemd user unit and Tailscale setup are documented in `backend/README.md`.

### Phase 0: foundation (PR #6)
- **Typed live events:** `/events?v=2` streams `message` events (`new`, `edit`, `delete`, later `restore`, `hide`, `react`). Each carries the message as that viewer sees it, so the open chat updates in place instead of refetching.
  - Every stream is capped at 32 queued events plus one coalesced "change" flag, so writers never block.
- **Single message query:** `loadMessages` serves both history and events.
- **Attachments on disk:**
  - Files are stored in a `media` table (owner, sniffed MIME type, size, SHA-256), with random file names under mode 0600.
  - Uploads are written to a temp file, fsynced, and renamed before the database commit.
  - Downloads support range requests.
  - Existing database BLOBs were migrated to files; the live database shrank from 3.1 MB to 241 KB.
  - A janitor removes orphaned files.

### Phase 1: deletion (PR #7)
- **Delete for everyone:** the sender has 60 h after sending. Everyone then sees a tombstone ("You deleted this message").
- **Delete for me:** anyone, any time; the message is hidden only for that person.
- **Restore:** within 24 h of deleting. The message comes back labelled "restored".
- **Purge:** after the restore window the janitor permanently erases the text, attachment file, pins, bookmarks and reply link. SQLite runs with `secure_delete`, and the WAL is checkpointed.
- **Moderation removals** are labelled "removed by an admin" and can't be restored.

### Phase 2: media (PR #8)
- **Photos:** inline at their true shape, with a blurred placeholder until they load.
- **Albums:** photos and videos sent within a minute are grouped.
- **Videos:** play inline, with a poster and duration.
- **Full-screen viewer:** swipe, zoom, pan and a thumbnail strip.
- **Voice notes and audio:** waveform, playback speed.
- **Documents:** shown as cards.
- **Composer:** multi-select and paste.
- **Previews are made in the sender's browser** (thumbnail, placeholder, waveform). The server checks them but never decodes or transcodes media.
- **Media is served inline only for safe types**, with `nosniff`, a sandboxing CSP, and revalidation so deleted media stops loading from cache.
- **Link previews** are fetched by the server with SSRF hardening:
  - addresses are checked at connection time;
  - private, loopback, metadata and CGNAT addresses are blocked;
  - ports 80/443 only;
  - size and time limits apply;
  - images are re-encoded.
- Deferred: PDF first-page thumbnails.

### Phase 3: themes and photos (PR #9)
- **Settings → Theme:**
  - light, dark or system;
  - six accent colours;
  - three text sizes;
  - wallpapers: an original doodle pattern, colours, gradients, up to 6 of your own pictures, or none, with a dim slider for dark mode.
- **Per-chat wallpaper.** (Since Phase 5 polish this is under the chat's ⋮ menu.)
- **Sync:** settings follow the account across devices.
- **Profile-photo privacy:** "People I chat with" or "Nobody".
- **Group photos:** set by admins.
- **Server checks:** strict allowlists (CSS injection is rejected). Uploaded pictures are re-encoded, which strips EXIF and location.

### Phase 4: reactions, stickers, GIFs (PR #10)
- **Reactions:** one per person per message, as in WhatsApp. Chips show the counts and who reacted, and update live. Pill order is the order reactions were added (fixed in #12 by using millisecond timestamps).
- **Stickers:**
  - a built-in "Blip" pack of 12 original drawings;
  - make your own from any picture;
  - save stickers that others send you.
  - They're PNG, re-encoded on the server, with a maximum of 120 per user.
- **External GIF search was enabled by the owner on December 24, 2026 with a GIPHY key** (server file `bliss-gif.json` next to the database, never committed). The caveat below still applies and is the owner's call: [Tenor sunset its third-party API](https://support.google.com/tenor/answer/10455265?hl=en_SG), and [GIPHY's standard integration rules](https://developers.giphy.com/docs/api/best-practices/) do not allow the server proxy and stored media copies used by this prototype.
- A future keyless option is a small, locally bundled and attributed animation pack sent through normal attachments. It is not implemented; PWA, offline behavior and notifications remain the priority.

### Phase 5: privacy controls (PR #11, polished in #12)
- **Block / unblock (direct chats):**
  - Neither side can message, call, react or send media to the other.
  - The blocked person can't see the blocker's photo or online status.
  - The composer is replaced by an Unblock banner.
  - Settings → Privacy lists blocked contacts.
  - It's enforced on the server for every sending route.
- **Disappearing messages:** 24 h, 7 days, 90 days or off, per chat (admins only in groups).
  - A database trigger stamps the expiry time on every new message.
  - Expired messages vanish from screens on time and are erased by the janitor within a minute.
  - A chat notice announces each change.
- **View once:** for one photo or video. It opens only in the Android app: the web can send one but shows "Only available in the Android app", and the server refuses browsers (`VIEW_ONCE_APP_ONLY`) before the opening counts.
  - No thumbnail, size or original file name is stored.
  - The normal media and download routes refuse it.
  - It opens once, full screen, and is then marked "Opened".
  - The file is deleted once everyone has opened it, or after 14 days.
- **Phase 5 polish (#12), after a headless-browser review in dark mode, light mode and at 390 px:**
  - ⋮ is now the last header icon and holds Wallpaper, Disappearing messages and Block.
  - Notices became neutral cards.
  - The timer dialog uses the same radio rows as Privacy.
  - View-once messages look like document cards.
  - The blocked banner and Unblock link use the app's colours.
  - Photos no longer overflow on phones.
  - The browser's default focus rings were replaced with the app's colours.

### Phase 6: end-to-end encrypted message text (PR #13)
- **Devices:**
  - Every browser creates two P-256 key pairs: ECDH to receive, ECDSA to sign.
  - The private keys are non-extractable and live only in that browser's IndexedDB.
  - The browser registers its public keys with `POST /devices`, up to 10 active devices per user.
- **Sending:**
  1. A random AES-256-GCM key encrypts `{t: text}`, bound to the chat and the sender device.
  2. That key is wrapped for every active device of every participant (ephemeral ECDH → HKDF-SHA256 → AES-GCM).
  3. The whole envelope, including the key list, is signed.
  - This uses only WebCrypto, with no new dependencies.
- **What the server checks:**
  - the envelope's shape;
  - that the sender device is the caller's and is active;
  - that every recipient device belongs to a current participant;
  - that the sender's own device is included.
  - It stores `body = ''` plus the envelope.
- **When a chat switches on:** automatically once every member has a device. From then on, plain text is refused (`E2EE_REQUIRED`), so the server can't downgrade the chat.
- **Covered:** sends, edits, replies (the quote is decrypted too), forwards (re-encrypted for the target chat), chat-list previews, and live events.
- **What changes in encrypted chats:**
  - search runs locally over the loaded messages;
  - link previews are off;
  - reports store the text the reporter saw, labelled as such.
- **Safety numbers:** ⋮ → Encryption shows a 60-digit number per person, with "Mark as verified". A warning appears if the number changes. Linking or unlinking a device posts "X's security code changed".
- **Settings → Privacy → Linked devices** lists the account's browsers, with Unlink.
- **Verified with two separate browser profiles:**
  - each read the other's messages;
  - the database held only ciphertext;
  - both computed the same safety number.

### Phase 6b: end-to-end encrypted media (PR #14)
- **Every attachment in an encrypted chat is encrypted in the sender's browser:** photos, videos, voice notes, files, stickers, GIFs and view-once media.
  - Each file gets its own random AES-256-GCM key; its thumbnail is encrypted separately.
  - The key, real file name, type, size, dimensions, duration, waveform and blurred preview go inside the signed message envelope (`f`).
  - The server stores opaque bytes (`application/x-bliss-e2ee`, named `encrypted`) and an empty message body. A swapped file fails decryption.
- **Server:**
  - `POST /chats/{chat}/blobs` stores an encrypted upload as pending: it counts against the 512 MiB quota, at most 24 can be pending per user, and unclaimed ones are swept after an hour.
  - `POST /chats/{chat}/messages` takes `"media": {file, thumb, kind, viewOnce}` with the envelope and claims the caller's own pending blobs.
  - The media and view-once routes serve encrypted files as `application/octet-stream`. View once still opens one time per recipient, and the file is deleted afterwards.
  - Plain uploads, stickers and GIFs are refused with `E2EE_REQUIRED` once a chat is encrypted.
  - The dormant external adapter was designed to let the sender fetch a GIF and encrypt it before sending. This does not hide the provider fetch from the server, and is not a supported setup.
- **Browser:**
  - Tiles, albums, the viewer, video, voice notes, stickers, GIFs and view once decrypt into object URLs. Downloads save the decrypted file under its real name.
  - Forwarding decrypts and re-encrypts for the target chat. Saving a received sticker decrypts it first.
  - Chat-list previews and reply quotes ("📷 Photo", "🎤 Voice message", "📄 name") come from the envelope.
  - Editing a caption keeps the file details.
  - Files this browser can't decrypt show an explanation.
- **Verified with two browser profiles:**
  - Asha sent a photo, a document, a view-once photo and a sticker; Ben's browser displayed, opened and downloaded all of them.
  - Every stored file starts with random bytes; the document text and the file names appear nowhere in the database or on disk.
  - The view-once file was deleted after Ben opened it.

### Phase 6c: recovery key and verified badge (PR #15)
- **Settings → Privacy → Recovery key** lets a newly linked browser read messages and files sent before it was linked.
  - Creating a key makes an extra recipient "device" in the browser. Its private key is sealed with a 24-character recovery code (Crockford base32, 120 bits; PBKDF2-SHA256 with 300,000 rounds; AES-GCM bound to the user) and stored on the server.
  - The code is shown once, with Copy and "I've saved my recovery key"; it never leaves the browser.
  - Every message and file is then also encrypted to the recovery key, with no change to the envelope format.
  - On a new browser, "Enter key on this browser" unlocks everything sent since the key was made, and the open chat re-decrypts. Case, spaces, dashes, O/0 and I/L/1 are forgiven. Locked messages point to this setting.
  - The recovery key can't send: its signing key is discarded and the server refuses it as a sender.
  - Replace and Turn off retire it, and unlinking it removes the sealed key. Creating, replacing or removing it posts "security code changed", because the safety number includes it, so a server-added key can't hide.
  - API: `GET`/`PUT`/`DELETE /e2ee/recovery`; column `user_devices.backup`; table `key_backups`. Device lists flag it as `recovery`; Linked devices hides it.
- **Verified badge:** the chat header shows a green shield when every safety number in the chat was marked verified on this browser, and an amber "Changed" badge when one no longer matches. Both open the Encryption screen.
- **Verified with four browser profiles:**
  - Ben created a key on his first browser; Asha sent a text and a photo, then verified Ben (shield shown).
  - A brand-new Ben browser showed both messages locked; after Ben entered the code there, both the text and the photo decrypted.
  - Another fresh browser without the key still showed them locked.
  - Asha's header switched to "Changed" once Ben linked new browsers.
  - The server held only the sealed key; the code appeared nowhere in the database, WAL or log.

---

### Phase 7a: Contact info (PR #16)
- **Opening it:** tap a contact's photo or name in the chat header, a member in group settings, or an author's name or avatar on a group message.
- **What it shows:**
  - Photo (tap to enlarge), name, email, About, and phone and location with copy buttons.
  - Media, links and docs from the loaded messages; tap a thumbnail to open it.
  - Encryption (opens the safety numbers) and the disappearing-messages timer.
  - Groups in common, each opening that group.
  - Block / Unblock in direct chats; **Message** for a group member opens or starts the direct chat.
- **Privacy:**
  - `GET /chats/{chat}/profile?user=` answers only for people who share that chat.
  - The photo follows photo privacy.
  - New setting under Settings → Privacy: "Who can see my about, email, phone and location" (People I chat with / Nobody). With Nobody, others see only the name and photo.
  - Blocking hides the details both ways.
  - Group messages now carry `authorId`.
- **Verified:** Go test `TestContactProfile`; real browser on desktop and mobile widths (direct chat, group author, Message button, hidden details).

### Phase 7b: chat management (PR #17)
- **Where:** each chat in the list has a menu (the arrow on hover, right-click, or long-press on phones). The chat header's ⋮ menu also has Mute and Archive.
- **Pin chat:** up to 3 pinned chats stay on top, newest pin first.
- **Mute notifications** for 8 hours, 1 week or always:
  - Muted chats show a bell-off icon and a grey badge.
  - They get no push or in-app alerts and don't count in the tab title.
- **Archive chat:**
  - Moves the chat to an "Archived" row at the top of the list, with Undo.
  - Archived chats stay archived when new messages arrive and don't notify.
  - Search still finds them.
  - Archiving unpins; pinning unarchives.
- **Mark as unread / read:** a dot until the chat is opened. "Mark as read" on real unread messages sends the read receipt.
- **Server:** all of it is per user and private. `PUT /chats/{chat}/prefs` with `pinned`, `archived`, `mute` (seconds, -1 for always, 0 to unmute) and `unread`; table `chat_prefs`. `GET /chats` returns `pinned`, `archived`, `mutedUntil` and `markedUnread`, and sorts pinned chats first.
- **Verified:** Go test `TestChatPrefs` (pin order and limit, archive/pin interplay, mute expiry, no push when muted or archived, a read clears unread); real browser on desktop and phone widths.

### Phase 7c: starred messages and message info (PR #18)
- **Starred messages:**
  - The message menu has Star / Unstar (formerly Bookmark), and a star appears next to the time.
  - The ☆ button in the sidebar header opens every starred message from all chats, newest first, decrypted in the browser.
  - Tap one to open its chat and jump to it, highlighted. Unstar from the list.
  - `GET /starred`.
- **Message info:**
  - On your own messages it shows the sent time.
  - In direct chats it shows when the message was delivered and read.
  - In groups it lists who read it, who has it, and who is still waiting, each with a time.
  - It refreshes as the ticks change.
  - `GET /chats/{chat}/messages/{message}/info` answers only for the sender.
- **Receipt times:** come from a new `receipt_log`, written when receipts advance. Read times exist only while the reader shares read receipts; people who turned them off show as delivered. Messages sent before this phase show "Yes" instead of a time.
- **Verified:** Go tests `TestMessageInfo` and `TestStarred`; real browser (direct and group info, star, the starred panel, jump to the message).

### Phase 7d: location and contact cards (PR #19)
- **Where:** the attach menu has Location and Contact.
- **Location:**
  - Sends where you are now, once (not live), with an optional place name.
  - The bubble shows a map-like tile drawn locally, the coordinates and accuracy, Open in Maps (OpenStreetMap, only when tapped) and Copy. No map service is contacted to draw it.
- **Contact:**
  - Sends your own card, or that of someone you chat with: the name plus whichever of phone and email they let you see. Either can be left out.
  - The bubble has Message (opens or starts a chat by email) and Copy.
- **Encryption:** in encrypted chats the card is inside the envelope (payload `c`), so the server never sees the place or the contact. In other chats the server validates it and stores canonical JSON in `messages.card`.
- **Display:** chat-list previews and reply quotes read "📍 Place" or "👤 Name". Cards can't be edited or forwarded as text.
- **Verified:**
  - Go test `TestCards`.
  - Two real browsers in an encrypted chat: the location (simulated position) and the contact were readable by the other side, and Message opened the chat.
  - The database held only an envelope; the place name appeared nowhere in it.
  - A blocked contact's details couldn't be shared.

### Phase 7e: chat export and backup (PR #20)
- **Where:** chat menu > **Export chat** (one chat), and Settings > Chats > **Chat backup** (every chat in one ZIP, a folder per chat).
- **Contents:** `chat.txt` (readable, `[date time] Name: text`), `chat.json` (structured: ids, senders, edits, cards, replies, reactions) and, optionally, `media/` with photos, videos, voice notes and documents, up to 500 MB per export.
- **Encryption:** everything is built in the browser. Encrypted messages and files are decrypted on the device, so the server never sees plaintext. The ZIP itself is not encrypted, and the dialog says so.
- **Rules:** view once media is never exported; deleted messages appear as "This message was deleted"; files over the limit or that fail to download are listed as omitted in `chat.txt`.
- **Code:** `src/lib/zip.ts` (stored ZIP writer, no dependency), `src/lib/chat-export.ts`, `src/components/ExportChat.tsx`. Unit test `tests/zip.test.mjs` checks CRC-32 and that Python's `zipfile` reads the archive with UTF-8 names.
- **Verified:**
  - In a real browser in an encrypted chat: the exported text matched what was sent, and the database held only the envelope ("blue door" appeared nowhere in it).
  - An encrypted photo came out byte-identical to the original.
  - Full backup produced folders for a direct chat, a blocked contact and a group.
- **Limits:** the export is held in memory (hence the 500 MB media cap); there is no restore/import yet.

### Fix: view once media in albums (PR #21)
- **Bug:** sending a photo and then a view once photo within a minute grouped them into an album. The album drew the view once photo as a normal tile, which can't load view once media, so it showed as broken and the "Tap to view" bubble was lost.
- **Fix:** `isVisual()` in `src/lib/media.ts` now excludes view once media. That keeps it out of albums, the swipe-through media viewer and the Contact info media grid.
- **Verified:** reproduced in two browsers before the fix (a two-tile album with a broken tile). After the fix the photo and the view once bubble are separate, and tapping opens the image (1280×860). E2E regressions 30/30/36.

### Phase 7f: UI polish and welcome (PR #22)
- **How it was found:** a screenshot tour of every screen at desktop and phone sizes, signed out, as a brand-new user and as an existing user.
- **Branding:** the template's "Whatsapp" name was still in the sidebar, landing page, empty screens and fake support addresses, and the sign-in screens used the real WhatsApp logo. All replaced with a Bliss mark (`src/components/BlissLogo.tsx`), an SVG favicon and the page title "Bliss".
- **Landing page:** rewritten (`src/pages/Landing.tsx`) to describe what Bliss actually is (self-hosted, per-chat encryption, real features). Removed fake stats ("10M+ users", "99.9% uptime"), "join millions" and the demo/debug buttons that linked to the maintenance and banned pages.
- **Welcome:**
  - With no chat open: a greeting by first name and a "Get set up" checklist (first chat, profile photo, recovery key, notifications). It ticks itself off, links straight to the right place (the recovery key step opens Privacy scrolled to the key) and can be hidden (`src/components/WelcomePane.tsx`).
  - Empty chat list: "No chats yet" with a Find a friend button, instead of "No conversations found, try searching". Separate states for a search with no matches and for all chats archived.
- **New chat:** an email field at the top starts a chat straight away; the dead "New Community" button is gone.
- **Chat header:** "online" or "tap for info" instead of Connected/Disconnected; groups show their members ("Ben, Chitra, You").
- **Phones:**
  - React and ⋮ buttons appear when you tap a message, not beside every message.
  - The attach menu is an icon grid.
- **Pages:**
  - Privacy and Terms are readable in dark mode, and the privacy text matches reality (encryption is per chat; the server fetches link previews in unencrypted chats).
  - Banned and Maintenance no longer show invented case details or fake email addresses.
- **Cleanup:** removed unused template pages and components (old landing sections, Navbar, shared status cards, NewChat/OTP/Profile pages, old empty screens).
- **Verified:** before/after screenshot tours; checklist links; `tsc` clean, eslint 0 errors, node tests 14/14, E2E 30/30/36.

### Phase 8: messaging polish (PR #24)
- **Formatting:** WhatsApp markers (`*bold*` `_italic_` `~strike~` `` `mono` `` and code blocks) plus Markdown (`**bold**`, `~~strike~~`, links, `#` headings, `>` quotes, lists). `src/lib/format.ts` parses text into a tree and `FormattedText.tsx` renders it as elements, so no HTML gets in. Previews and quotes strip the markers.
- **Time and ticks:** pinned to the bottom right of the bubble. An invisible copy of the time ends the last line, so the time shares that line when it fits and gets its own when it doesn't.
- **Right-click:** opens the message's actions menu at the pointer (`MessageMenu` has an anchor that moves to the pointer or the ⋮ button). Touch long-press still selects; a text selection keeps the browser menu.
- **Text styles and send effects:**
  - 16 styles and 14 full-screen effects (`src/lib/message-fx.ts`, `components/effects/SendEffects.tsx`), chosen from ✨ in the composer.
  - They travel in the encrypted payload (`x`), or in plain chats as a server-checked `fx` column (`backend/message_style.go`).
  - An effect plays once when the message is under 45 seconds old; ✨ on the message replays it. Nothing plays with reduced motion.
- **Stickers:**
  - React with any of your stickers or the built-in pack. The server copies the PNG into `reaction_stickers` and serves `/reaction-stickers/{key}` only to members of a chat holding that reaction (`backend/sticker_reactions.go`).
  - "Import from WhatsApp" in My stickers reads `.webp` files or `.wastickers` packs in the browser (`src/lib/sticker-import.ts`).
- **Composer:**
  - An auto-growing textarea. Shift+Enter adds a line, and on touch keyboards Enter does.
  - A format bar appears on selection. Shortcuts: Ctrl+B, Ctrl+I, Ctrl+Shift+X and Ctrl+Shift+M.
  - The attach menu is a compact list above the paperclip.
- **Dark theme:** a deeper, neutral palette with clear surface steps (app, then panels, then cards, then menus), deep green own bubbles and quieter borders.
- **Verified:**
  - Go tests (new: styles, sticker reactions); node tests 73/73; `tsc` clean; E2E 30/30/36.
  - Headless Edge at desktop and phone sizes in light and dark: times flush bottom right, right-click menu at the cursor, styled sends and the party popper effect, sticker reaction images.

## Building, testing and deploying

Everything builds on the server, because Go and Node are only installed there.

```sh
# On 192.168.1.230
cd ~/bliss-src
export PATH=$HOME/.local/opt/node/bin:/usr/local/go/bin:$PATH
npm run build:ubuntu            # vite build -> Go tests -> backend/bliss binary
npx tsc -p tsconfig.app.json --noEmit
npx eslint <files>
node --test tests/e2ee.test.mjs  # crypto unit tests
cd backend && go vet -tags standalone . && go test -race -tags standalone .
```

**End-to-end scripts** live in the developer's `build/` folder (gitignored). Each one starts a throwaway server with its own database on `127.0.0.1:8090` and runs curl checks:

| Script | Phase | Checks |
|---|---|---|
| `e2e3.sh` | 3 | 36 |
| `e2e4.sh` | 4 | 30 |
| `e2e5.sh` | 5 | 30 |

Phase 6 is covered by Go tests, the crypto unit tests, and the two-browser check, because curl can't do the crypto. Make sure nothing else is using `127.0.0.1:8090` while they run.

**Deploy:**
1. `git archive` HEAD, then extract it into `~/bliss-src` on the server.
2. `npm run build:ubuntu`.
3. `systemctl --user stop bliss`.
4. Back up `~/bliss/bliss` and `bliss.db*` to `~/bliss-backups/<ts>-pre-<phase>`.
5. Copy in `backend/bliss`.
6. `systemctl --user start bliss`.
7. Check:
   - the LAN and Tailscale addresses return 200;
   - `pragma integrity_check` passes (use python3's `sqlite3`, since the CLI isn't installed);
   - the service has 0 restarts.

**Browser review:** headless Edge driven over the DevTools protocol (`build/cdp.py`), with an SSH tunnel to a seeded review instance (`build/uiseed.sh`). Claude in Chrome / Playwright were not available in these sessions.

**Resources:** the service uses about 5–7 MB of memory.

---

## Security model and known limits

**What it protects:**
- Message text (from Phase 6) can't be read, changed, moved between chats or forged by the server.
- Media is stored with random names and mode 0600.
- Deleted data is purged with secure delete.
- Link previews and GIF fetches are SSRF-hardened.
- The GIF provider key lives only in `bliss-gif.json` (mode 600) on the server; never commit it.
- Blocking is enforced on the server.

**Limits:**
- **Media sent before a chat became encrypted stays as it was** (readable by the server); only new media is encrypted.
- **Media size and timing are visible:** the server sees how large each encrypted file is and whether it has a thumbnail, sticker or GIF flag.
- **External GIF search (on since December 24, 2026):** the server sees GIF search terms and fetches the chosen GIF from GIPHY, even though the message that carries it is encrypted.
- **Encrypted videos download fully before they play**, since the browser decrypts the whole file (25 MiB limit).
- **Metadata is visible to the server:** who talks to whom and when, reactions (emoji), read receipts, typing, group names and membership, disappearing-timer settings.
- **No forward secrecy:** there's no double ratchet. If a device's keys are compromised, past messages sent to it can be read.
- **Key distribution:** the server hands out public keys. Comparing safety numbers is what defeats a malicious key swap.
- **Device scope:** a newly linked browser can read older messages only with the recovery key, and only those sent after the key was made. Replacing the key makes earlier messages unrecoverable on new browsers. Clearing a browser's site data loses its keys. Anyone with the recovery code and access to the account can read the history, so the code must be kept safe.
- **Screenshots:** can't be prevented on the web, which matters for view once and disappearing messages. The UI says so.
- **A blocked person gets an explicit error** when sending, rather than WhatsApp's silent single tick.

---

## Pending work

### Native Android N33: detailed checklist (as of December 23, 2026)

Branch `android/n33-ux`, PR #27 (open, not merged). Tested on a Xiaomi M2101K7AI (Android 15, adb serial `d4063e78`) against `https://sirajju.tail7dc29c.ts.net/`, logged in as the owner's account with the single chat "Sirajudheen mk". Build: `cd native-android && ./gradlew.bat --no-daemon -q :app:assembleRelease -PblissIdSuffix=.ux` (package `app.bliss.messenger.native.dev.ux`).

**Decisions waiting on the owner**
- [x] Deployed the merged server (90578c2) on December 23, 2026 at 17:23. Backup: `~/bliss-backups/20261223-172301-pre-n33-merge` (binary, `bliss.db`, `.bliss`; `media/` left in place). LAN and Tailscale answer 200, and `/api/android/push` now exists. To roll back: stop the service, copy the backup's `bliss` and `bliss.db` back into `~/bliss`, start the service. Still to check: the phone app against the new server (the phone was disconnected at deploy time).
- [x] (merged) Test the web side of PR #25 (`phase8b-effects-gifts`). PR #27 contains that branch, so PR #27 can't be merged into `development` until PR #25 is approved.
- [x] (passes in CI; fails only on Windows checkouts with CRLF line endings) Known failing node test (unrelated to runtime): "N0 generated design tokens stay in sync with shared/design/*.json". Regenerate the tokens or update the test.
- [x] (N39) GIF provider key added on the server (GIPHY, `~/bliss/bliss-gif.json`, mode 600). Trending and search work on the phone.
- [ ] GIPHY's standard terms expect a "Powered by GIPHY" attribution and discourage server proxies and stored copies, both of which Bliss uses. Decide whether to keep GIPHY, add the attribution, or move to a licensed local pack.

**Not yet tested on the phone**
- [x] (N39, on device) Voice notes: hold-to-record, slide to cancel, lock with pause/resume, send, playback, seeking and the speed pill.
- [ ] Voice notes still to check: a voice note recorded on the web, played on Android, and the other way round (the format is shared, and unit tests cover it); a received voice note's mic badge and the contact's photo; playback after the phone sleeps.
- [x] "Recording audio…" in the other person's header (N40).
- [ ] Your own photo in the voice bubble shows the placeholder when no profile photo is set. Check it with a photo.
- [ ] View once photo and video: sending, opening and the "Opened" state. Also check for the earlier flicker on open seen in another chat.
- [ ] Video playback inside the chat (inline player) and in the full-screen viewer, including swiping between items.
- [ ] Camera capture from the attachment sheet.
- [ ] Location sending. Skipped so the phone's real location wasn't sent; test with a mock location.
- [ ] Audio file sending from the attachment sheet.
- [ ] Receiving a gift: the wrapped-gift wiggle and unwrap animation, and the effect playing once on the receiver's side.
- [ ] The remaining text styles and send effects. Neon and Confetti were verified; test the other 15 styles and 13 effects on a message each, and check each plays once without replaying when the chat is reopened.
- [ ] Reactions from the other side: grouping and counts above 1, removing your own reaction, the "+" expanded emoji grid.
- [ ] Reply to media and to documents (quote thumbnails), and reply-swipe on incoming messages.
- [ ] Multi-select across several messages: Copy (joined text), Delete for everyone limits, Forward of mixed media.
- [ ] Forwarding to a group: the member review sheet. Groups are on hold, so this is low priority.
- [ ] Report message and Remind me from the ⋮ menu.
- [ ] Voice and video calls, plus the call screen layout (controls, ringing, speaker, switch camera, end).
- [ ] Notifications: incoming message alerts with app-lock on, the notification tone picker in Contact info, and per-chat mute.
- [ ] App lock: lock on return, with no lock when rotating or attaching (fixed earlier in N33; recheck on this phone).
- [ ] Profile page: editing the name, about, photo and phone.
- [ ] Privacy toggles: each one actually changes what the other account sees (photo, profile info, online status, read receipts, typing).
- [ ] Theme switching between Light, Dark and System across all pages (dark only so far).
- [ ] Landscape and rotation on every page.
- [ ] Chat backup export and import, Offline history, Outbox, Call history, Status updates (only reached through Settings → Chats / Storage so far).
- [ ] Logging out and logging back in.
- [ ] Performance: scroll jank with many media messages, opening a long chat, keyboard open/close animation, emoji panel ↔ keyboard switch without a jump.

**Known UI/UX gaps against WhatsApp**
- [x] (N37) Device linking is a hidden manual step (Details → "Link phone"). It should happen automatically on first login, as WhatsApp's linking flow does.
- [x] (N34) Chat list: bottom navigation (Chats / Updates / Calls) and All / Unread / Groups chips added. Still missing: a Favourites chip, and removing the temporary Unread/Groups/Calls/Status links from Settings once the tabs are confirmed on a phone. Was: no bottom navigation (Chats / Updates / Calls). WhatsApp-style filter chips (All, Unread, Favourites, Groups) are missing; Unread and Groups live under Settings → Lists for now. Call history and Status are under Settings → Chats as a temporary home.
- [x] (N34) Chat list: the "Status updates" row should become the Updates tab.
- [x] (N34) Opening a chat with unread messages should start at the first unread message with an "N unread messages" divider. Today it opens at the bottom, and the unread badge clears only after that message stays visible for 450 ms.
- [x] (N34) The effects (fx) menu shifts when the "Clear" button appears, so taps land on the wrong item.
- [x] (N34) The reply preview bar sits above the input pill. WhatsApp draws it inside the pill.
- [x] (N34) The edit bar is also outside the pill. In WhatsApp the original message shows dimmed above an inline editor.
- [x] (N34) Star icon is outlined; WhatsApp uses a filled star.
- [x] (N35) The success banner from the general notice bar pushes the screen down. Notices should become a floating snackbar/toast that doesn't move layout (forward success no longer shows one).
- [x] (N37) Message info: show the bubble over the chat wallpaper with its real styling (effects, media thumbnail) and "Read"/"Delivered" times in WhatsApp's order. Group "Read by / Delivered to" lists are on hold.
- [x] (N35/N37: Starred messages, Notifications page; favourites and report contact need server features first) Contact info: add WhatsApp rows that are missing:
  - Mute notifications switch
  - Media visibility
  - Starred messages for this chat
  - Groups in common (exists below)
  - Add to favourites
  - Clear chat
  - Report contact
  - Block (exists)
  The notification sound dropdown should become a "Notifications" row that opens its own page.
- [x] (N35) Contact info photo viewer: open the avatar full screen with a header instead of a bare dialog.
- [x] (N34) Settings → Privacy page: restyle like WhatsApp:
  - grouped rows: "Last seen and online", "Profile photo", "About", "Read receipts", "Default message timer", "Blocked contacts", "App lock", "Linked devices";
  - each opens a sub-page with radio choices (Everyone / My contacts / Nobody);
  - today it's a long page of switches with empty dividers and plain "Unblock" buttons.
- [x] (N34) Settings → Profile page: needs WhatsApp layout (large photo with camera badge, Name / About / Phone rows with pencil edit).
- [x] (N34) Settings → Notifications page: restyle into WhatsApp rows (Conversation tones, Messages, Groups, Calls).
- [x] (N37: initials show when there is no photo; QR needs a feature first) Settings header: the profile photo doesn't load in the header when none is set. WhatsApp also has a QR icon there; we have none.
- [x] (N37) Settings → Account → Server row triggers a refresh. A clearer "Server" info page would be better.
- [x] (N37: limit message only; the rest needs message counts and a contacts API) Forward page: a "Frequently contacted" section, contacts without a chat, a typed note before sending, and the 5-chat limit message.
- [ ] The document card time row is right-aligned now. Check incoming document cards, and media captions next to the time.
- [x] (N37) The DetailSheet non-full (floating) mode is still used by "Share contact" and the group-forward review. Convert them to full pages for consistency.
- [ ] Dialog-based full pages use the `FullScreenWindow()` helper plus insets captured outside the dialog, because `safeDrawingPadding()` returns 0 inside dialogs on this phone. Check any remaining dialog pages (attachment preview, once viewer, media viewer) for nav-bar overlap.
- [x] (N37) Old messages from before this phone was linked appear as "🔒 Sent before this phone was linked" bubbles. Consider collapsing a run of them into one system note.
- [ ] The view-once and video thumbnails in the test chat are screenshots of the app. Check real video thumbnails generate properly.

**N34–N37: check on a phone**
- [ ] Automatic linking on a fresh install: open a chat and confirm encryption is ready without tapping "Link phone".
- [ ] Forward something from the web to Android and the other way round: both show "Forwarded".
- [ ] Bottom tabs: switching tabs, Back from Updates/Calls returns to Chats, the Chats unread badge, and the nav-bar inset on gesture and 3-button navigation.
- [ ] Unread divider: the jump lands with the first unread message near the top on long chats. The divider stays until you leave the chat.
- [ ] Reply/edit inside the pill: the keyboard stays open and the send button stays aligned with multi-line text.
- [x] (N38, on device) Profile edit sheets: the keyboard opens with the sheet and saving updates the Settings header.
- [x] (N38, on device: Back works; Typing indicator in chats still to check) Privacy sub-pages: Back returns to the main Privacy page.
- [ ] The Typing indicator setting takes effect in chats.
- [ ] Post a text and a photo status from the new composer to a test contact and open it on the other account (layout checked on the phone; not posted yet).
- [x] (N40: 10 colours and 5 fonts, in the encrypted payload) Text statuses use one fixed colour: the status payload has no background colour field, so WhatsApp's colour and font picker needs a protocol change first.
- [ ] Profile → Camera: take a photo on the phone and confirm it uploads (the permission prompt and the sheet are in place; not yet run with a real capture).
- [x] (N40: `lastOwn` in the chat list) Call previews know who missed a call only when the server sends `incoming` for the chat; otherwise they read "Video call · Missed". A server field for the caller of the last call would make this exact.
- [ ] Notifications: Test buttons, and the channel rows opening Android's channel settings.

**Engineering follow-ups**
- [x] (N37: web reads and sends fw) `canReceiveForward` now allows the current chat, and the unit test was updated. The web client should show "Forwarded" for the new encrypted payload flag `fw: true`; today it is Android-only.
- [ ] The web client should honour gift (`x.g`) and auto-effects the same way Android does (already in PR #25; re-verify cross-client).
- [x] (N34) `TimedMessage` takes a `marks` icon list. Use it for the disappearing-message timer icon too (it's still a "◷" text prefix).
- [x] (N35) Remove now-unused `SettingsHeading`/`QuickPreference` in `Home.kt`, if nothing else uses them.
- [x] (N37) Update `native-android/README.md` with an N33 section.
- [ ] Copy the final APK for testers. The latest is `C:\Users\munna\Downloads\Bliss-Dev-N41-ux.apk`.


### Phase 6 follow-ups
- [ ] Chunked media encryption so large encrypted videos can stream and seek.
- [ ] Pad encrypted files to size buckets to hide exact sizes.
- [ ] History transfer from an old browser to a new one (covers messages from before a recovery key existed).
- [ ] Forward secrecy: double ratchet, or periodically rotated keys.
- [ ] Sender keys for large groups (today every message wraps a key per device).
- [x] QR code for comparing safety numbers.
- [ ] Optional sender-side link previews embedded in the encrypted message.
- [ ] Encrypt reactions and other small metadata where practical.
- [x] Check devices before sending. Changed verified numbers block sending pending review.

### Phase 7: WhatsApp parity (in progress)
- [x] Contact info: view a friend's profile (7a).
- [x] Chat management: archive, mute, pin chats, mark unread (7b).
- [x] Starred / bookmarked messages view; message info screen (delivered / read per person) (7c).
- [x] Location and contact cards (7d).
- [x] Chat export and backup for users (7e). Private ZIP imports are available in Settings.
- [x] Installable PWA, offline shell, automatic reconnect and notification controls.
- [x] Call history and TURN client support. Deployment of a relay is separate.
- [x] Encrypted text updates (24 h). Photo and video stories remain future work.
- [x] Restore a ZIP as a private browser archive.
- [ ] Scheduled messages (see the priority queue; durable, E2EE-aware scheduling, edit/cancel and delivery-state UI).

On hold (group features, by request):
- [ ] Mentions in groups, polls.
- [ ] Group invite links, admin-only messaging, member approval.
- [ ] Group calls.

### Operations and housekeeping
- [ ] Revisit keyless local animations after the PWA work. External GIF search is on (GIPHY, owner's decision of December 24, 2026); see the attribution and terms item above.
- [ ] Test on real phones and desktop browsers. So far only headless Edge has been used, for Phase 5 polish, Phase 6 and Phase 6b (voice notes and GIFs over encryption not yet exercised in a browser).
- [x] Replace the retired preview tests with media rendering and album regressions.
- [ ] Enable the off-machine backup timer in `ops/` and run a restore drill on the target host.
- [ ] CI that runs `npm run build:ubuntu` and the Go race tests on each PR.
- [ ] Decide when `development` is promoted.

## Priority queue — December 19, 2026

The following three product priorities replace the old product ordering. Work in order, one end-to-end slice at a time, and record a commit, test evidence and remaining acceptance checks. A blocked verification must not be called completed. Preserve the existing design, chat/privacy/destructive semantics, and encrypted content; no automatic deployment. Group feature work stays on hold.

### Manual QA stabilization track — Brave desktop, December 19, 2026

**Provenance.** The user tested the running LAN server (`192.168.1.230:8090`) in Brave desktop. Its exact served commit, browser version, CSS viewport and device pixel ratio were not recorded. It may predate current development. The source audit below is against `development` at `52e7707a99abeced9706a4094fabc7e34ea71b0f`; the audited files matched their Git tree hashes. These are user-reported observations plus source evidence, not a reproduction on that server. Recheck served build/version and actual viewport/zoom on the next manual run before comparing outcomes. No LAN access, changes, deletion or deployment in this audit.

**Ordering:** Address QA-01–QA-04 as the next stabilization slices, before additional P1 feature work. QA-05–QA-06 and QA-08 follow as quality and accessibility fixes. The user explicitly deferred QA-07 and group work; keep those observations in the backlog, make no group changes until requested, and continue independent P1 work. The P1–P3 queue remains intact (including the gated scheduled-message verification and swipe-to-reply acceptance). Do not close a QA issue on source inspection alone; verify with isolated fixtures first, then repeat manual acceptance on a known build.

| ID / priority | Manual observation | Development source check | Implementation and acceptance |
|---|---|---|---|
| QA-01 / high | On reload, “No chats yet” and onboarding flash; selecting an existing chat briefly shows “Start a conversation”. | **Implemented in development; browser/physical acceptance pending.** Previously, `Index.tsx` initialized chats and histories as empty; the sidebar and message pane showed empty-state copy before fetch/decryption finished. Explicit per-resource load states, stale-response protection and reusable loading/retry UI now gate those states. See the QA-01 implementation entry below. | Explicit initial loading/ready/error states for chats and per-chat history; use consistent skeletons/status, keep cached confirmed history on refresh, ignore stale results after switching accounts/chats. Render onboarding and first-message prompt only after successful, truly empty results; failure/offline shows retry, not false emptiness. Test delayed, empty, nonempty, failed responses, rapid switches, refreshes, search/archive and both themes; preserve drafts, receipt privacy and expiry. |
| QA-02 / high, destructive trust | Clear chat → Cancel flashed “Delete 0 selected?” twice; no deletion occurred. Theme and New Group also showed ghost/wrong content while closing. | **Implemented in development; browser/modal acceptance pending.** The shared dialog exit animation previously retained the portal after Clear/Settings/New Group state was reset. Closed shared Dialog content and overlay now hide and unmount immediately; motion-safe entrance remains. The existing confirmation, form reset and focus routes remain intact, with explicit focus return for New Group/Contact and selected-delete. Targeted close-frame fixtures added. | Separate open/closing state from displayed dialog content; freeze the relevant title, controls, counts and form during exit or unmount safely without stale actionable content. Review other conditional dialogs (forward/edit etc.). Test frame-by-frame exit, cancel, X, Escape, outside click where supported, rapid reopen, focus restoration and reduced motion; Cancel must issue zero mutation calls, and the clear confirmation must retain its account-only semantics, captured boundary and busy lock. Never broaden destructive scope. |
| QA-03 / high, unintended send | Photos & Videos uploads/sends immediately on selection, without preview, caption or explicit confirmation. | **Implemented in development; Go/browser/two-device acceptance pending.** Visual picker and clipboard files enter a local confirmation dialog with previews, per-item captions, reorder/remove, explicit Send and cancellation. Acknowledged files leave the queue; ambiguous results require checking the conversation. Caption text is part of the same message (encrypted inside the file envelope in E2EE chats); captioned media stays out of automatic albums. See QA-03 implementation below. | Introduce local-only pre-send preview for photo/video selection (single/multi), removable/reorderable items, optional caption and explicit Send/Cancel. No thumbnail, blob or message request before confirmation; include visual paste/drag paths if supported. Preserve text/reply drafts, view-once rules, encryption, size/count limits, and existing file/voice behaviors. Audit caption protocol/rendering for encrypted and unencrypted chats; never send plaintext caption in an E2EE chat or fake it as a separate message. Show progress, cancellation and per-item failure/retry without duplicating successful sends; test with mock routes and isolated two-account media. |
| QA-04 / high | Caller remained on “Call ended” until pressing hangup (one run). | **Implemented in development; browser/physical acceptance pending.** Terminal end/expiry confirms cleanup and automatically returns to the authorized conversation after a short summary; independent polling can interrupt in-flight media setup. See QA-04 entry below. Actual audio quality remains unverified. | Shared idempotent terminal cleanup and understandable end summary, then return to chat automatically after a short readable interval (or immediate accessible Return to chat). Test remote/local end, decline, expiry, connection failure, in-flight media setup, rapid navigation and both endpoints; no orphan mic/camera, duplicate signals/logs or late callback overriding terminal state. Observe actual two-way audio separately. |
| QA-05 / implemented | Dark reload flashed gray and a white Loading card; own profile displayed bare “Loading profile…”. | **Implemented in development; browser/physical acceptance pending.** The first-paint HTML, session and first chat-list preparation share the theme-resolved Bliss startup screen. Own Profile and Settings now share theme-aware skeletons, explicit load/retry, validated responses and account/panel-scoped cancellation. See QA-05 entry below. | Resolve saved/system theme before first paint with safe storage/CSP-compatible fallback; theme-aware app shell and profile skeletons, readable status/retry (no stale private details), reduced-motion support. Test cold reload in explicit light/dark/system, slow network/auth, corrupted storage, OS appearance change, profile success/error/retry. |
| QA-06 / implemented | Brief black media placeholders. Contact email wraps its last character despite full desktop width; some labels/icon hit targets tiny. | **Implemented in development; browser/physical acceptance pending.** Shared media preparation states keep decoded previews until full image or first video frame is ready; intentional no-thumbnail and error states are explicit. Contact email spans the identity width, profile loading/retry is scoped, and targeted actions/labels are enlarged. See QA-06 entry below. | Verify theme-consistent reserved-aspect loading/error states, no previous/broken image or unintended view-once fetch, both modes, video/no-thumbnail, full-width email and long addresses, copy/reading, measured contrast, real touch targets (aim 44 CSS px), visible keyboard focus and handoff. Keep deliberate dark viewer backdrop and timestamp overlays. |
| QA-07 / deferred by user | New Group has placeholder-only inputs, comma-separated emails and no contact picker; New Contact duplicates start-by-email. | **Source confirms.** `NewChatPanel.tsx` renders placeholder-only New Group name and multi-email text field; separate New Contact dialog and existing top-level email form call the same direct-chat creation path. Live contacts search/picker is not implemented; preview mock contacts are not a real address book. | Use associated persistent labels, input explanations and inline errors, accessible add/remove participant chips and picker from already-authorized existing conversations/contacts where available; retain registered-email entry, validation/deduplication, max 99 other participants and admin rules. Consolidate redundant direct chat actions without changing invite/account enumeration/privacy behavior. Test keyboard, empty/invalid/duplicate input, two-person group and failure preserving entered values. |
| QA-08 / implemented | At 175% browser zoom in a half-window, jump-to-bottom overlaps a message/timestamp. | **Implemented in development; browser/physical acceptance pending.** Previously the button was absolute over history. A normal-flow row outside the scroll viewport now reserves space only when needed, with fractional zoom hysteresis and keyboard focus return. Exact overlap on the reported live build has not been reproduced. | Reserve a non-overlapping control lane or integrate into scroll/composer chrome; preserve scroll anchoring, latest-message visibility and keyboard access. Test at measured CSS viewport sizes including 320/390 px, desktop split window, actual Brave 175% zoom, light/dark, long messages, media and timestamps. |

#### QA-01 implementation and verification — December 19, 2026

- Chat list and each selected history maintain explicit first-load, confirmed snapshot, failure and retry state. The sidebar header and welcome pane no longer infer onboarding from an unresolved chat count. Truly empty results still show their existing welcome, search, archive and first-message states.
- While refreshing, confirmed chat/history rows remain visible; a request/decryption failure retains existing rows with a retry notice, but does not show false empty-state copy. The history retry notice has a separate non-overlay lane. Loading skeletons use theme tokens and reduced-motion-safe animation. Scroll behavior, drafts, blocked chats, encryption paths and existing menu actions are retained; Clear chat and Select messages are temporarily unavailable before history is known (an already confirmed empty history retains the existing empty-chat handling).
- Per-resource latest-request tokens and existing conversation-generation checks reject stale results; selecting a different conversation invalidates pending history work. List and selected history requests can proceed independently; a 403/404 history denial clears the cached history and leaves that chat. Delivery/read receipt policy is unchanged: only accepted fetched data and the visible conversation drive the existing acknowledgements.
- **Verification:** all 28 frontend tests passed (including 4 new state/request tests and 1 real-component static-render test in both theme inputs), TypeScript, targeted ESLint, Vite production build and browser-test syntax check passed. Static render tests do not certify browser paint/focus/layout. Added isolated Chromium scenarios (`BLISS_UI_PART=loading`) for slow/error/retry/empty/stale responses, rapid switch, drafts, receipts, access denial, search/archive and desktop/mobile-size light/dark fixtures. Browser launch was blocked by missing `/usr/lib/chromium/chromium`; these scenarios, full browser regression, actual Brave reload and manual acceptance are pending. No deployment or live data access. Continue with QA-02 as the next independent stabilization slice while retaining QA-01's open acceptance checks.

#### QA-01 startup refinement and QA-02 dialog stabilization — December 19, 2026

- On a cold reload, the static HTML, Protected session check and first chat-list preparation use the same original Bliss-branded screen. The same-origin pre-paint script reads only local appearance preference (saved theme, then legacy, then system) and applies it before the app renders; corrupt/blocked storage falls back safely. A quiet indeterminate progress indicator honors reduced motion and does not invent progress or impose a minimum wait. CSS and script are included in the revisioned offline shell. No white Loading card. The loader ends when initial list/decryption succeeds or fails, then the existing loading/empty/error states take over; it never returns for a normal refresh, history fetch or retry.
- Start encryption preparation from Protected's already authenticated account ID rather than a redundant session request; an ordinary transient second session failure can no longer prevent E2EE startup. Limit the list-preview preparation wait to 45 seconds after fetch (fetch retains its existing timeout); report retry instead of trapping the whole app. Late local work is not published by the timed-out caller. No plaintext fallback, encryption protocol, access-scope or key storage semantics changed. This addresses the startup part of QA-05; profile loading and true browser paint checks remain open.
- **QA-02:** audit the shared Radix Dialog consumers; remove exit animation and guarantee closed overlay/content has `display:none`, no animation and no pointer events so clearing the controlled state cannot paint a different title, count, form or destructive control. Keep motion-safe opening transitions and existing Radix dismiss/confirmation rules. Clear chat still cancels without mutation and uses the original captured clear boundary and scope when accepted; busy dismissal rules unchanged. Restore focus to the triggering Clear/selected-delete, Settings or New Group/Contact control when still connected; ignore delayed autofocus from a superseded close. This deliberately favors immediate stable closing over a decorative exit animation. Separate media viewer, sheet, popover and unused AlertDialog primitives unchanged.
- **Verification:** 33 frontend tests passed including pre-paint JS preference/fallback, bounded preparation, first-load-only gate, static HTML/React loader parity and existing actual-component render checks. TypeScript, targeted ESLint, production build and browser-fixture syntax passed. Verified built CSS contains the immediate-hide rule, both startup assets match source and are in the revisioned precache. Calculated startup text/background contrast 6.20:1 light / 10.24:1 dark; progress/track 4.48:1 light / 6.09:1 dark from source colors, not browser samples. Updated `BLISS_UI_PART=loading` for pre-bundle/session/list delays and frame sampling; added `BLISS_UI_PART=dialogs` for repeated Cancel/Escape/X/outside closes, selected-delete, theme, group/contact, focus, reduced motion and no mock mutations at 1024×576 light and 390×640 dark. Attempted Chromium launch, still blocked by missing executable. Browser regression, actual Brave reload/closing and physical-device acceptance therefore pending. Next independent work QA-03 (media preview/captions/explicit send), then QA-04, while keeping QA-01/02 acceptance open. No deployment, LAN access or live data changes.

#### Manual outcome and remaining release verification

- **User-reported passed on the tested build:** text delivery, reply, edit and reaction; image delivery and viewing; two-person group delivery.
- **Observed only:** voice-call signaling and connection. Actual two-way audio quality, mute and reconnect are not certified. No deletion occurred during the two Clear chat cancellation observations.
- **Still pending:** video delivery/playback/seek and video calls; actual two-way audio quality; offline, interrupted/failure/retry/reconnect paths; full keyboard and screen-reader accessibility; physical Android/iOS devices; status posting; destructive flow confirmation and scope (isolated test accounts only); full encryption/security verification (including device/key changes and negative authorization tests). This includes final swipe-to-reply browser/physical-device acceptance and scheduled-message Go/two-device acceptance from the existing roadmap. Isolated frontend tests are not a substitute for end-to-end or security testing.
- **Retained test fixtures on the LAN server, per user:** test group, messages, image and call logs remain. Do not clean them up or use them for destructive retests without explicit user approval.
- **Retest record:** capture served commit/build identifier (or explicitly unknown), branch, browser/version, OS and actual CSS viewport, zoom, theme, network conditions, test account roles, reproducibility and observed request/state transitions. No live mutation by the development automation. Use a disposable database/accounts for destructive/security/failure paths; preserve existing privacy, encryption, destructive behavior and normal chat semantics.

### P1 — Premium messaging experience

| Order | Feature | Status and acceptance |
|---:|---|---|
| P1.1 | Scheduled messages | **Experimental source implementation; Go integration and two-device acceptance pending.** Direct E2EE text first; choose local date/time, list/edit/cancel, durable queue, idempotent delivery, device/blocked-contact checks, explicit review state. No plaintext fallback. |
| P1.2 | Swipe to reply | **Implemented; physical-device acceptance and final browser rerun pending.** Swipe either way on eligible individual bubbles; visible reply cue, release threshold, preserved scroll, composer focus and draft. Existing menu reply remains available. Albums and native media controls keep their current interaction paths. |
| P1.3 | Double-tap reactions | **Implemented in development; browser/physical acceptance pending.** Configurable account/device-local favourite, on/off switch, direct-chat touch text shortcut, existing remove/replace path and favourite promoted in keyboard/mouse picker; group work deferred. |
| P1.4 | Recent and favourite emojis | **Implemented in development; browser/physical acceptance pending.** Composer Recent/Favourites/All, explicit favourite edit, account/device local history with clear, multi-word/category search and native single-grapheme fallback; all packs and existing insertion/focus behavior retained. |
| P1.5 | Quick chat switcher | **Implemented in development; browser/physical acceptance pending.** Ctrl/Cmd+K, name-only search, ranked keyboard navigation, archived/current cues, mobile sidebar and overflow entry, draft/focus retention. |
| P1.6 | Offline send queue | **Experimental encrypted direct-text implementation in development; default disabled pending Go/browser/two-device QA.** Durable account-scoped encrypted queue, fresh recipient review, transactional receipt/cancel barrier, bounded retry and explicit state. Other message types/offline login remain deferred. |
| P1.7 | Message reminders | Implemented; account-private server references, local time, cancel/snooze, in-app/opt-in open-tab alerts, deletion cleanup. CI and browser/physical acceptance still required; closed-app delivery not implemented. |
| P1.8 | Message yourself | Implemented; sole account-owned encrypted chat, linked-device envelopes, notes/files/links, existing message actions, no synthetic participant. Go CI passed at e331364; isolated browser and two-device release acceptance pending. |

### P2 — Media and personalization

| Order | Feature | Status and acceptance |
|---:|---|---|
| P2.1 | Photo and video stories | Implemented; single active encrypted text/photo/video, explicit audience, preview/caption, progress, authorized retrieval and expiry cleanup. Await exact CI and isolated browser/physical acceptance. |
| P2.2 | Encrypted video streaming and seeking | Implemented experimentally; opt-in v2 chunk writes, authenticated range playback, full-download fallback. Test and physical acceptance pending; leave new writes off by default. |
| P2.3 | Custom sticker packs | Implemented in development (`a8726bc`, CI green); owner-scoped packs with attribution, reorder, archive import/export, atomic add, streaming inflate cap and delete. Browser/physical acceptance pending. |
| P2.4 | Voice message transcription | Implemented in development (`4c7db02`, CI green); opt-in browser speech engine disclosure, device-local storage, copy/delete, no external upload. Browser/physical acceptance pending. |
| P2.5 | Advanced media gallery | Implemented in development (`4c7db02`, CI green); type/date/name filters, pagination, excludes deleted/errored/view-once/sticker items. Integration trigger & browser acceptance pending. |
| P2.6 | Per-chat appearance | Implemented in development (`4c7db02`, CI green); per-chat bubble colour override alongside existing per-chat wallpapers, device-local scope with reset. Live bubble application & browser acceptance pending. |
| P2.7 | Custom notification sounds | Implemented in development (`4c7db02`, CI green); 5 locally synthesized Web Audio chimes + silent, global & per-chat overrides, respects mute & autoplay. Browser/physical acceptance pending. |

### P3 — Distinctive Bliss features

| Order | Feature | Status and acceptance |
|---:|---|---|
| P3.1 | Bliss Vault | Implemented in development (`9f1b678` / `377c08c`, CI green); zero-knowledge AES-256-GCM notes in Settings → Account → Bliss Vault with encrypted backup export/restore & inline wipe confirm. Browser/physical acceptance pending. |
| P3.2 | Local encrypted search | Implemented in development (`3fb172a`, CI green); on-device AES-256-GCM IndexedDB index (owner/chat/message AAD), passive indexing of decrypted history, Settings → Chats → Local search, clear index & revocation cleanup. Browser/physical acceptance pending. |
| P3.3 | Device-to-device chat transfer | Implemented in development (`0a32b45`, CI green); 15-min authenticated ephemeral relay, Crockford pairing code + AES-256-GCM/SHA-256 integrity, revoke, conflict detection & read-only archive (never auto-merged). Browser/two-device acceptance pending. |
| P3.4 | App lock | Implemented in development (`17b059c` / `82b0938`, CI green); optional device-local PBKDF2-SHA256 PIN lock, constant-time verify, 5-try cooldown, idle timeout, Lock now & Sign-out fallback. Browser/physical acceptance pending. |
| P3.5 | Privacy dashboard | Implemented in development (`9843fa3`, CI green); live overview inside Settings → Privacy aggregating linked devices, recovery key, app lock, presence/receipt visibility, blocked count, Web Push & local search index. Browser/physical acceptance pending. |
| P3.6 | Self-hosting dashboard | Implemented in development (`3c8f7b7`, CI pushed); read-only `GET /server/status` (health, uptime, Go runtime heap/sys, caller quotas; zero secrets/paths/logs) inside Settings → About. Browser/physical acceptance pending. |
| P3.7 | Shared-source Android app | A1/A2 scaffolding in development (`src/lib/platform.ts`, `capacitor.config.json`, `android.yml` manual APK workflow, `/android/challenge`, `/android/devices`, `/android/release`, `android-update.ts`); Android API connectivity and cookie sessions added (`e014876`); mobile-first entry, native insets/keyboard, and layered Android Back navigation added next. Server-side attestation verification, secure native media delivery and device-scoped view-once envelopes still pending; physical phone and signed-release QA required. See [ANDROID.md](ANDROID.md). |

### Cross-cutting engineering track (retained from earlier queue)

- [x] Bundled Twemoji, Noto and System emoji packs. Preserve underlying Unicode and licenses.
- [ ] Client-controlled encrypted link previews, explicit external fetch consent.
- [ ] Forward secrecy: dedicated protocol review, migration and recovery/compatibility design.
- [ ] Encrypted reactions and metadata: define remaining leakage and migration boundaries.
- [ ] Measured Go RSS, browser media memory, SQLite performance and long-message-history pagination.
- [ ] Local licensed GIF/animation pack as an alternative to GIPHY.
- [ ] Real device verification, backups/restore drill and regression CI. Do not publish unverified binaries.

Groups remain on hold. Do not deploy automatically, touch real data, or merge to main. Verify branch and build provenance for every change.

### Emoji pack artwork provenance

- Twemoji v16.0.1, commit `50c7abfe6813680455781862f7b34305cd1eb9f5`, original SVGs retrieved by exact GitHub blob SHA.
- Noto Color Emoji v2.051, revision `e92753bfa55fd449e427d4d325f9c8c40408c74e`, font SHA-256 `dac5c27651082d6c53dab5081f50d2022ddf6877d730fa919cf6a4fc2af22de0`.
- Rasterized artwork (Inkscape/Pillow), 48px square sprite cells with transparent padding, five local WebP atlases per pack. No third-party image request is required. Vite includes these assets in the versioned offline shell. Approximately 744 KiB total sprite data.
- Composition uses the usual native text input. Packed styles take effect in supported read-only emoji surfaces (including chat rows, bubbles, replies, reactions, starred messages and text status); uncatalogued graphemes are native, as are URL text and some secondary surfaces. No backend or API changes.

Verification: TypeScript check, production Vite build, all 19 unit tests, edited-file ESLint error check, and full isolated Chromium regression passed (1024×576 light/dark, 390×640 mobile dark/light, 320×568 light, mocked API fixture). Emoji-specific checks cover search, keyboard, selection, grapheme fallback, unchanged Unicode, settings and reload. Physical device and live account tests remain pending. No server deployment or data change.

### Emoji visibility and light-theme chat surfaces (follow-up)

- Mixed message artwork is 1.62× the selected chat text size; short messages containing one to three emoji use 2.6× artwork. Native emoji, including unsupported grapheme sequences, are sized independently without splitting or rewriting them. The editable composer retains native input and compact list/reply previews keep their original size.
- Outgoing text, attachments and albums use pale accent-specific light surfaces, neutral dark body text, and separate muted/action/receipt tokens. Selected conversations use a soft tint and accent edge rather than a full saturated fill. Dark mode retains the deep accent treatment; the photographic timestamp overlay keeps its own contrast. Unread badges, primary actions and branding remain saturated accents.
- Verified focused Chromium tests at 1024×576 light, 390×640 dark and 320×568 light: no extra timestamp footer for three large emoji; supported and native styles resize, text stays unchanged, both outgoing text and timestamps meet 4.5:1, selection contrast passes. TypeScript, production build, 19 unit tests and edited-file error-level lint pass.

Full isolated Chromium regression also passed across existing preview, mock-authenticated, media, dashboard and emoji checks. No changes to chat data, encryption, or backend; no deployment.


### Interaction-quality follow-up

- Composer remains focusable while a send is pending; duplicate submits are guarded and failed drafts are preserved. Emoji picks keep the popover open and return the caret to the input; close button, Escape and clicking elsewhere dismiss it.
- Escape dismisses the current popup/dialog or selected-message mode first; otherwise closes the chat while preserving its draft.
- Shared-media thumbnails and the full viewer use decoded-image loading states, thumbnail/placeholder previews, and an explicit image error rather than a broken icon. Media source resolution is keyed to the requested message and decryption key. No view-once policy or file encryption changes.
- The message owning an open reaction picker or individual menu receives a distinct transient row highlight; reaction glyphs, chips and targets are larger. Multi-select remains a separate mode.
- Appearance uses compact segmented controls, an accent swatch row, selectable emoji samples and a live preview. Existing preferences and wallpaper permissions remain intact.

Verification: production Vite build, TypeScript, 19 unit tests, changed-file ESLint and isolated Chromium regressions (desktop 1024×576 light/dark, mobile 390×640 and 320×568, mock authenticated API). Includes pending and failed send focus/draft retention, duplicate submit guard, successive emoji insertion, layered Escape, message highlighting, larger reaction glyphs, delayed and failed gallery images, and unchanged clear/mute/archive/block behavior. Physical devices and live encrypted media remain manual acceptance checks. No deployment or live account changes.

### P1.1 scheduled message implementation (gated, not released)

- On by default since Android 1.0.43 (January 2027); `BLISS_SCHEDULED=0` switches it off. The Go integration tests pass; the two-device acceptance check has not been done. The UI exposes the action only when the backend reports the capability and the chat is direct.
- Initial scope: encrypted text only; no attachments, groups, replies or plain-text schedules. The server stores an ordinary E2EE envelope with an owner-scoped schedule ID and UTC due time. The UI converts local date/time to epoch seconds and retains the exact encrypted request for retry after an uncertain response. Existing chats remain unchanged until delivery.
- Delivery uses a transaction for access/block/device checks, message insert and transition to sent. An incomplete or changed recipient device set, block, or missed delivery window (>24 h late) moves to review instead of sending. Re-encrypt on edit; normal message timestamps, disappearing timers, receipts and notifications begin at delivery. Client-time DST ambiguity and worker crash/restart must be checked before release.
- Bounds: 30 seconds to 365 days in advance, max 100 active and 2,000 total recent schedules per account, 50 due jobs per 10-second worker tick, 90-day sent/cancelled idempotency tombstones. Terminal records discard ciphertext. Server downtime may delay sends; this is not a guaranteed exact-time service. Do not turn off the feature with pending items without an operational cancellation/migration plan.
- Go tests authored for route access, encrypted-only validation, owner-only list/edit/cancel, stale revision, dedupe, injected transaction rollback, restart/resume, actual disappearing timestamp, blocked/revoked/new devices, missed window and default-off capability. **Go compiler/toolchain unavailable here; these tests have not run.**
- Verification in isolated workspace: 21 frontend Node tests (including schedule date validation), TypeScript, changed-file ESLint, production Vite build, and Chromium scheduling flow at 1024×576 light and 390×640 dark (real browser-created envelopes, mock API, lost-response identical retry, edit, keep/cancel, group exclusion). Three reduced SQLite tests of extracted SQL passed (authorization/device counts, due/review, atomic rollback/terminal ciphertext). These are not Go integration or live-server tests. Clear chat still affects previously sent history only; cancel pending schedules separately.

#### QA-03 media confirmation — December 19, 2026

- Local-only preview dialog for Photos & Videos, View once, visual clipboard attachments and visual files chosen through the document picker. Review photos/videos (unsupported previews show a file fallback), add/reorder/remove files, set a separate optional caption per item, see the recipient, explicitly Send or Cancel. No media, thumbnail or message write before Send. Existing text/reply drafts stay in the composer; focus returns after dismissal. Attachments are scoped to the mounted chat; local object URLs are revoked and pending sends aborted on unmount. No drag/drop path existed; nonvisual document/audio and recorded-voice behavior stays on its existing path. Retain the 30-item / 25 MiB per-file bounds and one-item view-once privacy rules.
- Send in confirmed order, one file at a time. Successful acknowledgements remove their item; definite rejections retain it for explicit retry. Timeout, unknown response or cancellation after final POST means delivery is unknown, not definitely failed: disable retry until the user removes that item and checks history. No automatic blind retry, no new persistent offline outbox/idempotency protocol; already-uploaded unclaimed blobs use the existing orphan sweep. Closing a local draft discards its unsent attachments/captions only.
- Caption maximum is 2,048 UTF-8 bytes. In E2EE mode the caption is `t` inside the same signed encrypted envelope as file info `f`, never a separate plaintext message or header; a known encrypted chat cannot fall back to plaintext. For authorized plain chats, the raw upload supports a bounded base64url `X-Bliss-Caption` header (not a URL parameter); validates UTF-8 and rejects view-once captions. Store the text atomically with the attachment in the existing message body, with an encryption-mode recheck in the transaction. If encryption starts during a previously plain upload, reject its plaintext commit; the pre-transition server may already have received plain upload bytes/header, as with existing plain attachments. Pair the updated frontend and backend. No DB schema migration. Legacy plain "Attachment: filename" labels still render without a caption; an intentional plain caption exactly equal to that legacy label is indistinguishable and is suppressed in the bubble. Captioned media is displayed individually instead of silently losing its caption in auto-albums; stays inside the existing bubble with its one overlaid timestamp, viewer caption, and normal forwarding.
- **Verification:** 39/39 frontend tests (including real crypto through production send path with mocked transport/keys, abort before commit, ambiguous acknowledgement, byte limits, ordered partial queue and actual-component caption/album/timestamp markup), TypeScript, changed-file ESLint (one existing MessagesArea hook-dependency warning), Vite production build, browser fixture syntax passed. Chromium fixture `BLISS_UI_PART=attachments` covers desktop light/mobile dark, no upload on open/close/reorder/paste, explicit captions/order, removal, partial retry, unknown delivery, view once, and draft/focus return. Attempted launch using installed Playwright; missing `/usr/lib/chromium/chromium` blocks execution. Added Go HTTP fixture regressions for caption validation, membership, atomic history, encrypted refusal and switching encryption while uploading, but Go compiler unavailable in this workspace (`go version` fails). Full Go suite, rendered contrast/layout/keyboard/assistive tech, actual LAN/two-device E2EE/private/failed uploads and known-build acceptance remain open. No LAN deployment, no live data, no update package. Next: QA-04 terminal call-screen lifecycle.

#### Requested messaging quality follow-up — December 19, 2026

- Media progress: explicit attachment saves (including encrypted files) report received bytes, known total, decryption/preparation, cancellation and failure; the viewer shows the same active save. Opening a full photo and encrypted media display actual transfer progress; progressive/native video and lazy images retain streaming/loading behavior, using indeterminate buffering/loading when byte totals cannot be observed. No guessed percentages and no extra timestamp footer. Existing view-once request/consume behavior is retained; no new web restriction.
- Conversation dates: readable local-calendar day separators and a non-interactive floating pill tracking the first intersecting dated message during scroll, with Today/Yesterday or a calendar date and idle hide. No fabricated date for undated preview history; albums do not span midnight.
- Android P3.7: shared-source roadmap recorded in [ANDROID.md](ANDROID.md); native view-once is future, gated work, not a current security guarantee.
- QA-04 remains the next existing stabilization slice. No LAN/live data changes or deployment.

Verification: 45/45 frontend tests, TypeScript, changed-file ESLint (no errors; four existing hook warnings), Vite production build and browser fixture syntax passed. Tests cover local-day labels including DST, intersection boundaries, real component date/album rendering, measured streamed bytes, missing/compressed lengths, bounded reads, transfer errors, real E2EE decryption and refusal of ordinary view-once downloads. Added isolated `BLISS_UI_PART=date-download` for 1024×576 light and 390×640 dark browser fixtures, with scroll/fade, preview progress, cancel/save and no one-time requests. Browser launch attempted but blocked by absent `/usr/lib/chromium/chromium`; rendered and keyboard/physical-device acceptance remain pending. No backend changes, no live data or deployment.

#### QA-04 call-end navigation and resource cleanup — December 19, 2026

- End/decline follows the existing participant-authorized endpoint and history semantics. The caller/callee see a concise terminal status, automatically return to chat after 2.2 seconds (5 seconds for a failure detail), or activate an immediately focused Return to chat control. No history/notification/server contract changes. Replace the ended route; use only the server-confirmed conversation ID, scoped to the same account and present in the successfully loaded authorized list. Missing/inaccessible conversation falls back to the list.
- Per-call lifecycle owns the signaling stream, polling, media permission, WebRTC peer, tracks, recovery clocks and return timer. A terminal observation interrupts pending permission/relay/SDP without waiting for it; late tracks are stopped and callbacks ignored. Call-ID changes dispose the old lifecycle. Existing bounded SDP/ICE retries and restart attempts retained, with an initial connection watchdog (45 seconds after peer setup) and recovery watchdog (30 seconds after disconnect) instead of indefinite failed media. Transient HTTP failures are not falsely declared ended.
- Local hangup stops media immediately and waits for server acknowledgement. A network/close failure remains visible with Retry/Return while GET reconciliation continues; no automatic success claim. Confirmed/remote terminal calls never issue a redundant hangup on leaving. Navigation with an unacknowledged in-flight close doesn't duplicate it; after a failed acknowledgement one idempotent end fallback is permitted. Browser exit delivery cannot be guaranteed; backend expiry is unchanged.
- **Verification:** 63/63 frontend tests, 18 of them new controller tests (mock media, transport, peer and clock, both participants, remote/local hangup, decline/accept, expiry, missing ID, permission/relay races, connection/signaling failure and recovery, retries, navigation and cancellation). TypeScript, changed-file ESLint (no errors; three existing Index warnings), Vite production build and fixture syntax passed. Added `BLISS_UI_PART=calls` loopback desktop light/mobile dark UI fixture; Chromium launch blocked by missing binary. Actual React/browser focus/navigation, peer audio/video quality, hardware permission release, call history and two-device LAN verification remain pending. No backend source or live data changes, no deployment. **Next: QA-05 own-profile loading, error/retry and preparation continuity.**

### Phase 8 follow-up — live messaging QA

**Baseline:** user-authored Phase 8 (PR #24), development `d0e0d7d51b32a1effdcb66826a823fe52c18a554`; main not modified. User reported fixed-color Bliss mark, missing sending clocks, stale delivery/read ticks, mobile IME focus loss, delayed system notices via port forwarding, non-interactive reply quotes, reaction overflow and effect-picker lag. These are manual observations, not independently reproduced on the live server.

- Theme-aware shared Bliss mark uses every existing accent and light/dark palette. Calculated worst-case glyph/gradient-stop contrast across six accents: 5.18:1 light, 5.68:1 dark (not rendered screenshot measurements).
- Local pending rows start on submission for text, shared cards, photos/videos, documents/audio, recorded voice, view-once, stickers/GIFs and forwards. Text/card sends serialize per conversation without holding the composer read-only. Media keeps the explicit review/confirmation and actual transfer flow. Pending media uses a neutral label, never a fetched/view-once preview. Local clocks and notices have no server ID, cannot enter deletion/selection/receipt/history operations, and a single tick requires a 201 with numeric server message ID; match exactly by chat/ID on history arrival. Authoritative history retains delivered/read semantics, including group aggregates and privacy. Definite rejection shows Not sent; timeout/5xx/ambiguous acknowledgement shows Delivery not confirmed and asks the user to check before resending. No blind retries or persistent outbox; local notice/text is session-memory only and dismissible. Scheduled messages and generated system notices are not faked as locally sent messages.
- Reconcile immediately after send acknowledgement and relevant mutations and every five seconds in a visible open conversation even if SSE reports OPEN. Skip overlapping timer refreshes. Filter deleted inbound messages from read acknowledgements and keep the last acknowledged read ID monotonic. Backend SSE already sets X-Accel-Buffering: no; actual port-forward/proxy buffering and RTT remain unmeasured. This fallback costs additional foreground requests, including history reconciliation.
- Send tap prevents primary pointer focus transfer; composer stays editable and clears only the submitted draft, so the next draft and emoji picker survive pending sends. Physical IME behavior still needs Android/iOS testing.
- Reply quotes are keyboard-accessible jump buttons with conversation-scoped highlight, reduced-motion support, and up to five authorized earlier-history pages per click for an older reference; unavailable/deleted/expired targets fail gracefully. Reaction menus adapt to narrow screens, use four columns below 400px, clamp to Radix available width/height, and wrap pills.
- Effects: debounce selection previews (180ms), cancel old previews on switching/closing, preserve actual message effects, cap active particles and canvas pixel density, avoid repeatedly allocating the canvas backing store, and animate only the selected style sample. No measured FPS claim.

**Verification:** 75/75 Node tests (including exact ACK/failure and reconciliation unit tests), TypeScript, production Vite build, changed-file ESLint (0 errors; six hook/refresh warnings), browser-fixture syntax. Browser fixture `BLISS_UI_PART=outgoing` adds 390px dark and 320px light touch emulation, quick successive sends, clock/ID reconciliation, focus, reply highlight and intentionally silent OPEN EventSource synchronization. Existing authenticated fixture updated for new pending/send semantics. Chromium launch failed because the executable is missing; fixtures not executed. Go source/schema unchanged and Go compiler not available here. No live data, deployment, or LAN update.

**Release acceptance still required:** verify instant clock for each real send type and no duplicate/fabricated ticks under delayed/dropped acknowledgements; two accounts with read-receipt privacy on/off and group delivery; blocked/cleared/expired messages; physical Android/iOS keyboard staying open during repeated sends and emoji selection; original/reply jumps across loaded and older history; reaction/attachment menus within viewport at 320/390px and landscape/keyboard-open, both themes; rapid effect switching while typing, FPS/CPU; system/call notices on LAN and through the actual port forward. Keep durable/idempotent offline outbox in P1.6. Do not deploy automatically.

#### QA-05 profile preparation and recovery — December 19, 2026

- Baseline: development `685f28211505ac2471e118b1bc36641c599273a5`, all local frontend source/docs/tests/public files verified against its Git tree. Audited the authenticated GET/PUT `/profile` contract (`backend/profile.go`): avatar, name, email, about, phone and location are strings. No backend or privacy contract changes.
- Own Profile and the Settings account summary now use one shared request lifecycle and visual loading feedback. Full view/edit skeleton follows the actual identity and flat field hierarchy; compact summary reserves the avatar/name/about space. Theme tokens, motion-safe animation, a screen-reader status and a 44px keyboard-reachable retry affordance replace bare loading text. Settings' other features remain available while the summary loads or fails. An unsigned preview does not make profile requests. The existing pre-paint/startup shell remains unchanged.
- Initial load, failure, retrying and ready are distinct. A successful HTTP status with missing/invalid profile fields does not reveal an empty editor or cause a profile-field crash. One active GET per mounted panel; retry is deliberate, duplicate retries are suppressed, aborted/late responses cannot populate an unmounted panel. Protected's account-keyed remount and render-time account guard prevent stale account display; no new persistent/private profile cache. Focused retry remains the same control during failure/retry and returns into newly loaded content on success if focus did not move elsewhere.
- Entering edit from Settings uses the confirmed data on arrival without an extra request or first flashing a view form. Save uses the existing validated fields and unchanged payload/photo contract; only a valid server acknowledgement shows success. Rejected or unconfirmed saves retain edits and photo in the active form; leaving aborts the local wait, not a guarantee of rollback of an already committed write. Cancel issues no update request. Other privacy, chat and destructive operations are unchanged.
- **Verification:** 80/80 frontend tests passed (five new tests: full GET/PUT shape validation, pending/retry/malformed responses, failure/authorization, disposal/account isolation including a transport ignoring abort, and actual skeleton/retry markup); TypeScript, changed-file ESLint (0 errors/warnings), production Vite build and browser-fixture syntax passed. Calculated source-token main/secondary text contrast on the error card: 19.99:1 / 4.75:1 light and 13.39:1 / 6.77:1 dark; actual rendered contrast/layout and focus remain unverified. Added loopback `BLISS_UI_PART=profile-loading` at 1024×576 light and 390×640 dark with reduced motion, delayed/failing/invalid GET, retry focus, late response, compact summary/settings access, editing and failed-save draft retention/no unintended writes. Attempted Chromium launch; absent `/usr/lib/chromium/chromium` blocks execution. No server or live data changes, no release binary or LAN deployment.
- **Next:** QA-06 contact/media loading, contact identity wrapping and target sizing. Retest real cold startup/profile under slow network and explicit light/dark/system, keyboard/screen reader/reduced motion and physical devices with a known deployed build; preserve all previous open acceptance checks.


#### QA-06 contact and media continuity — December 19, 2026

- **Read-only baseline:** development `f87fd4f646637c8ef88977e9ffdda9b27a1b7e6a`, main `3dd3cb5d82630af54ffed04c97a608a0f54306cd`; local frontend/source/tests/docs/public contents matched the exact development Git blob hashes. The contact response fields and privacy filtering were checked against backend source. No requests to the .230 server, and its revision and actual viewport remain unverified.
- **Media:** `LoadingMediaImage`, `TrackedVideo`, `MediaTile`, GIF/sticker tiles, viewer strip and contact gallery use explicit loading, failed, unavailable-thumbnail and decoded states. Keep a decoded low-res image/poster while full bytes and the first decoded image/video frame arrive; hide broken image glyphs/undecoded video, reserve the same aspect ratio and expose an appropriate status. Use theme surfaces in chat/profile and a deliberate dark viewer surface. Existing timestamps stay in media frames; larger fullscreen target leaves room for playback time. Native video first-frame loading uses preload=auto only after opening/playing, with real tracked progress where supported and indeterminate native buffering otherwise; physical/mobile data-saver and actual buffering still need verification. GIFs keep viewport/reduced-motion playback behavior.
- **Privacy/behavior:** contact gallery can still use the original photo if no thumbnail exists, whereas the viewer strip only requests existing thumbnails or uses existing inline placeholders. View-once remains excluded; the dedicated route/component, E2EE retrieval/decryption and privacy/authorization contracts are unchanged. Viewer navigation follows exact message ID instead of shifting indexes; if that attachment disappears, close rather than silently displaying another. No new backend requests for nonexistent thumbnails. Existing download, block/unblock, encryption, group handoff and disappearance semantics remain unchanged.
- **Contact sheet:** larger identity typography, email on a full-width selectable line with emergency wrapping instead of break-all, larger secondary labels and targeted 44 CSS px photo/close/copy/media/row/viewer controls. Contact profile reads are cancellable and scoped, validated against the requested member, with an explicit recovery action. Clear previously displayed details when switching/closing/blocking; honor the server's privacy-filtered optional fields. Preserve handoff to viewer/encryption/chat and normal close focus return. Contact-only closing overlay hides immediately to prevent old content ghosting.
- **Verification:** 83/83 frontend tests, including three new media presentation policy and actual server-rendered markup tests; TypeScript, changed-file ESLint, production Vite build (existing chunk-size warning), and browser fixture syntax passed. Added loopback-only `BLISS_UI_PART=media-loading` covering delayed full photo/video, failed/absent thumbnails, forbidden view-once fetches, email layout/contrast, retry and actual hit areas at fixture CSS viewports 1024×576 light and 390×640 dark. Chromium could not launch: `/usr/lib/chromium/chromium` missing. So visual transitions, measured browser contrast/hit areas, real browser keyboard/screen reader, data-saver/device playback and production acceptance are **not verified**; retain the original manual report and previous QA gates. No backend edits, binary/release artifact, main changes, deployment or live data operations.
- **Next (amended by user direction):** defer QA-07 persistent New Group labels, participant selection and associated direct-contact consolidation; proceed with QA-08 without changing group functionality.

#### QA-08 jump-to-latest layout — December 19, 2026

- **Read-only baseline:** development `8a3e02eed89455294202018384cedb3bdc3a9a8b`, main `3dd3cb5d82630af54ffed04c97a608a0f54306cd`; all 247 local frontend/docs/tests/public files matched the development Git tree. User explicitly requested skipping group work for now; QA-07 is deferred, not deleted or marked done.
- **Implementation:** the former absolute jump button now has a dedicated normal-flow control row outside the clipped scroll viewport, above the composer/reply chrome. It uses the theme tokens, a visible “Latest messages” label and a minimum 44 CSS px button height. Tradeoff: the row temporarily uses about 49 CSS px of vertical room while reading older messages; it fully disappears near the end so the usual history has no permanent padding or extra blank row. Message widths, timestamps, media, pagination, date pill, drafts and chat semantics are unchanged. No group-related or backend changes.
- **Scroll/accessibility:** measure remaining history against the viewport without the temporary row using its actual height; show at 96 CSS px, hide below 80 while visible to avoid oscillation at fractional zoom. Recalculate after scroll/content/viewport resizing, follow readers already at the end, retain offsets for readers further up and keep the existing new-message/older-page behavior. The history is a focusable named region; if the jump control disappears while focused, return focus there without summoning the mobile keyboard. Button remains pointer/keyboard operable, with theme-token contrast and focus styles. Existing date pill stays anchored to the history viewport, not the row.
- **Verification:** 87/87 frontend tests passed (four new scroll geometry tests plus real static history markup checks), TypeScript, changed-file ESLint, production Vite build (existing chunk-size warning) and browser fixture syntax. Added isolated `BLISS_UI_PART=jump-lane` fixture with long text, image/timestamp, lane/history/composer geometry, button hit target, theme contrast, transient resize, threshold stability, keyboard focus, draft retention and end-of-history alignment at 1024×576 light, 390×640 dark and 320×350 light CSS viewport fixtures. Launch blocked by missing `/usr/lib/chromium/chromium`. These dimensions simulate narrow/short layouts; they are not measured live viewport or actual Brave 175% browser zoom. Browser/physical acceptance, actual contrast/keyboard/reflow and existing pagination integration remain open. No live server access, release binary, deployment, main changes or live data operations.
- **Next:** P1.3 double-tap reactions implemented below; P1.1 scheduled-send verification remains gated and QA-07/group work stays deferred until the user requests it.

#### P1.3 double-tap reactions — December 19, 2026

- **Read-only baseline:** development `988f7534b00d3921b03aa6c220c91850c11db4a4`, main `3dd3cb5d82630af54ffed04c97a608a0f54306cd`; all 249 local frontend/docs/tests/public files matched exact development Git blobs. Reviewed the exact-head backend `reactions.go` (one reaction per person, empty Unicode payload removes it, another emoji replaces, membership/hidden/deleted/system checks and existing unblocked route); no backend or API changes.
- **Control:** Settings → Reactions, enabled by default with ❤️; choose from the existing quick/more Unicode emoji list (no sticker IDs or arbitrary payloads) and turn off the shortcut independently. Device-local, authenticated-account-specific local storage key, separate preview key, corrupt/unavailable storage fallback. No new server preference or cross-device sync. The choice is first in the existing direct-chat reaction picker without losing any previous emoji or sticker actions; normal keyboard and mouse access use that picker. Settings use the active emoji pack with native fallback and real radio labels/selection/focus.
- **Gesture:** direct-chat, touch primary pointer only, eligible ordinary text bubbles. One history-level recognizer requires two completed stationary taps on the same bubble within 320 ms, each at most 220 ms, with movement tolerance 10 CSS px and inter-tap proximity 24 CSS px. Cancel on different message, control, active selection, movement, scroll, pointer cancellation, second finger, context menu, overlay, visibility/blur or disabled/removed target. Defer the mutation until the next animation frame to allow native selection/cancellation; never preventDefault or clear selection in this shortcut. Desktop double-click remains native word selection rather than a reaction. Exclude attachments (including captions, view-once, media zoom and audio/doc/sticker playback), cards, unavailable/deleted/system messages, selection mode, blocked/busy chats and group chats (user deferral). Inline links, reply buttons, effects and code selection retain their own interactions.
- **Effect:** call the existing reaction flow once per recognized pair; same favourite removes yours, other favourite replaces only yours, no mutation to other users' reactions. Do not start a second shortcut on the same message while an existing reaction request is outstanding. Existing picker, optimistic pills and failure rollback remain available; no new send path, no fabricated acknowledgement, no change to existing E2EE/reaction metadata visibility, privacy rules or grouping. No live account/settings data was touched.
- **Verification:** 94/94 frontend tests including seven new tests for recognizer timing/target/movement/cancellation, toggle/replace/count behavior, eligibility, preference isolation and complete picker ordering. TypeScript, changed-file ESLint (two existing Index hook warnings), production Vite build (existing chunk-size warning), browser fixture syntax passed. Added loopback-only `BLISS_UI_PART=quick-reactions` covering touch add/remove, single/different-message taps, pending request guard and failure rollback, desktop mouse selection, keyboard favourite, setting persistence and disabling, at 390×640 dark touch and 1024×576 light desktop fixture viewports. Browser could not launch: `/usr/lib/chromium/chromium` missing. Actual pointer-event ordering with swipe/long-press, desktop/touch rendering, screen-reader and device/zoom behavior, failure/reconciliation across real accounts remain pending. Main and .230 untouched; no release binary or deployment.
- **Next:** P1.4 recent and favourite emojis implemented below; scheduled messages stay gated, QA-07/group features deferred.

#### P1.4 recent and favourite emojis — December 19, 2026

- **Read-only baseline:** development `64e986ea7c03b12c747471d5e7980fde73a94d2f`, main `3dd3cb5d82630af54ffed04c97a608a0f54306cd`; all 253 local frontend/docs/tests/public files matched the development tree. Existing picker already supported name/emoji search and three packs; extend that picker, not a second one.
- **Collections:** Recent, Favourites and All with clear selection affordance; open on Recent if populated, otherwise Favourites or All. Explicit Edit/Done favourites mode uses a star and real toggle buttons (add/remove without inserting or sending a message); favourite glyphs are marked, and empty collections have a browse action. Most recent accepted picker insertions first, deduplicated, capped at 32. Only successfully accepted composer insertions count, not typed/pasted message text, reactions, searches or failed insertions. Favourites independently newest-added first, capped at 256; clear recents immediately without touching favourites, P1.3 shortcut, messages or draft. Preference survives chat switches and reloads using an authenticated-account-specific local storage key with separate preview key and in-memory fallback; same-account storage events update other tabs (last-write-wins, no conflict-free cross-device sync). Local emoji preference is not encrypted; no message contents, queries or server writes are stored by this feature.
- **Search/native:** preserve every existing 239 bundled emoji and Twemoji, Noto, System rendering. Search names and categories case-insensitively and across word order; paste one valid emoji grapheme (e.g. skin-tone, ZWJ family or newer flag) into search for a System fallback if absent from bundled assets. No expanded artwork/catalogue or third-party fetch. Validate exact graphemes, discard invalid/multiple/text/sticker values and bound corrupt storage; old engines without Intl.Segmenter retain the bundled choices. Preserve Unicode sequence exactly in the composer and use existing native fallback wherever a sprite is absent.
- **Interaction:** compact themed collection buttons, 44px emoji targets, focus outlines, visible favourite state, explicit close, search clear, keyboard Tab/Enter/Space plus arrow/Home/End navigation within the grid. Stable focus on favourite removal and recent clearing; when opened via focused composer, preserve its focus where supported, and existing insertion path restores caret/focus and keeps the picker open. No change to sending, encryption, privacy, destructive action, reaction shortcut, group-specific functionality or backend behavior. Short viewports can scroll the picker header/body rather than clipping the action row.
- **Verification:** 101/101 frontend tests (seven new tests covering grapheme validation, recent bounds/dedup, favourite and clear isolation, corrupt/account-scoped storage, search/Unicode and actual React provider render isolation), TypeScript, changed-file ESLint (two existing Index hook warnings), production Vite build (existing chunk-size warning) and browser fixture syntax passed. Added loopback-only `BLISS_UI_PART=emoji-history` at 320×568 dark touch and 1024×576 light desktop, covering edit without insertion, Unicode exact insertion/caret, arrow/keyboard access, pack switching, recents ordering, clearing, favourite removal/focus, cross-chat/reload/account isolation and no message writes. Browser launch blocked by `/usr/lib/chromium/chromium` missing; real browser touch/IME/focus, screen reader, responsive fit, storage-event and physical device acceptance remain pending. Retain prior manual QA/security gates. No .230 access, deployment, release binary, main or live data changes.
- **Next:** P1.5 quick chat switcher implemented below; P1.1 scheduled messages still gated; QA-07 and other group-specific changes remain deferred.

#### P1.5 quick chat switcher — December 19, 2026

- **Read-only baseline:** development `ca019e5786702e55ff89ff8cd71b7840f1fbd3cb`, main `3dd3cb5d82630af54ffed04c97a608a0f54306cd`; 257 local source/docs/tests/public files matched the development tree before changes.
- **Entry points and interaction:** Ctrl/Cmd+K in the chat workspace, a 44px sidebar button beside the existing search, and Switch conversation in chat options (also on mobile). Search existing authorized names locally, case/accent/whitespace-insensitively, with multiword matching, exact/prefix/partial ranking and stable ordering. No message-body or contact-email search in this dialog, no additional API requests while typing, and no stored search queries. Existing sidebar search is unchanged. Archived chats are included and labelled, not unarchived; pinned, blocked, current chat and unread indicators retain meaning. Existing group chats are navigable like other authorized chats; group-specific work stays deferred.
- **Keyboard/focus:** labelled modal and combobox/listbox, announced result count, active option, arrows and Enter, IME/repeat protection, touch rows, constrained scrolling and theme tokens. Escape closes the switcher instead of the conversation; cancel restores its opener; selecting another conversation focuses the new header without forcing a mobile keyboard. Opening is guarded while a dialog/menu/attachment layer, edit, selection, recording, active transfer or destructive mutation is present. No shortcut from Settings/Profile/New Chat to avoid discarding unsaved forms. Uses existing chat-selection/read-receipt path and retains persisted text/reply drafts; existing transient decorative effect selection is not persisted by this phase. No change to message delivery, encryption, privacy, preferences, confirmation semantics, backend or live data.
- **Verification:** 106/106 frontend tests passed (five new tests for ranking/Unicode, stable archive ordering, identity-only search, navigation boundaries and shortcut eligibility). TypeScript, changed-file ESLint (three existing warnings in AppSidebar/Index), Vite build (existing chunk-size warning) and browser fixture syntax passed. Added loopback-only `BLISS_UI_PART=quick-switcher` at 1024×576 light desktop and 320×568 dark touch, including search isolation, keyboard navigation, Escape, Clear chat cancellation guard, two independent drafts, archived selection and no message/preference mutation. Actual browser launch blocked by missing `/usr/lib/chromium/chromium`; verify keyboard/focus behavior, real contrast, responsive fit on physical devices and screen reader before release. No deployment, release binary, main, .230 or live data changes.
- **Next:** P1.6 offline send queue implemented behind a release gate below; P1.1 remains gated, QA-07 and group-specific work stay deferred.


#### P1.6 offline send queue — December 19, 2026

- **Read-only preflight:** development `6253e26eb6a5fd2941d4b84998402a19fea3732a`, main `3dd3cb5d82630af54ffed04c97a608a0f54306cd`; 260 local frontend/docs/tests/public files and 12 existing Go files matched their remote blobs. Read additional backend authorization, E2EE, deletion, integration-test and schema files at the same tree. The prior send path had no server idempotency key, so retrying its ambiguous HTTP response would be unsafe.
- **Scope and gate:** experimental, disabled by default; versioned `GET /outbox/capability` requires authenticated session and advertises v1 only with `BLISS_EXPERIMENTAL_OUTBOX=1`. Use only after isolated Go, real browser and two-device acceptance. Supports already-encrypted direct-chat composer text, Unicode/markdown, existing effects and valid reply reference. Attachment/voice/sticker/card/view-once/forwarding, plaintext and group queues are **not** implemented. No unauthenticated/offline unlock, background service-worker or cross-device queue synchronization. Known-offline composer sends outside scope retain their drafts rather than losing them. Reconnect with authenticated account and foreground page; no prompt is emitted by unattended delivery.
- **Secure local persistence:** up to 100 pending items per account in IndexedDB, non-extractable AES-256-GCM key per account, random nonce and AAD binding account/chat/operation/creation metadata. Text, reply and effect/recipient details are inside ciphertext; acknowledge the composer only after committing storage, and keep draft on failure. No local plaintext outbox fallback. Account-scoped Web Locks serialize workers and cancel/retry across tabs; foreground poll/reconnect reads confirmed queue and drains oldest eligible item per conversation. Review/failed head preserves per-chat order; unrelated chats may progress. Transient errors back off to at most 60 seconds. A missing or changed device snapshot, blocked/missing chat, changed verified safety number, invalid reply or crypto failure cannot silently send. Explicit review uses fresh recipient set and existing verification; server revalidates all recipients, direct membership, block state and reply visibility/expiry in the transaction. Offline cancellation is immediate only if never attempted; otherwise record cancellation pending, later reconcile server outcome. Sign-out unmounts worker; retained jobs resume only for the same authenticated account/device after reauthentication, subject to fresh review. Encryption at rest is **not** a hardware vault or password-protected storage; same-origin script/device compromise can access browser keys, and queue metadata is visible locally. Existing session draft storage was not replaced; a crash between local queue commit and draft clearing could leave the old draft visible, so users should inspect the queued row before manually resubmitting. No matching by text.
- **Delivery semantics:** `/outbox/{owner}/{chat}/{operation}` separate GET/POST/DELETE handlers check authenticated owner and direct membership. Atomic message + outcome insert prevents duplicate insertion for one logical operation across retries, lost acknowledgements and tabs. A cancellation tombstone blocks a late POST; if already sent, report the actual outcome instead of deleting a real message. Mark attempted durably before POST, reconcile by exact same operation ID before retry, accept only confirmed sent ID and server delivery timestamp or cancelled result; no fabricated ticks or queue-time-as-send-time. Tombstones intentionally persist even after clear/delete/expiry (metadata only; retention/scale review needed before general release). Existing history loading, real delivery/read receipts, disappearing timer (actual server delivery timestamp), clear/delete, and encryption contracts remain authoritative. Existing live data, server, release binary, main and group-specific behavior not changed.
- **Verification:** 116/116 frontend tests, including ten new tests with real AES-GCM/WebCrypto E2EE encryption and simulated storage/network, account/metadata tamper, lost ACK reconciliation, retry/cancel barrier, FIFO, storage error, device set change and strict no-plaintext path. Three reduced SQLite tests of actual ledger DDL/SQL passed (atomic rollback, unique outcome/cancel barrier, owner scope and tombstone persistence). Changed-file ESLint (two pre-existing Index hook warnings), TypeScript, Vite production build (existing chunk-size warning) and browser fixture syntax passed. Added Go HTTP integration tests (authorization, ciphertext-only, rollback, repeated operation, cancellation, block/device review, default gate), **not executed**: selected environment does not contain a Go compiler (`go test` reports `Unknown option: test`), and only the necessary Go sources were reconstructed. Browser fixture `BLISS_UI_PART=outbox` at 1024×576 light and 390×640 dark covers actual IndexedDB/Web Locks, offline cancel, same-operation reload, lost acknowledgement and recipient review; launch blocked by missing `/usr/lib/chromium/chromium`. Do not enable until CGO Go suite and browser fixture pass, plus physical multi-tab/account, sign-out/reload, offline/reconnect, device revocation, block/delete/expiry, ambiguous cancellation, port-forward delays, and real delivery/read receipt acceptance. No release or automatic deployment.
- **Next:** P1.7 message reminders; P1.1 and P1.6 remain release-gated, QA-07 and group features remain deferred.


### P1.7 message reminders — December 20, 2026

- **Preflight:** checked development `2f9984d942b52d3a549d0edc4c1c516eb447851f`; existing local frontend, tests and docs matched the exact Git tree (workflow changed only in the previous README/CI commit). The previous Ubuntu build passed all CI checks. The selected phase follows P1.6; group work and previously gated features remain deferred.
- **Private account scope:** new additive SQLite `message_reminders` table stores only owner ID, confirmed message ID and UTC epoch due time. Authenticated `GET /reminders` and message-scoped PUT/DELETE validate direct membership, matching chat/message, non-deleted/non-hidden message, no system notice, disappearance timer or view-once attachment. No copied text, decrypted content, attachment, preview, recipient name or notification subscription. One reminder per account/message, up to 100 per account; revision-by-previous-due prevents stale-device snooze/cancel and identical still-valid PUT is idempotent. Delete-for-me removes only that owner's reminder; tombstones remove all reminders for that message and restore does not recreate them. FK cascade on message removal; list independently rechecks eligibility. No new chat send, read/delivery receipt, broadcast, server push, encryption change or widening of destructive actions.
- **UI:** direct-chat message actions (including eligible viewer/album item actions) → Remind me; local civil time entry/explicit interpreted zone, hour/tomorrow/next-week presets, future bounds. Sidebar Reminders shows due/upcoming, edit, cancel, snooze ten minutes, open original conversation through its existing authorized navigation and bounded history jump. For very old/hidden album rows, the existing history/viewer navigation limits still apply. Refresh revalidates before navigation; errors preserve control and do not claim success. Theme tokens, modal focus restoration, keyboard controls, compact responsive rows. Preview, groups, optimistic/system/expired/disappearing/view-once/deleted messages are excluded.
- **Delivery limitations:** authenticated account reminders synchronize by GET reconciliation (15-second awake-page poll and visibility/reconnect). Generic in-app alert once per due revision per mounted app; explicit account/device-local opt-in requests browser notification permission, with generic hidden-tab alert only when supported. No body or sender in OS alert; no background Web Push/closed-tab guarantee, no alerts after sign-out. Browser throttling/clock differences and multiple tabs/devices may delay or repeat alerts; the due list is authoritative when opened. Browser permission denial is not a reminder-write failure.
- **Verification:** all 121 frontend tests passed (five new for durable-ID eligibility, sanitized/bounded list, due and snooze identities, local time conversion and error states), reduced SQLite schema/predicate/cleanup test passed; TypeScript and Vite production build passed locally (existing chunk-size warning). Added Go HTTP tests for authenticated ownership, no leakage or receipts, time bounds, CAS/idempotency, cleanup on hide/delete/restore, view-once/system/disappearing, quota and group rejection. Go compiler is unavailable locally, so verify these with the exact commit's Ubuntu workflow. Isolated browser scenario `BLISS_UI_PART=reminders` for 1024×576 light and 390×640 dark covers no write before confirm, restricted actions, saving, due/snooze, refresh failure, navigation, cancel, theme/viewport and keyboard focus; launch blocked by missing Chromium executable. Physical device, two-account/cross-device, notification permission and clock/DST boundary acceptance remain open; scheduled/offline queues remain gated. No LAN access, deployment, or live data changes.
- **Next:** P1.8 message yourself (private self-chat), then continue independent priorities. Keep group work deferred.


## December 20 — chat-shell polish and modern emoji coverage

User-requested refinement before P1.8, without changing message, encryption, block, Clear chat, status audience or group semantics.

- Latest messages: compact transparent-lane pill, no full-width opaque card, preserving the existing non-overlap/scroll guard. Mobile: track keyboard viewport on touch devices and use compact composer safe-area padding while open; no forced blur/refocus or zoom restriction. Composer input border/ring removed; a subtle contrast-safe inset cue still indicates keyboard focus. Tap for info and name both open the same direct-contact sheet.
- Sidebar: account-scoped real profile photo (initials fallback, updated after confirmed save), top Settings, no redundant theme dropdown, floating plus routes to existing direct/group start panel. Extra conversation width on desktop and list scroll clearance, existing Starred/quick switch/reminders preserved. No group feature work.
- Status: active authorized peer count and ring, 30-second visible polling plus open/reconnect refresh; no background plaintext, read-receipt, unread-count or persistent status state. Indicator describes active updates, not unseen updates. The existing encrypted status POST/DELETE and audience APIs are unchanged.
- Emoji: 3,944 Unicode 17 fully-qualified sequences, with 239 original designs and 3,705 self-hosted modern Noto sprites. HarfBuzz verified one nonzero glyph for all entries in Noto Color Emoji 2.051; no proprietary WhatsApp artwork or external request. Twemoji/Noto use the modern local fallback; System, and raw editable native textarea rendering, still depend on the device. Category and paginated results prevent rendering thousands of buttons. Provenance and font/Unicode license text are included. Static assets add 3.97 MB, delivered per sheet on demand, and Vite still reports the existing large-chunk warning (entry ~1.31 MB uncompressed).
- Verification: 124/124 automated frontend tests; TypeScript and Vite production build pass locally. Existing browser fixtures updated for Settings-only theme navigation and expanded emoji artwork; a new isolated `BLISS_UI_PART=polish` scenario covers top avatar, FAB, status badge, compact composer, subtitle, mobile visual viewport, modern glyph and no sends. Browser launch attempted but blocked by missing executable `/usr/lib/chromium/chromium`; physical keyboard/zoom and screen reader checks still pending. Verify the exact development commit via Ubuntu artifact workflow before the established CI updater is used. No changes to main, local server or data.
- Next: P1.8 message yourself (implemented below); group work deferred as requested.


### P1.8 message yourself — December 20, 2026

- Preflight: development `763c90d495fda8ce62c9f2f08501529d73610f58`. Keep the direct pair constraint and group membership unchanged. Add a one-owner `self_chats` mapping with an idempotent authenticated POST and one real participant in the existing view. The transaction creates the encryption marker before accepting content.
- New conversation → Message yourself; the private chat appears in the list and existing search/quick-switch/forwarding destinations. Empty-state and message info explain private notes and saved status. No simulated presence, peer receipts, block, mute, call, scheduled send or view-once action. Existing pin/archive/star/reminder/search/clear actions retain their scope. Opening New conversation no longer forces the mobile email keyboard.
- Encrypt user-authored content with existing E2EE text/media/card/sticker paths to every currently active device of the owner (including configured recovery). Server rejects missing or foreign device wraps and plaintext, and client checks the sole member and device ownership. Existing device-change review applies. Earlier messages may need the recovery key on a newly linked browser. Ordinary message metadata and system notices remain visible to the server. Self-chat is excluded from the experimental direct-recipient offline queue; offline drafts remain local.
- Verification: 126/126 Node tests (including recipient validation and actual WebCrypto private-note decrypt/outsider rejection), TypeScript and Vite production build passed. An isolated SQLite migration smoke test checked repeat migration, membership and foreign keys. Added Go HTTP integration tests for session/owner isolation, idempotence, encryption and media, non-peer receipts and clear scope; local Go compiler unavailable, so run in Ubuntu executable CI. Added `BLISS_UI_PART=self-chat` light/desktop and dark/mobile Playwright fixture; local Chromium executable missing. Browser acceptance, actual cross-device and recovery behavior remain to be verified.
- No deployment or live data changes. Next independent priority: P2.1 encrypted photo/video status; then P2.2 encrypted streaming (security/performance review first). Group work and existing release gates stay deferred.


### P2.1 encrypted photo/video status — December 20, 2026

- Read-only preflight: development `e331364df19c232df0a9593804dc5be2ebb62a2c`; local tracked source/test/docs blobs match this exact tree. Keep one active status per account, 24-hour lifetime, and up to ten explicitly selected unblocked direct contacts. Text status is compatible. Multi-item story timelines and full encrypted streaming are not included.
- File composer: supported JPEG/PNG/WebP/GIF photos and MP4/WebM/MOV videos, up to 25 MiB, local preview, optional 500-character caption, clear audience selection, preparation/upload/sharing progress and cancel before final commit. No upload before confirmation. Ambiguous final ACK is reported; no automatic retry and failed draft stays available. Playback depends on browser codec support.
- Encrypt once with a random AES-GCM key; wrap MIME, size, key, caption and media ID in each audience-specific signed status envelope. Reuse existing disk storage, upload quota and pending-blob sweeper. Status media mapping and all audience rows commit atomically, and a failed replacement retains the previous status. Authenticated GET/HEAD rechecks audience, block, deletion and exact expiry, serving only opaque no-store bytes. Replacement/deletion removes authorization immediately; expired/replaced blobs are collected by the existing sweep (normally within ten minutes; abandoned uploads after one hour plus sweep interval). Already downloaded/captured bytes cannot be revoked.
- Viewer: larger responsive photo/video dialog with real download progress, authenticated decryption, signed ID/size/MIME validation, retry, object URL cleanup and cancellation on close or expiry. Fetch media only when opened; sidebar indicator remains metadata-only. Status list refresh removes unauthorized viewers. No full-file streaming change; P2.2 addresses this separately.
- User follow-up: floating new-conversation button uses the existing accent palette (all six accents in light/dark), and self-chat displays real account name with an accent-coloured YOU pill in chat list/header, quick switcher and forwarding; the New conversation action retains its clear Message yourself label. Search also finds self-chat by You and Message yourself. No change to self-chat ownership or encryption.
- Verification: 128/128 full frontend tests before the final search-alias regression, plus targeted alias test; real WebCrypto envelope/ciphertext validation, cancellation and ambiguous-ACK cases. TypeScript and production build checked locally; source colour contrast across six accents: FAB light at least 5.18:1, dark at least 11.12:1, YOU pill at least 8.18:1. Isolated SQLite query/migration smoke passed. Added Go HTTP integration for media access, rollback, block, expiry/replacement/deletion and sweep, to run on CI (local Go compiler unavailable). Added desktop/light and mobile/dark status-media browser fixture, plus self-chat badge/accent checks; local Chromium executable unavailable, so physical media playback and accessibility QA remain open. No live deployment/data changes.
- Next: P2.2 encrypted video streaming and seeking. First version the format and verify independent range authentication, tampering, backwards compatibility and resource use; no group work until resumed.


### P2.2 progressive encrypted video — December 20, 2026

- Baseline: development `269aefb53469d95fe114d66a25374d0a80146145`. Add version 2 for ordinary chat and status MP4/WebM/QuickTime videos; preserve existing 25 MiB bound. Each 512 KiB plaintext chunk is sealed independently with AES-GCM, unique nonce (random file prefix and chunk index), AAD binding total original length and chunk index, and a random per-file key. Existing signed encrypted metadata carries format version, key, MIME and plaintext size. Ciphertext overhead is at most 800 bytes; reuse existing disk quota and authenticated Range endpoints. No remuxing, transcoding or new server dependency.
- New writes are opt-in per account on this browser: Settings → Quick Settings → Progressive encrypted video (experimental). All updated clients can read both versions; previous clients cannot decode new v2 videos. Existing files, GIF/sticker, audio and view-once semantics unchanged. Disable the switch to send v1 again. Full-file download, export and forwarding use authenticated decryption for either version.
- Native playback uses a service worker virtual range URL scoped to the requesting page and random token. The page alone holds the key, fetches each exact ciphertext range with credentials and no caching, checks length and Content-Range, and authenticates before returning a chunk. No persistent plaintext or keys in the worker. Worker streams requested plaintext range with backpressure; cancel or close releases local access. Fallback to full authenticated download if worker/range playback is unavailable; browser codec/container support still applies. No claim of fixed startup time or full-file avoidance for all containers/browsers.
- Server ordinary media and download authorization rejects expired messages even before the janitor; existing block/status audience, hidden/deleted message and view-once routes otherwise unchanged. Previously received bytes cannot be revoked. No live deployment or data changes.
- User explicitly requested skipping local tests. No local build, test, or browser verification performed; existing push-triggered CI remains unchanged. Acceptance pending: chunk boundary and reordered/truncated/tampered ciphertext; v1/v2 transfer, edit, download, forwarding, export; Chrome/Brave/Firefox/Safari and mobile ranges, seek/cancel, expired/removed media, worker updates, fallback, memory and network measurements. Maintain default-off write gate until verified. Next independent priority P2.3 custom sticker packs; group work stays deferred.

### P2.3 custom sticker packs — December 20, 2026

- Baseline: development `c3a0dfd097ac8eb687a951ecf4928d2140f49497`. Keep the existing `/stickers` API and `user_stickers` library unchanged for backward compatibility.
- Backend (`backend/sticker_packs.go`, wired in `backend/main.go`): additive `sticker_packs` and `sticker_pack_items` tables with `ON DELETE CASCADE`, owner-scoped CRUD (`GET`/`POST /sticker-packs`, `PATCH`/`DELETE /sticker-packs/{id}`, `POST /sticker-packs/{id}/stickers`, `DELETE /sticker-packs/{id}/stickers/{sticker}`). Limits: 24 packs/user, 60 stickers/pack, 80-byte name/author, 120-byte license, valid UTF-8 with no control characters. Deleting a pack keeps stickers in `All` by default; `?deleteStickers=1` deletes only stickers exclusive to that pack.
- Frontend (`src/lib/sticker-import.ts`, `src/lib/sticker-packs.ts`, `src/components/stickers/StickerPanel.tsx`): `stickerPackFromArchive` reads bounded optional `title.txt`, `author.txt` and `license.txt` metadata from `.wastickers`/`.zip` archives while keeping `stickersFromArchive` compatible. Sticker popover adds pack filter chips, create/edit attribution form, reorder (←/→), remove-from-pack, delete-pack, and `.zip` export preserving attribution so packs can be shared via existing E2EE file attachments. Sending any sticker from a pack reuses the existing encrypted `sendFile` path.
- Verification: Python SQLite smoke test passed locally (repeat migration, owner-scoped ordering, exclusive-sticker deletion query, cascade delete). Added `backend/sticker_packs_test.go` and `tests/sticker-packs.test.mjs`; `node`, `npm`, `go` and `gcc` are not installed on this Windows host, so Go race/integration tests, TypeScript, Node unit tests, Vite build and browser/physical acceptance remain pending (push to `development` to run Ubuntu executable CI).
- Next independent priority: P2.4 voice message transcription; group work and QA-07 stay deferred.

