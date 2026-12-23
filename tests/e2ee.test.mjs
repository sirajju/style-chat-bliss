import { test } from "node:test";
import assert from "node:assert/strict";
import { encryptPayload, decryptEnvelope, safetyNumber, b64, unb64 } from "../src/lib/e2ee.ts";

const ENC = { name: "ECDH", namedCurve: "P-256" };
const SIG = { name: "ECDSA", namedCurve: "P-256" };
async function device(userId, deviceId) {
  const enc = await crypto.subtle.generateKey(ENC, false, ["deriveBits"]);
  const sig = await crypto.subtle.generateKey(SIG, false, ["sign", "verify"]);
  const pub = {
    id: deviceId, userId,
    enc: b64(await crypto.subtle.exportKey("raw", enc.publicKey)),
    sig: b64(await crypto.subtle.exportKey("raw", sig.publicKey)),
  };
  return { local: { userId, deviceId, enc, sig }, pub };
}

test("base64url round trip", () => {
  const bytes = crypto.getRandomValues(new Uint8Array(37));
  assert.deepEqual(unb64(b64(bytes)), bytes);
});

test("encrypt to every device, each can decrypt, others cannot", async () => {
  const a = await device("ua", "da"), a2 = await device("ua", "da2"), b = await device("ub", "db"), c = await device("uc", "dc");
  const devs = new Map([a, a2, b, c].map(x => [x.pub.id, x.pub]));
  const env = await encryptPayload("chat1", a.local, [a.pub, a2.pub, b.pub], { t: "hello 👋" });
  assert.equal(env.k.length, 3);
  assert.ok(!JSON.stringify(env).includes("hello"));
  for (const r of [a, a2, b]) {
    const out = await decryptEnvelope("chat1", r.local, env, devs);
    assert.equal(out.ok, true);
    assert.equal(out.payload.t, "hello 👋");
    assert.equal(out.sender.id, "da");
  }
  assert.deepEqual(await decryptEnvelope("chat1", c.local, env, devs), { ok: false, reason: "not-for-device" });
});

test("revoked devices are skipped", async () => {
  const a = await device("ua", "da"), b = await device("ub", "db"), old = await device("ub", "old");
  const env = await encryptPayload("c", a.local, [a.pub, b.pub, { ...old.pub, revoked: true }], { t: "x" });
  assert.deepEqual(env.k.map(k => k.d).sort(), ["da", "db"]);
});

test("tampering, moving chats and forged senders are rejected", async () => {
  const a = await device("ua", "da"), b = await device("ub", "db"), m = await device("um", "dm");
  const devs = new Map([a, b, m].map(x => [x.pub.id, x.pub]));
  const env = await encryptPayload("chat1", a.local, [a.pub, b.pub], { t: "pay 10" });
  // ciphertext flipped
  const ct = unb64(env.ct); ct[0] ^= 1;
  assert.equal((await decryptEnvelope("chat1", b.local, { ...env, ct: b64(ct) }, devs)).reason, "bad-signature");
  // replayed into another chat
  assert.equal((await decryptEnvelope("chat2", b.local, env, devs)).reason, "bad-signature");
  // claimed to be from someone else
  assert.equal((await decryptEnvelope("chat1", b.local, { ...env, s: "dm" }, devs)).reason, "bad-signature");
  // unknown sender
  assert.equal((await decryptEnvelope("chat1", b.local, { ...env, s: "nobody" }, devs)).reason, "unknown-sender");
  // server strips a recipient's key entry: signature covers the key list
  assert.equal((await decryptEnvelope("chat1", b.local, { ...env, k: env.k.filter(k => k.d !== "da") }, devs)).reason, "bad-signature");
  // a valid signature by the attacker's own device over a forged body still fails for a different sender id
  const forged = await encryptPayload("chat1", m.local, [b.pub, m.pub], { t: "pay 1000" });
  const out = await decryptEnvelope("chat1", b.local, forged, devs);
  assert.equal(out.ok, true); assert.equal(out.sender.userId, "um"); // attributed to the attacker, not to a
});

test("safety number is symmetric, 60 digits and key-sensitive", async () => {
  const x = { userId: "ua", keys: ["k1", "k2"] }, y = { userId: "ub", keys: ["k3"] };
  const n1 = await safetyNumber(x, y), n2 = await safetyNumber(y, x);
  assert.equal(n1, n2);
  assert.match(n1, /^\d{60}$/);
  assert.notEqual(await safetyNumber(x, { userId: "ub", keys: ["k4"] }), n1);
  assert.equal(await safetyNumber({ userId: "ua", keys: ["k2", "k1"] }, y), n1);
});

test("self-chat wraps private notes for only the owner's linked devices", async () => {
  const a = await device("owner", "phone"), a2 = await device("owner", "desktop"), outsider = await device("other", "other");
  const keys = new Map([a, a2, outsider].map(x => [x.pub.id, x.pub]));
  const env = await encryptPayload("self-private", a.local, [a.pub, a2.pub], {t:"My private note"});
  assert.deepEqual(env.k.map(k => k.d).sort(), ["desktop","phone"]);
  assert.ok(!JSON.stringify(env).includes("My private note"));
  for (const d of [a, a2]) {
    const result = await decryptEnvelope("self-private", d.local, env, keys);
    assert.equal(result.ok, true);
    assert.equal(result.payload.t, "My private note");
  }
  assert.equal((await decryptEnvelope("self-private", outsider.local, env, keys)).reason, "not-for-device");
});
