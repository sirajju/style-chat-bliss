/**
 * End-to-end encrypted media. Each file (and its thumbnail) is encrypted in
 * the browser with its own random AES-256-GCM key; the server stores opaque
 * bytes. The key, real name, type, size, dimensions and previews travel in the
 * signed message envelope as `f` (see FileInfo), so only chat members can read
 * them, and a swapped file fails authentication.
 */
import { useEffect, useState } from "react";
import { decryptChunkedVideo, CHUNKED_VIDEO_TYPES } from "./video-chunks.ts";
import { openVideoStream } from "./video-stream.ts";
import { initialTransfer, readMediaResponse, type TransferListener, type TransferProgress } from "./media-transfer.ts";

import { API_BASE } from "./api-base.ts";
import { withAccount } from "./accounts.ts";
const AAD = new TextEncoder().encode("bliss-e2ee-v1 media");

export interface FileKey { k: string; iv: string; v?: 2 }

/** What the envelope says about an attached file. */
export interface FileInfo extends FileKey {
  n: string;            // name
  m: string;            // mime type
  s: number;            // plaintext size
  w?: number; h?: number;
  d?: number;           // duration, ms
  p?: string;           // base64 JPEG placeholder
  wf?: string;          // waveform
  th?: FileKey;         // encrypted thumbnail
  kind?: "sticker" | "gif";
  once?: boolean;       // view once
  hd?: boolean;         // photo sent in HD (N58)
}

/** Types shown inline; anything else is offered as a download only. */
export const INLINE_TYPES = new Set([
  "image/png", "image/jpeg", "image/gif", "image/webp",
  "video/mp4", "video/webm", "video/quicktime",
  "audio/mpeg", "audio/ogg", "audio/mp4", "audio/aac", "audio/wave", "audio/webm", "application/ogg",
]);

const b64 = (bytes: Uint8Array) => { let s = ""; for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode(...bytes.subarray(i, i + 0x8000)); return btoa(s); };
const unb64 = (s: string) => Uint8Array.from(atob(s), c => c.charCodeAt(0));

export async function encryptBytes(data: ArrayBuffer | Uint8Array): Promise<{ cipher: Uint8Array; key: FileKey }> {
  const raw = crypto.getRandomValues(new Uint8Array(32));
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const key = await crypto.subtle.importKey("raw", raw, "AES-GCM", false, ["encrypt"]);
  const cipher = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: AAD }, key, data));
  return { cipher, key: { k: b64(raw), iv: b64(iv) } };
}

export async function decryptBytes(cipher: ArrayBuffer, fk: FileKey): Promise<ArrayBuffer> {
  const raw = unb64(fk.k), iv = unb64(fk.iv);
  if (raw.length !== 32 || iv.length !== 12) throw new Error("bad key");
  const key = await crypto.subtle.importKey("raw", raw, "AES-GCM", false, ["decrypt"]);
  return crypto.subtle.decrypt({ name: "AES-GCM", iv, additionalData: AAD }, key, cipher);
}

const str = (v: unknown, max: number) => typeof v === "string" && v.length <= max ? v : undefined;
const num = (v: unknown) => typeof v === "number" && Number.isFinite(v) && v > 0 ? Math.round(v) : undefined;
const fkey = (v: unknown): FileKey | undefined => {
  const o = v as Record<string, unknown> | null;
  const k = str(o?.k, 64), iv = str(o?.iv, 32);
  return k && iv && (o?.v === undefined || o.v === 2) ? { k, iv, ...(o?.v === 2 ? { v: 2 as const } : {}) } : undefined;
};

/** Validates the `f` part of a decrypted payload. */
export function parseFileInfo(v: unknown): FileInfo | undefined {
  const o = v as Record<string, unknown> | null;
  const key = fkey(o);
  if (!o || !key) return undefined;
  const name = Array.from(str(o.n, 200) || "file", c => c === "/" || c === "\\" || c.charCodeAt(0) < 32 ? "_" : c).join("");
  const kind = o.kind === "sticker" || o.kind === "gif" ? o.kind : undefined;
  const p = str(o.p, 8000);
  if (key.v === 2 && (!CHUNKED_VIDEO_TYPES.has(String(o.m)) || !Number.isSafeInteger(o.s) || Number(o.s) <= 0 || Number(o.s) > 25 * 1024 * 1024 || o.once === true || kind)) return undefined;
  return {
    ...key, n: name, m: (str(o.m, 100) || "application/octet-stream").toLowerCase(), s: num(o.s) || 0,
    w: num(o.w), h: num(o.h), d: num(o.d), p: p && /^[A-Za-z0-9+/=]+$/.test(p) ? p : undefined,
    wf: str(o.wf, 400), th: fkey(o.th), kind, once: o.once === true || undefined, hd: o.hd === true || undefined,
  };
}

/** Attachment fields for display, from what the server sent plus the envelope. */
export interface E2EEAttachment {
  name: string; size: number; mime?: string; inline?: boolean;
  width?: number; height?: number; duration?: number; thumb?: boolean;
  placeholder?: string; waveform?: string; kind?: "sticker" | "gif";
  viewOnce?: boolean; opened?: boolean; openedCount?: number;
  encrypted?: boolean; e2ee?: { file: FileKey; thumb?: FileKey; info?: FileInfo };
  hd?: boolean;
}

export function mergeFileInfo<A extends E2EEAttachment>(att: A, f: FileInfo): A {
  return {
    ...att, name: f.n, size: f.s || att.size, mime: f.m, inline: INLINE_TYPES.has(f.m),
    width: f.w, height: f.h, duration: f.d, waveform: f.wf,
    placeholder: f.p && !att.viewOnce ? "data:image/jpeg;base64," + f.p : undefined,
    thumb: !!f.th && !!att.thumb, kind: att.kind ?? f.kind, hd: f.hd && f.m.startsWith("image/") ? true : undefined,
    e2ee: { file: { k: f.k, iv: f.iv, ...(f.v === 2 ? { v: 2 as const } : {}) }, thumb: att.thumb ? f.th : undefined, info: f },
  };
}

/** Short text for chat-list previews and reply quotes. */
export function fileLabel(f: FileInfo): string {
  if (f.kind === "sticker") return "Sticker";
  if (f.kind === "gif") return "GIF";
  const what = f.m.startsWith("image/") ? "Photo" : f.m.startsWith("video/") ? "Video" : f.m.startsWith("audio/") || f.m === "application/ogg" ? (f.wf ? "Voice message" : "Audio") : "";
  if (f.once) return "View once " + (what || "photo").toLowerCase();
  const icon: Record<string, string> = { Photo: "📷", Video: "🎥", "Voice message": "🎤", Audio: "🎵" };
  return what ? icon[what] + " " + what : "📄 " + f.n;
}

function rawUrl(chatId: string, messageId: string, thumb: boolean) {
  return withAccount(`${API_BASE}/chats/${encodeURIComponent(chatId)}/messages/${encodeURIComponent(messageId)}/media${thumb ? "?thumb=1" : ""}`);
}

/** Downloads and decrypts; the Blob gets the real type only if it is displayable. */
export async function fetchDecrypted(url: string, init: RequestInit, fk: FileKey, mime?: string, progress?: TransferListener, size?: number): Promise<Blob> {
  const r = await fetch(url, { credentials: "include", cache: "no-store", ...init });
  const cipher = await readMediaResponse(r, progress);
  if (init.signal?.aborted) throw new DOMException("Aborted", "AbortError");
  progress?.({ phase: "decrypting", loaded: cipher.byteLength });
  const plain = fk.v === 2 ? await decryptChunkedVideo(cipher, fk, size ?? 0, init.signal ?? undefined) : await decryptBytes(cipher, fk);
  if (init.signal?.aborted) throw new DOMException("Aborted", "AbortError");
  return new Blob([plain], { type: mime && INLINE_TYPES.has(mime) ? mime : "application/octet-stream" });
}

/** Decrypted copy of an encrypted attachment (or its thumbnail). */
export function decryptedMedia(chatId: string, messageId: string, att: E2EEAttachment, thumb = false, options: { signal?: AbortSignal; progress?: TransferListener } = {}): Promise<Blob> {
  // Ordinary download paths must never consume or display view-once content.
  if (att.viewOnce) return Promise.reject(new Error("view once media requires its dedicated route"));
  const fk = thumb ? att.e2ee?.thumb : att.e2ee?.file;
  if (!fk) return Promise.reject(new Error("not readable here"));
  return fetchDecrypted(rawUrl(chatId, messageId, thumb), { signal: options.signal }, fk, thumb ? "image/jpeg" : att.mime, options.progress, thumb ? undefined : att.size);
}

type MediaEntry = { url: Promise<string>; big: boolean; progress: TransferProgress | null; listeners: Set<TransferListener> };
// Preserve the existing shared bounded object-URL cache: parallel consumers
// of the same encrypted media now also share the real network progress.
const urls = new Map<string, MediaEntry>();
const MAX_BIG = 6, MAX_SMALL = 300;

function remember(key: string, entry: MediaEntry) {
  urls.set(key, entry);
  const same = [...urls.entries()].filter(([, v]) => v.big === entry.big);
  for (const [k, v] of same.slice(0, Math.max(0, same.length - (entry.big ? MAX_BIG : MAX_SMALL)))) {
    urls.delete(k);
    void v.url.then(u => setTimeout(() => URL.revokeObjectURL(u), 30000), () => {});
  }
}

function mediaEntry(chatId: string, messageId: string, att: E2EEAttachment, thumb: boolean): MediaEntry {
  const fileKey = thumb ? att.e2ee?.thumb : att.e2ee?.file;
  const key = JSON.stringify([chatId, messageId, thumb, fileKey?.k, fileKey?.iv, fileKey?.v, att.size]);
  const hit = urls.get(key);
  if (hit) { urls.delete(key); urls.set(key, hit); return hit; }
  const entry: MediaEntry = { url: Promise.resolve(""), big: !thumb && att.size > 512 * 1024, progress: initialTransfer, listeners: new Set() };
  entry.url = decryptedMedia(chatId, messageId, att, thumb, { progress: snapshot => {
    entry.progress = snapshot;
    for (const listener of entry.listeners) listener(snapshot);
  }}).then(blob => {
    const result = URL.createObjectURL(blob);
    entry.progress = null;
    return result;
  });
  entry.url.catch(() => { if (urls.get(key) === entry) urls.delete(key); });
  remember(key, entry);
  return entry;
}

export function decryptedUrl(chatId: string, messageId: string, att: E2EEAttachment, thumb = false): Promise<string> {
  return att.viewOnce ? Promise.reject(new Error("view once")) : mediaEntry(chatId, messageId, att, thumb).url;
}

type TrackedSource = { src: string | null; progress: TransferProgress | null; fallback?: () => void };
/** Native URLs for ordinary media preserve lazy image loads and streaming video.
 * The full-screen plain photo can opt into a single tracked, abortable fetch.
 * Only encrypted content uses the existing shared decrypted URL cache. */
export function useTrackedMediaSrc(chatId: string, messageId: string, att: E2EEAttachment, thumb = false, enabled = true, trackPlain = false, streamVideo = false): TrackedSource {
  const encrypted = !!att.encrypted;
  const allowed = enabled && !att.viewOnce;
  const tracked = encrypted || trackPlain;
  const [resolved, setResolved] = useState<{ request: string; value: TrackedSource } | null>(null);
  const fileKey = thumb ? att.e2ee?.thumb : att.e2ee?.file;
  const fk = fileKey?.k;
  const identity = JSON.stringify([chatId, messageId, thumb, fk, fileKey?.iv, fileKey?.v, att.size, att.mime, encrypted, trackPlain, allowed, streamVideo]);
  const [fallbackFor, setFallbackFor] = useState("");
  const streaming = streamVideo && !thumb && fileKey?.v === 2 && !!att.mime && CHUNKED_VIDEO_TYPES.has(att.mime) && fallbackFor !== identity;
  const request = JSON.stringify([identity, streaming]);
  useEffect(() => {
    if (!allowed || !tracked) { setResolved(null); return; }
    let live = true;
    let localUrl: string | undefined;
    const publish = (value: TrackedSource) => { if (live) setResolved({ request, value }); };
    const progress = (snapshot: TransferProgress) => publish({ src: "", progress: snapshot });
    const failed = () => publish({ src: null, progress: null });
    if (encrypted) {
      if (!fk) { failed(); return; }
      // Version 2 playback is scoped to this viewer; close cancels reads
      // and releases its virtual URL. Full download remains a safe fallback.
      if (!thumb && fileKey?.v === 2) {
        const controller = new AbortController();
        progress(initialTransfer);
        void (async () => {
          if (streaming && att.mime) {
            const src = await openVideoStream({ url: rawUrl(chatId, messageId, false), key: fileKey, size: att.size, mime: att.mime }, controller.signal);
            if (!live || controller.signal.aborted) return;
            if (src) { publish({ src, progress: null, fallback: () => setFallbackFor(identity) }); return; }
          }
          const blob = await decryptedMedia(chatId, messageId, att, false, { signal: controller.signal, progress });
          if (!live || controller.signal.aborted) return;
          localUrl = URL.createObjectURL(blob);
          publish({ src: localUrl, progress: null });
        })().catch(failed);
        return () => { live = false; controller.abort(); if (localUrl) URL.revokeObjectURL(localUrl); };
      }
      const entry = mediaEntry(chatId, messageId, att, thumb);
      if (entry.progress) progress(entry.progress);
      entry.listeners.add(progress);
      entry.url.then(src => publish({ src, progress: null }), failed);
      return () => { live = false; entry.listeners.delete(progress); };
    }
    const controller = new AbortController();
    progress(initialTransfer);
    void (async () => {
      const response = await fetch(rawUrl(chatId, messageId, thumb), { credentials: "include", cache: "no-store", signal: controller.signal });
      const bytes = await readMediaResponse(response, progress);
      if (!live) return;
      const mime = thumb ? "image/jpeg" : att.mime;
      if (!mime || !INLINE_TYPES.has(mime)) throw new Error("Unsupported preview");
      localUrl = URL.createObjectURL(new Blob([bytes], { type: mime }));
      publish({ src: localUrl, progress: null });
    })().catch(failed);
    return () => { live = false; controller.abort(); if (localUrl) URL.revokeObjectURL(localUrl); };
    // Keys and request identity contain all fields used to resolve this media.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [allowed, tracked, encrypted, chatId, messageId, thumb, fk, request]);
  if (!allowed) return { src: "", progress: null };
  if (import.meta.env.VITE_N0_BENCHMARK === "1" && !tracked) {
    const benchmarkSrc = (att as { benchmarkSrc?: string }).benchmarkSrc;
    if (benchmarkSrc) return { src: benchmarkSrc, progress: null };
  }
  if (!tracked) return { src: rawUrl(chatId, messageId, thumb), progress: null };
  return resolved?.request === request ? resolved.value : { src: "", progress: initialTransfer };
}

/** Backwards-compatible source for existing audio, stickers and gallery callers. */
export function useMediaSrc(chatId: string, messageId: string, att: E2EEAttachment, thumb = false, enabled = true): string | null {
  return useTrackedMediaSrc(chatId, messageId, att, thumb, enabled).src;
}
