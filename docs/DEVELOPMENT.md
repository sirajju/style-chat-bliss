# Working on Bliss

## What is where

| Folder | What |
|---|---|
| `src/` | Web app: React, TypeScript, Tailwind |
| `backend/` | Server: Go with SQLite. [Settings and hosting](../backend/README.md) |
| `native-android/` | Android app: Kotlin, Jetpack Compose. [Building and testing](../native-android/README.md) |
| `forwarder/` | Optional Cloudflare forwarder. [Guide](../forwarder/README.md) |
| `shared/` | Design values, artwork and encryption test data that more than one part uses |
| `tests/` | Tests for the web app, the forwarder and the shared data |
| `ops/`, `scripts/` | Backups, deployment, generators |

## Run it

You need Node.js 24, Go 1.23 or later and a C compiler (SQLite needs one).

```sh
npm ci
cd backend
CGO_ENABLED=1 BLISS_ORIGIN=http://localhost:8080 BLISS_DEV_INSECURE_COOKIE=1 go run .
```

In a second terminal, in the main folder:

```sh
npm run dev
```

- `http://localhost:8080` is the app. Register two accounts in two browser profiles to chat with yourself.
- `http://localhost:8080/preview` shows the app with made-up chats and needs no server. It exists only in development.
- On Windows: [the backend guide](../backend/README.md#windows-powershell).

`BLISS_DEV_INSECURE_COOKIE` is for your own computer only.

## Check it

```sh
npx tsc --noEmit -p tsconfig.app.json
npx eslint src tests
node --test tests/*.test.mjs
(cd backend && go vet ./... && go test ./...)
(cd native-android && ./gradlew testDebugUnitTest assembleDebug)
```

- `eslint` reports some older problems. Don't add new ones.
- On Windows two tests fail for reasons that have nothing to do with the code: "N0 generated design tokens stay in sync" (line endings) and "makeZip writes an archive other tools can read".
- `tests/ui-redesign.browser.mjs` drives a real browser and isn't part of the automatic checks: see [UI_REDESIGN.md](UI_REDESIGN.md#checking-it-in-a-browser).

## Branches and releases

`development` is for work and deploys nothing. **A push to `main` goes live.** The [release workflow](../.github/workflows/release.yml) then:

1. runs the web and server tests, and for a new app version the Android tests;
2. builds the server, and for a new app version the signed APKs;
3. publishes the APKs on GitHub, if the version is new;
4. backs up the running server, replaces it, checks that it answers and goes back if it doesn't;
5. offers the new app version to phones.

Nothing is published or deployed unless everything before it passed. Step 4 runs on the server's own runner (`scripts/install-runner.sh`) and only while the repository variable `BLISS_DEPLOY` is `on`.

**To release the app,** raise `versionCode` and `versionName` in `native-android/app/build.gradle.kts`, merge to `main` and push. Without a new `versionName` only the server and the web app are updated.

## House rules

- Keep keys, passwords, databases and private addresses out of the repository. It is public.
- Use made-up people in pictures, samples and tests.
- A change to encryption or to a message's format has to work in both apps. The shared test data is in `shared/protocol/crypto-test-vectors/`.
- An older app must keep working with a newer server, and the other way round.
- A fix comes with a test that fails without it, where that is possible.
