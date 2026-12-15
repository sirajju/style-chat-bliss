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

On GitHub, open Actions → Ubuntu executable and download the `bliss-ubuntu-amd64` artifact from a successful development build. Extract `bliss` into a writable directory on Ubuntu 22.04 or newer (x86-64).

```sh
chmod +x bliss
./bliss
```

Open http://127.0.0.1:8090/register on the host. For remote access, run `ssh -N -L 8090:127.0.0.1:8090 user@server` on your computer and use that same URL. The executable binds to loopback. Press Ctrl+C to stop, then run `./bliss` to restart. It creates `bliss.db` beside the executable by default. Keep the database and its SQLite sidecar files together when updating the binary.

To build from the repository root on Ubuntu with Node 22, Go 1.23+ and GCC installed, run `npm ci` followed by `npm run build:ubuntu`. The output is `backend/bliss`. The standalone build embeds the production UI and serves the API under `/api`.
