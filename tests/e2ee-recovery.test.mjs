import { test } from "node:test";
import assert from "node:assert/strict";
import {
  b64, createRecovery, decryptEnvelope, decryptWithRecovery, encryptPayload, newRecoveryCode, normalizeRecoveryCode, openRecovery,
} from "../src/lib/e2ee.ts";

const ENC = { name: "ECDH", namedCurve: "P-256" };
const SIG = { name: "ECDSA", namedCurve: "P-256" };
async function device(userId, deviceId) {
  const enc = await crypto.subtle.generateKey(ENC, false, ["deriveBits"]);
  const sig = await crypto.subtle.generateKey(SIG, false, ["sign", "verify"]);
  const pub = { id: deviceId, userId, enc: b64(await crypto.subtle.exportKey("raw", enc.publicKey)), sig: b64(await crypto.subtle.exportKey("raw", sig.publicKey)) };
  return { local: { userId, deviceId, enc, sig }, pub };
}

test("recovery codes: 24 characters in 6 groups, typos forgiven, junk rejected", () => {
  const code = newRecoveryCode();
  assert.match(code, /^[0-9A-HJKMNP-TV-Z]{4}(-[0-9A-HJKMNP-TV-Z]{4}){5}$/);
  assert.notEqual(newRecoveryCode(), code);
  const norm = normalizeRecoveryCode(code);
  assert.equal(normalizeRecoveryCode(" " + code.toLowerCase().replace(/-/g, " ") + " "), norm);
  assert.equal(normalizeRecoveryCode("OOOO-IIII-LLLL-0000-1111-2222"), "000011111111000011112222");
  assert.equal(normalizeRecoveryCode("too-short"), null);
  assert.equal(normalizeRecoveryCode("UUUU-UUUU-UUUU-UUUU-UUUU-UUUU"), null); // U isn't in the alphabet
});

test("a sealed recovery key opens only with its code, for its user", async () => {
  const made = await createRecovery("ua");
  assert.ok(made.sealed.iter >= 100000);
  assert.ok(!JSON.stringify(made.sealed).includes(made.code.replace(/-/g, "")));
  const opened = await openRecovery("ua", made.code, made.sealed);
  assert.equal(opened.pub, made.enc);
  assert.equal(opened.enc.privateKey.extractable, false);
  await assert.rejects(openRecovery("ua", newRecoveryCode(), made.sealed));     // wrong code
  await assert.rejects(openRecovery("ub", made.code, made.sealed));             // moved to another account
  await assert.rejects(openRecovery("ua", "not a code", made.sealed));
  const tampered = { ...made.sealed, ct: made.sealed.ct.slice(0, -4) + "AAAA" };
  await assert.rejects(openRecovery("ua", made.code, tampered));
  await assert.rejects(openRecovery("ua", made.code, { ...made.sealed, iter: 10 })); // weakened by the server
});

test("a new browser reads old messages with the recovery key", async () => {
  const a = await device("ua", "da"), b = await device("ub", "db"), newBrowser = await device("ub", "db2");
  const made = await createRecovery("ub");
  const rec = { id: "rec", userId: "ub", enc: made.enc, sig: made.sig };
  const devs = new Map([a, b, newBrowser].map(x => [x.pub.id, x.pub]).concat([["rec", rec]]));
  const env = await encryptPayload("chat", a.local, [a.pub, b.pub, rec], { t: "from before", f: { n: "photo.jpg" } });

  assert.deepEqual(await decryptEnvelope("chat", newBrowser.local, env, devs), { ok: false, reason: "not-for-device" });
  const opened = await openRecovery("ub", made.code, made.sealed);
  const out = await decryptWithRecovery("chat", "ub", { deviceId: "rec", enc: opened.enc }, env, devs);
  assert.equal(out.ok, true);
  assert.equal(out.payload.t, "from before");
  assert.equal(out.payload.f.n, "photo.jpg");
  // The recovery key can't open messages it wasn't addressed to.
  const later = await encryptPayload("chat", a.local, [a.pub, b.pub], { t: "after it was turned off" });
  assert.deepEqual(await decryptWithRecovery("chat", "ub", { deviceId: "rec", enc: opened.enc }, later, devs), { ok: false, reason: "not-for-device" });
});
