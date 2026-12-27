import type { AxiosRequestConfig } from "axios";
import type { Envelope, Payload } from "./e2ee.ts";
import { encryptBytes, fetchDecrypted, type FileKey } from "./e2ee-files.ts";
import { CHUNKED_VIDEO_TYPES, encryptChunkedVideo } from "./video-chunks.ts";
import { MAX_ATTACHMENT_BYTES } from "./attachment-drafts.ts";
import type { TransferListener } from "./media-transfer.ts";

export const STATUS_MEDIA_TYPES = [
  "image/jpeg", "image/png", "image/webp", "image/gif",
  "video/mp4", "video/webm", "video/quicktime",
];
const idPattern = /^[a-f0-9]{32}$/;
export const validStatusMediaId = (value: unknown): value is string => typeof value === "string" && idPattern.test(value);
export const validStatusFile = (file: Pick<File, "type" | "size">) =>
  STATUS_MEDIA_TYPES.includes(file.type) && Number.isSafeInteger(file.size) && file.size > 0 && file.size <= MAX_ATTACHMENT_BYTES;
export const validStatusText = (text: string) => text.length <= 500 && !text.includes("\0");

export type StatusMedia = FileKey & { id: string; mime: string; size: number };
export type StatusContent = { text: string; media?: StatusMedia; paper?: number; font?: number };

/** Text status backgrounds and fonts, shared with Android by index (payload "bg" and "f"). 0 is the original look. */
export const STATUS_PAPERS = ["#1f6f64", "#5c6bc0", "#c2185b", "#ef6c00", "#7cb342", "#8e24aa", "#546e7a", "#d32f2f", "#00897b", "#3949ab"];
export const STATUS_FONTS = ["ui-sans-serif, system-ui, sans-serif", "ui-serif, Georgia, serif", "ui-monospace, monospace", "cursive", "ui-sans-serif, system-ui, sans-serif"];
const lookIndex = (value: unknown, count: number) =>
  typeof value === "number" && Number.isInteger(value) && value >= 0 && value < count ? value : 0;
export type StatusStage = { phase: "preparing" | "uploading" | "sharing" | "committing"; percent?: number };
export type StatusOutcome = "sent" | "failed" | "uncertain" | "cancelled";

function keyLength(value: unknown, bytes: number): value is string {
  if (typeof value !== "string" || !/^[A-Za-z0-9+/]+={0,2}$/.test(value)) return false;
  try { return atob(value).length === bytes; } catch { return false; }
}

/** Media metadata and id must be inside the signed status envelope. Never
 * fetch an unsigned id, accept invalid MIME/size, or display a swapped file. */
export function parseStatusContent(payload: Payload, mediaId?: unknown): StatusContent | null {
  const text = typeof payload.t === "string" ? payload.t : "";
  if (!validStatusText(text)) return null;
  if (mediaId === undefined && payload.statusMedia === undefined) {
    const paper = lookIndex(payload.bg, STATUS_PAPERS.length), font = lookIndex(payload.f, STATUS_FONTS.length);
    return { text, ...(paper ? { paper } : {}), ...(font ? { font } : {}) };
  }
  const file = payload.statusMedia as Partial<StatusMedia> | undefined;
  if (!file || !validStatusMediaId(mediaId) || file.id !== mediaId ||
      !keyLength(file.k, 32) || !keyLength(file.iv, 12) ||
      typeof file.mime !== "string" || typeof file.size !== "number" ||
      !validStatusFile({ type: file.mime, size: file.size }) || (file.v !== undefined && (file.v !== 2 || !CHUNKED_VIDEO_TYPES.has(file.mime)))) return null;
  return { text, media: { id: mediaId, k: file.k, iv: file.iv, mime: file.mime, size: file.size, ...(file.v === 2 ? { v: 2 as const } : {}) } };
}

type Api = (url: string, config?: AxiosRequestConfig) => Promise<{status: number; data?: unknown}>;

/** Encrypt exactly once before upload, then wrap the key and caption in a
 * distinct signed envelope for each explicitly chosen direct conversation.
 * The final POST atomically replaces the old status. Never auto-retry it. */
export async function publishStatus(api: Api, wrap: (chat: string, payload: Payload) => Promise<Envelope>, options: {
  file?: File | null; text: string; audience: string[]; chunkedVideo?: boolean; signal: AbortSignal; progress: (stage: StatusStage) => void;
}): Promise<StatusOutcome> {
  const { file, text, audience, signal, progress } = options;
  if (!validStatusText(text) || (!file && !text.trim()) || (file && !validStatusFile(file)) ||
      !audience.length || audience.length > 10 || new Set(audience).size !== audience.length || audience.some(chat=>!chat)) return "failed";
  let committing = false;
  try {
    if (signal.aborted) return "cancelled";
    let media: StatusMedia | undefined;
    if (file) {
      progress({ phase: "preparing" });
      const { cipher, key } = options.chunkedVideo && CHUNKED_VIDEO_TYPES.has(file.type) ? await encryptChunkedVideo(file, signal) : await encryptBytes(await file.arrayBuffer());
      if (signal.aborted) return "cancelled";
      progress({ phase: "uploading", percent: 0 });
      const uploaded = await api("/updates/blob", {
        method: "POST", data: cipher, headers: { "Content-Type": "application/octet-stream" },
        timeout: 180000, signal, onUploadProgress: e => {
          if (!signal.aborted) progress({ phase: "uploading", percent: Math.min(100, Math.floor(e.loaded / cipher.byteLength * 100)) });
        },
      });
      if (signal.aborted) return "cancelled";
      const id = (uploaded.data as {id?: unknown} | undefined)?.id;
      if (uploaded.status !== 201 || !validStatusMediaId(id)) return "failed";
      media = { ...key, id, mime: file.type, size: file.size };
    }
    progress({ phase: "sharing" });
    const payload: Payload = { t: text.trim(), ...(media ? { statusMedia: media } : {}) };
    const entries = [];
    for (const chat of audience) {
      if (signal.aborted) return "cancelled";
      entries.push({ chat, envelope: await wrap(chat, payload) });
    }
    if (signal.aborted) return "cancelled";
    committing = true;
    progress({ phase: "committing" });
    const result = await api("/updates", { method: "POST", data: { entries, ...(media ? { media: media.id } : {}) }, signal });
    return result.status === 201 ? "sent" : result.status === 0 || result.status >= 500 ? "uncertain" : "failed";
  } catch {
    return committing ? "uncertain" : signal.aborted ? "cancelled" : "failed";
  }
}

import { API_BASE } from "./api-base.ts";
import { withAccount } from "./accounts.ts";
export const statusMediaUrl = (id: string) => withAccount(`${API_BASE}/updates/media/${encodeURIComponent(id)}`);
export async function downloadStatusMedia(media: StatusMedia, signal: AbortSignal, progress?: TransferListener): Promise<Blob> {
  const blob = await fetchDecrypted(statusMediaUrl(media.id), { signal, credentials: "include" }, media, media.mime, progress, media.size);
  if (blob.size !== media.size || blob.type !== media.mime) throw Error("Status media mismatch");
  return blob;
}
