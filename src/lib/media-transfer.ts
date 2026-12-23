import { formatSize } from "./media.ts";

export type TransferProgress = { phase: "downloading" | "decrypting" | "preparing" | "choosing" | "saving"; loaded: number; total?: number };
export type TransferListener = (progress: TransferProgress) => void;

// The existing normal attachment limit plus the server's encrypted-blob overhead.
export const MAX_MEDIA_BYTES = 25 * 1024 * 1024 + 4096;
export const initialTransfer: TransferProgress = { phase: "downloading", loaded: 0 };

export function transferPercent(progress: TransferProgress): number | undefined {
  const { phase, loaded, total } = progress;
  if ((phase !== "downloading" && phase !== "saving") || !total || !Number.isFinite(total) || total <= 0 || !Number.isFinite(loaded) || loaded < 0 || loaded > total) return undefined;
  return Math.min(100, Math.floor(loaded / total * 100));
}

function responseLength(response: Response): number | undefined {
  // Fetch reports decoded body bytes, so compressed lengths are not reliable.
  const encoding = response.headers.get("content-encoding");
  if (encoding && encoding.toLowerCase() !== "identity") return undefined;
  const raw = response.headers.get("content-length");
  if (!raw || !/^\d+$/.test(raw)) return undefined;
  const n = Number(raw);
  return Number.isSafeInteger(n) && n > 0 ? n : undefined;
}

/** Read the already-authorized response once. Reports actual received bytes;
 * unknown totals stay indeterminate. Bound memory before decrypting/decoding. */
export async function readMediaResponse(response: Response, onProgress?: TransferListener, maxBytes = MAX_MEDIA_BYTES): Promise<ArrayBuffer> {
  if (!response.ok) throw Object.assign(new Error("download failed"), { status: response.status });
  let total = responseLength(response);
  if (total !== undefined && total > maxBytes) {
    await response.body?.cancel();
    throw new Error("Media exceeds size limit");
  }
  onProgress?.({ phase: "downloading", loaded: 0, total });
  if (!response.body) {
    const data = await response.arrayBuffer();
    if (data.byteLength > maxBytes) throw new Error("Media exceeds size limit");
    onProgress?.({ phase: "downloading", loaded: data.byteLength, total: total && data.byteLength <= total ? total : undefined });
    return data;
  }
  const reader = response.body.getReader();
  const chunks: Uint8Array[] = [];
  let loaded = 0;
  let lastUpdate = -Infinity;
  try {
    for (;;) {
      const { value, done } = await reader.read();
      if (done) break;
      if (!value?.byteLength) continue;
      loaded += value.byteLength;
      if (loaded > maxBytes) throw new Error("Media exceeds size limit");
      if (total !== undefined && loaded > total) total = undefined;
      chunks.push(value);
      const now = Date.now();
      if (now - lastUpdate >= 100 || loaded === total) {
        onProgress?.({ phase: "downloading", loaded, total });
        lastUpdate = now;
      }
    }
    onProgress?.({ phase: "downloading", loaded, total: total === loaded ? total : undefined });
    const data = new Uint8Array(loaded);
    let offset = 0;
    for (const chunk of chunks) { data.set(chunk, offset); offset += chunk.length; }
    return data.buffer;
  } catch (error) {
    await reader.cancel().catch(() => {});
    throw error;
  } finally {
    reader.releaseLock();
  }
}

export function transferLabel(progress: TransferProgress | null | undefined, fallback = "Loading media…"): string {
  if (!progress) return fallback;
  if (progress.phase === "decrypting") return "Decrypting…";
  if (progress.phase === "preparing") return "Preparing file…";
  if (progress.phase === "choosing") return "Choose where to save…";
  if (progress.phase === "saving") { const percent = transferPercent(progress); return percent === undefined ? "Saving file…" : `Saving ${percent}%`; }
  const percent = transferPercent(progress);
  return percent !== undefined ? `Downloading ${percent}%` : progress.loaded > 0 ? `Downloading · ${formatSize(progress.loaded)}` : "Downloading…";
}

