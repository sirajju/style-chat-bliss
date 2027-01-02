# Project status

What works today, what it can't do, and what is still open. The dated work log that used to be here is in the Git history of this file.

## Where things stand

| Part | State |
|---|---|
| **Server** (`backend/`) | In production. One Go program with the web app inside, SQLite for storage. |
| **Android app** (`native-android/`) | In production, and the main way to use Bliss. Kotlin and Jetpack Compose, Android 8 or later; encrypted chats need Android 12 or later. |
| **Web app** (`src/`) | In production. Installable; has the Android app's look. |
| **Forwarder** (`forwarder/`) | Optional. A shorter road to the server for phones on mobile data: [why](LATENCY.md), [how](../forwarder/README.md). |
| `android/` | The first Android app, a wrapped web page. Replaced; kept for reference. |
| `native-prototype/` | A measuring tool from before the native app. Not a messenger. |

`main` is production: a push there is tested, released and deployed. Work happens on `development`. See [DEVELOPMENT.md](DEVELOPMENT.md).

## On Android only

- Opening view-once photos, videos and voice messages (the web can send some of them)
- The camera with its hold, swipe and dial gestures, glowing edges and hand effects
- Cartoon styles and their characters, home-screen widgets, countdowns
- Reminders that ring while Bliss is closed
- Replying from a notification, and the small window for a running call

## Security

**What is protected**

- The text and files of encrypted chats can't be read or forged by the server, or moved to another chat.
- Files are stored under random names, readable only by the server's own account. Deleted data is purged.
- Blocking is enforced by the server, not only by the apps.
- Link previews and GIF downloads can't be used to reach machines inside the server's network.

**What is not**

- **The server sees who writes to whom and when**, reactions, read ticks, typing, group names and members, timer settings, and the size of every file.
- **No forward secrecy.** Someone who gets a device's keys can read the messages that were sent to it.
- **The server hands out the public keys.** Only comparing safety numbers reveals a swapped key.
- **Older messages on a new device** need the recovery key, and only go back to when that key was made. Anyone with the recovery code and access to the account can read them.
- **What was sent before a chat was encrypted** stays readable by the server.
- **GIF search** goes through the server to GIPHY, so the server sees the search words.
- **Screenshots and copies** can't be fully prevented, for view once as well.

Nobody independent has audited Bliss.

## Off by default or on hold

- The web app's encrypted offline queue for text (`BLISS_EXPERIMENTAL_OUTBOX`)
- Checks of the Android device itself (`BLISS_ANDROID_ATTESTATION_*`), for diagnosis only
- Group calls, polls, mentions, invite links and admin-only groups

## Still to do

- Try live events through the forwarder on a phone for a longer time
- GIPHY expects a "Powered by GIPHY" note and discourages passing its files through a server: add the note, or change the source
- Turn on the backup timer in `ops/` and practise a restore
- Keys that change regularly (forward secrecy), and padding that hides exact file sizes
- Bring the browser test (`tests/ui-redesign.browser.mjs`) up to date; only `preview`, `calls`, `profile-loading` and `self-chat` still work
- Check both apps with a screen reader

## Emoji artwork

- Twemoji v16.0.1, commit `50c7abfe6813680455781862f7b34305cd1eb9f5`
- Noto Color Emoji v2.051, revision `e92753bfa55fd449e427d4d325f9c8c40408c74e`, font SHA-256 `dac5c27651082d6c53dab5081f50d2022ddf6877d730fa919cf6a4fc2af22de0`

Both are drawn into small image sheets that ship with the web app, so no emoji is fetched from elsewhere. Licences: [NOTICE.md](../NOTICE.md).
