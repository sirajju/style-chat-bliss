import { makeZip } from "./zip.ts";

export const MAX_STICKER_PACKS = 24;
export const MAX_PACK_STICKERS = 60;
export const MAX_PACK_NAME_BYTES = 80;
export const MAX_PACK_AUTHOR_BYTES = 80;
export const MAX_PACK_LICENSE_BYTES = 120;

export type StickerPack = {
  id: string;
  name: string;
  author: string;
  license: string;
  created: number;
  updated: number;
  stickerIds: string[];
};

export type StickerPackMeta = {
  name: string;
  author: string;
  license: string;
};

const utf8Bytes = (s: string) => new TextEncoder().encode(s).length;

export function sanitizePackText(input: string): string {
  let out = "";
  for (const ch of input) {
    const code = ch.codePointAt(0) ?? 0;
    if (code >= 0x20 && code !== 0x7f) out += ch;
    else if (ch === "\n" || ch === "\r" || ch === "\t") out += " ";
  }
  return out.replace(/\s+/g, " ").trim();
}

export function validatePackMeta(meta: StickerPackMeta): { ok: boolean; value?: StickerPackMeta; error?: string } {
  const name = sanitizePackText(meta.name);
  const author = sanitizePackText(meta.author);
  const license = sanitizePackText(meta.license);
  if (!name) return { ok: false, error: "Give the pack a name." };
  if (utf8Bytes(name) > MAX_PACK_NAME_BYTES) return { ok: false, error: "Pack name is too long." };
  if (utf8Bytes(author) > MAX_PACK_AUTHOR_BYTES) return { ok: false, error: "Author name is too long." };
  if (utf8Bytes(license) > MAX_PACK_LICENSE_BYTES) return { ok: false, error: "License text is too long." };
  return { ok: true, value: { name, author, license } };
}

export function formatPackAttribution(pack: Pick<StickerPack, "author" | "license">): string {
  const parts: string[] = [];
  if (pack.author.trim()) parts.push(`by ${pack.author.trim()}`);
  if (pack.license.trim()) parts.push(pack.license.trim());
  return parts.join(" · ");
}

/** Moves a sticker one slot left (-1) or right (+1), returning a new ordered list. */
export function moveStickerInOrder(ids: string[], id: string, delta: -1 | 1): string[] {
  const idx = ids.indexOf(id);
  const next = idx + delta;
  if (idx < 0 || next < 0 || next >= ids.length) return ids;
  const copy = ids.slice();
  const [item] = copy.splice(idx, 1);
  copy.splice(next, 0, item);
  return copy;
}

export function safePackFilename(name: string): string {
  const slug = sanitizePackText(name)
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .slice(0, 48);
  return `${slug || "sticker-pack"}.zip`;
}

/** Builds a portable .zip sticker pack with title, author and license attribution files. */
export function exportStickerPackZip(meta: StickerPackMeta, pngFiles: Uint8Array[]): Blob {
  const enc = new TextEncoder();
  const entries: { name: string; data: Uint8Array }[] = [
    { name: "title.txt", data: enc.encode(sanitizePackText(meta.name) || "Sticker pack") },
  ];
  if (meta.author.trim()) entries.push({ name: "author.txt", data: enc.encode(sanitizePackText(meta.author)) });
  if (meta.license.trim()) entries.push({ name: "license.txt", data: enc.encode(sanitizePackText(meta.license)) });
  pngFiles.slice(0, MAX_PACK_STICKERS).forEach((data, i) => {
    entries.push({ name: `${String(i + 1).padStart(2, "0")}.png`, data });
  });
  return makeZip(entries);
}
