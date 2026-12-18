# Bliss backend (initial implementation)

Go HTTP server with SQLite WAL, bcrypt password hashing, opaque hashed session tokens and chat membership checks. No Redis or broker. Requires Go 1.23+, a C compiler and CGO (SQLite driver). Dependencies and module checksums are checked in. Run `go test ./...` with CGO enabled to verify the backend from a clean checkout.

Local development (Linux/macOS):
```sh
cd backend
BLISS_ORIGIN=http://localhost:8080 BLISS_DEV_INSECURE_COOKIE=1 go run .
```
Use the same localhost hostname for frontend and proxy. Production: HTTPS reverse proxy, set BLISS_ORIGIN to exact public origin, never enable insecure cookies. Database file contains private messages; protect filesystem and backups. Default listen address loopback:8090. BLISS_DB sets database path.

Endpoints: GET /health; POST /auth/register (firstName,lastName,email,password); POST /auth/login (email,password); GET /auth/get-session; POST /auth/logout; GET /chats; POST /chats (email); GET /chats/{chat}/messages?before=ID; POST /chats/{chat}/messages (text); PATCH/DELETE /chats/{chat}/messages/{message} (PATCH text).
Timestamps are Unix seconds. All chat routes require session and membership; edit/delete limited to sender. Lists bounded to 200 chats/100 messages. No email verification yet; do not present email ownership as verified. No password reset or groups yet. Attachments are capped at 2 MiB, require chat membership, and download as files. SSE realtime and direct call signaling are implemented. Authentication concurrency bounded to two bcrypt operations; per-client rate limiting and production security review still required. Not production ready. No benchmark claims before measurement.

PUT /chats/{chat}/messages/{message}/flags accepts exactly one boolean field: pinned (shared by both participants) or bookmarked (private to current account). Idempotent updates; deleted messages excluded from history. Existing databases gain tables on startup.

Signaling foundation: POST /chats/{chat}/calls (mode audio/video), GET /calls, GET /calls/{call}, POST /calls/{call}/signals (kind accept/decline/end/offer/answer/ice, optional data). Participant-only, ephemeral single-process state, SSE invalidation; clients deduplicate signals by seq. Browser WebRTC integration exists; no media relay or two-device verification yet. Ringing expires after one minute; accepted calls after two hours; ended state retained one minute. Limits are configuration, not benchmark results.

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
