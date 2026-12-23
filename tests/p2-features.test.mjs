import { test } from "node:test";
import assert from "node:assert/strict";
import { sanitizeTranscript, getLocalSpeechSupport } from "../src/lib/voice-transcript.ts";
import { buildGalleryItems, filterGalleryItems, paginateGallery } from "../src/lib/media-gallery.ts";
import { isChatAccent, CHAT_ACCENTS } from "../src/lib/chat-appearance.ts";
import { isNotificationSound, NOTIFICATION_SOUNDS, resolveNotificationSound } from "../src/lib/notification-sounds.ts";

test("P2.4 sanitizeTranscript normalizes newlines/tabs to spaces and caps length", () => {
  assert.equal(sanitizeTranscript("  Hello\n\tworld!\u0007  "), "Hello world!");
  assert.equal(sanitizeTranscript("a".repeat(5000)).length, 4000);
  const support = getLocalSpeechSupport();
  assert.equal(typeof support.available, "boolean");
  assert.ok(support.reason.length > 0);
});

test("P2.5 media gallery excludes view-once, deleted, errored and stickers/gifs", () => {
  const day1 = Math.floor(new Date(2026, 11, 10, 12, 0, 0).getTime() / 1000);
  const day2 = Math.floor(new Date(2026, 11, 15, 12, 0, 0).getTime() / 1000);
  const items = buildGalleryItems([
    { id: "1", text: "Beach photo", sentAt: day1, attachment: { name: "beach.jpg", mime: "image/jpeg", inline: true, size: 1000 } },
    { id: "2", text: "Secret", sentAt: day2, attachment: { name: "once.jpg", mime: "image/jpeg", inline: true, viewOnce: true } },
    { id: "3", text: "Removed", sentAt: day2, deleted: true, attachment: { name: "old.jpg", mime: "image/jpeg", inline: true } },
    { id: "4", text: "Locked", sentAt: day2, e2eeError: true, attachment: { name: "enc.jpg", mime: "image/jpeg", inline: true } },
    { id: "5", text: "Sticker", sentAt: day2, attachment: { name: "sticker.png", mime: "image/png", inline: true, kind: "sticker" } },
    { id: "6", text: "Attachment: report.pdf", sentAt: day2, attachment: { name: "report.pdf", mime: "application/pdf", inline: false, size: 2048 } },
    { id: "7", text: "", sentAt: day2, attachment: { name: "voice-1.ogg", mime: "audio/ogg", inline: true, duration: 5000 } },
  ]);
  assert.deepEqual(items.map(i => i.messageId), ["7", "6", "1"]);
  assert.equal(items.find(i => i.messageId === "6")?.caption, "");

  assert.deepEqual(filterGalleryItems(items, { type: "image" }).map(i => i.messageId), ["1"]);
  assert.deepEqual(filterGalleryItems(items, { type: "document", query: "REPORT" }).map(i => i.messageId), ["6"]);
  assert.deepEqual(filterGalleryItems(items, { fromDate: "2026-12-12", toDate: "2026-12-20" }).map(i => i.messageId), ["7", "6"]);
  assert.deepEqual(filterGalleryItems(items, { fromDate: "2026-12-01", toDate: "2026-12-11" }).map(i => i.messageId), ["1"]);

  const many = Array.from({ length: 50 }, (_, i) => ({ ...items[0], messageId: String(i) }));
  const p2 = paginateGallery(many, 2, 24);
  assert.equal(p2.totalPages, 3);
  assert.equal(p2.items.length, 24);
  const p3 = paginateGallery(many, 99, 24);
  assert.equal(p3.page, 3);
  assert.equal(p3.items.length, 2);
});

test("P2.6 chat accent validation covers all six theme accents", () => {
  assert.equal(CHAT_ACCENTS.length, 6);
  for (const a of CHAT_ACCENTS) assert.equal(isChatAccent(a.id), true);
  assert.equal(isChatAccent("neon"), false);
  assert.equal(isChatAccent(null), false);
});

test("P2.7 notification sounds validate presets and honor chat mute", () => {
  assert.ok(NOTIFICATION_SOUNDS.length >= 5);
  for (const s of NOTIFICATION_SOUNDS) assert.equal(isNotificationSound(s.id), true);
  assert.equal(isNotificationSound("airhorn"), false);
  assert.equal(resolveNotificationSound("chat-1", true), "mute");
  assert.equal(resolveNotificationSound("chat-1", false), "default");
});
