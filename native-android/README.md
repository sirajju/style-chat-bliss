# Bliss Dev for Android

The N32 debug client uses Kotlin and Jetpack Compose. It runs alongside the existing Bliss Android app under `app.bliss.messenger.native.dev`. It connects directly to the Go server using OkHttp. It uses design tokens in `shared/generated` and checked-in Android vectors generated from the web artwork.

## Build

Use JDK 17, Android SDK platform 35 and Build Tools 35.0.0. Set `ANDROID_HOME` or use Android Studio to open this directory. From this directory run

```sh
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug signing keys vary between machines and CI. For repeat installs use builds signed by the same key. The app requires Android 8.0 or later. Device linking and sending require Android 12+ for Android Keystore key agreement. The CI workflow uploads the debug APK separately from the Capacitor and N0 builds.

## Test with a separate account

1. Launch **Bliss Dev**. Enter the server's HTTPS origin, including any nonstandard port. Use a name covered by a certificate Android trusts. The app adds `/api`. An untrusted LAN certificate will fail validation.
2. Sign in or register. Servers configured for email verification prompt for a code. **Forgot password?** supports email codes and saved recovery codes.
3. Tap the **+** button and enter a contact email or select **Message yourself**. Open **Review encryption**, then **Link phone**. Linking registers a new pair of public keys. Private keys stay in Android Keystore. This changes the safety number on other clients.
4. Compare the safety number with your contact over a separate channel before approving. Changes to the active device list pause sends until reviewed again. Tap a message to reply or react. Message text is encrypted. Reaction emoji and reply IDs are visible to the server.
5. For older history, open **More → Encryption** and **Unlock older messages**. Enter an existing 24-character encryption recovery key locally. Only messages addressed to that key can be unlocked. The unlocked key and drafts are held in memory until logout or process exit. Device identity and approvals persist per server and account.
6. Select **Attach** to send up to 30 supported photos and videos or one document, up to 25 MiB per file with an optional caption. Use **View photo** for an in-memory preview or **Save file** to export a decrypted copy to a destination you choose. Saved copies remain there after logout or message expiry.
7. Scroll up and tap **Load earlier messages** for another 100 messages. Direct chats acknowledge the latest readable incoming message when visible in the foreground. The server applies the account’s read receipt preference.
8. Open **Profile → Edit profile** to update the name, about, phone, location and photo. **Save** updates the server. Profile data follows server visibility rules and is separate from encrypted messages. System, Light and Dark apply immediately on this phone. Sign out is available here and in the chat list’s **More** menu.
9. Tap the microphone with an empty composer, grant microphone access and tap **Stop** to attach a draft. Tap **Send** or **Remove**. Leaving the app during recording cancels it. Recordings stop after 60 seconds. Supported audio plays inline and video opens full screen after the complete file authenticates.
10. Tap one or more messages to delete them for yourself. Eligible sent messages can be deleted for everyone for 60 hours. Use **More** → **Clear chat** to clear your own history through the confirmation snapshot. Forward selected readable, non-disappearing texts and attachments between approved direct chats, groups and personal notes.
11. In a direct conversation open **Chat options → More tools → Find messages**. Search runs locally over loaded text, captions and filenames. Load earlier pages to extend the search. Tap one message and choose **More → Star** to bookmark it. The chat list’s **More** → **Starred messages** lists up to 200 recent bookmarks. The server stores bookmark IDs.
12. Open **Settings → Privacy** for presence, photo and profile visibility and read receipts. Use **Settings → Message alerts** for alerts. Unlink an old encryption device only after checking its ID. This leaves its login intact and changes the safety number. This phone and recovery keys cannot be removed here.
13. In a direct conversation tap the phone or video icon in the header. Allow the microphone and, for video, the camera. Test answering, declining, muting, speaker routing and camera switching on two phones. Keep Bliss visible until the call connects. See the N7 background checks below. Direct WebRTC may reveal the peer network address. NAT traversal uses the server’s configured TURN service. There is no bundled public STUN server.
14. Restart and confirm the session is restored. Sign out, restart, then switch servers. Check that no former account data appears. A network failure during logout can leave a remote session active even after local credentials are erased.
15. On a physical phone check light/dark appearance, keyboard, system Back, rotation during a verification challenge and Android Keystore invalidation. These require separate device acceptance.

## N33–N37 WhatsApp parity

Checked with Paparazzi screenshot tests (`./gradlew.bat :app:recordPaparazziDebug`, images in `app/src/test/snapshots/images/`) and unit tests. Everything from N34 on still needs a pass on a real phone.

1. **Chat list:** pill search, All / Unread / Groups chips, a ⋮ menu, and Chats / Updates / Calls bottom tabs. Dates read as a time today, then Yesterday, the weekday, and a short date.
2. **Conversation:**
   - Opens at the first unread message under an "N unread messages" divider.
   - Reply and edit headers sit inside the input pill.
   - Filled star, pin and timer marks.
   - "Forwarded" labels (encrypted payload key `fw`, which the web client reads and sends too).
   - A run of messages sent before this phone was linked shows as one note.
3. **Linking:** the phone registers its encryption keys in the background as soon as an account signs in, as the web client does. "Link phone" in a chat's security details stays as a fallback.
4. **Pages:**
   - Profile, with edit sheets that save straight away.
   - Privacy, with My chats / Nobody sub-pages, blocked contacts, linked devices and storage.
   - Notifications.
   - A Server page under Settings → Account.
   - Message info, showing the bubble on the chat wallpaper with Read and Delivered times.
   - Contact info, with Notifications as its own page, Starred messages, and a full-screen photo.
   - Send contact and the group-forward review are full pages.
   - The Forward page explains the 5-chat limit.
5. **Notices:** they float as a snackbar and hide after 4 seconds, or 8 seconds with Retry.
6. **Sign-out:** also clears decrypted chat previews held in memory, the IDs of played effects and opened gifts, recent emoji, and leftover camera and voice files. `SignOutTest` covers this.

## N32 offline history

Version 0.32-n32 enables offline history by default. Use a separate test account. While the app is open and unlocked it downloads the chat list, profile, privacy and notification preferences, chat avatars, direct contact profiles, group members and readable history. Watch the chat and message counts on the Chats screen. Each page of up to 100 messages commits with a resume position. Link the phone to read encrypted messages addressed to its key. Linking restarts the history scan. Cached data may be stale until refreshed.

The app uses session-bound encrypted records in an app-private SQLite database. Android Keystore protects the database key. Message IDs and opaque indexes remain visible in the database. Eligible N31 copies migrate after connecting. The old limits of 32 chats, 500 rows and 256 MiB of media no longer apply. Downloads consume data and device storage. Opening a visual preview downloads the full encrypted file unless auto-preview is disabled. Other files are stored when downloaded. First sync does not fetch every attachment. Expiring, view-once, deleted, unreadable, system, legacy attachment, card and recovery-unlocked messages remain excluded. **Settings → Privacy → Offline history** disables future sync and removes stored copies. Signing out clears this session's library. Exports and private archives are separate.

### Device checks

- Interrupt the first sync, reopen Bliss, let the progress indicator finish, then restart in airplane mode with a valid session. Check the normal chat list, older pages in a chat with more than 500 messages, profile photos, direct contact details, privacy settings and a downloaded file. Compare an attachment never opened. Reconnect and check edits, deletion, sign-out and storage removal.
- With server outbox support, a linked phone and a previously approved encrypted direct chat, try sending a text after a cold start offline. Confirm the clock changes to checks after delivery and that a device change prevents automatic submission. Calls, media uploads, group and self sends and server preference changes require connectivity.
- Compare the conversation against the web client. Tap and long-press bubbles to reveal actions. Scroll to dismiss. Send a styled reply over a slow connection and check its position through acknowledgement and receipt changes. Select each of the 14 effects before sending and use the sparkle to replay. With system animations disabled effects are skipped.
- Check incoming and active voice and video calls with large text, gesture and three-button navigation, portrait and landscape. Check Flip, audio route and End call. On exceptionally narrow windows scroll the control row horizontally. Check Voice and Video from a direct contact sheet.

## N31 chat continuity

Version 0.31-n31 follows N30. The debug APK is intended for separate test accounts. For live checks use a linked phone and approved recipient devices. Never use real sensitive conversations for acceptance testing.

- Send two texts quickly on a slow connection and keep typing a third draft. Each pending bubble should appear immediately with a clock. A server acknowledgement gives one check. Delivered and read receipts give two checks, with the read color only when reported. Confirm the third draft survives. Try a reply, an approved group, a note to yourself and a rejected send. Failed items can be dismissed or returned to the composer. Check the chat before manually resending an unconfirmed submission.
- With the optional server outbox enabled, lose connectivity after opening an approved encrypted direct chat. Send a text and reconnect with the app unlocked. Inspect Settings → Outbox and verify delivery order. Only a signed envelope survives restart, not its in-memory preview. A phone starting offline opens saved history read-only. Group and self sends require a connection.
- Send photos and videos. Check the in-chat upload indicator and Stop sending action. Visual previews in history automatically download the full encrypted file by default. **Chat options → More tools → Auto-download photo and video previews** controls this per chat. Check mobile data use. Video frame extraction requires Android 8.1 or later and a supported codec.
- Scroll down the conversation list, visit Settings, then go back. Check the list position and cached profile pictures. Open a chat and immediately go back while history loads. Check that a late response cannot reopen it. Verify your account name and YOU badge in the list and chat header. Scroll far up in a chat and jump to the newest message with the floating arrow. Check for a stable composer position, with and without the keyboard.
- Enable **Settings → Privacy → Offline history** while connected. Open chats and download media. Restart in airplane mode with a valid session. Search by filename, open photos, play audio and video, and export a previously downloaded document. Compare a file that was never downloaded. Reconnect to refresh stale messages and deletions. Check local storage after removing a chat, disabling storage and signing out.

In N31, offline history kept up to 500 eligible loaded messages in each of 32 recent chats, including groups. A shared 4 MiB row budget can reduce these limits. Authenticated attachment ciphertext uses up to 256 MiB in app-private storage. Least recently used files can be evicted. Metadata and file keys are in the session-bound Android Keystore-protected snapshot. Expiring, view-once, deleted, unreadable, system, legacy attachment, card and recovery-unlocked entries are excluded. The cache cannot import existing Android Files exports or recover media that was never downloaded. Local copies may be stale until the relevant chat refreshes.

## N30 attachment review

Version 0.30-n30 builds on N29. Use separate test accounts and compare with the web app in both themes.

1. Open **Attach file → Photos & Videos**. Pick two photos and a video. Each file must be at most 25 MiB. Tap **+** to append more, up to 30 total. An invalid selection leaves the previous draft in place. The batch picker supports JPEG, PNG, WebP, MP4, WebM and QuickTime. Device codec support varies.
2. Enter different captions, move files in both directions and remove one. Check the selected file, send order, filename, counter and 2,048-byte UTF-8 limit per trimmed caption. Try a long emoji caption on a different file and verify that sending is disabled. Play a video before sending. Check pause, seek, switching files, backgrounding and Back. The preview reads a local file into memory on Play.
3. Confirm the order on the recipient phone. Stop during a transfer and check the remaining count. An in-flight message may still complete. Repeat with a network interruption after the first acknowledgement. Only unsent files should remain. If delivery is uncertain, remove the flagged item and check the conversation before sending it again. Cancel discards the attachment queue. Drafts are in memory and do not survive process exit.
4. Use **Attach file → View once** separately in a direct chat with an empty composer. This path accepts a single photo or video without a caption. Documents, audio, camera capture and incoming Android shares still start with one file.
5. Open a message menu and check the row highlight, Share icon and dark background. Try expanded reactions on the first and last visible messages. Verify scrolling, dismissal and keyboard behavior. Record a voice message through automatic stop at 60 seconds and play the draft before sending.

The N29 browser command below now also exercises adding, reordering and removing a second photo with a separate caption. The browser run supplies visual references. Android rendering and live transfer checks require separate verification.

## N29 message interactions

The 0.29-n29 debug build follows N28. Use two separate test accounts for the following checks.

- Open **Message actions** beside a bubble. Select, reply, forward, pin, star, add a reminder, inspect receipts, edit, report or delete when eligible. Tap the bubble itself to use the existing selection toolbar. Verify that jumping to the original reply works. Copy Text, Share and text-file export require readable, non-expiring text outside view-once messages. Clipboard, shared text and exported files leave the app’s protected storage.
- Tap **React** to choose a quick emoji, browse 48 more or pick a saved sticker. Tap your own reaction to remove it. Check the saved-sticker empty state and a reaction from the other phone. The Android picker uses the account’s saved sticker library. Web-only built-in sticker art is absent.
- **Forward message** shows the original text or count. Search conversations, select a direct chat and confirm the recipient. Selecting a group opens the member review first. Verify that a changed selection or membership prevents the original batch from being sent.
- **Attach file → Photos & Videos** opens a single-file preview with a caption limit of 2,048 UTF-8 bytes. Check Cancel, removal, invalid captions, failed transfers and view once. The Android picker shows thumbnails when available. N30 extends this to batches and video playback. In a received photo or video, check the sender, gallery count, download, actions, zoom, swipe and Back.
- **Record voice message** shows an inline timer. Stop to stage the recording, then Play, Discard or Send recording. N29 used a five-minute maximum. N30 follows the 60-second web timer. Verify permission denial, background cancellation, automatic stop, playback and recipient audio on a phone.

Generate the web references from the repository root with Vite on port 4183 and Playwright configured.

```sh
BLISS_UI_PART=android-interactions BLISS_UI_SCREENSHOTS=../bliss-reference node tests/ui-redesign.browser.mjs
```

This mode uses Chromium’s simulated microphone and a local PNG. It captures the list, message menu, reply composer, collapsed and expanded reactions, forwarding, recording and attachment preview in both themes at 320, 360 and 390 × 844. It closes the fixture without sending or forwarding.

## N28 chat actions and archives

The 0.28-n28 debug build follows N27. The signed-in conversation menu adapts to the phone width. **More tools** expands the native actions within the menu. Authentication and server behavior are unchanged.

- **Chat options → Select messages** keeps the composer visible and shows a circle beside each eligible row. Tap a row to toggle it. Test Forward, Delete, Cancel and system Back. A normal tap on a bubble outside this mode retains the extra single-message actions. The delete confirmation shows the count and explains the scope. Delete for everyone still requires eligible messages within 60 hours.
- **Attach file → View once** opens the document picker for images and videos in direct conversations without a caption. Verify the draft indicator, picker cancellation and invalid-file rejection. The regular photo picker and Camera remain available. Test opening one-time media with a separate account.
- **Chat options → Export chat** and **Settings → Chat backup** show the media option and unencrypted ZIP warning before the download action. Android confirms the destination separately. **Import ZIP** opens the Android document picker before asking for a passphrase. Test cancellation, unlock and deletion with disposable files.
- **Offline history** uses the list and conversation styling for read-only copies. Check saved timestamps, search, the stale-copy warning, reconnect and sign-out. The web app has no separate equivalent offline reader. Use the online chat views only as style references.
- **Call history → Call history options** contains the Missed filter and Refresh. **Edit profile** reserves space below the save row. Check scrolling with the keyboard open.

Generate the new web references from the repository root with Vite on port 4183 and Playwright configured. The Chromium fixture uses test data and stops before deleting or exporting anything.

```sh
BLISS_UI_PART=android-actions BLISS_UI_SCREENSHOTS=../bliss-reference node tests/ui-redesign.browser.mjs
```

The run covers the list, attachments, chat options, export, selection, delete confirmation and backup at 320, 360 and 390 × 844 in both themes. Use the N26 and N27 commands below for the standard conversation, profile editor and call history.

## N27 signed-in panels

The 0.27-n27 debug build follows N26. Authentication, the web app, API and encryption protocol are unchanged. From the repository root with Vite running on port 4183 and Playwright configured, capture the six additional mobile web views at 320, 360 and 390 × 844 in both themes.

```sh
BLISS_UI_PART=android-panels BLISS_UI_SCREENSHOTS=../bliss-reference node tests/ui-redesign.browser.mjs
```

| Screen | Review on Android |
| --- | --- |
| Chats, conversation and contact | Check row spacing, narrow composer wrapping and the separator between phone and location. |
| Profile and Edit profile | Compare photo actions, field spacing and the multiline About field. Scroll with the keyboard open and check Cancel and Save changes. Android accepts up to 25 MiB before processing. |
| Settings | Compare the profile header and the read receipt and connection switches. Tap the entire row and verify TalkBack reports the checked state. Android uses system notification settings and omits browser installation. |
| Call history | Check incoming missed and outgoing unanswered labels, timestamp, redial and return to settings. Android retains the missed filter and manual refresh. |
| Status updates | Start typing or attach media to reveal the audience picker. Sharing still requires eligible recipients and confirmation. Check cancellation, refresh and return to the launching view. |
| Group settings | Check the centred title, photo controls, moderation report and inline rename and invite fields. Verify member actions and destructive confirmations. Android retains device and encryption guidance. |

## N26 rendered comparison

N26 uses N25 as its baseline. A separate test application rendered the Compose components on an Android 14 x86_64 emulator at 160 dpi. The fixture supplies local sample conversations, a ready composer and contact details. The normal debug APK contains no fixture account, API replacements or capture hooks. Authentication screens are unchanged.

From the repository root with the local Vite server running at port 4183, generate the mobile web reference screens using a Playwright installation with Chromium.

```sh
BLISS_UI_PART=android-reference BLISS_UI_SCREENSHOTS=../bliss-reference node tests/ui-redesign.browser.mjs
```

This captures three screens in light and dark mode at 320, 360 and 390 CSS pixels by 844. Touch mode matters because the web UI shows both message controls without hovering. Use the same time zone (UTC), US English, normal font scale, default wallpaper and matching conversation data for comparisons.

| Screen | Check |
| --- | --- |
| Chats | Compare the header, search, status row, avatar centres, draft and unread labels, time column and options button. Check a long title and a large unread count separately. |
| Conversation | Check the day label above the first bubble, including after loading older pages. Compare outgoing and incoming control order, header, caption, composer and wallpaper. On narrow screens the timestamp and receipt must stay together. Groups use first names followed by You. |
| Contact info | Check the avatar, copy actions, separators, counts and notification selector. The speaker button tests the Android notification channel. It needs notification permission and can play a sound. Off disables the test. |

The fixture is a rendering check. Real account navigation, encryption setup, live actions, accessibility, keyboard resizing, scroll position, physical-device acceptance and the other signed-in screens still need verification. Android system fonts and notification controls differ from Chromium.

## N25 signed-in UI

N25 starts from N24 and leaves authentication unchanged. The reference is the signed-in React client at mobile width. Run `node scripts/native-ui-icons.cjs` at the repository root after changing Lucide or the web doodle artwork. Run `node --test tests/native-ui.test.mjs` to check the shared assets and style catalog.

| Screen | What to verify on Android |
| --- | --- |
| Chat list | Check the status count, archived row, avatar fallback, presence dots, draft labels, timestamps and unread badges. Backgrounding should stop presence refreshes. |
| Conversation | Open a short chat and a long group. Check the header actions, date labels, bubble positions, reaction controls, receipt icons, selection, search, keyboard and scroll restoration. |
| Composer | Open Attach, Stickers, Emoji and the sparkles picker. Send a styled text with an effect in both directions between Android and web. Verify replay and disabled system animations. Attachments and contact cards do not carry text effects. |
| Details | Open the contact header and group authors. Check visible fields, copy actions, shared items from loaded history, alerts, disappearing messages and safety controls. Check message info and group forwarding. |
| Appearance | Open **More → Wallpaper**. Verify the doodle, 12 colours, eight gradients, dark dimming, bubble swatches and preview. Reopen the chat to check persistence. Older local patterns remain available. |
| Settings | Change visibility and read receipts under **Quick Settings** and verify them in Privacy. Check notification permission, call history, redial, starred messages and profile navigation. |
| Status and local data | Check audience limits, media preview and expiry. Search saved text offline. Export a ZIP, check the plaintext warning, then unlock and browse a private archive. |

Use the [visual acceptance checklist](#visual-acceptance-still-pending) before approving a release. Native fonts and effect motion are approximations. Wallpapers are local, with no web photo upload or account sync. Android notification controls, security prompts, file pickers and some secondary dialogs retain platform layouts. N26 starts the [rendered comparison](#n26-rendered-comparison) for the list, thread and contact sheet.

## N24 group settings and moderation

Start with **+ → New Group**. Enter a group name and comma-separated registered emails. The creator is the first admin. Names are limited to 120 UTF-8 bytes and the group can contain 100 people including the creator.

Open the people icon in a group header, tap the group name or select **Chat options → More tools → Group info**. The scrollable dialog follows the mobile web group settings. Tap another member’s name to open their contact details.

- Admins can change or remove the photo, rename the group, add registered members, and promote, demote or remove another member inline. Confirm changes to roles, removals and leaving. The last admin must promote a successor before leaving other members behind.
- **Reports** loads for admins when the dialog opens. Refresh the list, inspect the author, reason, time and excerpt, then dismiss a report or confirm message removal for everyone. Encrypted excerpts come from the reporter. Check the context before removal.
- Android retains the 25 MiB picker limit, adds confirmation for promotion and explains the encryption limits on earlier history. Recheck device approvals after a membership change.

For device acceptance compare admin and member accounts against `GroupSettings.tsx`, `NewChatPanel.tsx` and `MessageReports.tsx`. Check both themes, narrow displays with the keyboard up, long names, large text, a full group, photo picker return, dropped permissions, failed updates, stale confirmations and cancellation. Confirm ordinary members cannot see report contents or admin actions.

## N23 conversation UI

This build combines the N22 mobile UI with the conversation improvements from development. The two histories used N14 for different work. Contact and location cards remain part of the native client.

- Scroll through a conversation to see the date at the top. The **Latest messages** button sits above the composer and shows the number of new incoming messages in loaded history while you are away from the bottom. This count is local to the current visit.
- Use **Find messages** to highlight matches in loaded messages, filenames and cards. Close search to restore the conversation position. Select a result and choose **More → Show in chat** to jump to its context. Check both chronological and largest-first media views.
- As of N31, photo and video previews download automatically unless disabled in the chat. **Load thumbnail** remains available for manual loading. Small stickers still preview automatically. View-once media stays excluded. Up to three recent chats retain 6 MiB of thumbnails each, with at most two concurrent preview transfers.
- Tap a preview to open it or long-press to select it. Use **More → Save file** to export a copy. Verify captionless time overlays, cancel and retry, selection actions and app lock during a download.

## N22 mobile UI

Use the mobile layout on the development branch as the reference for Compose. The web app uses the same Bliss mark in `src/components/BlissLogo.tsx`. To refresh the licensed Lucide vectors after a web dependency update, run `node scripts/native-ui-icons.cjs` and `node --test tests/native-ui.test.mjs` at the repository root. The checked-in XML and license ship with Android. Gradle does not need Node.

The gear opens Settings. The star opens starred messages, the bell opens reminders and the arrows switch conversations. Use the avatar for Profile. In a conversation the three-dot button opens More. The phone and video buttons each require confirmation. Use the paperclip for attachments.

### Visual acceptance still pending

Compare the same test account and messages in mobile web and Android at 320, 360 and 390 logical pixels in both themes. Match font scale first and exclude system bars. Check the following against the React components before declaring parity.

| Area | Reference | Compare |
| --- | --- | --- |
| Access | AuthLayout, Login, Register, ForgotPassword | Server entry, field and label spacing, keyboard, errors and code entry |
| Chats | SidebarHeader, AppSidebar, ChatItem, EmptyState | Empty, long names, unread, drafts, archived, search, menu and new chat |
| Messages | ChatHeader, MessagesArea, MessageBubble, EnhancedMessageInput | Direct, group and self chats, grouped and multiline bubbles, reply, attachments and keyboard |
| Account | SettingsPanel, Profile, starred messages | Navigation, avatar, editing and cancel, empty and populated lists |
| Calls | VideoCall | Incoming and connected calls, video surfaces, controls and landscape |

N25 moves wallpaper controls to the chat menu and uses sparkles for text styles and effects. See the [signed-in checks](#n25-signed-in-ui) for coverage and remaining differences. Authentication is outside this redesign.

## N21 cross-chat search

Type in **Search conversations** and tap **Search messages**, or choose **Settings → Local search**. Enter words and tap **Search**. The app fetches history and device directories over the signed-in connection. It matches words on the phone across readable messages, captions, encrypted filenames and contact or location card fields. Search terms stay on the phone. This flow creates no persistent search index and downloads no attachment bodies. For saved copies without a connection, use **Offline history**.

- **Filters** lets you choose your own messages or messages from others, enter a sender name and narrow results to today or the last 7 or 30 calendar days in the local time zone. Archived chats are excluded unless explicitly included.
- Each batch checks up to eight chats, one page of up to 100 messages each. **Search more history** visits remaining chats before older pages. The limit is ten pages per chat and 200 displayed message results. Exact phrases rank first, then newer matches. A separate row shows up to five matching chat names.
- **Stop** keeps completed pages. Leaving the search screen or backgrounding the app clears the results. Deleted, expired, system, unreadable and view-once messages are excluded. The scan does not send read receipts. Tapping a message reloads its conversation and checks that the target still matches before highlighting it. Normal conversation read rules then apply.

### Device checks

1. Search for a phrase in several encrypted chats, including a group and an archived chat. Check sender names, local midnight boundaries, caption and filename hits, and exact phrase ordering. Verify earlier pages and the result limit.
2. Stop during a slow request, continue, then interrupt the network and retry. Lock the app and switch accounts. Check that no previous results appear.
3. Delete, edit or expire a matching message on another phone before opening it. Check that stale results cannot select a different message. Confirm that scanning leaves unread counts unchanged.

## N20 attachment controls and storage

During an attachment upload or ordinary encrypted download, tap **Cancel** to stop the active network transfer. The control also appears when moving between photos and videos in the viewer. On-demand thumbnail downloads have separate cancel and retry buttons. Cancelling an attachment in a forwarding batch stops remaining sends and shows how many were already confirmed.

- **Retry send** restarts a cancelled or interrupted upload with the unchanged draft and repeats the recipient checks. A successful upload still needs message acknowledgement. Once the file transfer finishes, the cancel action expires. If message submission is unconfirmed, refresh and check the conversation before sending again.
- **Retry download** starts a fresh request. Cancellation also prevents the automatic range retry. The app authenticates the complete attachment before playback or saving. Android's document picker may already have created an empty destination. View-once reads, status updates and backup jobs keep their separate flows.
- **Chat options → More tools → Media and files** opens **All media** across loaded history. Filter by category, search filenames and captions, or choose **Largest first**. Shared totals count repeated attachments each time. Load earlier pages to include older files. Selection for forwarding keeps conversation order.
- **Settings → Privacy → Storage on this phone** shows offline history usage and links to the current account’s imported archive when present. Select one or more chats to remove their offline copies, or clear all with confirmation. Opening a chat again while caching is enabled can save a new snapshot. Exported ZIPs and downloads are managed through Android Files.

### Device checks

1. Cancel a slow upload and change its caption. Confirm the new draft requires review. Retry with a changed recipient list and verify the normal encryption check. Interrupt message acknowledgement separately and confirm there is no automatic resend.
2. Cancel a download before and during a resumed range. Retry, verify the saved bytes, then check thumbnail cancellation, gallery navigation, screen rotation, app lock and a cancelled forward after one confirmed item.
3. Check a mix of photo, video, audio, file, expired and view-once rows. Sort, search, load older pages and forward in chronological order. Verify narrow screens and large fonts.
4. Save offline copies for three chats. Remove two, reopen offline and verify the third remains. Check archive size and deletion with two accounts. Verify exported copies and server history remain intact.

## N19 offline search and delivery recovery

**Offline history** now searches saved chat names and text locally. Select a result to read matching messages. If only the chat name matches, the entire saved transcript appears. Clear the search to browse all saved chats. Copies remain read-only and may be stale. This uses the existing opt-in snapshot limits and stores no search index.

**Settings → Outbox** shows network waits, retry countdowns and messages waiting for an earlier send. Each operation waits 5, 10, 20, 40 and then up to 60 seconds between transient failures. Other chats can proceed during the wait. Changing networks resets the delays. Cancellation takes priority and persists until confirmed. An uncertain send checks its original operation ID before another attempt. A changed recipient set still requires review. Only explicitly queued encrypted direct text uses this feature. Keep the experimental server capability disabled outside isolated testing.

**Attachments** can recover from one interrupted encrypted download when the server supplied a strong ETag and some ciphertext arrived. Bliss requests the remaining bytes using Range and If-Range. A full response replaces the partial copy. A partial response must match the validator and byte range. The complete file must authenticate before use. Partial bytes stay in memory. Closing the process loses progress. Uploads, view-once content, status media and legacy files do not use this recovery path.

### Device checks

1. On a separate test server with the outbox capability enabled, queue two texts in one approved chat and one in another. Interrupt the first submission after server acceptance. Check message order and single delivery. Cancel during a retry delay. Switch Wi-Fi networks and verify prompt retry. Check that locking the app stops new delivery attempts.
2. Download an encrypted attachment over an interrupted connection. Compare the saved bytes with the original. Delete the message on the other device before the range request and confirm no plaintext opens. Try a server that ignores Range.
3. Enable offline history, open a direct chat and restart in airplane mode with a valid session. Search for text and names, clear the search, reconnect and check edits and deletions after refreshing the chat. Verify sign-out erases the local queue and copies.

## N18 call recovery and routing

During an accepted call, **Reconnecting…** appears on the call screen and in the ongoing notification when media disconnects or a status check encounters a transient failure. The microphone can remain active during recovery. Use **Mute** or **End call** from the notification if needed. Recovery preserves the call and mute state. It never dials again.

- The caller can restart WebRTC ICE after five seconds of media loss, up to twice per outage. The receiver waits for an offer. Each attempt requires stable signaling and a successful status check.
- Media setup has a 45-second limit. Media loss allows up to 30 seconds for recovery. Repeated transient status failures allow 15 seconds from the first failure. The earliest deadline applies. Session rejection, missing calls, TLS failures and failed offer or answer operations remain terminal.
- On Android 12+, tap the current output name to switch devices. Connecting or removing a headset refreshes the menu. An already active headset keeps its route at startup.
- A background call alert requires a live session and a current incoming ring. A delayed wake for an ended call is ignored. Background alerts can be missed if validation cannot reach the server. Opening Bliss checks for calls again. Answering still requires the unlocked app and media permissions.

### Call checks on physical devices

1. Use two test accounts. Test both directions between Android and web, then between two phones. Verify voice, video, declined and missed calls. Repeat over a TURN relay.
2. Switch between Wi-Fi and mobile data. Observe recovery and remote audio in both directions. Interrupt the network beyond the deadline and verify microphone, camera, ringtone and ongoing notification cleanup. End a call during recovery and check that late responses do not restore it.
3. Attach and remove Bluetooth, USB and wired headsets with the menu open. Check the selected output and actual audio, including the microphone. Repeat with the screen locked and with notification access denied.
4. With a Firebase-configured build, test a delayed wake after remote cancellation, an in-app ring and a background ring. Confirm no duplicate ringtone, caller details on the lock screen or automatic answer. Verify mute and hangup during recovery.

## N17 message alerts

Long-press a chat and tap **Manage chat** or choose **Chat options → More tools → Manage chat**. Under **Message alerts on this phone**, choose **Default**, **Quiet** or **Off**. Quiet uses a separate Android channel with sound and vibration disabled by default. Android channel settings still apply. These choices survive switching background alerts off and on. Signing out or switching servers clears them.

A generic Firebase message wake triggers a signed-in chat list request with a six-second timeout. The phone groups up to eight recent unread conversations, skipping muted, archived, blocked, self, visible and locally disabled chats. A repeated incoming message ID does not trigger another alert while its ticket is current. Notifications show generic text and unread counts. When the network is unavailable, the app can show a generic alert only if no chat is visible and no local overrides exist.

Tap a notification to open the conversation after authentication. **Reply** on direct chats opens the composer with the specific message quoted when encryption is approved, the message is readable and the draft is empty. Review the recipient and tap **Send** yourself. Expired, replaced and already-read targets are rejected. Group notifications open the chat without a reply shortcut.

### Device checks

1. In **Settings → Message alerts**, allow notifications and test **Messages** and **Quiet messages**. Local tests only check channel display. Live delivery requires a Firebase-configured build, a matching server, Play services and opt-in.
2. With two sender accounts, send several messages while the recipient is backgrounded. Check grouping, updates, unread counts and lock-screen privacy. Repeat with the recipient viewing one chat, then with Quiet, Off, mute and archive.
3. Enable app lock, tap Reply from a cold start and verify unlock precedes chat access. Test with an existing draft, a changed encryption identity, a message read on another device and an expired alert. Confirm nothing sends automatically.
4. Disable alerts, sign out and switch servers. Verify old notifications clear and old actions cannot open another account. Repeat with denied permission and interrupted connectivity.

## N16 chat exports and private archive

- In a conversation use **More → Export chat**. From the chat list use **Settings → Chat backup → Download backup**. Choose whether to include media, then choose a destination with the Android file picker. **The ZIP is plaintext**, including any readable messages and media decrypted on the phone. Use a private destination. Files can outlive message deletion and expiry.
- A single chat puts `chat.txt` and `chat.json` at the root. All-chat backups use one folder per conversation. Export uses the most recent 50,000 messages per chat and up to 500 MiB of media per ZIP. It skips expired messages, excludes view-once media, and labels deleted messages, unreadable content and omitted files. Unlock older messages before exporting if necessary. Review the completion counts. Discard partial ZIPs after cancellation or errors.
- Under **Chat backup → Import ZIP**, select an original uncompressed Bliss ZIP and choose a new passphrase of at least 12 characters. One private archive is kept per account and server in app storage excluded from Android backups. Import validates the ZIP and chat records before replacing an existing archive. Up to 600 MiB per ZIP and 64 MiB per entry are supported. Large imports require free space for both the old and new copies during replacement.
- **Unlock imported chats** opens a separate read-only viewer in 200-message pages. Nothing is posted to live conversations. Treat all imported names, content and attachments as untrusted. Saving an attachment writes a separate unencrypted file. **Lock** closes the reader. If you forget your passphrase, reimport the original ZIP. **Delete private archive** removes only the local protected copy.
- On a physical phone check the picker and app lock, rotation, cancelled writes, large histories, low storage, wrong passphrases, account switching and replacement. Compare both directions with the web client using test accounts. The native exporter stops with an error on very large per-chat text allocations (12 Mi characters of primary fields or 48 MiB of combined JSON and transcript).

## N15 encrypted status updates

From the chat list open **Settings → Status updates**. Use separate test accounts on a server with the status media endpoints.

1. Enter text or add a photo or video up to 25 MiB. Supported types are JPEG, PNG, WebP, GIF, MP4, WebM and MOV. The optional caption has a 500-character limit. Photos use a static preview and video playback depends on the phone’s codecs.
2. Choose one to ten direct contacts and review the names before confirming. The app uses the device approvals from each direct chat. If prompted, open that chat, review encryption and compare the safety number before approving. Groups, self chats and blocked contacts are excluded.
3. Confirm that cancelling before the final request keeps the previous update. Drafts are held in screen memory only. A failed post keeps the draft while the screen stays open. If confirmation is lost, refresh and check your current status before retrying. Publishing replaces the previous update for all contacts. **Delete my status** removes the current one.
4. On a second phone and the web client, open **Status updates**, tap a row to load the content and test playback. Verify that an unselected account cannot see it. Check both directions, device changes, interrupted transfers, rotation, app lock, deletion and expiry after 24 hours. The foreground list refreshes every 30 seconds. Media downloads only when opened and must authenticate fully before display.
5. The server sees audience, timestamps and encrypted file size. Removing access cannot erase copies or screenshots already taken. Native uploads use the compatible v1 format. The viewer also accepts v2 chunked videos, with full download before playback.

## N14 contact and location cards

- In an approved conversation choose **Attach → Contact**. Pick your own profile or a direct chat. Choose which visible phone number or email to share. No address book permission is needed. Check that blocked contacts are absent and hidden fields stay hidden.
- Choose **Attach → Location** and **Get location** to request one foreground fix. Check approximate and precise permissions, denial, disabled providers, timeout and cancellation. Review coordinates and accuracy. The optional place name travels with the card. No live tracking or background location permission is used.
- **Add to message** stages the card in the current chat. Review the destination and details, add an optional caption or reply, then **Send** or **Remove**. Removing the card keeps the typed draft. Test a device change before sending. Cards must still require approved devices.
- Check both directions with a web test account, with and without captions. Verify quote labels, local search, starring, deletion and expiry. **Message** uses the shared email to start a chat. **Copy** puts the shared fields or coordinates on the system clipboard. The map tile is drawn locally. **Open in Maps** shares coordinates with OpenStreetMap through an external app.
- Native sends use encrypted payload field `c`. The app also displays existing server-stored cards. Cards cannot be edited, forwarded, scheduled, queued or cached as offline text. Encrypted chat-list previews remain generic.

## N13 features and device checks

- Open **Settings → Message alerts**. Grant notification permission and tap a channel to change its sound or visibility. Return to Bliss to see the updated status. **Allowed** means Android permits the channel. Remote delivery still requires Firebase and server enrollment.
- Tap **Test** beside Messages or Incoming calls. Each local sample clears after 15 seconds. Test with the channel blocked and with Android notification permission denied. These samples work without Firebase and do not exercise network delivery.
- In a Firebase-configured build, opt in to **Background alerts** and check token rotation during a loss of connectivity. Android schedules a network job with exponential backoff for temporary errors. The retry window lasts one day. The job stores an opaque ticket and deadline, then reads the current token when it runs. A rejected registration requires manual enrollment. Check **Register again**, sign-out, reboot, switching accounts and turning off alerts while a retry is pending.
- Connect a call, leave the app and check the elapsed timer. **Mute** should silence the microphone and disappear from the notification. Return to Bliss and unlock to unmute. Verify that **End call** works in both states and that controls from an earlier call cannot affect a later one.

## N12 features and device checks

- Select messages in a group, direct chat or personal notes. Tap the forward arrow in the selection toolbar. The picker excludes the current conversation and blocked destinations.
- Choose a group and tap **Review group**. Check the member list, then tap **Forward**. If devices need approval, open the destination and verify the safety number first.
- On two devices, check that the receiving group gets the original order, captions and readable attachments. Change the destination membership during a batch and confirm that the next send stops. Check the confirmed count before retrying. Earlier sends remain delivered.
- On a narrow screen, check scrolling through a large group and returning to search without sending.

## N11 features and device checks

- Tap a direct chat header or a member in group info to see shared groups and the contact details visible to you. Check this with a contact who hides their information.
- Select a sent message and open **More → Message info** to see delivery and read details when available. Tap a quoted reply to highlight its original. If the original falls outside the latest 1,000 messages, load earlier history and try again.
- Select multiple messages and tap **Forward**. Search for a destination and confirm. Up to 500 messages are sent in timeline order, each encrypted for its destination. View-once and disappearing content are excluded. If a send is interrupted, check the destination before retrying to avoid duplicates.
- Swipe sideways through loaded photos and videos or use the navigation buttons. Zoom in and check that dragging pans the photo. View-once files stay outside the gallery.
- Check the attachment picker, thumbnail availability, file details and caption limits with camera, gallery, audio and document providers.

## N10 features and device checks

- Swipe a readable message right and release after the haptic cue to reply. Confirm that existing draft text stays in place. Tap or long-press a message to select it, then tap others to extend the selection. Check the highlighted rows, count and Back behavior. For one selected message, **More** contains the available actions.
- Long-press a conversation or open **Chat options → More tools → Manage chat**. Pin up to three conversations, archive or mute them for 8 hours, a week or indefinitely. Pinning restores an archived chat. Archiving unpins it. The chat list also supports a private unread marker. Verify changes from a second session on the same account.
- Direct chats show typing activity and online status when available. Online reflects a connected event stream. Hidden presence has no online label. **Privacy & devices → Share typing on this phone** controls the outgoing boolean signal independently of online visibility. This device setting defaults to on. No draft text is sent by the typing endpoint. Check idle, send, lock, switching chats and going offline with two test accounts.
- **View photo** opens a full-screen viewer. Double-tap or pinch to zoom up to 5×, drag to pan and use **Reset zoom** to fit. Check video rotation, seeking and playback pause on backgrounding. View-once files retain their separate protected viewer. Captionless gallery thumbnails show the time over the image.
- Check light and dark colors, selection actions and the reply composer on narrow screens and with a large text size. Physical acceptance remains pending.

## N9 features and device checks

- **More → Disappearing messages** changes the timer for new messages. Choose off, 24 hours, 7 days or 90 days. Group changes require an admin. Expiring entries stay out of offline history and reminders. Exported copies can survive expiry.
- Select a regular message in a direct or self chat and choose **More → Remind me**. The chat list’s **More → Reminders** supports opening, snoozing and completing reminders. Open searches the latest 1,000 messages. Since 1.0.43 the phone rings them by its own clock, also when Bliss is closed or the phone was restarted, with **Done** and **In 1 hour** in the notification.
- **More → Countdown** (since 1.0.44) pins a day to the chat for everyone in it; in a group only admins set it. The name and date are an ordinary encrypted event message. The server keeps only which message it is and the number of the character beside it. The card goes away the day after, or with its message. Tap it to make it small, change or remove it. Older servers have no such menu item.
- Home screen widgets (since 1.0.44): chats, favourite person, next reminder, selfie video. Add them from **Settings → Appearance** or the launcher; **Add to home screen** in a chat’s menu makes one for that person. With the app lock on they show no names and no messages. Check on a physical phone: resizing, the video button (it asks before calling) and the selfie button from a cold start.
- The character on the tab bar (`Buddy.kt`) moves only while the tabs are on screen, and not when animations are off in Android or **Lively characters** is off.
- Type plain text in a direct chat and hold **Send** (or choose **More → Send later**). Scheduling is on unless the server sets **BLISS_SCHEDULED=0**. The server receives an encrypted envelope and due time. Manage entries under **More → Scheduled messages**. After a change of devices the app encrypts the waiting message again by itself when it next syncs; otherwise it is held for review. If confirmation is lost, check the list before scheduling again.
- With **BLISS_EXPERIMENTAL_OUTBOX=1** on the server, open an already encrypted direct chat while online and approve its devices. Type a message or reply and choose **More → Queue for delivery**. This explicit option can work after connectivity drops in the open chat. It stores up to 50 signed envelopes in a session-bound Keystore-encrypted file. Retries run in the unlocked foreground and reuse the same operation ID. The server confirms cancellation or reports that the message was already sent. Changed keys stop delivery. Cancel the old item and compose again for the new recipients. Signing out clears the local queue. Ordinary Send, files, groups and self chats do not use this queue.
- The outbox flag defaults to disabled. The client checks capabilities while online. No server settings change when installing the APK.
- Group admins can open **Chat options → More tools → Group info** to update the photo or review reports. An encrypted message report discloses the selected text to the operator and eligible group admins. A reported excerpt is supplied by the reporter. Confirm context before removing a message.
- Check the unread, group and archive filters, draft previews, day separators, reminder navigation, device lock during retries and recovery after a dropped connection on physical devices.

## N8 features and device checks

- Choose **+ → New Group**, name it and enter registered email addresses. The server counts the creator toward the 100-member limit. **Chat options → More tools → Group info** shows members and roles. Admins can rename the group, add or remove members and grant or dismiss admin rights. Promote a successor before leaving a group with other members.
- Review the member list and verify the safety number. Every member needs a linked device. Changes to active recipients require approval. Test text, replies, reactions, attachments, pins and edits from separate accounts. New members cannot decrypt earlier messages unless their keys were recipients. Messages from former members can become unreadable because the server only returns current members’ signing keys. Group calls, group view-once sends and group offline snapshots remain unavailable.
- **Attach → Take a photo** opens the phone camera. Check permission denial, cancellation and returning through the app lock. Bliss stages a JPEG in its private cache and removes it after import or cancellation. Use the Android share sheet to send text or a single file to **Bliss Dev**. Choose a chat without an existing draft, review the draft and tap **Send**. File access depends on the source app’s temporary URI permission.
- **More → Media and files → Load thumbnail** downloads and authenticates the full encrypted photo or video on demand. Video frame previews need Android 8.1 or later and device codec support. The progress bar tracks ordinary encrypted attachment transfers. Completion of the upload still requires a message acknowledgement.
- During a call on Android 12+, tap the audio output name to select an available Bluetooth, wired or built-in communication device. Keep the menu open while connecting or disconnecting a headset. Check both incoming and outgoing audio on hardware.

## N7 features and device checks

- In **Privacy & devices**, enable **Lock Bliss on this phone**. Android 11+ offers strong biometrics or device credentials. Earlier versions use device credentials. Authentication is required to enable or disable this setting. Check cancellation, cold start, app switching, recent-app privacy, document picker return and unlock after a screen lock. This protects access to the UI on this installation. It does not expire the session or remove in-memory keys.
- Select one of your encrypted text messages and tap **More → Edit**. Changes use the current approved device list. Confirm that changes appear on a second client and a device change stops an edit until reviewed. Attachment captions cannot be edited. **Pin** shares a pin with the chat. Browse shared pins in **Chat options → More tools → Pinned messages**.
- Select received text or a caption and tap **More → Report**. Review the exact plaintext that will go to the server with the selected reason. Only test with synthetic messages. **More → Block** stops direct messages and calls. Unblock from the same chat or from **Privacy & devices** for contacts on the current chat list.
- **Chat options → More tools → Media and files** filters loaded history by photos, videos, audio or files. Load earlier pages for older matches. Shared byte totals describe these messages, including repeated files. View-once content is excluded. In **Privacy & devices**, check the encrypted offline history size and remove one chat or clear all local snapshots. Opening chats can repopulate the cache while enabled. Exports saved with Android’s picker are unaffected.
- After connecting a call, switch apps and lock the screen. The microphone foreground service keeps audio active and pauses local video until you return and unlock. Check mute state, camera recovery, remote hangup and **End call** from the ongoing notification. Android 13+ can hide notifications if permission is denied. Removing the task, activity recreation, process death and interruption during setup can end calls. The service cannot answer incoming calls in the background.

## N6 features

- **More → Call history** on the chats screen lists up to 100 calls. Filter missed incoming calls, tap a row to open the chat or use **Call** to choose voice or video.
- **More → Chat appearance** in a conversation changes the wallpaper and bubble color for that account, server and chat on this phone.
- The smile button opens emoji, generated emoji stickers, saved stickers and GIF search. Searches go to the server and its configured GIF provider. Downloaded stickers and GIFs are encrypted before sending. Search requires server GIF configuration.
- Attach a supported photo or video to a direct chat with an empty caption and select **View once**. Confirming an open consumes the view on the server even if the download fails. The secure viewer closes when interrupted. It does not offer export, replay or forwarding. This uses the existing cross-client protocol. It cannot prevent external cameras or modified clients from copying content.
- See [N32 offline storage and device checks](#n32-offline-history) for the current limits, privacy exclusions and controls.

## Optional background alerts

The default APK works without Firebase credentials. It checks for ringing calls while open. To enable background notifications, register **app.bliss.messenger.native.dev** in the server’s Firebase project and place the matching Android client file at `native-android/app/google-services.json` before building. This file is ignored by Git. Keep service-account credentials exclusively on the server. Follow the [server configuration](../docs/ANDROID.md) and opt in under **Privacy & devices** on a device with Google Play services.

Alerts contain no conversation previews or caller names. A tap opens Bliss and the app checks the signed-in account for active calls. A notification cannot answer a call. Check permission denial, token rotation, expired notifications, sign-out, server switching and real background delivery before release. Android and network restrictions can delay alerts.

## Security and remaining work

The client accepts only host-only, Secure, HttpOnly, expiring Bliss cookies scoped to the selected HTTPS origin and root path. Redirects are disabled. The cookie is sealed with an Android Keystore AES-GCM key and origin-associated data in non-backed-up storage. The selected address is remembered separately. Opt-in offline snapshots use a separate Keystore key and session-bound authenticated encryption in non-backed-up storage.

Foreground updates use the server event stream to reload the loaded history pages. Ordinary encrypted files use the web v1 format. Incoming v2 videos can be played or saved after all chunks authenticate. Playback depends on device codecs. Group calls and production cutover remain pending. The debug APK requires physical device validation. Keep existing clients and keys installed. See the [Android roadmap](../docs/ANDROID.md).
