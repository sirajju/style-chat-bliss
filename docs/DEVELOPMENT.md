# Development roadmap

Work exclusively on development; main is the original design reference. Preserve emerald/teal/cyan gradients, typography, avatar treatments, existing layout and branding. Improve unfinished components using existing shadcn primitives; no generic redesign or misleading success states.

## Current pass
- Constrain app shell to dynamic viewport; independent scrolling, fixed header/composer, safe-area padding, mobile overflow handling.
- Improve reply and pinned-message presentation; extend existing theme tokens.
- Source changes only; browser/build verification pending.

## Next
1. Test original screens at 360, 390, 768 and 1440 px, keyboard open, long conversations, long names, dark/light and accessibility. Fix actual regressions; do not assert test success without logs.
2. Complete message reply metadata, reactions, bookmarks, editing indicators, search, attachments, scroll anchoring, pagination, typing, presence, settings subsections and call flows with matching visual design.
3. Replace static/fake data with authenticated API integration. Keep local demo explicitly isolated from real sessions.
4. Backend: Go standard library HTTP server, SQLite durable storage, bounded queues, event streaming/WebSocket only when justified, no Redis or separate broker initially. Use secure password hashing, session cookies, CSRF/origin controls, authorization, rate limits and input validation. Never invent existing auth contract; inspect Login/Register/use-axios.
5. Real calls use browser WebRTC and authenticated signaling; TURN optional. No server-side video transcoding.
6. Add integration tests, resource measurements (RSS, CPU, storage, throughput), docs and deployment instructions. No unmeasured performance claims.
7. Keep each work iteration to one coherent commit where possible; maintain evidence and outstanding checks. Never merge to main automatically.

## Message UX follow-up
- Structured reply metadata, edited/pinned/bookmark markers, grouped spacing, searchable forward picker, scroll-to-latest control, mobile drawer dismissal, original sidebar dark palette refinements.
- Development-only /preview route renders actual Index without authentication; never enabled in production. Demo state is in-memory and not server-backed.
- Local execution blocked by unavailable GitHub DNS/dependency installation; build/browser tests remain pending.

## Go backend first pass
Added backend HTTP + SQLite schema, registration/login/session/logout, direct chat creation, member-only message history/send/edit/delete, bounded auth concurrency and HTTP limits. Frontend registration and logout now use real endpoints; Axios error handling and Vite proxy wired. Chat data still mock pending authenticated Index integration. No email verification, production rate limits, realtime, call signaling or attachment storage yet. Build/tests not executed in connector environment; go.sum pending go mod tidy. See backend/README.md.

## Authenticated chat integration
Real routes load server conversations and message history, create direct chats by email, send/edit/delete/forward with server acknowledgements, preserve failed composer drafts, and store reply references in SQLite. Preview stays local. Added five-second visible-tab polling as temporary synchronization; SSE/WebSocket, pins/bookmarks, pagination UI, session expiry UX and full integration tests remain pending. Maintenance timer is opt-in. Source-only changes; build and runtime verification pending.

## Realtime invalidation transport
Added authenticated SSE with coalesced per-user notifications on committed chat/message changes, 512 total / four per-user streams, one pending event per stream, 20-second heartbeat, 10-minute reconnect, session revalidation and per-write deadlines. React uses EventSource with disconnected polling fallback and visible-tab refresh. Single-process only; no broker. No delivery/read receipts yet. Verification: local Go 1.23.2 exists, but git ls-remote failed with "Could not resolve host: github.com"; dependencies unavailable locally. Added event hub unit test, not executed. Next: compile and run tests, fix session expiry UI, add persistent pins/bookmarks and signaling. Reverse proxy must disable SSE buffering.

## Persistent message flags — 2026-12-10
Shared conversation pins and private per-user bookmarks now use SQLite tables, authenticated membership checks, idempotent PUT and scoped SSE invalidations. Existing UI sends explicit desired state and refreshes after acknowledgement. Fixed invalid Go string escapes in reply-history SQL. Reviewed latest four commits and source. Local Go 1.23.2 available; git ls-remote again failed `Could not resolve host: github.com`, SQLite dependency not cached. No full build or browser tests run. Next: integration tests for flags and authorization, session expiry handling, then delivery receipts and signaling.

## Session expiry and route guard — 2026-12-10
Replaced stale boolean guard with route-scoped session states, cancellation/sequence checks, protected API 401 expiry notification, foreground session revalidation, retry UI for unavailable server and banned-route loop prevention. Login credential failures do not trigger global expiry. Public login remains accessible during outages. No new dependencies. Verification: reviewed latest commits and actual frontend/backend auth contracts; local Node v22.16.0 and TypeScript 5.8.3 available, but git ls-remote failed with Could not resolve host: github.com. Full build and browser tests not run. Next: integration tests for session expiry and authorization, delivery/read receipts, signaling; verify session guard under network interruption and tab visibility changes.

## Persistent read receipts — 2026-12-10
Added monotonic per-user chat receipt cursors, unread counts, membership and incoming-message validation, and sender status projection. Visible selected chat acknowledges latest incoming message; no acknowledgements from hidden tabs or settings. Read implies delivered; independent background delivery acknowledgements remain pending. No new dependencies. Reviewed latest four commits and source; changes not compiled or runtime tested in this connector run. Next: integration tests, independent delivery acknowledgements, signaling and resource measurements.

## Independent delivery receipts — 2026-12-10
Chat list now exposes the latest unacknowledged incoming cursor; foreground clients acknowledge receipt of conversation metadata independently of opening a chat. Read receipts remain separate. Acknowledgements are sequential and bounded by the 200-chat list; existing monotonic SQL prevents redundant notifications. Delivery means client received chat metadata, not necessarily every message body. Reviewed latest four commits and actual receipt, SSE and Index source. Source changes only; no compilation or browser verification in this run. Next: authorization integration tests, reduce receipt round trips with batch endpoint, WebRTC signaling.

## Batched delivery acknowledgements — 2026-12-10
Replaced up to 200 sequential delivery requests with one bounded authenticated PUT /receipts/delivery. Uses a single SQLite transaction, membership and incoming-message checks, monotonic cursor updates, and post-commit notifications only for changed chats. Stale/unauthorized entries are ignored; database errors roll back the batch. Read cursor is unchanged. Reviewed latest four commits, receipt SQL, route registration and frontend refresh source. Source review only; compilation and runtime tests not executed in this run. Next: integration tests for batch authorization, rollback and monotonicity, then WebRTC signaling. Delivery remains metadata-based.

## Authorization and receipt regression suite — 2026-12-10
Added HTTP-handler integration tests using isolated in-memory SQLite fixtures for unauthorized chat access, sender-only mutation, cross-chat flag rejection, private bookmarks/shared pins, expired/revoked sessions, batch receipt authorization, monotonic delivery/read cursors and atomic rollback via injected SQLite trigger. Reviewed latest four commits and actual route/schema/receipt/flag/event source. Tests added but not executed in this connector run; no runtime verification claimed. Next: execute Go tests and frontend build when dependencies available; WebRTC signaling and resource benchmarks.

## WebRTC signaling foundation — 2026-12-10
Added authenticated direct-call creation, incoming-call discovery, participant-only signal retrieval and offer/answer/ICE exchange, accept/decline/end transitions, SSE invalidation and bounded ephemeral call state (256 retained calls, one active per user, 128 signals and 256 KiB payload per call, expiry). Added HTTP authorization/state regression test. Reviewed latest four commits, actual server/event/fixture and ChatHeader/VideoCall source. Browser call page remains a preview and is not wired to signaling yet; no media connection claimed. Source review only; compilation/tests not executed in this connector run. Next: wire incoming call UI and RTCPeerConnection, remove simulated connected state, add ICE configuration and test two clients; execute pending tests.

## Browser call integration — 2026-12-10
Connected chat header to authenticated call creation, incoming discovery, real media capture and RTCPeerConnection offer/answer/ICE handling. Connected status follows peer connection state, not a timer. Local tracks are stopped on teardown. Optional VITE_STUN_URL; default host candidates only, no TURN. Temporary 1-second call polling and 5-second incoming discovery; next replace with SSE invalidations, handle navigation/reload termination, improve incoming identity and media failure recovery, test two clients. Reviewed latest four commits and actual signaling/header/Index/auth source. Source-only verification; no build or two-client media tests executed in this run.

## Event-driven call synchronization — 2026-12-10
Incoming discovery and active signaling now subscribe to authenticated SSE change/open events, coalesce invalidations during requests, and retain disconnected polling fallback. Active calls reconcile every 15 seconds for silent expiry and stop fetching after terminal state. Uses existing generic invalidations (unrelated chat changes can trigger call fetches); separate incoming subscription consumes one additional stream. Reviewed latest four commits and actual Index, VideoCall and calls.go contracts. Source inspection only; no compilation/browser/media test executed in this run. Next: share SSE subscription across chat and incoming discovery, add call lifecycle cleanup and caller identity, test reconnect and two-client media, then attachments and benchmarks.

## Shared chat event stream — 2026-12-10
Index now owns one authenticated EventSource for chat refresh and incoming call discovery. Both consumers detach their own listeners; chat selection no longer reconnects the transport. Both reconcile on open and retain disconnected polling. Preview creates no stream. Active call route retains its own stream. Reviewed four commits and Index source; checked replacement invariants (one constructor, two consumers). No build/browser tests executed in this run. Next: verify reconnect and navigation, call lifecycle cleanup, caller identity and attachments.

## Call identity and lifecycle follow-up — 2026-12-10
Call creation stores authenticated participant display names; call screen chooses the other participant's server-provided name rather than relying on query text. Explicit end is idempotent while ended state is retained. Browser route cleanup and non-persisted pagehide attempt authenticated keepalive end after observed active state; delayed cleanup avoids React StrictMode immediate teardown. Browser unload delivery is best effort, not guaranteed; accepted call expiry remains two hours. Added Windows PowerShell startup and two-account smoke test instructions; corrected stale backend README claims. Reviewed latest four commits and actual VideoCall/calls/Index source. No build or runtime tests executed in this connector run. Next: verify lifecycle with two clients, improve server-side disconnect expiry and ICE recovery, then attachments.
## Abandoned call expiry — 2026-12-10
Accepted calls now track each participant's authenticated call-detail reads and valid signaling independently. Lazy pruning releases both busy slots after either participant is inactive for 90 seconds; two-hour absolute cap retained. Existing 15-second browser reconciliation provides heartbeat without new requests. Added deterministic expiry and keepalive tests; long background suspension can expire a call, and no proactive expiry notification is emitted. Reviewed latest four commits and actual calls.go, calls_test.go, VideoCall.tsx and user schema. Local Go 1.23.2 available; git ls-remote failed with Could not resolve host: github.com. Tests added but not executed; no build/browser verification. Added CMD setup correction. Next: signaling retry and ICE recovery, attachment persistence, run full regression suite.
