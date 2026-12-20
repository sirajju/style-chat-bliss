import { test } from "node:test";
import assert from "node:assert/strict";
import { makeZip } from "../src/lib/zip.ts";
import { stickerPackFromArchive } from "../src/lib/sticker-import.ts";
import {
  exportStickerPackZip,
  formatPackAttribution,
  moveStickerInOrder,
  safePackFilename,
  validatePackMeta,
} from "../src/lib/sticker-packs.ts";

const bytes = (s) => new TextEncoder().encode(s);

test("extracts title, author and license metadata from a .wastickers archive", async () => {
  const pack = makeZip([
    { name: "title.txt", data: bytes("  Cat   Moods \n") },
    { name: "author.txt", data: bytes("Asha\u0007") },
    { name: "license.txt", data: bytes("CC-BY-4.0") },
    { name: "tray.png", data: bytes("tray") },
    { name: "1.webp", data: bytes("RIFF-cat-1") },
    { name: "2.png", data: bytes("PNG-cat-2") },
  ]);
  const parsed = await stickerPackFromArchive(pack);
  assert.equal(parsed.name, "Cat Moods");
  assert.equal(parsed.author, "Asha");
  assert.equal(parsed.license, "CC-BY-4.0");
  assert.deepEqual(parsed.items.map(i => i.name), ["1.webp", "2.png"]);
});

test("round-trips exported pack ZIP with attribution intact", async () => {
  const zip = exportStickerPackZip(
    { name: "Daily Blips!", author: "Siraj", license: "MIT" },
    [bytes("PNG-ONE"), bytes("PNG-TWO")],
  );
  const parsed = await stickerPackFromArchive(zip);
  assert.equal(parsed.name, "Daily Blips!");
  assert.equal(parsed.author, "Siraj");
  assert.equal(parsed.license, "MIT");
  assert.equal(parsed.items.length, 2);
  assert.equal(await parsed.items[0].file.text(), "PNG-ONE");
  assert.equal(await parsed.items[1].file.text(), "PNG-TWO");
});

test("validates pack metadata, formats attribution and reorders safely", () => {
  assert.equal(validatePackMeta({ name: "   ", author: "", license: "" }).ok, false);
  const ok = validatePackMeta({ name: "  My\nPack ", author: "Sam", license: "CC0" });
  assert.equal(ok.ok, true);
  if (ok.ok) {
    assert.equal(ok.value.name, "My Pack");
    assert.equal(formatPackAttribution(ok.value), "by Sam · CC0");
  }
  assert.equal(formatPackAttribution({ author: "", license: "CC0" }), "CC0");
  assert.equal(formatPackAttribution({ author: "", license: "" }), "");
  assert.equal(safePackFilename("Cat Moods!"), "cat-moods.zip");

  const order = ["a", "b", "c"];
  assert.deepEqual(moveStickerInOrder(order, "b", -1), ["b", "a", "c"]);
  assert.deepEqual(moveStickerInOrder(order, "b", 1), ["a", "c", "b"]);
  assert.equal(moveStickerInOrder(order, "a", -1), order);
  assert.equal(moveStickerInOrder(order, "c", 1), order);
});
