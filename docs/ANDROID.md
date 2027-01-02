# The Android app and the server

Building and testing the app: [native-android/README.md](../native-android/README.md). This page is for whoever runs a server.

## Reaching the server

- The app connects to an `https://` address with a certificate Android trusts. A self-signed certificate is refused.
- The production build opens with its own default address; a build without one asks for it. People can change it when signing in.
- Signing in uses the same session cookie as the web. The app keeps it encrypted with a key that stays in the phone's Android Keystore.

## Offering updates

The release workflow hands each new version to the server, and the app offers it to its users. To do it by hand, see `scripts/publish-android.sh`. `BLISS_ANDROID_RELEASE_URL`, `BLISS_ANDROID_RELEASE_VERSION` and `BLISS_ANDROID_RELEASE_NOTES` name an APK kept elsewhere.

## Background alerts

Messages and calls while Bliss is closed go through Firebase, which is optional. Without it the app gets everything while it is open.

Google learns a device number, whether it is a message or a call, and when. Not who wrote, in which chat or what.

1. In a Firebase project, register the app's package (`app.bliss.messenger`, or `app.bliss.messenger.native.dev` for your own builds) and switch on Cloud Messaging.
2. Put its `google-services.json` in `native-android/app/` and build. Git ignores the file.
3. Create a service account that may send messages. Keep its key outside the repository and the web folder, readable only by the server's account.
4. Set `BLISS_FCM_SERVICE_ACCOUNT_FILE` to that file and restart. A wrong file stops the server from starting.

Battery savers, force-stopping the app, or a phone without Google Play services can delay or stop alerts.

## Passkeys

Android accepts a passkey only if the server confirms the app. Set `BLISS_ANDROID_ASSETLINKS_SHA256` to the fingerprint of the app's signing key. The server then answers at `/.well-known/assetlinks.json`, which must be reachable from the internet.

## A shorter road on mobile data

If a provider routes your address through another continent, a [forwarder](../forwarder/README.md) can help. `BLISS_NEAR_URL` names it.

## The first Android app

`android/` holds the earlier app, a wrapped web page (Capacitor). It is no longer developed. It needs `BLISS_APP_ORIGINS=https://localhost` on the server; the current app doesn't.
