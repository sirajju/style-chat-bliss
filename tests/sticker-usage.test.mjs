import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import {
  MAX_STICKER_USAGE, builtinStickerKey, clearAllStickerUsage, mostUsedStickers, normalizeStickerUsage, parseStickerUsage,
  pruneStickerUsage, readConfirmStickers, readStickerUsage, recentStickers, recordStickerUse, removeStickerUse,
  saveConfirmStickers, savedStickerKey, stickerUsageKey, writeStickerUsage,
} from "../src/lib/sticker-usage.ts";
import { abortOutgoing, settleOutgoing } from "../src/lib/outgoing.ts";

const memory = () => {
  const map = new Map();
  return {
    get length() { return map.size; },
    key: i => [...map.keys()][i] ?? null,
    getItem: k => map.has(k) ? map.get(k) : null,
    setItem: (k, v) => map.set(k, String(v)),
    removeItem: k => map.delete(k),
    map,
  };
};

test("recording counts uses and orders Recent by last use", () => {
  let u = {};
  u = recordStickerUse(u, savedStickerKey("a"), 1);
  u = recordStickerUse(u, builtinStickerKey("hi"), 2);
  u = recordStickerUse(u, savedStickerKey("a"), 3);
  assert.deepEqual(u["s:a"], { count: 2, last: 3 });
  assert.deepEqual(recentStickers(u), ["s:a", "e:hi"]);
});

test("Most used sorts by count, then recency, and can skip keys", () => {
  let u = {};
  for (const [k, t] of [["s:a", 1], ["s:b", 2], ["s:b", 3], ["s:c", 4], ["s:c", 5], ["s:c", 6], ["s:d", 7], ["s:d", 8]]) u = recordStickerUse(u, k, t);
  assert.deepEqual(mostUsedStickers(u), ["s:c", "s:d", "s:b", "s:a"]);
  assert.deepEqual(mostUsedStickers(u, 2, ["s:c"]), ["s:d", "s:b"]);
  assert.equal(recentStickers(u, 8).length, 4);
});

test("Recent and Most used rows are capped at 8", () => {
  let u = {};
  for (let i = 0; i < 20; i++) u = recordStickerUse(u, "s:x" + i, i + 1);
  assert.equal(recentStickers(u).length, 8);
  assert.equal(recentStickers(u)[0], "s:x19");
  assert.equal(mostUsedStickers(u).length, 8);
});

test("history keeps at most 50 entries, dropping the least recent", () => {
  let u = {};
  for (let i = 0; i < 70; i++) u = recordStickerUse(u, "s:x" + i, 1000 + i);
  assert.equal(Object.keys(u).length, MAX_STICKER_USAGE);
  assert.ok(!("s:x0" in u) && !("s:x19" in u));
  assert.ok("s:x20" in u && "s:x69" in u);
});

test("only opaque sticker keys are accepted, never URLs or text", () => {
  for (const bad of ["", "a", "x:1", "s:", "s:https://evil", "e:<svg>", "s:" + "a".repeat(200), "hello"]) {
    assert.deepEqual(recordStickerUse({}, bad, 1), {});
  }
  const parsed = normalizeStickerUsage({ "s:ok": { count: 2, last: 5 }, "http://x": { count: 1, last: 1 }, "s:neg": { count: 0, last: 1 }, "s:nan": { count: NaN, last: 1 }, "e:str": "x" });
  assert.deepEqual(parsed, { "s:ok": { count: 2, last: 5 } });
  assert.deepEqual(normalizeStickerUsage([1, 2]), {});
  assert.deepEqual(parseStickerUsage("{bad json"), {});
  assert.deepEqual(parseStickerUsage("x".repeat(30000)), {});
});

test("pruning drops deleted saved stickers and unknown built-ins", () => {
  const u = { "s:keep": { count: 1, last: 1 }, "s:gone": { count: 5, last: 2 }, "e:hi": { count: 1, last: 3 }, "e:old": { count: 1, last: 4 } };
  assert.deepEqual(Object.keys(pruneStickerUsage(u, new Set(["keep"]), new Set(["hi"]))).sort(), ["e:hi", "s:keep"]);
  // Unchanged input is returned as-is so React state does not churn.
  const kept = { "s:keep": { count: 1, last: 1 } };
  assert.equal(pruneStickerUsage(kept, new Set(["keep"]), new Set()), kept);
  assert.deepEqual(removeStickerUse(u, "s:gone")["s:gone"], undefined);
});

test("storage is per account and sign-out clears every account", () => {
  const s = memory();
  writeStickerUsage("1", { "s:a": { count: 1, last: 1 } }, s);
  writeStickerUsage("2", { "s:b": { count: 1, last: 1 } }, s);
  s.setItem("bliss.emoji-history.v1.account:1", "{}");
  assert.deepEqual(Object.keys(readStickerUsage("1", s)), ["s:a"]);
  assert.deepEqual(Object.keys(readStickerUsage("2", s)), ["s:b"]);
  assert.notEqual(stickerUsageKey("1"), stickerUsageKey("2"));
  clearAllStickerUsage(s);
  assert.deepEqual(readStickerUsage("1", s), {});
  assert.deepEqual(readStickerUsage("2", s), {});
  assert.ok(s.map.has("bliss.emoji-history.v1.account:1"));
});

test("confirm-before-send defaults on and is saved per account", () => {
  const s = memory();
  assert.equal(readConfirmStickers("1", s), true);
  saveConfirmStickers("1", false, s);
  assert.equal(readConfirmStickers("1", s), false);
  assert.equal(readConfirmStickers("2", s), true);
  saveConfirmStickers("1", true, s);
  assert.equal(readConfirmStickers("1", s), true);
});

test("cancelling a pending sticker removes only that still-sending row", () => {
  const row = { id: "r1", chatId: "c", text: "Sticker", timestamp: "", state: "sending", abortable: true, media: { url: "u", kind: "sticker" } };
  const other = { ...row, id: "r2" };
  const text = { id: "t1", chatId: "c", text: "Hi", timestamp: "", state: "sending" };
  assert.deepEqual(abortOutgoing([row, other, text], "r1"), [other, text]);
  const list = [text];
  assert.equal(abortOutgoing(list, "t1"), list, "rows without an abort stay");
  const sent = settleOutgoing(row, { status: 201, data: { id: "9" } });
  assert.equal(abortOutgoing([sent], "r1")[0], sent, "an acknowledged send is not hidden");
});

test("sticker panel wires abort, preview, confirm and usage", () => {
  const panel = readFileSync(new URL("../src/components/stickers/StickerPanel.tsx", import.meta.url), "utf8");
  assert.match(panel, /new AbortController\(\)/);
  assert.match(panel, /beginOutgoing\?\.\(chatId, gif \? "GIF" : "Sticker", \{/);
  assert.match(panel, /\{ signal \}/);
  assert.doesNotMatch(panel, /aria-label="Sending"/, "no full-panel spinner overlay");
  assert.match(panel, /readConfirmStickers/);
  assert.match(panel, /usageSection\("Recent"/);
  assert.match(panel, /usageSection\("Most used"/);
  const row = readFileSync(new URL("../src/components/OutgoingRow.tsx", import.meta.url), "utf8");
  assert.match(row, /Cancel sending/);
  for (const file of ["../src/auth/Protected.tsx", "../src/components/SettingsPanel.tsx", "../src/pages/Index.tsx"]) {
    assert.match(readFileSync(new URL(file, import.meta.url), "utf8"), /clearAllStickerUsage\(\)/, file);
  }
});
