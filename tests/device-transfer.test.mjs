import { test } from "node:test";
import assert from "node:assert/strict";
import {
  decryptTransferBundle,
  detectTransferConflicts,
  encryptTransferBundle,
  generatePairingCode,
  makeTransferId,
  normalizePairingCode,
} from "../src/lib/device-transfer.ts";

test("P3.3 pairing code generation and Crockford normalization", () => {
  const code = generatePairingCode();
  assert.match(code, /^[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}$/);
  assert.equal(normalizePairingCode("ab-ol i0"), "AB0110");
  assert.match(makeTransferId(), /^tr_[0-9a-f]{20}$/);
});

test("P3.3 encrypted transfer bundle verifies AAD and SHA-256 integrity", async () => {
  const id = makeTransferId();
  const code = generatePairingCode();
  const bundle = {
    version: 1,
    exportedAt: 1700000000000,
    messages: [{ chatId: "c1", messageId: "m1", sender: "Asha", text: "Hello", sentAt: 1700000000 }],
  };
  const sealed = await encryptTransferBundle("user-a", id, code, bundle, 100_000);
  assert.ok(!sealed.ciphertext.includes("Hello"));

  const opened = await decryptTransferBundle("user-a", code.toLowerCase().replace("-", " "), sealed);
  assert.deepEqual(opened.messages, bundle.messages);

  // Wrong code, wrong owner AAD, or tampered SHA-256 fail.
  await assert.rejects(() => decryptTransferBundle("user-a", "ZZZZ-ZZZZ", sealed));
  await assert.rejects(() => decryptTransferBundle("user-b", code, sealed));
  await assert.rejects(() => decryptTransferBundle("user-a", code, { ...sealed, sha256: "0".repeat(64) }));
});

test("P3.3 detects duplicate message conflicts without mutating", () => {
  const existing = new Set(["c1:m1"]);
  const res = detectTransferConflicts([
    { chatId: "c1", messageId: "m1", sender: "A", text: "dup", sentAt: 1 },
    { chatId: "c1", messageId: "m2", sender: "A", text: "new", sentAt: 2 },
  ], existing);
  assert.deepEqual(res.conflicts.map(m => m.messageId), ["m1"]);
  assert.deepEqual(res.fresh.map(m => m.messageId), ["m2"]);
});
