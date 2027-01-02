import type { AxiosRequestConfig } from "axios";
import { e2ee } from "./e2ee-client";
import type { Envelope, Payload } from "./e2ee";
import { encryptBytes, type FileInfo, type FileKey } from "./e2ee-files";
import type { MediaMeta } from "./media-meta";
import { CHUNKED_VIDEO_TYPES, chunkedVideoEnabled, encryptChunkedVideo } from "./video-chunks";
import { MAX_ATTACHMENT_BYTES, validCaption } from "./attachment-drafts";

type Api = (url: string, config?: AxiosRequestConfig) => Promise<{ status: number; data: any }>; // eslint-disable-line @typescript-eslint/no-explicit-any
export type SendResult = { status: number; data: any }; // eslint-disable-line @typescript-eslint/no-explicit-any

export const MAX_FILE = MAX_ATTACHMENT_BYTES;
const aborted = () => ({ status: 0, data: { code: "ABORTED_BEFORE_SEND" } });
const preparationFailed = () => ({ status: 0, data: { code: "E2EE_PREPARATION_FAILED" } });

/**
 * Sends in one request, with the device list this browser already has. The server checks it and refuses the message,
 * storing nothing, if the devices have changed. Null then, and when there is no such list: send the usual way.
 */
export async function sendKept<R extends { status: number; data?: { code?: string } }>(chatId: string, content: Payload, post: (envelope: Envelope) => Promise<R>): Promise<R | null> {
  const envelope = await e2ee.encryptKept(chatId, content);
  if (!envelope) return null;
  const result = await post(envelope);
  const refused = result.status === 409 && result.data?.code === "DEVICES_CHANGED" ||
    result.status === 400 && ["INVALID_ENVELOPE", "E2EE_REQUIRED", "INVALID_JSON"].includes(result.data?.code ?? "");
  if (!refused) return result;
  e2ee.forgetKept(chatId);
  return null;
}

export interface OutgoingFile {
  data: Blob;
  name: string;
  mime?: string;
  meta?: MediaMeta;
  kind?: "sticker" | "gif";
  viewOnce?: boolean;
  caption?: string;
  replyId?: string;
  /** Sent as a forward: the encrypted payload carries fw so receivers show "Forwarded". */
  forwarded?: boolean;
  /** Photo prepared in HD: recorded as `hd` in the encrypted media info. */
  hd?: boolean;
}

interface Options {
  signal?: AbortSignal;
  /** A known encrypted chat cannot downgrade, even if mode is stale. */
  requireEncrypted?: boolean;
  progress?: (percent: number) => void;
}

async function uploadBlob(api: Api, chatId: string, data: Uint8Array, opts: Options): Promise<{ id?: string; result: SendResult }> {
  const result = await api(`/chats/${encodeURIComponent(chatId)}/blobs`, {
    method: "POST", data, timeout: 180000, signal: opts.signal,
    headers: { "Content-Type": "application/octet-stream" },
    onUploadProgress: opts.progress ? e => opts.progress!(Math.min(99, Math.round(e.loaded / data.byteLength * 100))) : undefined,
  });
  return { id: result.status === 201 ? result.data?.id : undefined, result };
}

/** Encrypts a file and its thumbnail, uploads both, then sends the message. */
async function sendEncrypted(api: Api, chatId: string, file: OutgoingFile, opts: Options): Promise<SendResult> {
  if (opts.signal?.aborted) return aborted();
  if (!validCaption(file.caption || "") || (file.viewOnce && !!file.caption?.trim())) return { status: 400, data: { code: "INVALID_CAPTION" } };
  const mime = (file.mime || file.data.type || "application/octet-stream").split(";")[0].toLowerCase();
  const chunked = !file.viewOnce && !file.kind && CHUNKED_VIDEO_TYPES.has(mime) && chunkedVideoEnabled(e2ee.currentUser());
  const { cipher, key } = chunked
    ? await encryptChunkedVideo(file.data.slice(0, file.data.size, mime), opts.signal)
    : await encryptBytes(await file.data.arrayBuffer());
  if (opts.signal?.aborted) return aborted();
  let thumbId: string | undefined, thumbKey: FileKey | undefined;
  if (file.meta?.thumb && !file.viewOnce) {
    const t = await encryptBytes(await file.meta.thumb.arrayBuffer());
    if (opts.signal?.aborted) return aborted();
    const up = await uploadBlob(api, chatId, t.cipher, { signal: opts.signal });
    if (up.id) { thumbId = up.id; thumbKey = t.key; }
  }
  if (opts.signal?.aborted) return aborted();
  const up = await uploadBlob(api, chatId, cipher, opts);
  if (!up.id) return up.result.status === 0 || up.result.status === 201 || up.result.status >= 500 ? preparationFailed() : up.result;
  if (opts.signal?.aborted) return aborted();
  const meta = file.viewOnce ? {} : file.meta || {};
  const info: FileInfo = {
    ...key, n: file.name, m: mime, s: file.data.size,
    w: meta.width ? Math.round(meta.width) : undefined, h: meta.height ? Math.round(meta.height) : undefined,
    d: meta.duration ? Math.round(meta.duration) : undefined, p: meta.placeholder, wf: meta.waveform,
    th: thumbKey, kind: file.kind, once: file.viewOnce || undefined, ...(file.hd && mime.startsWith("image/") ? { hd: true } : {}),
  };
  const media = { file: up.id, thumb: thumbId, kind: file.kind, viewOnce: file.viewOnce || undefined };
  const content = { f: info, t: file.viewOnce ? undefined : file.caption?.trim() || undefined, ...(file.forwarded ? { fw: true } : {}) };
  const post = async (force: boolean, kept?: Envelope) => {
    if (opts.signal?.aborted) return aborted();
    const env = kept ?? await e2ee.encrypt(chatId, content, force);
    if (!env) return { status: 400, data: { code: "E2EE_UNAVAILABLE" } };
    if (opts.signal?.aborted) return aborted();
    try {
      // Once the final POST starts, a transport exception may mean the server
      // committed it but the acknowledgement was lost. Never blindly retry.
      return await api(`/chats/${encodeURIComponent(chatId)}/messages`, { method: "POST", data: { e2ee: env, media, replyId: file.replyId, ...(kept ? { allDevices: true } : {}) }, signal: opts.signal });
    } catch {
      return { status: 0, data: { code: "SEND_UNCONFIRMED" } };
    }
  };
  let result = await sendKept(chatId, content, env => post(false, env)) ?? await post(false);
  if (result.status === 400 && ["INVALID_ENVELOPE", "E2EE_REQUIRED"].includes(result.data?.code)) result = await post(true);
  if (result.status === 201) opts.progress?.(100);
  return result;
}

/**
 * Sends a file end-to-end encrypted when the chat is (or can be) encrypted,
 * otherwise through plainSend. A stale view of the chat is corrected once.
 */
export async function sendFile(api: Api, chatId: string, file: OutgoingFile | (() => Promise<OutgoingFile>), opts: Options, plainSend: () => Promise<SendResult>): Promise<SendResult> {
  if (opts.signal?.aborted) return aborted();
  if (typeof file !== "function" && (!validCaption(file.caption || "") || (file.viewOnce && !!file.caption?.trim()))) {
    return { status: 400, data: { code: "INVALID_CAPTION" } };
  }
  let mode: "e2ee" | "plain";
  try { mode = await e2ee.mode(chatId); } catch { return preparationFailed(); }
  if (opts.signal?.aborted) return aborted();
  if (mode === "plain") {
    if (opts.requireEncrypted) return preparationFailed();
    const result = await plainSend();
    if (!(result.status === 400 && result.data?.code === "E2EE_REQUIRED")) return result;
    try { mode = await e2ee.mode(chatId, true); } catch { return preparationFailed(); }
    if (mode === "plain") return result;
  }
  if (opts.signal?.aborted) return aborted();
  let f: OutgoingFile;
  try {
    f = typeof file === "function" ? await file() : file;
  } catch (e) {
    return { status: (e as { status?: number }).status || 0, data: { code: (e as { code?: string }).code || "FILE_UNAVAILABLE" } };
  }
  if (f.data.size > MAX_FILE) return { status: 413, data: { code: "ATTACHMENT_TOO_LARGE" } };
  try {
    return await sendEncrypted(api, chatId, f, opts);
  } catch {
    return preparationFailed();
  }
}
