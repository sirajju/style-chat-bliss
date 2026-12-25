import { test } from "node:test";
import assert from "node:assert/strict";
import {
  validateN58Card, parseCard, cardLabel, cardPreview, aggregateRsvps, rsvpCounts, buildEventCard, eventEnded, eventIcs,
  statusReplyCard, statusId, STATUS_REACTIONS, isN58Card,
} from "../src/lib/cards.ts";
import { TEXT_SIZES, textScale, normalizeTextSize, normalizeChatFont, readChatText, saveChatText, TEXT_SIZE_KEY, CHAT_FONT_KEY } from "../src/lib/chat-text.ts";
import { PHOTO_LIMITS, photoPlan, fitWithin, normalizePhotoQuality, readPhotoQuality, PHOTO_QUALITY_KEY } from "../src/lib/photo-quality.ts";
import { parseAccounts, freeSlot, upsertAccount, removeAccount, slotAfterSignOut, withAccount, accountHeaders, readActiveSlot, MAX_ACCOUNTS } from "../src/lib/accounts.ts";
import { resetOutcome, resetReady, accountStorageKeys } from "../src/lib/account-reset.ts";
import { parseFileInfo } from "../src/lib/e2ee-files.ts";

const memory = (init = {}) => { const m = new Map(Object.entries(init)); return { getItem: k => m.has(k) ? m.get(k) : null, setItem: (k, v) => m.set(k, String(v)), map: m }; };

// ---- cards ----

test("event cards: valid fields pass, unknown or oversized fields reject the card", () => {
  const ok = { type: "event", title: "Dinner", start: 1767182400, end: 1767189600, allDay: false, place: "Ours", note: "Bring dessert" };
  assert.deepEqual(validateN58Card(ok), ok);
  assert.equal(validateN58Card({ ...ok, extra: 1 }), undefined, "unknown field");
  assert.equal(validateN58Card({ ...ok, title: "x".repeat(121) }), undefined, "title too long");
  assert.equal(validateN58Card({ ...ok, title: "  " }), undefined, "empty title");
  assert.equal(validateN58Card({ ...ok, place: "p".repeat(201) }), undefined);
  assert.equal(validateN58Card({ ...ok, note: "n".repeat(501) }), undefined);
  assert.equal(validateN58Card({ ...ok, end: ok.start }), undefined, "end must be after start");
  assert.equal(validateN58Card({ ...ok, start: 1.5 }), undefined);
  assert.equal(validateN58Card({ ...ok, allDay: "yes" }), undefined);
  const minimal = validateN58Card({ type: "event", title: " Party ", start: 1767182400, allDay: true });
  assert.deepEqual(minimal, { type: "event", title: "Party", start: 1767182400, allDay: true });
});

test("rsvp and status cards validate strictly", () => {
  assert.deepEqual(validateN58Card({ type: "rsvp", event: "123", answer: "maybe" }), { type: "rsvp", event: "123", answer: "maybe" });
  assert.equal(validateN58Card({ type: "rsvp", event: "123", answer: "yes" }), undefined);
  assert.equal(validateN58Card({ type: "rsvp", event: "../x", answer: "going" }), undefined);
  assert.equal(validateN58Card({ type: "rsvp", event: "1", answer: "no", who: "me" }), undefined);
  const status = { type: "status", status: "u1:1767182400", owner: "u1", kind: "image", preview: "Sunset", emoji: "🔥" };
  assert.deepEqual(validateN58Card(status), status);
  assert.equal(validateN58Card({ ...status, emoji: "👍" }), undefined, "only the six reactions");
  assert.equal(validateN58Card({ ...status, kind: "audio" }), undefined);
  assert.equal(validateN58Card({ ...status, preview: "p".repeat(121) }), undefined);
  assert.equal(validateN58Card({ ...status, thumb: "A".repeat(8193) }), undefined, "thumb over 6 KB");
  assert.equal(validateN58Card({ ...status, thumb: "not base64!" }), undefined);
  assert.equal(validateN58Card({ ...status, colour: "red" }), undefined);
  assert.equal(STATUS_REACTIONS.length, 6);
});

test("receiving: unknown cards are dropped (message text shows), known ones still parse", () => {
  assert.equal(parseCard({ type: "poll", options: [] }), undefined);
  assert.equal(parseCard({ type: "event", title: "x", start: 1, allDay: false, bogus: true }), undefined);
  assert.equal(parseCard(null), undefined);
  assert.equal(parseCard("event"), undefined);
  assert.equal(parseCard({ type: "location", lat: 1, lng: 2 }).type, "location");
  assert.ok(isN58Card(parseCard({ type: "rsvp", event: "9", answer: "going" })));
  assert.equal(isN58Card(parseCard({ type: "contact", name: "A", email: "a@b.c" })), false);
});

test("labels and chat-list previews", () => {
  assert.equal(cardLabel({ type: "event", title: "Dinner", start: 1, allDay: false }), "📅 Dinner");
  assert.equal(cardPreview({ type: "rsvp", event: "1", answer: "going" }, "", "Sam"), "Sam: Going");
  assert.equal(cardPreview({ type: "rsvp", event: "1", answer: "no" }, "", "You"), "You: Can't go");
  assert.equal(cardPreview({ type: "status", status: "a:1", owner: "a", kind: "text", preview: "", emoji: "😂" }, "", "Sam"), "Reacted 😂 to status");
  assert.equal(cardPreview({ type: "status", status: "a:1", owner: "a", kind: "text", preview: "" }, "Nice!", "Sam"), "Nice!");
});

test("RSVP aggregation: the latest answer per person per event wins", () => {
  const rsvp = (id, answer, extra = {}) => ({ id, isOwn: false, card: { type: "rsvp", event: "100", answer }, ...extra });
  const summary = aggregateRsvps([
    { id: "100", isOwn: true, card: { type: "event", title: "Dinner", start: 1, allDay: false } },
    rsvp("101", "going", { authorId: "sam" }),
    rsvp("102", "going", { isOwn: true }),
    rsvp("103", "maybe", { authorId: "ana" }),
    rsvp("104", "no", { authorId: "sam" }),            // Sam changes their mind
    rsvp("105", "maybe", { isOwn: true }),              // so do I
    rsvp("99", "going", { authorId: "ana" }),           // older id arriving late loses
    rsvp("106", "going", { authorId: "zed", deleted: true }),
    { id: "107", isOwn: false, authorId: "x", card: { type: "rsvp", event: "200", answer: "going" } },
  ]);
  assert.deepEqual(summary.get("100"), { going: 0, maybe: 2, no: 1, mine: "maybe" });
  assert.deepEqual(summary.get("200"), { going: 1, maybe: 0, no: 0 });
  assert.equal(rsvpCounts(summary.get("100")), "2 maybe · 1 can't go");
  assert.equal(rsvpCounts({ going: 2, maybe: 1, no: 0 }), "2 going · 1 maybe");
  assert.equal(rsvpCounts(undefined), "");
});

test("event form: all-day uses local midnight, end must follow start", () => {
  const allDay = buildEventCard({ title: "Trip", date: "2026-12-31", allDay: true });
  assert.equal(allDay.allDay, true);
  assert.equal(allDay.start, Math.floor(new Date(2026, 11, 31).getTime() / 1000));
  const timed = buildEventCard({ title: "Call", date: "2026-12-31", allDay: false, start: "19:30", end: "20:00", place: " Zoom " });
  assert.equal(timed.end - timed.start, 1800);
  assert.equal(timed.place, "Zoom");
  assert.equal(typeof buildEventCard({ title: "Call", date: "2026-12-31", allDay: false, start: "19:30", end: "19:00" }), "string");
  assert.equal(typeof buildEventCard({ title: "", date: "2026-12-31", allDay: true }), "string");
  assert.equal(typeof buildEventCard({ title: "x", date: "2026-12-31", allDay: false }), "string", "needs a time or All day");
  assert.equal(eventEnded({ type: "event", title: "x", start: 1000, end: 2000, allDay: false }, 1999), false);
  assert.equal(eventEnded({ type: "event", title: "x", start: 1000, end: 2000, allDay: false }, 2000), true);
  assert.equal(eventEnded({ type: "event", title: "x", start: 1000, allDay: true }, 1000 + 86399), false);
});

test(".ics download is valid iCalendar with escaped text", () => {
  const ics = eventIcs({ type: "event", title: "Dinner, drinks; fun", start: 1767182400, end: 1767189600, allDay: false, place: "Line\nTwo" }, "123", 1767000000);
  assert.ok(ics.startsWith("BEGIN:VCALENDAR\r\nVERSION:2.0\r\n"));
  assert.ok(ics.includes("DTSTART:20251231T120000Z"));
  assert.ok(ics.includes("DTEND:20251231T140000Z"));
  assert.ok(ics.includes("SUMMARY:Dinner\\, drinks\\; fun"));
  assert.ok(ics.includes("LOCATION:Line\\nTwo"));
  assert.ok(ics.includes("UID:123@bliss"));
  assert.ok(ics.endsWith("END:VCALENDAR\r\n"));
  const day = eventIcs({ type: "event", title: "x".repeat(120), start: Math.floor(new Date(2026, 11, 31).getTime() / 1000), allDay: true }, "1");
  assert.ok(day.includes("DTSTART;VALUE=DATE:20261231"));
  assert.ok(day.includes("DTEND;VALUE=DATE:20270101"));
  for (const line of day.split("\r\n")) assert.ok(new TextEncoder().encode(line).length <= 75, "folded lines");
});

test("status reply cards trim the preview and carry the status id", () => {
  const card = statusReplyCard({ owner: "u1", created: 1767182400, kind: "text", preview: "  hello\n world " + "x".repeat(200), emoji: "😍" });
  assert.equal(card.status, statusId("u1", 1767182400));
  assert.equal(card.status, "u1:1767182400");
  assert.ok(card.preview.startsWith("hello world"));
  assert.equal(Array.from(card.preview).length, 120);
  assert.equal(statusReplyCard({ owner: "u1", created: 1, kind: "text", emoji: "👍" }), undefined);
});

// ---- text size ----

test("text size maps to the spec scale; unknown values fall back to Default", () => {
  assert.deepEqual(TEXT_SIZES.map(s => [s.label, s.scale]), [["Small", 0.875], ["Default", 1], ["Large", 1.15], ["Extra large", 1.3]]);
  assert.equal(textScale("xlarge"), 1.3);
  assert.equal(textScale("huge"), 1);
  assert.equal(normalizeTextSize(null), "default");
  assert.equal(normalizeChatFont("comic"), "system");
  const s = memory();
  assert.equal(saveChatText({ size: "large", font: "serif" }, s), true);
  assert.equal(s.map.get(TEXT_SIZE_KEY), "large");
  assert.equal(s.map.get(CHAT_FONT_KEY), "serif");
  assert.deepEqual(readChatText(s), { size: "large", font: "serif" });
  assert.deepEqual(readChatText(memory({ [TEXT_SIZE_KEY]: "??" })), { size: "default", font: "system" });
});

// ---- photo quality ----

test("photo quality limits: Standard 1600/80, HD 4096/92; GIFs and transparency never recompressed", () => {
  assert.deepEqual(PHOTO_LIMITS, { standard: { maxSide: 1600, quality: 0.8 }, hd: { maxSide: 4096, quality: 0.92 } });
  assert.deepEqual(fitWithin(4000, 3000, 1600), { width: 1600, height: 1200 });
  assert.deepEqual(fitWithin(800, 600, 1600), { width: 800, height: 600 });
  assert.deepEqual(photoPlan({ type: "image/jpeg" }, { width: 4000, height: 3000 }, "standard"), { action: "encode", width: 1600, height: 1200, quality: 0.8 });
  assert.deepEqual(photoPlan({ type: "image/jpeg" }, { width: 6000, height: 3000 }, "hd"), { action: "encode", width: 4096, height: 2048, quality: 0.92 });
  // Small JPEG: re-encoded at the same size only to strip EXIF.
  assert.deepEqual(photoPlan({ type: "image/jpeg" }, { width: 800, height: 600 }, "standard"), { action: "encode", width: 800, height: 600, quality: 0.8 });
  assert.deepEqual(photoPlan({ type: "image/gif" }, { width: 4000, height: 3000 }, "standard"), { action: "keep" });
  assert.deepEqual(photoPlan({ type: "image/png" }, { width: 4000, height: 3000 }, "standard", true), { action: "keep" });
  assert.deepEqual(photoPlan({ type: "image/png" }, { width: 800, height: 600 }, "standard"), { action: "keep" });
  assert.equal(photoPlan({ type: "image/png" }, { width: 3000, height: 3000 }, "standard").action, "encode");
  assert.deepEqual(photoPlan({ type: "application/pdf" }, { width: 1, height: 1 }, "hd"), { action: "keep" });
  assert.equal(normalizePhotoQuality("ultra"), "standard");
  assert.equal(readPhotoQuality(memory({ [PHOTO_QUALITY_KEY]: "hd" })), "hd");
  assert.equal(readPhotoQuality(memory()), "standard");
});

test("HD flag travels in the encrypted media info and is ignored when absent", () => {
  const base = { k: "a".repeat(44), iv: "b".repeat(16), n: "p.jpg", m: "image/jpeg", s: 10 };
  assert.equal(parseFileInfo({ ...base, hd: true }).hd, true);
  assert.equal(parseFileInfo(base).hd, undefined);
  assert.equal(parseFileInfo({ ...base, hd: "yes" }).hd, undefined);
});

// ---- several accounts ----

test("account slots: lowest free slot, at most five, one entry per user", () => {
  assert.equal(freeSlot([]), 0);
  assert.equal(freeSlot([{ slot: 0 }, { slot: 2 }]), 1);
  assert.equal(freeSlot([0, 1, 2, 3, 4].map(slot => ({ slot }))), null);
  assert.equal(MAX_ACCOUNTS, 5);
  const list = parseAccounts(JSON.stringify([{ slot: 2, id: "b", name: "B", email: "b@x" }, { slot: 0, id: "a", name: "A", email: "a@x" }, { slot: 2, id: "c" }, { slot: 7, id: "d" }, { slot: 1, id: "a" }, "junk"]));
  assert.deepEqual(list.map(a => [a.slot, a.id]), [[0, "a"], [2, "b"]]);
  assert.deepEqual(parseAccounts("not json"), []);
  const added = upsertAccount(list, { slot: 1, id: "c", name: "C", email: "c@x" });
  assert.deepEqual(added.list.map(a => a.slot), [0, 1, 2]);
  assert.equal(added.duplicateOf, undefined);
  assert.equal(upsertAccount(list, { slot: 1, id: "b", name: "B", email: "b@x" }).duplicateOf, 2, "same person on another slot");
  assert.deepEqual(upsertAccount(list, { slot: 0, id: "a", name: "A2", email: "a@x" }).list[0].name, "A2");
  assert.deepEqual(removeAccount(added.list, 1).map(a => a.slot), [0, 2]);
  assert.equal(slotAfterSignOut(list, 0), 2);
  assert.equal(slotAfterSignOut([list[0]], 0), null);
});

test("active slot on the wire: header and bliss_account parameter, nothing for slot 0", () => {
  assert.equal(withAccount("/api/events?v=2", 3), "/api/events?v=2&bliss_account=3");
  assert.equal(withAccount("https://h/api/stickers/1", 1), "https://h/api/stickers/1?bliss_account=1");
  assert.equal(withAccount("/api/a#x", 2), "/api/a?bliss_account=2#x");
  assert.equal(withAccount("/api/a?bliss_account=2", 2), "/api/a?bliss_account=2");
  assert.equal(withAccount("/api/a", 0), "/api/a");
  assert.equal(withAccount("blob:abc", 2), "blob:abc");
  assert.deepEqual(accountHeaders(2), { "X-Bliss-Account": "2" });
  assert.deepEqual(accountHeaders(0), {});
  assert.equal(readActiveSlot(memory({ "bliss:active-account": "3" }), memory({ "bliss:active-account": "1" })), 3, "this tab first");
  assert.equal(readActiveSlot(memory(), memory({ "bliss:active-account": "1" })), 1);
  assert.equal(readActiveSlot(memory({ "bliss:active-account": "9" }), memory()), 0, "invalid slot");
});

// ---- reset ----

test("reset account: confirm word, server answers, account-scoped local keys", () => {
  assert.equal(resetReady("pw", "RESET"), true);
  assert.equal(resetReady("pw", "reset"), false);
  assert.equal(resetReady("", "RESET"), false);
  assert.deepEqual(resetOutcome(204), { ok: true });
  assert.equal(resetOutcome(403, "WRONG_PASSWORD").field, "password");
  assert.equal(resetOutcome(400, "CONFIRM_REQUIRED").field, "confirm");
  assert.equal(resetOutcome(400, "INVALID_ACCOUNT_SLOT").field, undefined);
  assert.match(resetOutcome(429, "TRY_AGAIN_LATER").message, /Too many attempts/);
  assert.equal(resetOutcome(500).ok, false);
  const keys = ["bliss.sticker-usage.v1.account:u1", "bliss.sticker-usage.v1.account:u2", "bliss-devices:u1:c1", "bliss-devices:u2:c1", "bliss.voice-transcripts", "bliss:text-size", "bliss:accounts"];
  const wiped = accountStorageKeys("u1", keys);
  assert.ok(wiped.includes("bliss.sticker-usage.v1.account:u1"));
  assert.ok(wiped.includes("bliss-devices:u1:c1"));
  assert.ok(!wiped.includes("bliss.sticker-usage.v1.account:u2"), "other accounts untouched");
  assert.ok(!wiped.includes("bliss-devices:u2:c1"));
  assert.ok(!wiped.includes("bliss:text-size") && !wiped.includes("bliss:accounts"), "device settings and the account list stay");
});
