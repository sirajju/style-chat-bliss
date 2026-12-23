/** Version 2: fixed 512 KiB plaintext chunks, each with a 16-byte GCM tag.
 * One random key and nonce prefix per file; index and total length are bound
 * to every chunk via AAD. No unauthenticated bytes enter the video decoder. */
export const VIDEO_CHUNK = 512 * 1024;
const MAX_VIDEO = 25 * 1024 * 1024;
const TAG = 16;
export const CHUNKED_VIDEO_TYPES = new Set(["video/mp4", "video/webm", "video/quicktime"]);
export type ChunkedKey = { k: string; iv: string; v?: 2 };
const b64 = (data: Uint8Array) => btoa(String.fromCharCode(...data));
const unb64 = (s: string) => Uint8Array.from(atob(s), c => c.charCodeAt(0));
const validSize = (size: number) => Number.isSafeInteger(size) && size > 0 && size <= MAX_VIDEO;
export const chunkCount = (size: number) => Math.ceil(size / VIDEO_CHUNK);
const cipherSize = (size: number) => size + TAG * chunkCount(size);
function bounds(size: number, index: number) {
  if (!validSize(size) || !Number.isInteger(index) || index < 0 || index >= chunkCount(size)) throw Error("Invalid video chunk");
  const start = index * (VIDEO_CHUNK + TAG);
  const length = Math.min(VIDEO_CHUNK, size - index * VIDEO_CHUNK) + TAG;
  return { start, end: start + length - 1, length };
}
function params(prefix: Uint8Array, size: number, index: number) {
  const iv = new Uint8Array(prefix);
  new DataView(iv.buffer).setUint32(8, index);
  return { name: "AES-GCM", iv, additionalData: new TextEncoder().encode(`bliss-video-v2|${size}|${index}`) };
}
async function importKey(key: ChunkedKey, usage: "encrypt" | "decrypt") {
  const raw = unb64(key.k), prefix = unb64(key.iv);
  if (key.v !== 2 || raw.length !== 32 || prefix.length !== 12 || prefix.slice(8).some(v => v !== 0)) throw Error("Invalid video key");
  return { cryptoKey: await crypto.subtle.importKey("raw", raw, "AES-GCM", false, [usage]), prefix };
}
export async function encryptChunkedVideo(file: Blob, signal?: AbortSignal) {
  if (!validSize(file.size) || !CHUNKED_VIDEO_TYPES.has(file.type)) throw Error("Unsupported video");
  const prefix = crypto.getRandomValues(new Uint8Array(12)); prefix.fill(0, 8);
  const key: ChunkedKey = { k: b64(crypto.getRandomValues(new Uint8Array(32))), iv: b64(prefix), v: 2 };
  const { cryptoKey } = await importKey(key, "encrypt");
  const cipher = new Uint8Array(cipherSize(file.size));
  for (let index = 0; index < chunkCount(file.size); index++) {
    if (signal?.aborted) throw new DOMException("Aborted", "AbortError");
    const plain = await file.slice(index * VIDEO_CHUNK, (index + 1) * VIDEO_CHUNK).arrayBuffer();
    const result = await crypto.subtle.encrypt(params(prefix, file.size, index), cryptoKey, plain);
    cipher.set(new Uint8Array(result), bounds(file.size, index).start);
  }
  return { cipher, key };
}
export async function decryptChunkedVideo(cipher: ArrayBuffer, key: ChunkedKey, size: number, signal?: AbortSignal): Promise<ArrayBuffer> {
  if (!validSize(size) || cipher.byteLength !== cipherSize(size)) throw Error("Invalid video length");
  const { cryptoKey, prefix } = await importKey(key, "decrypt");
  const plain = new Uint8Array(size);
  for (let index = 0; index < chunkCount(size); index++) {
    if (signal?.aborted) throw new DOMException("Aborted", "AbortError");
    const { start, end } = bounds(size, index);
    const chunk = await crypto.subtle.decrypt(params(prefix, size, index), cryptoKey, cipher.slice(start, end + 1));
    plain.set(new Uint8Array(chunk), index * VIDEO_CHUNK);
  }
  return plain.buffer;
}
export async function readVideoChunk(url: string, key: ChunkedKey, size: number, index: number, signal: AbortSignal): Promise<ArrayBuffer> {
  const { start, end, length } = bounds(size, index);
  const response = await fetch(url, { credentials: "include", cache: "no-store", redirect: "error", signal, headers: { Range: `bytes=${start}-${end}` } });
  if (response.status !== 206 || response.headers.get("Content-Range") !== `bytes ${start}-${end}/${cipherSize(size)}` ||
      Number(response.headers.get("Content-Length")) !== length) {
    await response.body?.cancel();
    throw Error("Invalid encrypted range");
  }
  // Bound reads even if a proxy sends an incorrect Content-Length.
  const reader = response.body?.getReader();
  if (!reader) throw Error("No video chunk");
  const cipher = new Uint8Array(length); let offset = 0;
  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;
      if (offset + value.length > length) throw Error("Oversized video chunk");
      cipher.set(value, offset); offset += value.length;
    }
  } finally { await reader.cancel().catch(() => {}); reader.releaseLock(); }
  if (offset !== length || signal.aborted) throw Error("Incomplete video chunk");
  const { cryptoKey, prefix } = await importKey(key, "decrypt");
  const plain = await crypto.subtle.decrypt(params(prefix, size, index), cryptoKey, cipher);
  if (signal.aborted) throw Error("Video closed");
  return plain;
}

// New writes are opt-in until browser/physical QA passes. Reading both versions
// is always supported; older clients must update before receiving version 2.
const preference = (owner: string) => "bliss-chunked-video-v2:" + owner;
export function chunkedVideoEnabled(owner?: string | null) {
  try { return !!owner && localStorage.getItem(preference(owner)) === "1"; } catch { return false; }
}
export function setChunkedVideoEnabled(owner: string, enabled: boolean) {
  try { localStorage.setItem(preference(owner), enabled ? "1" : "0"); return true; } catch { return false; }
}
