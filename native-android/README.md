# Bliss Dev for Android

The N1 debug client uses Kotlin and Jetpack Compose. It runs alongside the existing Bliss Android app under `app.bliss.messenger.native.dev`. It connects directly to the Go server using OkHttp. Its only cross-project source input is the generated Kotlin design tokens in `shared/generated`.

## Build

Use JDK 17, Android SDK platform 35 and Build Tools 35.0.0. Set `ANDROID_HOME` or use Android Studio to open this directory. From this directory run

```sh
./gradlew testDebugUnitTest assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug signing keys vary between machines and CI. For repeat installs use builds signed by the same key. The app requires Android 8.0 or later. The CI workflow uploads the debug APK separately from the Capacitor and N0 builds.

## Test with a separate account

1. Launch **Bliss Dev**. Enter the server's HTTPS origin, including any nonstandard port. Use a name covered by a certificate Android trusts. The app adds `/api`. An untrusted LAN certificate will fail validation.
2. Sign in or register. Servers configured for email verification prompt for a code. **Forgot password?** supports email codes and saved recovery codes.
3. Search chats, switch to archived chats, open a conversation and refresh. This build shows the latest page of history read-only. It displays placeholders for encrypted messages, attachments and shared cards. It does not send messages, create device keys, mark messages read or copy existing keys from the web client.
4. Restart and confirm the session is restored. Sign out, restart, then switch servers. Check that no former account data appears. A network failure during logout can leave a remote session active even after local credentials are erased.
5. On a physical phone check light/dark appearance, keyboard, system Back, rotation during a verification challenge and Android Keystore invalidation. These require separate device acceptance.

## Security and remaining work

The client accepts only host-only, Secure, HttpOnly, expiring Bliss cookies scoped to the selected HTTPS origin and root path. Redirects are disabled. The cookie is sealed with an Android Keystore AES-GCM key and origin-associated data in non-backed-up storage. The selected address is remembered separately. There is no local chat database.

Before enabling encrypted messaging, implement and verify native device linking and recovery against the shared protocol fixtures. Live updates, sending, media handling, notifications, calls and production cutover are still pending. See the [Android roadmap](../docs/ANDROID.md).
