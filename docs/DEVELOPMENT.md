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
