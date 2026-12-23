import { detectPlatform } from "./platform.ts";

type SavePlugin = {
  begin(input: { name: string; mime: string; size: number }): Promise<{ id?: string; cancelled?: boolean }>;
  write(input: { id: string; offset: number; data: string }): Promise<{ written: number }>;
  finish(input: { id: string }): Promise<void>;
  cancel(input: { id: string }): Promise<{ removed: boolean }>;
};
type Bridge = { isPluginAvailable?: (name: string) => boolean; Plugins?: { BlissFileSave?: SavePlugin } };
const bridge = () => (window as unknown as { Capacitor?: Bridge }).Capacitor;
export const nativeFileSaveAvailable = () => detectPlatform() === "android" && bridge()?.isPluginAvailable?.("BlissFileSave") === true;
export class IncompleteSaveError extends Error {}
export type SaveResult = "saved" | "browser" | "cancelled";
export type SaveProgress = { phase: "choosing" | "saving"; loaded: number; total: number };
const CHUNK_BYTES = 256 * 1024;
const MAX_SAVE_BYTES = 600 * 1024 * 1024;
let saving = false;
let generation = 0;
/** Invalidate an in-flight save at account/session/server boundaries. */
export const invalidateNativeSaves = () => { generation++; };

function base64(bytes: Uint8Array): string {
  let raw = "";
  for (let i = 0; i < bytes.length; i += 8192) raw += String.fromCharCode(...bytes.subarray(i, i + 8192));
  return btoa(raw);
}

/** Save an already authorized/decrypted user-selected Blob. No server URL,
 * keys, credentials or arbitrary destination path cross the native bridge. */
export async function saveLocalBlob(blob: Blob, name: string, opts: {
  signal?: AbortSignal; progress?: (status: SaveProgress) => void;
} = {}): Promise<SaveResult> {
  const started = generation;
  const blocked = () => generation !== started || !!opts.signal?.aborted || !!document.querySelector("[data-bliss-app-locked]");
  if (blocked()) return "cancelled";
  if (!nativeFileSaveAvailable()) {
    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url; a.download = name; a.click();
    setTimeout(() => URL.revokeObjectURL(url), 30000);
    return "browser";
  }
  const plugin = bridge()?.Plugins?.BlissFileSave;
  if (!plugin) throw Error("Android file saving is unavailable.");
  if (saving) throw Error("Finish the current file save first.");
  if (blob.size > MAX_SAVE_BYTES) throw Error("Android saves are limited to 600 MiB.");
  let id: string | undefined;
  let completed = false;
  saving = true;
  try {
    opts.progress?.({ phase: "choosing", loaded: 0, total: blob.size });
    const result = await plugin.begin({ name, mime: blob.type || "application/octet-stream", size: blob.size });
    if (result.cancelled) return "cancelled";
    id = result.id;
    if (!id) throw Error("No Android save destination returned.");
    if (blocked()) return "cancelled";
    opts.progress?.({ phase: "saving", loaded: 0, total: blob.size });
    for (let offset = 0; offset < blob.size;) {
      if (blocked()) return "cancelled";
      const bytes = new Uint8Array(await blob.slice(offset, offset + CHUNK_BYTES).arrayBuffer());
      if (blocked()) return "cancelled";
      const response = await plugin.write({ id, offset, data: base64(bytes) });
      offset += bytes.length;
      if (response.written !== offset) throw Error("Android file write was incomplete.");
      opts.progress?.({ phase: "saving", loaded: offset, total: blob.size });
    }
    if (blocked()) return "cancelled";
    await plugin.finish({ id });
    completed = true;
    return "saved";
  } finally {
    try {
      if (id && !completed) {
        const result = await plugin.cancel({ id }).catch(() => ({ removed: false }));
        if (!result.removed) throw new IncompleteSaveError("Save did not finish. The selected location may contain an incomplete file; remove it in Android Files.");
      }
    } finally { saving = false; }
  }
}
