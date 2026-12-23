import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { resolve, dirname } from "node:path";
import { fileURLToPath } from "node:url";
import { decryptEnvelope, openRecovery, safetyNumber, unb64, normalizeRecoveryCode } from "../src/lib/e2ee.ts";
import { decryptBytes } from "../src/lib/e2ee-files.ts";
import { decryptVaultNote } from "../src/lib/vault.ts";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const vec = (name) => JSON.parse(readFileSync(resolve(root, "shared/protocol/crypto-test-vectors", name), "utf8"));

test("N0 generated design tokens stay in sync with shared/design/*.json", () => {
  execFileSync(process.execPath, [resolve(root, "scripts/generate-design-tokens.mjs"), "--check"], { stdio: "pipe" });
});

test("N0 e2ee-envelope-v1 vector passes positive and negative cases", async () => {
  const v = vec("e2ee-envelope-v1.json");
  const encPriv = await crypto.subtle.importKey("pkcs8", unb64(v.devices.bob.encPkcs8), { name: "ECDH", namedCurve: "P-256" }, false, ["deriveBits"]);
  const encPub = await crypto.subtle.importKey("raw", unb64(v.devices.bob.enc), { name: "ECDH", namedCurve: "P-256" }, true, []);
  const sigPub = await crypto.subtle.importKey("raw", unb64(v.devices.bob.sig), { name: "ECDSA", namedCurve: "P-256" }, true, ["verify"]);
  const bobStored = { userId: v.devices.bob.userId, deviceId: v.devices.bob.id, enc: { privateKey: encPriv, publicKey: encPub }, sig: { privateKey: encPriv, publicKey: sigPub } };
  const devices = new Map([
    [v.devices.alice.id, { id: v.devices.alice.id, userId: v.devices.alice.userId, enc: v.devices.alice.enc, sig: v.devices.alice.sig }],
    [v.devices.bob.id, { id: v.devices.bob.id, userId: v.devices.bob.userId, enc: v.devices.bob.enc, sig: v.devices.bob.sig }],
  ]);

  const ok = await decryptEnvelope(v.chatId, bobStored, v.envelope, devices);
  assert.equal(ok.ok, true);
  assert.deepEqual(ok.payload, v.expectedPayload);

  const wrongChat = await decryptEnvelope("chat-other-999", bobStored, v.envelope, devices);
  assert.deepEqual(wrongChat, { ok: false, reason: "bad-signature" });

  const tampered = structuredClone(v.envelope);
  const ctBytes = unb64(tampered.ct);
  ctBytes[0] ^= 1;
  tampered.ct = Buffer.from(ctBytes).toString("base64url");
  const badCt = await decryptEnvelope(v.chatId, bobStored, tampered, devices);
  assert.deepEqual(badCt, { ok: false, reason: "bad-signature" });

  const badVer = await decryptEnvelope(v.chatId, bobStored, { ...v.envelope, v: 2 }, devices);
  assert.deepEqual(badVer, { ok: false, reason: "corrupt" });

  const missingRec = await decryptEnvelope(v.chatId, { ...bobStored, deviceId: "dev-charlie-9" }, v.envelope, devices);
  assert.deepEqual(missingRec, { ok: false, reason: "not-for-device" });
});

test("N0 safety-number-v1 vector is deterministic and symmetric", async () => {
  const v = vec("safety-number-v1.json");
  assert.equal(await safetyNumber(v.a, v.b), v.expected);
  assert.equal(await safetyNumber(v.b, v.a), v.expected);
});

test("N0 recovery-code-v1 vector opens with valid code and rejects wrong user/code", async () => {
  const v = vec("recovery-code-v1.json");
  assert.equal(normalizeRecoveryCode(v.code), v.normalizedCode);
  const opened = await openRecovery(v.userId, v.code, v.sealed);
  assert.equal(opened.pub, v.encPub);
  await assert.rejects(() => openRecovery("user-bob", v.code, v.sealed));
  await assert.rejects(() => openRecovery(v.userId, "0000-0000-0000-0000-0000-0000", v.sealed));
});

test("N0 media-file-v1 vector decrypts and rejects tampered ciphertext", async () => {
  const v = vec("media-file-v1.json");
  const cipher = Buffer.from(v.ciphertextB64, "base64");
  const plain = new TextDecoder().decode(await decryptBytes(cipher, v.key));
  assert.equal(plain, v.plaintextUtf8);
  const tampered = Buffer.from(cipher);
  tampered[tampered.length - 1] ^= 1;
  await assert.rejects(() => decryptBytes(tampered, v.key));
});

test("N0 vault-note-v1 vector decrypts and rejects wrong owner/note/passphrase", async () => {
  const v = vec("vault-note-v1.json");
  const plain = await decryptVaultNote(v.ownerId, v.passphrase, v.encrypted);
  assert.equal(plain.title, v.expectedTitle);
  assert.equal(plain.body, v.expectedBody);
  await assert.rejects(() => decryptVaultNote("user-bob", v.passphrase, v.encrypted));
  await assert.rejects(() => decryptVaultNote(v.ownerId, v.passphrase, { ...v.encrypted, id: "vn_ffffffffffffffffffffffff" }));
  await assert.rejects(() => decryptVaultNote(v.ownerId, "wrong passphrase!", v.encrypted));
});

test("N0 benchmark-dataset-v1 contains 500 messages and valid PNG media assets", () => {
  const dataset = JSON.parse(readFileSync(resolve(root, "shared/protocol/benchmark-dataset-v1.json"), "utf8"));
  assert.equal(dataset.messageCount, 500);
  assert.equal(dataset.messages.length, 500);
  assert.equal(dataset.mediaFiles.length, 6);
  const pngMagic = Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]);
  const mediaSet = new Set();
  for (const file of dataset.mediaFiles) {
    const bytes = readFileSync(resolve(root, "shared/assets/benchmark-media", file.name));
    assert.equal(bytes.length, file.bytes);
    assert.deepEqual(bytes.subarray(0, 8), pngMagic);
    mediaSet.add(file.name);
  }
  const mediaCount = dataset.messages.filter((m) => m.media !== null).length;
  assert.equal(mediaCount, dataset.mediaMessageCount);
  assert.ok(mediaCount > 0);
  for (const m of dataset.messages) {
    if (m.media !== null) assert.ok(mediaSet.has(m.media), `missing ${m.media}`);
  }
});

test("N0 real emoji atlases include ASCII-prefixed keycaps and variation-selector-less aliases", () => {
  const modern = JSON.parse(readFileSync(resolve(root, "src/lib/emoji/modern-atlas.json"), "utf8"));
  const expected = ["0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "#", "*"];
  for (const base of expected) {
    const keycap = `${base}\uFE0F\u20E3`;
    const alias = `${base}\u20E3`;
    assert.ok(Array.isArray(modern.emojis[keycap]), `missing modern keycap for ${JSON.stringify(base)}`);
    assert.equal(modern.aliases[alias], keycap, `missing alias for ${JSON.stringify(alias)}`);
  }
});
