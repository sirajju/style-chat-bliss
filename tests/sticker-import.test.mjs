import { test } from "node:test";
import assert from "node:assert/strict";
import { deflateRawSync } from "node:zlib";
import { makeZip } from "../src/lib/zip.ts";
import { stickersFromArchive, stickersFromFiles } from "../src/lib/sticker-import.ts";

const bytes = (s) => new TextEncoder().encode(s);

test("reads stored WebP stickers from a .wastickers pack and skips the rest", async () => {
  const pack = makeZip([
    { name: "author.txt", data: bytes("Someone") },
    { name: "title.txt", data: bytes("Pack") },
    { name: "tray.png", data: bytes("tray") },
    { name: "1.webp", data: bytes("RIFF-one") },
    { name: "stickers/2.webp", data: bytes("RIFF-two") },
    { name: "__MACOSX/._1.webp", data: bytes("junk") },
  ]);
  const items = await stickersFromArchive(pack);
  assert.deepEqual(items.map(i => i.name), ["1.webp", "2.webp"]);
  assert.equal(items[0].file.type, "image/webp");
  assert.equal(await items[1].file.text(), "RIFF-two");
});

test("inflates deflated entries", async () => {
  const name = bytes("3.webp"), raw = bytes("RIFF-deflated-sticker-data".repeat(20));
  const data = deflateRawSync(raw);
  const local = new Uint8Array(30 + name.length), lv = new DataView(local.buffer);
  lv.setUint32(0, 0x04034b50, true); lv.setUint16(8, 8, true);
  lv.setUint32(18, data.length, true); lv.setUint32(22, raw.length, true); lv.setUint16(26, name.length, true);
  local.set(name, 30);
  const central = new Uint8Array(46 + name.length), cv = new DataView(central.buffer);
  cv.setUint32(0, 0x02014b50, true); cv.setUint16(10, 8, true);
  cv.setUint32(20, data.length, true); cv.setUint32(24, raw.length, true); cv.setUint16(28, name.length, true);
  central.set(name, 46);
  const end = new Uint8Array(22), ev = new DataView(end.buffer);
  ev.setUint32(0, 0x06054b50, true); ev.setUint16(8, 1, true); ev.setUint16(10, 1, true);
  ev.setUint32(12, central.length, true); ev.setUint32(16, local.length + data.length, true);
  const items = await stickersFromArchive(new Blob([local, data, central, end]));
  assert.equal(items.length, 1);
  assert.deepEqual(new Uint8Array(await items[0].file.arrayBuffer()), raw);
});

test("rejects things that aren't packs, and accepts loose WebP files", async () => {
  await assert.rejects(stickersFromArchive(new Blob([bytes("not a zip at all, just text")])));
  await assert.rejects(stickersFromArchive(makeZip([{ name: "readme.txt", data: bytes("x") }])), /No stickers/);
  const loose = await stickersFromFiles([new File([bytes("RIFF")], "a.webp"), new File([bytes("x")], "notes.txt")]);
  assert.deepEqual(loose.map(i => [i.name, i.file.type]), [["a.webp", "image/webp"]]);
});
