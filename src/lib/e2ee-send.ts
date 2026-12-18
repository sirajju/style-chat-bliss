import type { AxiosRequestConfig } from "axios";
import { e2ee } from "./e2ee-client";
import { encryptBytes, type FileInfo, type FileKey } from "./e2ee-files";
import type { MediaMeta } from "./media-meta";

type Api = (url: string, config?: AxiosRequestConfig) => Promise<{ status: number; data: any }>; // eslint-disable-line @typescript-eslint/no-explicit-any
export type SendResult = { status: number; data: any }; // eslint-disable-line @typescript-eslint/no-explicit-any

export const MAX_FILE = 25 * 1024 * 1024;

export interface OutgoingFile {
  data: Blob;
  name: string;
  mime?: string;
  meta?: MediaMeta;
  kind?: "sticker" | "gif";
  viewOnce?: boolean;
  replyId?: string;
}

interface Options {
  signal?: AbortSignal;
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
  const plain = new Uint8Array(await file.data.arrayBuffer());
  const { cipher, key } = await encryptBytes(plain);
  if (opts.signal?.aborted) return { status: 0, data: { code: "ABORTED" } };
  let thumbId: string | undefined, thumbKey: FileKey | undefined;
  if (file.meta?.thumb && !file.viewOnce) {
    const t = await encryptBytes(await file.meta.thumb.arrayBuffer());
    const up = await uploadBlob(api, chatId, t.cipher, { signal: opts.signal });
    if (up.id) { thumbId = up.id; thumbKey = t.key; }
  }
  const up = await uploadBlob(api, chatId, cipher, opts);
  if (!up.id) return up.result;
  const meta = file.viewOnce ? {} : file.meta || {};
  const info: FileInfo = {
    ...key, n: file.name, m: (file.mime || file.data.type || "application/octet-stream").split(";")[0].toLowerCase(), s: plain.byteLength,
    w: meta.width ? Math.round(meta.width) : undefined, h: meta.height ? Math.round(meta.height) : undefined,
    d: meta.duration ? Math.round(meta.duration) : undefined, p: meta.placeholder, wf: meta.waveform,
    th: thumbKey, kind: file.kind, once: file.viewOnce || undefined,
  };
  const media = { file: up.id, thumb: thumbId, kind: file.kind, viewOnce: file.viewOnce || undefined };
  const post = async (force: boolean) => {
    const env = await e2ee.encrypt(chatId, { f: info }, force);
    if (!env) return { status: 400, data: { code: "E2EE_UNAVAILABLE" } };
    return api(`/chats/${encodeURIComponent(chatId)}/messages`, { method: "POST", data: { e2ee: env, media, replyId: file.replyId }, signal: opts.signal });
  };
  let result = await post(false);
  if (result.status === 400 && ["INVALID_ENVELOPE", "E2EE_REQUIRED"].includes(result.data?.code)) result = await post(true);
  if (result.status === 201) opts.progress?.(100);
  return result;
}

/**
 * Sends a file end-to-end encrypted when the chat is (or can be) encrypted,
 * otherwise through plainSend. A stale view of the chat is corrected once.
 */
export async function sendFile(api: Api, chatId: string, file: OutgoingFile | (() => Promise<OutgoingFile>), opts: Options, plainSend: () => Promise<SendResult>): Promise<SendResult> {
  let mode: "e2ee" | "plain";
  try { mode = await e2ee.mode(chatId); } catch { return { status: 0, data: { code: "E2EE_UNAVAILABLE" } }; }
  if (mode === "plain") {
    const result = await plainSend();
    if (!(result.status === 400 && result.data?.code === "E2EE_REQUIRED")) return result;
    try { mode = await e2ee.mode(chatId, true); } catch { return { status: 0, data: { code: "E2EE_UNAVAILABLE" } }; }
    if (mode === "plain") return result;
  }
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
    return { status: 0, data: { code: "E2EE_UNAVAILABLE" } };
  }
}
