import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import {
  approvalUser, blissNoteKind, blissNoteLines, isReadOnlyChat, needsRecovery, READ_ONLY_CHAT_MESSAGE,
  RECOVERY_SNOOZE_MS, recoverySetupSection, recoverySnoozeKey, recoverySnoozed, snoozeRecovery,
} from "../src/lib/bliss-notes.ts";
import { CHAT_FILTERS, isUnreadChat, matchesChatFilter } from "../src/lib/chat-filters.ts";

const memory = () => { const m = new Map(); return { getItem: k => m.has(k) ? m.get(k) : null, setItem: (k, v) => m.set(k, String(v)), m }; };

test("approval kinds carry the account id; anything else is not an approval", () => {
  assert.equal(approvalUser("approval:abc_123-X"), "abc_123-X");
  assert.equal(approvalUser("approval-done:abc"), null);
  assert.equal(approvalUser("approval:"), null);
  assert.equal(approvalUser("approval:../x"), null);
  assert.equal(approvalUser("approval:a/b"), null);
  assert.equal(approvalUser("approval:" + "a".repeat(81)), null);
  assert.equal(approvalUser(undefined), null);
  assert.equal(approvalUser("call:video"), null);
});

test("Bliss note kinds", () => {
  assert.equal(blissNoteKind("approval:u1"), "approval");
  assert.equal(blissNoteKind("approval-done:u1"), "approval-done");
  assert.equal(blissNoteKind("recovery-tip"), "recovery-tip");
  assert.equal(blissNoteKind("notice"), "notice");
  assert.equal(blissNoteKind("approval:bad id"), null);
  assert.equal(blissNoteKind("security:x"), null);
  assert.equal(blissNoteKind("disappearing:60"), null);
  assert.equal(blissNoteKind(""), null);
  assert.deepEqual(blissNoteLines("New account request\nAda · ada@example.test\n\nApproved"), { title: "New account request", body: ["Ada · ada@example.test", "Approved"] });
});

test("READ_ONLY_CHAT maps to the exact read-only wording", () => {
  assert.equal(READ_ONLY_CHAT_MESSAGE, "Only Bliss can send messages.");
  assert.equal(isReadOnlyChat(403, { code: "READ_ONLY_CHAT" }), true);
  assert.equal(isReadOnlyChat(403, { code: "BLOCKED" }), false);
  assert.equal(isReadOnlyChat(400, { code: "READ_ONLY_CHAT" }), false);
  assert.equal(isReadOnlyChat(403, undefined), false);
});

test("recovery reminder shows only when the server says something is missing, and opens the missing one first", () => {
  assert.equal(needsRecovery({ verified: true, mail: true }), false); // older server
  assert.equal(needsRecovery(null), false);
  assert.equal(needsRecovery({ recoveryCode: true, recoveryKey: true }), false);
  assert.equal(needsRecovery({ recoveryCode: false, recoveryKey: true }), true);
  assert.equal(needsRecovery({ recoveryCode: true, recoveryKey: false }), true);
  assert.equal(recoverySetupSection({ recoveryCode: false, recoveryKey: false }), "Security#recovery-code");
  assert.equal(recoverySetupSection({ recoveryCode: false, recoveryKey: true }), "Security#recovery-code");
  assert.equal(recoverySetupSection({ recoveryCode: true, recoveryKey: false }), "Privacy#recovery-key");
  assert.equal(recoverySetupSection(null), "Security#recovery-code");
});

test("Later snoozes the reminder for 7 days, per account", () => {
  const s = memory();
  const now = 1_800_000_000_000;
  assert.equal(recoverySnoozed(s, "a", now), false);
  snoozeRecovery(s, "a", now);
  assert.equal(recoverySnoozed(s, "a", now + 1), true);
  assert.equal(recoverySnoozed(s, "a", now + RECOVERY_SNOOZE_MS - 1), true);
  assert.equal(recoverySnoozed(s, "a", now + RECOVERY_SNOOZE_MS), false);
  assert.equal(recoverySnoozed(s, "b", now + 1), false);
  // A bogus far-future value can't hide it for longer than a week.
  s.setItem(recoverySnoozeKey("c"), String(now + 10 * RECOVERY_SNOOZE_MS));
  assert.equal(recoverySnoozed(s, "c", now), false);
  s.setItem(recoverySnoozeKey("d"), "garbage");
  assert.equal(recoverySnoozed(s, "d", now), false);
  const blocked = { getItem() { throw new Error("blocked"); }, setItem() { throw new Error("blocked"); } };
  assert.equal(recoverySnoozed(blocked, "a", now), false);
  assert.doesNotThrow(() => snoozeRecovery(blocked, "a", now));
});

test("chat list chips: All, Unread, Groups", () => {
  assert.deepEqual(CHAT_FILTERS.map(f => f.label), ["All", "Unread", "Groups"]);
  const read = { unreadCount: 0 }, unread = { unreadCount: 3 }, marked = { unreadCount: 0, markedUnread: true }, group = { unreadCount: 0, group: true };
  for (const c of [read, unread, marked, group]) assert.equal(matchesChatFilter(c, "all"), true);
  assert.deepEqual([read, unread, marked, group].map(c => matchesChatFilter(c, "unread")), [false, true, true, false]);
  assert.deepEqual([read, unread, marked, group].map(c => matchesChatFilter(c, "groups")), [false, false, false, true]);
  assert.equal(isUnreadChat({}), false);
});

test("web wiring: approval route, read-only toasts, recovery anchors", () => {
  const chat = readFileSync(new URL("../src/components/ChatArea.tsx", import.meta.url), "utf8");
  assert.match(chat, /"\/platform\/requests\/" \+ encodeURIComponent\(userId\), \{ method: "POST", data: \{ approve \} \}/);
  assert.match(chat, /!c\.official/);
  assert.match(readFileSync(new URL("../src/pages/Index.tsx", import.meta.url), "utf8"), /isReadOnlyChat\(res\.status,res\.data\)/);
  assert.match(readFileSync(new URL("../src/components/AccountSecurity.tsx", import.meta.url), "utf8"), /id="recovery-code"/);
  assert.match(readFileSync(new URL("../src/components/RecoveryKey.tsx", import.meta.url), "utf8"), /id="recovery-key"/);
  const note = readFileSync(new URL("../src/components/BlissNote.tsx", import.meta.url), "utf8");
  assert.match(note, />Approve</);
  assert.match(note, /Decline this account\?/);
});
