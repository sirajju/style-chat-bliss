import { mkdirSync, writeFileSync } from "node:fs";
import { resolve, dirname } from "node:path";
import { fileURLToPath } from "node:url";
import {
  b64,
  encryptPayload,
  safetyNumber,
  createRecovery,
  normalizeRecoveryCode,
} from "../src/lib/e2ee.ts";
import { encryptBytes } from "../src/lib/e2ee-files.ts";
import { encryptVaultNote, VAULT_ITERATIONS } from "../src/lib/vault.ts";

const root = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const outDir = resolve(root, "shared", "protocol", "crypto-test-vectors");
mkdirSync(outDir, { recursive: true });

const ENC = { name: "ECDH", namedCurve: "P-256" };
const SIG = { name: "ECDSA", namedCurve: "P-256" };

async function makeDevice(userId, deviceId) {
  const enc = await crypto.subtle.generateKey(ENC, true, ["deriveBits"]);
  const sig = await crypto.subtle.generateKey(SIG, true, ["sign", "verify"]);
  return {
    stored: { userId, deviceId, enc, sig },
    pub: {
      id: deviceId,
      userId,
      enc: b64(await crypto.subtle.exportKey("raw", enc.publicKey)),
      sig: b64(await crypto.subtle.exportKey("raw", sig.publicKey)),
    },
    encPkcs8B64: b64(await crypto.subtle.exportKey("pkcs8", enc.privateKey)),
    sigPkcs8B64: b64(await crypto.subtle.exportKey("pkcs8", sig.privateKey)),
  };
}

// 1. E2EE message envelope vector (includes exported recipient PKCS8 so Kotlin can verify full decrypt!)
const chatId = "chat-vector-001";
const alice = await makeDevice("user-alice", "dev-alice-1");
const bob = await makeDevice("user-bob", "dev-bob-1");
const plaintextPayload = { t: "Hello Bliss 😀" };
const envelope = await encryptPayload(chatId, alice.stored, [alice.pub, bob.pub], plaintextPayload);

const envelopeVector = {
  spec: "bliss-e2ee-v1",
  sourceRef: "226dfc4",
  sourceFile: "src/lib/e2ee.ts",
  notes: [
    "Signature uses ECDSA P-256 SHA-256 in IEEE P1363 raw (r||s, 64 bytes), NOT ASN.1 DER. Kotlin/Android must convert between DER and P1363.",
    "Content AAD: UTF-8 `bliss-e2ee-v1|<chatId>|<senderDeviceId>`.",
    "Key-wrap HKDF-SHA256 salt: `epkRaw65 || recipientEncPubRaw65`, info: UTF-8 `bliss-e2ee-v1 wrap`.",
    "Key-wrap AES-256-GCM AAD: UTF-8 `<recipientDeviceId>`.",
    "Signed input: UTF-8 `bliss-e2ee-v1|<chatId>|<s>|<epk>|<iv>|<ct>|<sorted d.iv.w joined by ,>`.",
  ],
  chatId,
  devices: {
    alice: { ...alice.pub, encPkcs8: alice.encPkcs8B64, sigPkcs8: alice.sigPkcs8B64 },
    bob: { ...bob.pub, encPkcs8: bob.encPkcs8B64 },
  },
  expectedPayload: plaintextPayload,
  envelope,
  negativeCases: [
    { name: "wrong-chat-id", chatId: "chat-other-999", expectedReason: "bad-signature" },
    { name: "tampered-ciphertext", mutate: "ct-flip-byte", expectedReason: "bad-signature" },
    { name: "bad-version", mutate: "v-2", expectedReason: "corrupt" },
    { name: "missing-recipient-key", targetDeviceId: "dev-charlie-9", expectedReason: "not-for-device" },
  ],
};
writeFileSync(resolve(outDir, "e2ee-envelope-v1.json"), JSON.stringify(envelopeVector, null, 2) + "\n", "utf8");

// 2. Safety number vector
const sn = await safetyNumber(
  { userId: "user-alice", keys: [alice.pub.sig] },
  { userId: "user-bob", keys: [bob.pub.sig] },
);
const snReversed = await safetyNumber(
  { userId: "user-bob", keys: [bob.pub.sig] },
  { userId: "user-alice", keys: [alice.pub.sig] },
);
writeFileSync(
  resolve(outDir, "safety-number-v1.json"),
  JSON.stringify(
    {
      spec: "bliss-safety-number-v1",
      sourceRef: "226dfc4",
      iterations: 1024,
      hash: "SHA-512",
      a: { userId: "user-alice", keys: [alice.pub.sig] },
      b: { userId: "user-bob", keys: [bob.pub.sig] },
      expected: sn,
      symmetricCheck: sn === snReversed,
    },
    null,
    2,
  ) + "\n",
  "utf8",
);

// 3. Recovery code & sealed recovery key vector
const rec = await createRecovery("user-alice");
writeFileSync(
  resolve(outDir, "recovery-code-v1.json"),
  JSON.stringify(
    {
      spec: "bliss-e2ee-v1-recovery",
      sourceRef: "226dfc4",
      aad: "bliss-e2ee-v1 recovery|user-alice",
      userId: "user-alice",
      code: rec.code,
      normalizedCode: normalizeRecoveryCode(rec.code.toLowerCase().replace(/-/g, " ")),
      encPub: rec.enc,
      sigPub: rec.sig,
      sealed: rec.sealed,
      negativeCases: [
        { name: "wrong-user-id", userId: "user-bob" },
        { name: "wrong-code", code: "0000-0000-0000-0000-0000-0000" },
      ],
    },
    null,
    2,
  ) + "\n",
  "utf8",
);

// 4. Media file AES-256-GCM vector
const mediaPlain = new TextEncoder().encode("Bliss encrypted media test payload 12345");
const media = await encryptBytes(mediaPlain);
writeFileSync(
  resolve(outDir, "media-file-v1.json"),
  JSON.stringify(
    {
      spec: "bliss-e2ee-v1-media",
      sourceRef: "226dfc4",
      aad: "bliss-e2ee-v1 media",
      encoding: "standard-base64-padded",
      plaintextUtf8: "Bliss encrypted media test payload 12345",
      key: media.key,
      ciphertextB64: Buffer.from(media.cipher).toString("base64"),
      negativeCases: [{ name: "tampered-ciphertext", mutate: "flip-last-byte" }],
    },
    null,
    2,
  ) + "\n",
  "utf8",
);

// 5. Bliss Vault AES-256-GCM + PBKDF2 vector
const vaultOwner = "user-alice";
const vaultNoteId = "vn_0102030405060708090a0b0c";
const vaultPass = "correct horse battery staple";
const vaultEncrypted = await encryptVaultNote(vaultOwner, vaultPass, {
  id: vaultNoteId,
  title: "Vector title",
  body: "Vector body",
});
writeFileSync(
  resolve(outDir, "vault-note-v1.json"),
  JSON.stringify(
    {
      spec: "bliss-vault-v1",
      sourceRef: "226dfc4",
      iterations: VAULT_ITERATIONS,
      aad: `bliss-vault-v1:${vaultOwner}:${vaultNoteId}`,
      ownerId: vaultOwner,
      noteId: vaultNoteId,
      passphrase: vaultPass,
      expectedTitle: "Vector title",
      expectedBody: "Vector body",
      encrypted: vaultEncrypted,
      negativeCases: [
        { name: "wrong-owner-id", ownerId: "user-bob" },
        { name: "wrong-note-id", noteId: "vn_ffffffffffffffffffffffff" },
        { name: "wrong-passphrase", passphrase: "wrong passphrase!" },
      ],
    },
    null,
    2,
  ) + "\n",
  "utf8",
);

console.log("Generated 5 crypto test vector files in shared/protocol/crypto-test-vectors/");
