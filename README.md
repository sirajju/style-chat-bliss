<div align="center">

<img src="https://raw.githubusercontent.com/sirajju/style-chat-bliss/main/public/bliss-192.png" width="88" height="88" alt="Bliss logo">

# Bliss

**A modern, self-hosted messenger that makes your server feel like home.**

Real-time conversations, calls, media and expressive messaging — in a native Android app and an installable web app, powered by a single Go executable.

[![Bliss release](https://github.com/sirajju/style-chat-bliss/actions/workflows/release.yml/badge.svg?branch=main)](https://github.com/sirajju/style-chat-bliss/actions/workflows/release.yml)
![Android](https://img.shields.io/badge/Android-Kotlin%20%2B%20Compose-3ddc84)
![React](https://img.shields.io/badge/UI-React%20%2B%20TypeScript-087f8c)
![Go](https://img.shields.io/badge/Server-Go-00ADD8)
![SQLite](https://img.shields.io/badge/Storage-SQLite-31708e)

[Download a build](#quick-start) · [The Android app](#the-android-app) · [The web app](#the-web-app) · [Features](#what-bliss-can-do) · [Development](#develop-locally) · [Roadmap](#project-status)

<br><br>

<a href="docs/video/bliss.mp4"><img src="docs/video/bliss-preview.webp" width="100%" alt="Play the Bliss film: the camera button, message effects, hand effects in a call and the cartoon styles"></a>

**[Watch the film](docs/video/bliss.mp4)** (55 seconds, with sound and captions) · [Tall version for phones](docs/video/bliss-tall.mp4)

<br>

<img src="docs/images/app-chats.webp" width="100%" alt="The Android app: the chat list, a conversation, the photo viewer and a video call">

</div>

Bliss is a personal messaging platform for people who want to run their own chat server without managing a large application stack. The standalone Linux build embeds the frontend, handles its own HTTP API and persists data in SQLite. It can run on a home server or small Linux machine; Node.js is needed to **build** the frontend, not to **run** the compiled app.

> **Development software.** `main` is the production branch: what is merged there is released and deployed. New work happens on `development` first. Features are evolving, and some are experimental or disabled by default. This project is not an independently audited secure messaging product.

## The Android app

A native client written in Kotlin and Jetpack Compose. The screens here and in the film are drawn by the app itself, filled with made-up people and messages; the film stages the gestures and the call.

**One button for the camera, your voice and new chats.** Tap it for the camera, hold it for a quick video of yourself, swipe it up to record hands-free, or turn it sideways for voice messages and new chats. Voice can be swiped up too: it records while you go on using Bliss, with your sound moving round the button. Before sending you can trim a video, drop its sound or make it view once. The space around a photo or video glows in its own colours; you can also pick hearts, a night sky or the scene of your chat's theme, and the other person sees it too. A heart, a thumbs up or the "I love you" sign in front of the main camera or in a video call sets off an animation, unless you switch that off; the phone recognises the hands itself, without sending pictures anywhere.

<img src="docs/images/app-create.webp" width="100%" alt="Trimming a video before sending it, the hand effects, swiping the button up to record, and the tour">

**Your style.** Eight cartoon styles with their own little characters (Garden, Cats, Rainy, Space, Snacks, Ocean, Forest, and a Festival that changes with the season), eight colour themes for the whole app, and a wallpaper for each chat. Share a chat's style and you both see the same scene.

<img src="docs/images/app-themes.webp" width="100%" alt="The chat list in the Cats style, a chat in Rainy, the Appearance settings, and the chat list in Space after dark">

**A dark look everywhere**, with an optional pure black.

<img src="docs/images/app-dark.webp" width="100%" alt="The chat list, a conversation, the photo viewer and the settings in the dark look">

**Close at hand.** Hold Send to pick a time for a message, get reminded of one even when Bliss is closed, answer straight from the notification, keep listening to a voice message while you look elsewhere or the screen is off, and go on using your phone while a call rings or runs: a video call waits in a small window. Ten widgets bring Bliss to the home screen, among them your chats, somebody's newest photo, a countdown, a note to yourself and three people to call.

**Something to look forward to.** Pin a countdown to a chat: everyone there sees the days go by. And in every style but Classic, the character on the tab bar follows you from page to page, brings new messages, falls asleep, and does a trick when you tap it.

A short tour shows the gestures the first time, and again from Settings. The server can offer the app to its own users: see the [server configuration](backend/README.md) and the [Android build and testing instructions](native-android/README.md).

## The web app

The same look in the browser, on a computer and on a phone: the floating tab bar, the wallpaper behind everything in a chat, and the same colours and bubbles. Install it from the browser to open it like any other app.

<img src="docs/images/web.webp" width="100%" alt="The web app: the chat list with a conversation beside it, light and dark">

Camera gestures, hand effects, cartoon styles, widgets and opening view-once media are on Android only.

## What Bliss can do

| Area | Capabilities |
| --- | --- |
| **Conversations** | Direct chats and basic groups, live updates, typing and presence, replies, edits, message reactions, bookmarks, private message reminders, search, archive, mute and pin |
| **Express yourself** | Emoji packs, favourite/recent emoji, quick reactions, rich text and Markdown, decorative text styles, send effects, stickers and sticker reactions |
| **Share more** | Images, video, voice notes, files, media previews and albums, download progress, contact and location cards |
| **Make it yours** | Light, dark and system themes, six colours on the web and eight on Android, chat wallpapers, and a web app you can install |
| **Call and reconnect** | Direct audio/video calls using WebRTC, call history, optional TURN relay and browser-dependent Web Push |
| **Privacy controls** | Blocking, disappearing messages, view-once media (sent from anywhere, opened only in the Android app), encrypted direct-chat text and media flows, device verification and recovery keys |

Availability depends on the browser, server configuration and feature gates. Scheduled sending covers text in direct chats and is on unless the server sets `BLISS_SCHEDULED=0`; the encrypted offline direct-text queue is behind a release gate. On Android reminders also ring when Bliss is closed; on the web only while it is open. Group-call and extended group features remain deferred. The Kotlin/Jetpack Compose Android app is the main mobile client; the older Capacitor APK was an interim one.

## Quick start

### Run a CI-built Linux executable

**Requirements:** Ubuntu 22.04 or newer, x86-64 (AMD64), a writable directory, and a browser. No Node.js, Go toolchain, Redis, or separate database server is required on the runtime machine.

1. Open the [Bliss release workflow](https://github.com/sirajju/style-chat-bliss/actions/workflows/release.yml).
2. Select a **successful** run from `main` for the commit you intend to install. Check that the build and test steps passed.
3. Download the `bliss-ubuntu-amd64` artifact and extract the `bliss` executable into a **new, empty** directory. GitHub may require you to sign in to download workflow artifacts. Artifacts expire; request a new run if necessary.

```bash
chmod +x bliss
./bliss
./bliss status
```

Open the local URL printed by Bliss (normally `http://127.0.0.1:8090`). Register two test accounts in different browser profiles for a messaging smoke test.

For a trusted home network, stop the local instance and start LAN mode:

```bash
./bliss stop
./bliss --lan
```

Use the HTTPS address printed by the server, and verify its certificate fingerprint before trusting a self-signed LAN certificate. For continuous operation, use a dedicated unprivileged account, a systemd user service, a trusted HTTPS endpoint and access controls. Do not expose the LAN listener directly to the public internet without reviewing authentication, transport, registration, resource limits and backup configuration.

See [server configuration](backend/README.md) for service setup, HTTPS origins, email recovery, TURN, and backups.

### Updating an existing installation

Builds are generated by GitHub Actions; installing an update does not require compiling on the server. Verify the intended commit and the artifact's SHA-256 against GitHub's artifact metadata before use. Stop the service and take a consistent, protected backup of its database (including SQLite WAL/SHM files when present), media and configuration. Replace only the executable, keep the existing working directory, then start the same service and check health and UI loading. Never blindly downgrade a migrated database, and do not overwrite live data with a fresh installation.

## Architecture

```mermaid
flowchart LR
    Browser["Browser / installable PWA"] -->|HTTPS + live events| Bliss["Go executable"]
    Android["Android app"] -->|HTTPS + live events| Bliss
    Bliss --> UI["Embedded React UI"]
    Bliss --> DB[("SQLite · WAL")]
    Bliss --> Media["Media storage"]
    Browser <-->|WebRTC audio / video| Android
```

| Layer | Technology |
| --- | --- |
| Web app | React, TypeScript, Vite, Tailwind CSS, Radix components |
| Android | Kotlin, Jetpack Compose, CameraX |
| Backend | Go standard-library HTTP server; server-sent events for live updates |
| Storage | SQLite through CGO; local media files |
| Calls | WebRTC, optional TURN |
| Distribution | GitHub Actions builds an Ubuntu AMD64 executable with the production UI embedded |

## Develop locally

Install **Node.js 24+**, **Go 1.23+** and a C compiler (SQLite requires CGO).

```bash
git clone -b development https://github.com/sirajju/style-chat-bliss.git
cd style-chat-bliss
npm ci
```

Start the backend in one terminal (local development only):

```bash
cd backend
CGO_ENABLED=1 BLISS_ORIGIN=http://localhost:8080 BLISS_DEV_INSECURE_COOKIE=1 go run .
```

In a separate terminal at the repository root:

```bash
npm run dev
```

Open `http://localhost:8080`. To look around without a server, open `http://localhost:8080/preview`. The insecure-cookie setting is strictly for development; never use it for a production server.

### Build and test

From the repository root on Linux:

```bash
npx tsc --noEmit -p tsconfig.app.json
node --test tests/*.test.mjs
npm run build:ubuntu
(cd backend && CGO_ENABLED=1 go vet -tags standalone ./... && CGO_ENABLED=1 go test -race -tags standalone ./...)
```

The executable is written to `backend/bliss`; the Ubuntu workflow runs the same build and checks before uploading its artifact. CI passing is not a substitute for real-device, two-account, accessibility, media, or security testing.

## Privacy and security

Self-hosting gives the operator control over deployment and backups; it does not automatically provide anonymity or guarantee encryption of every data type. Some direct-chat text and media flows use application-level end-to-end encryption, subject to device/recovery and feature constraints. Server-side metadata, non-encrypted content and backups still need protection. Web view-once cannot guarantee that a recipient never copies the content. Treat the project as under active development; use test accounts for sensitive feature validation, and review the security model before using it for high-risk conversations.

Keep databases, media, TLS keys, SMTP/TURN credentials and backups outside version control. Use the [security and deployment notes](backend/README.md) for configuration details and limitations.

## Project status

- [What works, what doesn't and what is next](docs/PROJECT_STATUS.md)
- [Working on Bliss: folders, checks, releases](docs/DEVELOPMENT.md)
- [How Bliss looks](docs/UI_REDESIGN.md)
- [Building and testing the Android app](native-android/README.md)
- [The Android app and the server: updates, alerts, passkeys](docs/ANDROID.md)
- [Making messages faster on mobile data](docs/LATENCY.md)

Bliss welcomes constructive bug reports and feature discussions through [Issues](https://github.com/sirajju/style-chat-bliss/issues). Include the commit, browser/OS, reproducible steps and sanitized screenshots. Keep messages, emails, keys and other private data out of reports.

## License

Bliss is free for noncommercial use under the [PolyForm Noncommercial License 1.0.0](LICENSE.md). You may use, host, change and share it for yourself, your family, a charity, a school or a public body, as long as the license and its notice go with it. Selling it, or using it in a business, needs permission first. The code is open to read, but this is a source-available license rather than an open source one.

Emoji, icons and libraries made by others keep their own licenses: see [NOTICE.md](NOTICE.md).

<div align="center">

**Your chats. Your server. Your Bliss.**

</div>
