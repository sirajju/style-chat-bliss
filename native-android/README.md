# Bliss Dev for Android

The N4 debug client uses Kotlin and Jetpack Compose. It runs alongside the existing Bliss Android app under `app.bliss.messenger.native.dev`. It connects directly to the Go server using OkHttp. Its only cross-project source input is the generated Kotlin design tokens in `shared/generated`.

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
3. Choose **New** and enter a contact email or select **Message yourself**. Open **Review encryption**, then **Link phone**. Linking registers a new pair of public keys. Private keys stay in Android Keystore. This changes the safety number on other clients.
4. Compare the safety number with your contact over a separate channel before approving. Changes to the active device list pause sends until reviewed again. Tap a message to reply or react. Message text is encrypted. Reaction emoji and reply IDs are visible to the server.
5. For older history, tap the encryption label and **Unlock older messages**. Enter an existing 24-character encryption recovery key locally. Only messages addressed to that key can be unlocked. The unlocked key and drafts are held in memory until logout or process exit. Device identity and approvals persist per server and account.
6. Select **Attach** to send one photo, video or file up to 25 MiB with an optional caption. Use **View photo** for an in-memory preview or **Save file** to export a decrypted copy to a destination you choose. Saved copies remain there after logout or message expiry.
7. Scroll up and tap **Load earlier messages** for another 100 messages. Direct chats acknowledge the latest readable incoming message when visible in the foreground. The server applies the account’s read receipt preference.
8. Open **Profile** to update the name, about, phone, location and photo. **Save** updates the server. Profile data follows server visibility rules and is separate from encrypted messages. System, Light and Dark apply immediately on this phone. Sign out is available here and in the chat list’s **More** menu.
9. Use **Voice** with an empty composer, grant microphone access and tap **Stop** to attach a draft. Tap **Send** or **Remove**. Leaving the app during recording cancels it. Recordings stop after five minutes. Supported audio and video play inside the chat after the complete file authenticates.
10. Tap one or more messages to delete them for yourself. Eligible sent messages can be deleted for everyone for 60 hours. Use **More** → **Clear chat** to clear your own history through the confirmation snapshot. Forward one readable, non-disappearing text or attachment at a time to another approved direct or self chat.
11. Restart and confirm the session is restored. Sign out, restart, then switch servers. Check that no former account data appears. A network failure during logout can leave a remote session active even after local credentials are erased.
12. On a physical phone check light/dark appearance, keyboard, system Back, rotation during a verification challenge and Android Keystore invalidation. These require separate device acceptance.

## Security and remaining work

The client accepts only host-only, Secure, HttpOnly, expiring Bliss cookies scoped to the selected HTTPS origin and root path. Redirects are disabled. The cookie is sealed with an Android Keystore AES-GCM key and origin-associated data in non-backed-up storage. The selected address is remembered separately. There is no local chat database.

Foreground updates use the server event stream to reload the loaded history pages. Groups are read-only. Ordinary encrypted files use the web v1 format. Incoming v2 videos can be played or saved after all chunks authenticate. Playback depends on device codecs. View-once media, cards, background notifications, calls and production cutover remain pending. The debug APK requires physical device validation. Keep existing clients and keys installed. See the [Android roadmap](../docs/ANDROID.md).
