/**
 * Importing stickers from WhatsApp. WhatsApp keeps stickers as WebP files
 * (Android: WhatsApp/Media/WhatsApp Stickers), and sticker packs are shared as
 * .wastickers files, which are ZIP archives of WebP/PNG images plus a tray icon
 * and text files. Everything is read in the browser; nothing is extracted to disk.
 */

const MAX_ENTRIES = 200;
const MAX_IMAGE = 5 * 1024 * 1024;
const MAX_META = 4 * 1024;
const MAX_ARCHIVE = 60 * 1024 * 1024;
const IMAGE = /\.(webp|png)$/i;

export type ImportItem = { name: string; file: File };
export type ImportedStickerPack = {
  name: string;
  author: string;
  license: string;
  items: ImportItem[];
};

const mimeOf = (name: string) => /\.png$/i.test(name) ? "image/png" : "image/webp";

function cleanMeta(text: string, maxLen: number): string {
  // Strip control characters, turn newlines/tabs into spaces for safe single-line metadata.
  let out = "";
  for (const ch of text) {
    const code = ch.codePointAt(0) ?? 0;
    if (code >= 0x20 && code !== 0x7f) out += ch;
    else if (ch === "\n" || ch === "\r" || ch === "\t") out += " ";
  }
  return out.replace(/\s+/g, " ").trim().slice(0, maxLen);
}

async function inflate(data: Uint8Array, limit = MAX_IMAGE): Promise<Uint8Array> {
  if (typeof DecompressionStream === "undefined") throw new Error("This browser can't open compressed sticker packs. Unzip it and pick the .webp files instead.");
  const stream = new Blob([data]).stream().pipeThrough(new DecompressionStream("deflate-raw"));
  const reader = stream.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      if (!value) continue;
      total += value.byteLength;
      if (total > limit) {
        await reader.cancel().catch(() => {});
        throw new Error("A file in this pack is too large.");
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }
  const out = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    out.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return out;
}

/** Reads stickers and optional title/author/license attribution from a .wastickers / .zip pack. */
export async function stickerPackFromArchive(archive: Blob): Promise<ImportedStickerPack> {
  if (archive.size < 22 || archive.size > MAX_ARCHIVE) throw new Error("That isn't a sticker pack Bliss can read.");
  const buf = new Uint8Array(await archive.arrayBuffer());
  const view = new DataView(buf.buffer);
  // End of central directory: scan back over a possible comment.
  let end = -1;
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 22 - 65535); i--) {
    if (view.getUint32(i, true) === 0x06054b50) { end = i; break; }
  }
  if (end < 0) throw new Error("That isn't a sticker pack Bliss can read.");
  const count = view.getUint16(end + 10, true);
  let pos = view.getUint32(end + 16, true);
  const items: ImportItem[] = [];
  const decoder = new TextDecoder();
  let name = "", author = "", license = "";
  for (let i = 0; i < count && i < MAX_ENTRIES; i++) {
    if (pos + 46 > buf.length || view.getUint32(pos, true) !== 0x02014b50) throw new Error("This sticker pack is damaged.");
    const method = view.getUint16(pos + 10, true);
    const compressed = view.getUint32(pos + 20, true);
    const size = view.getUint32(pos + 24, true);
    const nameLength = view.getUint16(pos + 28, true);
    const extra = view.getUint16(pos + 30, true);
    const comment = view.getUint16(pos + 32, true);
    const local = view.getUint32(pos + 42, true);
    const entryName = decoder.decode(buf.subarray(pos + 46, pos + 46 + nameLength));
    pos += 46 + nameLength + extra + comment;
    const base = entryName.split("/").pop() || "";
    if (entryName.startsWith("__MACOSX") || base.startsWith(".")) continue;
    if (local + 30 > buf.length || view.getUint32(local, true) !== 0x04034b50) continue;
    const start = local + 30 + view.getUint16(local + 26, true) + view.getUint16(local + 28, true);
    if (start + compressed > buf.length) continue;
    const raw = buf.subarray(start, start + compressed);
    const lower = base.toLowerCase();
    if (lower === "title.txt" || lower === "author.txt" || lower === "license.txt") {
      if (size > MAX_META || compressed > MAX_META) continue;
      let bytes: Uint8Array;
      if (method === 0) bytes = raw.slice();
      else if (method === 8) {
        try { bytes = await inflate(raw, MAX_META); } catch { continue; }
      } else continue;
      const text = decoder.decode(bytes);
      if (lower === "title.txt" && !name) name = cleanMeta(text, 80);
      else if (lower === "author.txt" && !author) author = cleanMeta(text, 80);
      else if (lower === "license.txt" && !license) license = cleanMeta(text, 120);
      continue;
    }
    // Skip folders, the tray icon and anything that isn't a picture.
    if (!IMAGE.test(base) || /^tray/i.test(base)) continue;
    if (size > MAX_IMAGE || compressed > MAX_IMAGE) continue;
    let bytes: Uint8Array;
    if (method === 0) bytes = raw.slice();
    else if (method === 8) bytes = await inflate(raw);
    else continue;
    items.push({ name: base, file: new File([bytes], base, { type: mimeOf(base) }) });
  }
  if (!items.length) throw new Error("No stickers found in that pack.");
  return { name, author, license, items };
}

/** The sticker images in a .wastickers / .zip pack (stored or deflated entries). */
export async function stickersFromArchive(archive: Blob): Promise<ImportItem[]> {
  return (await stickerPackFromArchive(archive)).items;
}

/** Turns picked files (WebP/PNG stickers or .wastickers/.zip packs) into sticker images. */
export async function stickersFromFiles(files: File[]): Promise<ImportItem[]> {
  const out: ImportItem[] = [];
  for (const f of files) {
    if (/\.(wastickers|zip)$/i.test(f.name) || f.type === "application/zip") out.push(...await stickersFromArchive(f));
    else if (IMAGE.test(f.name) || /^image\/(webp|png)$/.test(f.type)) {
      if (f.size > MAX_IMAGE) continue;
      out.push({ name: f.name, file: f.type ? f : new File([f], f.name, { type: mimeOf(f.name) }) });
    }
  }
  return out.slice(0, MAX_ENTRIES);
}
