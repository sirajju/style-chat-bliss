import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { animatedWebpSize, isUploadableAnimatedWebp } from "../src/lib/webp.ts";

// A minimal animated WebP container: VP8X (with flags), ANIM, one ANMF.
function webp({ width = 512, height = 512, flags = 0x12, pad = 0 } = {}) {
  const chunk = (id, payload) => {
    const out = new Uint8Array(8 + payload.length + (payload.length & 1));
    out.set(new TextEncoder().encode(id), 0);
    new DataView(out.buffer).setUint32(4, payload.length, true);
    out.set(payload, 8);
    return out;
  };
  const vp8x = new Uint8Array(10);
  vp8x[0] = flags;
  const put24 = (at, v) => { vp8x[at] = v & 255; vp8x[at + 1] = (v >> 8) & 255; vp8x[at + 2] = (v >> 16) & 255; };
  put24(4, width - 1); put24(7, height - 1);
  const parts = [new TextEncoder().encode("WEBP"), chunk("VP8X", vp8x), chunk("ANIM", new Uint8Array(6)), chunk("ANMF", new Uint8Array(16 + pad))];
  const body = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let at = 0;
  for (const p of parts) { body.set(p, at); at += p.length; }
  const out = new Uint8Array(8 + body.length);
  out.set(new TextEncoder().encode("RIFF"), 0);
  new DataView(out.buffer).setUint32(4, body.length, true);
  out.set(body, 8);
  return out;
}

test("recognises animated WebP and reads its canvas size", () => {
  assert.deepEqual(animatedWebpSize(webp({ width: 512, height: 300 })), { width: 512, height: 300 });
  assert.equal(isUploadableAnimatedWebp(webp()), true);
});

test("still WebP, PNG, truncated files and odd sizes fall back to PNG", () => {
  assert.equal(animatedWebpSize(webp({ flags: 0x10 })), null, "no animation flag");
  assert.equal(animatedWebpSize(webp().subarray(0, 40)), null, "truncated");
  const png = new Uint8Array(64); png.set([0x89, 0x50, 0x4e, 0x47]);
  assert.equal(animatedWebpSize(png), null);
  assert.equal(isUploadableAnimatedWebp(webp({ width: 600 })), false, "too wide");
  assert.equal(isUploadableAnimatedWebp(webp({ height: 32 })), false, "too small");
  assert.equal(isUploadableAnimatedWebp(webp({ pad: 1024 * 1024 })), false, "over 1 MiB");
});

test("sticker uploads keep animated WebP and the sticker view doesn't freeze it", () => {
  const stickers = readFileSync(new URL("../src/lib/stickers.ts", import.meta.url), "utf8");
  assert.match(stickers, /isUploadableAnimatedWebp\(bytes\)\) return \{ blob: new Blob\(\[bytes\], \{ type: "image\/webp" \}\)/);
  const panel = readFileSync(new URL("../src/components/stickers/StickerPanel.tsx", import.meta.url), "utf8");
  assert.doesNotMatch(panel, /pictureToSticker\(item\.file\)/);
  assert.match(panel, /"Content-Type": up\.type/);
});
