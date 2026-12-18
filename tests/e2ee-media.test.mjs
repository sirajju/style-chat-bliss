import { test } from "node:test";
import assert from "node:assert/strict";
import { encryptBytes, decryptBytes, parseFileInfo, mergeFileInfo, fileLabel } from "../src/lib/e2ee-files.ts";

test("file round trip, and the ciphertext reveals nothing", async () => {
  const plain = new TextEncoder().encode("\x89PNG secret holiday photo bytes ".repeat(50));
  const { cipher, key } = await encryptBytes(plain);
  assert.equal(cipher.byteLength, plain.byteLength + 16);
  assert.ok(!Buffer.from(cipher).includes(Buffer.from("secret")));
  const out = new Uint8Array(await decryptBytes(cipher.buffer, key));
  assert.deepEqual(out, plain);
  // A fresh key and IV every time.
  const again = await encryptBytes(plain);
  assert.notEqual(again.key.k, key.k);
  assert.notDeepEqual(again.cipher, cipher);
});

test("tampered, swapped or wrongly keyed files are rejected", async () => {
  const a = await encryptBytes(new TextEncoder().encode("file a"));
  const b = await encryptBytes(new TextEncoder().encode("file b"));
  const flipped = a.cipher.slice(); flipped[0] ^= 1;
  await assert.rejects(decryptBytes(flipped.buffer, a.key));
  await assert.rejects(decryptBytes(b.cipher.buffer, a.key)); // server swaps the blob
  await assert.rejects(decryptBytes(a.cipher.buffer, { k: a.key.k, iv: b.key.iv }));
  await assert.rejects(decryptBytes(a.cipher.buffer, { k: "AAAA", iv: a.key.iv }));
});

test("file info from a payload is validated and sanitized", () => {
  assert.equal(parseFileInfo(null), undefined);
  assert.equal(parseFileInfo({ n: "x" }), undefined); // no key
  const f = parseFileInfo({ k: "a2V5", iv: "aXY=", n: "../evil\u0000.svg", m: "IMAGE/SVG+XML", s: 12, w: -4, p: "not base64!", kind: "poster", th: { k: 1 } });
  assert.equal(f.n, ".._evil_.svg");
  assert.equal(f.m, "image/svg+xml");
  assert.equal(f.w, undefined);
  assert.equal(f.p, undefined);
  assert.equal(f.kind, undefined);
  assert.equal(f.th, undefined);
});

test("only safe types render inline; previews and labels", () => {
  const server = { name: "Encrypted file", size: 40, encrypted: true, thumb: true };
  const svg = mergeFileInfo(server, parseFileInfo({ k: "a", iv: "b", n: "x.svg", m: "image/svg+xml", s: 10 }));
  assert.equal(svg.inline, false);
  assert.equal(svg.name, "x.svg");
  const photo = mergeFileInfo(server, parseFileInfo({ k: "a", iv: "b", n: "p.jpg", m: "image/jpeg", s: 10, w: 800, h: 600, p: "AAAA", th: { k: "c", iv: "d" } }));
  assert.equal(photo.inline, true);
  assert.equal(photo.placeholder, "data:image/jpeg;base64,AAAA");
  assert.deepEqual(photo.e2ee.thumb, { k: "c", iv: "d" });
  const once = mergeFileInfo({ ...server, viewOnce: true, thumb: false }, parseFileInfo({ k: "a", iv: "b", n: "p.jpg", m: "image/jpeg", s: 10, p: "AAAA", once: true }));
  assert.equal(once.placeholder, undefined);
  assert.equal(fileLabel(parseFileInfo({ k: "a", iv: "b", n: "p.jpg", m: "image/jpeg" })), "📷 Photo");
  assert.equal(fileLabel(parseFileInfo({ k: "a", iv: "b", n: "v.webm", m: "audio/webm", wf: "AAA" })), "🎤 Voice message");
  assert.equal(fileLabel(parseFileInfo({ k: "a", iv: "b", n: "r.pdf", m: "application/pdf" })), "📄 r.pdf");
  assert.equal(fileLabel(parseFileInfo({ k: "a", iv: "b", n: "s.png", m: "image/png", kind: "sticker" })), "Sticker");
  assert.equal(fileLabel(parseFileInfo({ k: "a", iv: "b", n: "p.mp4", m: "video/mp4", once: true })), "View once video");
});
