# Bliss backend

Go HTTP server with SQLite WAL, bcrypt password hashing, opaque hashed session tokens and chat membership checks. No Redis or broker. Requires Go 1.23+, a C compiler and CGO (SQLite driver). Dependencies and module checksums are checked in. Run `go test ./...` with CGO enabled to verify the backend from a clean checkout.

Local development (Linux/macOS):
```sh
cd backend
BLISS_ORIGIN=http://localhost:8080 BLISS_DEV_INSECURE_COOKIE=1 go run .
```
Use the same localhost hostname for frontend and proxy. Production: HTTPS reverse proxy, set BLISS_ORIGIN to exact public origin, never enable insecure cookies. Database file contains private messages; protect filesystem and backups. Default listen address loopback:8090. BLISS_DB sets database path.

Endpoints: GET /health; POST /auth/register (firstName,lastName,email,password); POST /auth/login (email,password); GET /auth/get-session; POST /auth/logout; GET /chats; POST /chats (email); GET /chats/{chat}/messages?before=ID; POST /chats/{chat}/messages (text); PATCH/DELETE /chats/{chat}/messages/{message} (PATCH text).
## Ubuntu upgrade

Stop the running instance and back up the SQLite database, including any WAL and SHM files, before replacing the executable. Start the new executable from the same directory. The first start migrates direct conversations to a schema that supports groups. Restore your backup before rolling back to an older executable.

## Recovery and email verification

Without a mail server, sign up normally. In **Settings → Security**, enter your current password to generate a single-use recovery code. Save it in a password manager. Generating another invalidates the previous one. Use **Forgot password → Use a saved recovery code** to reset without email. Accounts without a saved code or access to email cannot use self-service recovery.

For email, create `bliss-mail.json` beside `bliss.db` (normally beside the executable). Set its permissions to `0600` and keep it out of version control. Use the SMTP provider's values and an app password where required.

```json
{
  "Host": "smtp.example.org",
  "Port": "587",
  "From": "bliss@example.org",
  "Username": "bliss@example.org",
  "Password": "replace-with-app-password"
}
```

Mail uses STARTTLS on port 587 or implicit TLS on port 465. The server reads the file for each request. Configuring mail requires new users to confirm a six-digit code before account creation. Existing users can verify under **Settings → Security**. Email recovery accepts a code under **Forgot password**. Codes expire after ten minutes or five attempts. Requests for each address and purpose are limited to one per minute. Password reset invalidates all sessions, push subscriptions and recovery codes for the account.

Login allows ten attempts per normalized address within 15 minutes. A successful login clears the address counter. Each protected auth route also allows 30 requests per remote IP in 15 minutes. A reverse proxy shares its IP budget across clients. Two concurrent expensive auth operations are allowed. These controls do not replace a production security review.

## Groups and files

Choose **New Chat → New Group** and enter registered email addresses separated by commas. The creator is an admin. Use the people icon in a group to rename it, add or remove members, promote or demote admins, or leave. Groups support 100 members including the creator. Added members see all existing history and files. Removed members lose server access. The last admin must promote a replacement before leaving other members behind. Calls, typing and presence remain direct-only.

Timestamps are Unix seconds. Conversation lists return at most 200 chats, with messages paginated in batches of 100. Senders can edit and delete their own messages. Reviewers can remove reported messages. Attachments are limited to 25 MiB per file and 512 MiB per sender across chats. Deleting a message frees its file quota. Two transfers can be buffered at once. Inline previews are limited to 2 MiB. Larger files can be downloaded or forwarded.

## Message reports

Open the menu beside an incoming message, select **Report Message**, choose a reason and submit. The server keeps a reference to the current message, the reason and your account ID to prevent duplicates. Reviewers see the sender's display name, message text or attachment label, reason and reporting time. The queue hides the reporter's identity, though it may be obvious in a direct conversation. The queue does not copy attachment contents.

Group admins can review their group's reports in **Group settings**. Use **Refresh** to check for new reports. Admins cannot review their own messages. Direct reports go only to the server operator. The operator can review all pending reports through the running executable's private Unix socket.

```sh
./bliss reports
./bliss reports dismiss REPORT_ID
./bliss reports remove REPORT_ID
```

Replace REPORT_ID with the first column from the list. The list shows the oldest 50 pending reports. Dismissal closes one report and keeps the message. Removal deletes the message for everyone, frees any associated file quota and closes every report for that message. An edit changes the report ID so reviewers must review the updated text again. These actions do not suspend an account.

## Web Push

Open **Settings → Notifications → Web Push** in a supported browser and grant permission. Use localhost or trusted HTTPS. A certificate warning on a LAN connection can prevent service worker registration. On iOS use a supported version and launch the site from the Home Screen. The standalone server generates and stores its VAPID signing keys in SQLite. Allow outbound HTTPS to your browser's push service. The encrypted payload contains no names or chat content. The provider still sees device and delivery metadata.

Web Push works with the tab closed when the browser and OS permit background delivery. Force-quitting the browser, disabling background activity or blocking the push provider may prevent delivery. Subscriptions are tied to the seven-day login session. Re-enable after signing in again. Pending alerts coalesce per device. No local broker is required.

PUT /chats/{chat}/messages/{message}/flags accepts exactly one boolean field: pinned (shared by participants) or bookmarked (private to current account). Idempotent updates; deleted messages excluded from history. Existing databases gain tables on startup.

Signaling foundation: POST /chats/{chat}/calls (mode audio/video), GET /calls, GET /calls/{call}, POST /calls/{call}/signals (kind accept/decline/end/offer/answer/ice, optional data). Participant-only, ephemeral single-process state, SSE invalidation; clients deduplicate signals by seq. Browser WebRTC integration exists; optional TURN configuration is described below. Ringing expires after one minute; accepted calls after two hours; ended state retained one minute. Limits are configuration, not benchmark results.

### Windows PowerShell
```powershell
cd backend
$env:CGO_ENABLED="1"
$env:BLISS_ORIGIN="http://localhost:8080"
$env:BLISS_DEV_INSECURE_COOKIE="1"
go run .
```
Requires GCC on PATH (for example MSYS2 UCRT64). In a second terminal at repo root: `npm ci`, then `npm run dev`. Open http://localhost:8080, or /preview for the local UI demo. Use localhost consistently. For a messaging smoke test register two different test accounts in separate browser profiles, create a direct chat using the other account's email, send/edit/reply and reload. For calls use localhost or HTTPS and allow media permissions. Do not enable insecure cookies in production.

Accepted calls additionally expire after 90 seconds without authenticated call-detail reads or valid signaling from either participant. The browser already reconciles every 15 seconds. Expiry is lazy on call API access, not a background timer; long browser suspension can terminate a call. The two-hour absolute cap remains.

CMD users: use `set CGO_ENABLED=1`, `set BLISS_ORIGIN=http://localhost:8080`, and `set BLISS_DEV_INSECURE_COOKIE=1` without quotes around values. Verify `go env CGO_ENABLED` returns 1 and `gcc --version` succeeds.

## Standalone Ubuntu executable

Download `bliss` from the `ubuntu-amd64` branch into a writable directory on Ubuntu 22.04 or newer (x86-64). Use the same Linux account for all commands.

```sh
chmod +x bliss
./bliss
./bliss status
./bliss restart
./bliss stop
```

Start returns to the shell. The process runs independently of the terminal. Running the command again prints its status. Use `./bliss --foreground` for live output and Ctrl+C. The default URL is http://127.0.0.1:8090/register.

For home network access, run `./bliss --lan` when stopped, or `./bliss restart --lan` when running. Open the HTTPS URL printed in the terminal. On a multi-interface server, select the server’s own private IPv4 address with e.g. `./bliss --lan=192.168.1.20`. Restart preserves a running server’s LAN address. Stop and run `./bliss` to return to local access.

The LAN certificate is self-signed. Compare the SHA-256 fingerprint in the browser with `./bliss status` before trusting it. A new IP address or certificate renewal changes the fingerprint. Anyone who can reach the LAN listener can register. Keep the private key in `.bliss/` on the server. The log is `.bliss/bliss.log`. The executable creates `bliss.db` alongside itself by default. When upgrading, stop Bliss, replace only the executable and retain the database, SQLite sidecar files and `.bliss/` directory.

### Tailscale (or another TLS reverse proxy)

The standalone server accepts only its own address as `Host` and `Origin`. To also reach it through a proxy, list each proxy origin exactly (scheme, host and port, no path) in `BLISS_EXTRA_ORIGINS`, comma-separated. Bliss refuses to start if an entry is not an origin. Example with `tailscale serve` on the tailnet name `box.tailnet.ts.net` (run `sudo tailscale set --operator=$USER` once so `serve` needs no root):

```sh
tailscale serve --bg --https=8090 https+insecure://192.168.1.20:8090
BLISS_EXTRA_ORIGINS=https://box.tailnet.ts.net:8090 ./bliss --lan=192.168.1.20
```

`tailscale serve` presents a trusted certificate, so tailnet browsers see no warning. The variable is read at start, so pass it again on `./bliss restart`.

### Android app

`BLISS_NEAR_URL` names a forwarder you run yourself ([guide](../forwarder/README.md)), as a plain `https://` origin. The Android app uses it while it is measurably faster than this server's own address.

Only the older Capacitor app in `android/` needs the following. It runs at the WebView origin `https://localhost`, a different site from the server. To allow it, set `BLISS_APP_ORIGINS=https://localhost`: exact origins, comma-separated, empty by default, and startup fails on an invalid entry. Only listed origins get credentialed CORS and a `SameSite=None; Secure; HttpOnly` session cookie. Browsers keep `SameSite=Strict` and the existing cross-site refusal. See `docs/ANDROID.md`.

### Start on boot

With a systemd user unit (requires `loginctl enable-linger $USER` so it runs without a login session), `~/.config/systemd/user/bliss.service`:

```ini
[Unit]
Description=Bliss chat

[Service]
WorkingDirectory=%h/bliss
Environment=BLISS_EXTRA_ORIGINS=https://box.tailnet.ts.net:8090
ExecStart=%h/bliss/bliss --foreground --lan=192.168.1.20
Restart=always
RestartSec=5

[Install]
WantedBy=default.target
```

Then `systemctl --user daemon-reload && systemctl --user enable --now bliss`. Manage it with `systemctl --user restart|stop bliss` rather than `./bliss restart|stop`; `./bliss status` still works. `Restart=always` retries until the LAN address is assigned after boot.

To build from the repository root on Ubuntu with Node 22, Go 1.23+ and GCC installed, run `npm ci` followed by `npm run build:ubuntu`. The output is `backend/bliss`. The standalone build embeds the production UI and serves the API under `/api`.

## Install and reconnect

Build with `npm ci` and `npm run build:ubuntu`. Visit the HTTPS site, then open Settings and choose Install app. On iOS use Safari → Share → Add to Home Screen. A trusted certificate or localhost is required. Android and desktop install prompts depend on browser policy. After one successful visit the production worker caches only public UI files. Reloading offline presents a reconnect screen. Private history and unsent requests are never cached by the worker. Reconnect before sending. Web Push uses the same worker. Settings → Notifications includes a local display test when subscribed. This tests the device's permission and notification UI only.

## Calls and TURN

Settings → Call history shows the latest 100 audio and video calls for this account. Records older than 90 days are cleaned up hourly. Only metadata is stored. Calls still work directly where networks permit.

To relay WebRTC across restrictive networks, use an existing coturn service with `use-auth-secret` and a strong `static-auth-secret`. Configure these values in a private server environment file, e.g. `~/.config/bliss/turn.env` with mode 0600.

```ini
BLISS_TURN_URLS=turn:relay.example.org:3478?transport=udp,turns:relay.example.org:5349?transport=tcp
BLISS_TURN_SECRET=replace-with-the-same-shared-secret-as-coturn
```

Add `EnvironmentFile=%h/.config/bliss/turn.env` to the user service's Service section. Run `systemctl --user daemon-reload && systemctl --user restart bliss`. The relay needs reachable listener and media ports, a valid certificate for TURN over TLS, and its own access restrictions and quotas. Authenticated clients receive temporary credentials valid for three hours. Keep the secret out of Vite variables and Git.

## Chat imports, updates and verification

Settings → Chat backup → Imported chats accepts an original uncompressed Bliss ZIP up to 600 MiB with entries up to 64 MiB each. Choose a new passphrase of at least 12 characters. Bliss stores one encrypted read-only archive per browser account using PBKDF2 and AES-GCM. Importing another replaces the previous archive after confirmation. Large files need sufficient browser memory and storage. Clearing site data removes the import. Keep your original ZIP safe because it is plaintext. Imported text, sender labels and downloadable files are untrusted. Imports never post to a live conversation.

Status updates let you share one encrypted text, photo or video update with up to ten selected direct contacts. It expires after 24 hours. Replacing or deleting it removes the previous post. A recipient can still copy or screenshot it. The server sees the audience and timing. The viewer refreshes every 30 seconds while open.

In Chat options → Encryption, compare the safety number or scan the QR with a trusted reader. Verify only if the digits match. Changed verified numbers stop sends until you review the new devices. A changed unverified device list asks for confirmation before sending.

## Scheduled off-machine backup

Optional for the systemd user deployment. The timer runs at 03:15 local time and catches up after downtime. It stops the service briefly to snapshot the database and media, restarts it before encryption, then transfers a GPG-encrypted archive over SSH. Allow space for the snapshot and ciphertext. Requires Bash, GNU coreutils, tar, GPG, flock, SSH and SCP. Use the default database and media layout under `~/bliss`. For custom paths, adapt the script before enabling it.

1. Import a backup recipient's public GPG key and verify its full fingerprint. Keep the private key separately. Set up non-interactive SSH and verify the remote host key. Create the destination directory and configure remote retention.
2. From the repository root install the files.

```sh
install -d -m 700 ~/.config/bliss ~/.config/systemd/user
install -m 700 ops/backup.sh ~/.config/bliss/
install -m 644 ops/bliss-backup.{service,timer} ~/.config/systemd/user/
```

3. Create `~/.config/bliss/backup.env` with mode 0600 and your values.

```ini
BLISS_BACKUP_DEST=backup-host:/backups/bliss
BLISS_BACKUP_RECIPIENT=REPLACE_WITH_FULL_FINGERPRINT
```

4. Run a test backup, verify decryption on the recovery machine, then enable scheduling.

```sh
systemctl --user daemon-reload
systemctl --user start bliss-backup.service
systemctl --user enable --now bliss-backup.timer
```

For recovery, decrypt into a new private directory using `gpg --decrypt snapshot.tar.gpg | tar -xf - -C /path/to/empty-directory`. Verify the database with SQLite integrity_check. Preserve the old deployment before switching systemd to the recovered files with the service stopped. The snapshot includes the executable, database, media and optional mail settings. Service settings, TLS files and browser encryption keys are separate. Keep recovery keys offline. Restoring a snapshot can restore old sessions, deleted items and push subscriptions. Review them before exposing the restored server.


## Optional Android background alerts

Set `BLISS_FCM_SERVICE_ACCOUNT_FILE` to a private service-account JSON file from the same Firebase project as the APK to enable generic FCM v1 call/message alerts. Leave unset for LAN-only operation without Firebase. Never place the key in the repository, APK, or web root. See [Android configuration and privacy/QA limitations](../docs/ANDROID.md#background-alerts).
