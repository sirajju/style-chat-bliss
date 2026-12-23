import { test } from "node:test";
import assert from "node:assert/strict";
import {
  decryptVaultNote,
  encryptVaultNote,
  makeVaultNoteId,
  parseVaultBackup,
  serializeVaultBackup,
  validateVaultPassphrase,
} from "../src/lib/vault.ts";

test("vault encrypts and decrypts with AAD binding and rejects tampering/wrong owner/wrong passphrase", async () => {
  const id = makeVaultNoteId();
  assert.match(id, /^vn_[0-9a-f]{24}$/);
  assert.equal(validateVaultPassphrase("short").ok, false);
  assert.equal(validateVaultPassphrase("correct-horse-battery-staple").ok, true);

  const encNote = await encryptVaultNote(
    "user-a",
    "super-secret-passphrase",
    { id, title: "Recovery codes", body: "1111-2222-3333" },
    100_000,
  );
  assert.ok(!encNote.ciphertext.includes("Recovery"));

  const plain = await decryptVaultNote("user-a", "super-secret-passphrase", encNote);
  assert.equal(plain.title, "Recovery codes");
  assert.equal(plain.body, "1111-2222-3333");

  // Wrong passphrase fails.
  await assert.rejects(() => decryptVaultNote("user-a", "wrong-passphrase", encNote));
  // Wrong owner AAD fails.
  await assert.rejects(() => decryptVaultNote("user-b", "super-secret-passphrase", encNote));
  // Swapped note ID AAD fails.
  await assert.rejects(() => decryptVaultNote("user-a", "super-secret-passphrase", { ...encNote, id: "vn_000000000000000000000000" }));
});

test("vault backup round-trips encrypted notes and rejects malformed files", async () => {
  const encNote = await encryptVaultNote(
    "user-a",
    "backup-passphrase-1",
    { id: "vn_abcdef0123456789abcdef01", title: "Pin", body: "9876" },
    100_000,
  );
  const raw = serializeVaultBackup([encNote]);
  assert.ok(!raw.includes("9876"));
  const parsed = parseVaultBackup(raw);
  assert.equal(parsed.ok, true);
  assert.equal(parsed.value?.notes.length, 1);

  assert.equal(parseVaultBackup("not json").ok, false);
  assert.equal(parseVaultBackup(JSON.stringify({ version: 2, notes: [] })).ok, false);
  assert.equal(parseVaultBackup(JSON.stringify({ version: 1, notes: [{ id: "x" }] })).ok, false);
});
