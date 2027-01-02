# Bliss for Android

The main Bliss app, in Kotlin and Jetpack Compose. It talks straight to a Bliss server; there is no web page inside. For the server's side, see [docs/ANDROID.md](../docs/ANDROID.md).

## Build

You need JDK 17, Android SDK platform 35 and Build Tools 35.0.0. Set `ANDROID_HOME`, or open this folder in Android Studio.

```sh
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

This is **Bliss Dev** (`app.bliss.messenger.native.dev`). It installs next to the real app, with its own data, and asks for a server.

| Option | What it does |
|---|---|
| `-PblissServer=https://…` | Starts with this server |
| `-PblissIdSuffix=.ux` | One more copy beside the others |
| `-PblissAbiSplits` | One APK per processor type as well |
| `-PblissProduction` | The real app, `app.bliss.messenger`. Needs the release key in `keystore.properties` |

Android 8 or later. Encrypted chats need Android 12 or later, for the keys in the Android Keystore. Each computer signs debug builds with its own key, so a build from another computer can't update yours.

## Where to look

Everything is in `app/src/main/java/app/bliss/mobile/`.

| File | What |
|---|---|
| `BlissModel.kt` | What the app knows and does |
| `Home.kt`, `Conversation.kt`, `Calls.kt` | The main screens |
| `ExpressionPanel.kt`, `EmojiSearch.kt` | Emoji, stickers, GIFs |
| `Look.kt`, `Paints.kt` | Colours: [how Bliss looks](../docs/UI_REDESIGN.md) |

`BlissTokens.kt` is generated from `shared/design/`; don't edit it.

## Tests

`./gradlew testDebugUnitTest` needs no phone. The ones in `snap/` draw real screens and can tap on them. One test alone:

```sh
./gradlew :app:testDebugUnitTest --tests '*EmojiInsertTest'
```

**Worth trying on a phone before a release,** because tests can't:

- Text, photos, a voice message and view once, in both directions with the web app
- Several emoji in one message, from the panel and by typing `:name`
- A voice and a video call, with the screen off and while using another app
- Alerts while Bliss is closed
- Airplane mode on and off while sending: the message must arrive once
- Installing over the previous version, without signing in again

Use test accounts.

## Security

- Private keys and the key to the session stay in the Android Keystore. Neither is part of a backup.
- The app talks only to the chosen `https://` address and follows no redirects. It may also use the forwarder that server names.
- Messages kept for reading offline are encrypted on the phone.
- A changed safety number stops sending until you have looked at it.

What the server can still see: [Security](../docs/PROJECT_STATUS.md#security).
