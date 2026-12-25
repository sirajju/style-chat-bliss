import { saveLocalBlob, type SaveProgress } from "./native-file-save";
import axios from "axios";
import { API_BASE } from "./api-base";
import { e2ee } from "./e2ee-client";
import { decryptedMedia } from "./e2ee-files";
import { cardLabel, eventWhen, mapsUrl, type Card } from "./cards";
import { makeZip, type ZipEntry } from "./zip";
import type { Message } from "@/pages/Index";

/**
 * Chat export, built entirely in the browser: the whole history is fetched
 * page by page, end-to-end encrypted messages and files are decrypted here,
 * and the result is a ZIP with chat.txt (readable), chat.json (structured)
 * and, optionally, the media. The file itself is not encrypted.
 */

const http = axios.create({ baseURL: API_BASE, withCredentials: true, timeout: 30000, validateStatus: () => true });

export const MEDIA_LIMIT = 500 * 1024 * 1024; // per export, kept in memory
const PAGE = 100;
const MAX_MESSAGES = 50000;

export type ExportTarget = { id: string; name: string; group?: boolean };
export type ExportProgress = { chat: string; stage: "messages" | "media" | "zip" | "choosing" | "saving"; done: number; total?: number };
export type ExportOptions = { media: boolean; me: string; signal?: AbortSignal; onProgress?: (p: ExportProgress) => void };
type Budget = { left: number };
type Raw = Omit<Message, "timestamp"> & { timestamp: number; system?: string; removedByAdmin?: boolean };

export class ExportCancelled extends Error {}
const check = (signal?: AbortSignal) => { if (signal?.aborted) throw new ExportCancelled("cancelled"); };

const pad = (n: number) => String(n).padStart(2, "0");
export const stamp = (sec: number) => { const d = new Date(sec * 1000); return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`; };
/** A name safe for files on every OS. */
export const safeName = (s: string, max = 80) =>
  (Array.from(s, ch => ch.charCodeAt(0) < 32 || '\\/:*?"<>|'.includes(ch) ? "_" : ch).join("").replace(/^[.\s]+|[.\s]+$/g, "").slice(0, max) || "file");

const EXT: Record<string, string> = { "image/jpeg": ".jpg", "image/png": ".png", "image/webp": ".webp", "image/gif": ".gif", "video/mp4": ".mp4", "video/webm": ".webm", "audio/webm": ".webm", "audio/ogg": ".ogg", "audio/mpeg": ".mp3", "application/pdf": ".pdf" };

/** Every message in a chat, oldest first, decrypted where possible. */
export async function fetchHistory(chat: ExportTarget, opts: Pick<ExportOptions, "signal" | "onProgress">): Promise<Raw[]> {
  const pages: Raw[][] = [];
  let before: string | undefined;
  let count = 0;
  for (;;) {
    check(opts.signal);
    const r = await http.get(`/chats/${encodeURIComponent(chat.id)}/messages`, { params: before ? { before } : undefined, signal: opts.signal });
    if (r.status !== 200 || !Array.isArray(r.data)) throw new Error("Couldn't load messages");
    const page = await e2ee.decryptMessages(chat.id, r.data as Message[]) as unknown as Raw[];
    pages.unshift(page);
    count += page.length;
    opts.onProgress?.({ chat: chat.name, stage: "messages", done: count });
    if (page.length < PAGE || count >= MAX_MESSAGES) break;
    before = page[0].id;
  }
  return pages.flat();
}

function cardText(c: Card): string {
  if (c.type === "location") return `📍 ${c.label ? c.label + " " : ""}(${c.lat}, ${c.lng}) ${mapsUrl(c)}`;
  if (c.type === "contact") return `👤 ${[c.name, c.phone, c.email].filter(Boolean).join(", ")}`;
  if (c.type === "event") return `📅 ${[c.title, eventWhen(c), c.place].filter(Boolean).join(", ")}`;
  return cardLabel(c);
}

async function mediaBytes(chatId: string, m: Raw): Promise<Uint8Array | null> {
  const att = m.attachment!;
  try {
    const blob = att.encrypted
      ? await decryptedMedia(chatId, m.id, att)
      : (await http.get(`/chats/${encodeURIComponent(chatId)}/messages/${encodeURIComponent(m.id)}/attachment`, { responseType: "blob", timeout: 180000 })).data as Blob;
    return blob instanceof Blob && blob.size ? new Uint8Array(await blob.arrayBuffer()) : null;
  } catch { return null; }
}

/** One chat as ZIP entries under `folder` ("" for the top level). */
export async function exportEntries(chat: ExportTarget, opts: ExportOptions, budget: Budget, folder = ""): Promise<{ entries: ZipEntry[]; messages: number; media: number; skipped: number }> {
  const history = await fetchHistory(chat, opts);
  const entries: ZipEntry[] = [];
  const lines = [`Chat with ${chat.name}, exported from Bliss on ${stamp(Date.now() / 1000)}.`,
    "In Bliss these messages may be end-to-end encrypted; this file is not. Keep it somewhere safe.", ""];
  const json: unknown[] = [];
  const withMedia = opts.media ? history.filter(m => m.attachment && !m.deleted && !m.attachment.viewOnce && !m.e2eeError) : [];
  let mediaDone = 0, skipped = 0;
  const names = new Set<string>();

  for (const m of history) {
    const sender = m.system ? "" : m.isOwn ? opts.me : chat.group ? m.author || "Unknown" : chat.name;
    let body = m.text || "";
    let file: string | undefined;
    if (m.system) body = body || m.system;
    else if (m.deleted) body = m.removedByAdmin ? "This message was removed by an admin" : "This message was deleted";
    else if (m.card) body = cardText(m.card) + (m.text ? "\n" + m.text : "");
    else if (m.attachment) {
      const a = m.attachment;
      if (a.viewOnce) body = "<view once media, not exported>" + (body ? " " + body : "");
      else if (m.e2eeError) body = "<file that couldn't be decrypted>";
      else if (opts.media) {
        check(opts.signal);
        opts.onProgress?.({ chat: chat.name, stage: "media", done: mediaDone, total: withMedia.length });
        const size = a.size || 0;
        const bytes = size <= budget.left ? await mediaBytes(chat.id, m) : null;
        mediaDone++;
        if (bytes && bytes.length <= budget.left) {
          budget.left -= bytes.length;
          let name = `${String(mediaDone).padStart(5, "0")}-${safeName(a.name || "file")}`;
          if (!/\.[a-z0-9]{2,5}$/i.test(name) && a.mime && EXT[a.mime]) name += EXT[a.mime];
          while (names.has(name)) name = "_" + name;
          names.add(name);
          file = `media/${name}`;
          entries.push({ name: folder + file, data: bytes, date: new Date(m.timestamp * 1000) });
          body = `<attached: ${file}>` + (body ? " " + body : "");
        } else {
          skipped++;
          body = `<media omitted: ${bytes === null && size <= budget.left ? "couldn't be downloaded" : "over the export size limit"}> ${a.name || ""}`.trim() + (body ? " " + body : "");
        }
      } else body = `<media omitted> ${a.name || ""}`.trim() + (body ? " " + body : "");
    }
    const edited = m.edited ? " <edited>" : "";
    lines.push(m.system ? `[${stamp(m.timestamp)}] ${body}` : `[${stamp(m.timestamp)}] ${sender}: ${body}${edited}`);
    json.push({
      id: m.id, time: new Date(m.timestamp * 1000).toISOString(), sender: sender || undefined, own: m.isOwn || undefined,
      text: m.deleted ? undefined : m.text || undefined, system: m.system || undefined, deleted: m.deleted || undefined,
      edited: m.edited || undefined, card: m.card, file, attachment: m.attachment && !m.deleted ? { name: m.attachment.name, mime: m.attachment.mime, size: m.attachment.size } : undefined,
      replyTo: m.replyTo?.id, reactions: m.reactions?.length ? m.reactions : undefined,
    });
  }
  const enc = new TextEncoder();
  entries.unshift(
    { name: folder + "chat.txt", data: enc.encode("﻿" + lines.join("\n") + "\n") },
    { name: folder + "chat.json", data: enc.encode(JSON.stringify({ app: "Bliss", version: 1, exportedAt: new Date().toISOString(), chat: { name: chat.name, group: !!chat.group }, messages: json }, null, 1)) },
  );
  return { entries, messages: history.length, media: mediaDone - skipped, skipped };
}

export function download(blob: Blob, filename: string, opts?: { signal?: AbortSignal; progress?: (value: SaveProgress) => void }) {
  return saveLocalBlob(blob, filename, opts);
}
async function saveExport(blob: Blob, filename: string, opts: ExportOptions) {
  const result = await download(blob, filename, { signal: opts.signal, progress: p => opts.onProgress?.({ chat: "", stage: p.phase, done: p.loaded, total: p.total }) });
  if (result === "cancelled") throw new ExportCancelled("cancelled");
}

/** Exports one chat and downloads "Bliss chat - Name.zip". */
export async function exportChat(chat: ExportTarget, opts: ExportOptions) {
  const out = await exportEntries(chat, opts, { left: MEDIA_LIMIT });
  check(opts.signal);
  opts.onProgress?.({ chat: chat.name, stage: "zip", done: 0 });
  await saveExport(makeZip(out.entries), `Bliss chat - ${safeName(chat.name, 60)}.zip`, opts);
  return out;
}

/** Exports every chat into one ZIP, a folder per chat. */
export async function exportAll(chats: ExportTarget[], opts: ExportOptions) {
  const budget = { left: MEDIA_LIMIT };
  const entries: ZipEntry[] = [];
  const used = new Set<string>();
  let messages = 0, media = 0, skipped = 0;
  for (const chat of chats) {
    check(opts.signal);
    let folder = safeName(chat.name, 60);
    while (used.has(folder.toLowerCase())) folder += "_";
    used.add(folder.toLowerCase());
    const out = await exportEntries(chat, opts, budget, folder + "/");
    entries.push(...out.entries);
    messages += out.messages; media += out.media; skipped += out.skipped;
  }
  check(opts.signal);
  opts.onProgress?.({ chat: "", stage: "zip", done: 0 });
  const d = new Date();
  await saveExport(makeZip(entries), `Bliss backup ${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}.zip`, opts);
  return { chats: chats.length, messages, media, skipped };
}
