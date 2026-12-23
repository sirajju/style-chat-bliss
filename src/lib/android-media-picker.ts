import { invalidateNativeSaves } from "./native-file-save.ts";
import { detectPlatform } from "./platform.ts";
import { MAX_ATTACHMENT_BATCH, MAX_ATTACHMENT_BYTES, isVisualFile } from "./attachment-drafts.ts";

type Picked = { uri: string; name: string; type: string; size: number };
type PickResult = { files: Picked[]; skipped: number; batch?: string; text?: string };
export type NativeShareSummary = { id: string; count: number; hasText: boolean; skipped: number };
export type NativeShareContent = { files: File[]; skipped: number; text: string };
type MediaPlugin = {
  gallery(options: { multiple: boolean }): Promise<PickResult>;
  camera(): Promise<PickResult>;
  documents(options: { audio: boolean; multiple: boolean }): Promise<PickResult>;
  release(options: { batch: string }): Promise<void>;
  shareStatus(): Promise<Partial<NativeShareSummary>>;
  importShare(options: { id: string }): Promise<PickResult>;
  discardShare(options: { id: string }): Promise<void>;
  clearShares(): Promise<void>;
};
type Bridge = {
  isPluginAvailable?: (name: string) => boolean;
  convertFileSrc?: (uri: string) => string;
  Plugins?: { BlissMediaPicker?: MediaPlugin };
};
const bridge = () => (window as unknown as { Capacitor?: Bridge }).Capacitor;
export const nativeMediaAvailable = () => detectPlatform() === "android" &&
  bridge()?.isPluginAvailable?.("BlissMediaPicker") === true &&
  typeof bridge()?.convertFileSrc === "function";

const MAX_BATCH_BYTES = 100 * 1024 * 1024;
let importing = false;

/** Only user-picked private cache paths are read, then released. No media is
 * sent through the native bridge as base64 or uploaded by this adapter. */
async function readSelection(source: "gallery" | "camera" | "share" | "document" | "audio", multiple: boolean, signal: AbortSignal, id?: string): Promise<NativeShareContent> {
  const native = bridge();
  const plugin = native?.Plugins?.BlissMediaPicker;
  if (!nativeMediaAvailable() || !native?.convertFileSrc || !plugin) throw Error("Native media picker is unavailable.");
  if (importing) throw Error("Another media selection is still in progress.");
  importing = true;
  let result: PickResult | undefined;
  try {
    if (signal.aborted) return { files: [], skipped: 0, text: "" };
    result = source === "share" ? await plugin.importShare({ id: id ?? "" }) : source === "camera" ? await plugin.camera() : source === "document" || source === "audio" ? await plugin.documents({ audio: source === "audio", multiple }) : await plugin.gallery({ multiple });
    if (signal.aborted) return { files: [], skipped: 0, text: "" };
    if (!Array.isArray(result.files)) throw Error("Invalid media picker response.");
    const limit = source === "share" || (multiple && source !== "camera") ? MAX_ATTACHMENT_BATCH : 1;
    const files: File[] = [];
    let total = 0;
    let skipped = Math.max(0, Number(result.skipped) || 0) + Math.max(0, result.files.length - limit);
    for (const item of result.files.slice(0, limit)) {
      if (signal.aborted) return { files: [], skipped: 0, text: "" };
      try {
        if (typeof item.uri !== "string" || !item.uri.startsWith("file:///") ||
            typeof item.name !== "string" || typeof item.type !== "string" || ((source === "gallery" || source === "camera") && !isVisualFile(item)) || (source === "audio" && !item.type.startsWith("audio/")) ||
            !Number.isSafeInteger(item.size) || item.size <= 0 || item.size > MAX_ATTACHMENT_BYTES ||
            total + item.size > MAX_BATCH_BYTES) throw Error("Invalid file");
        const url = new URL(native.convertFileSrc(item.uri));
        if (url.origin !== window.location.origin || !url.pathname.startsWith("/_capacitor_file_/")) throw Error("Invalid local media path");
        const response = await fetch(url.href, { signal, cache: "no-store", credentials: "omit" });
        if (!response.ok || !response.body) throw Error("Media unavailable");
        const reader = response.body.getReader();
        const chunks: ArrayBuffer[] = [];
        let size = 0;
        try {
          for (;;) {
            const { done, value } = await reader.read();
            if (done) break;
            size += value.byteLength;
            if (size > item.size || size > MAX_ATTACHMENT_BYTES || total + size > MAX_BATCH_BYTES) throw Error("File exceeds limit");
            const chunk = new ArrayBuffer(value.byteLength);
            new Uint8Array(chunk).set(value);
            chunks.push(chunk);
          }
        } finally { await reader.cancel().catch(() => {}); reader.releaseLock(); }
        if (size !== item.size) throw Error("Incomplete media");
        files.push(new File(chunks, item.name, { type: item.type }));
        total += size;
      } catch { if (signal.aborted) return { files: [], skipped: 0, text: "" }; skipped++; }
    }
    return { files, skipped, text: source === "share" && typeof result.text === "string" && new TextEncoder().encode(result.text).length <= 16000 ? result.text : "" };
  } finally {
    if (result?.batch) await plugin.release({ batch: result.batch }).catch(() => {});
    importing = false;
  }
}

export function pickNativeMedia(source: "gallery" | "camera" | "document" | "audio", multiple: boolean, signal: AbortSignal) {
  return readSelection(source, multiple, signal);
}
export function importNativeShare(id: string, signal: AbortSignal) {
  return readSelection("share", true, signal, id);
}
export async function nativeShareStatus(): Promise<NativeShareSummary | null> {
  if (!nativeMediaAvailable()) return null;
  try {
    const result = await bridge()?.Plugins?.BlissMediaPicker?.shareStatus();
    if (typeof result?.id !== "string" || !result.id) return null;
    return { id: result.id, count: Number(result.count) || 0, hasText: result.hasText === true, skipped: Number(result.skipped) || 0 };
  } catch { return null; } // Older APK without share support.
}
export async function discardNativeShare(id: string) {
  if (!nativeMediaAvailable()) return;
  try { await bridge()?.Plugins?.BlissMediaPicker?.discardShare({ id }); } catch { /* expires natively */ }
}
export async function clearNativeShares() {
  // All existing callers are account/session/server boundaries; stop any active native save as well.
  invalidateNativeSaves();
  if (!nativeMediaAvailable()) return;
  try { await bridge()?.Plugins?.BlissMediaPicker?.clearShares(); } catch { /* older APK */ }
}
