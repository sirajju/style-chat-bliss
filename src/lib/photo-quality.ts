/** Photo upload quality (N58 §4). Standard (default) or HD; device setting. */
export const PHOTO_QUALITY_KEY = "bliss:photo-quality";
export type PhotoQuality = "standard" | "hd";
export const PHOTO_LIMITS: Record<PhotoQuality, { maxSide: number; quality: number }> = {
  standard: { maxSide: 1600, quality: 0.8 },
  hd: { maxSide: 4096, quality: 0.92 },
};

export const normalizePhotoQuality = (v: unknown): PhotoQuality => v === "hd" ? "hd" : "standard";
export function readPhotoQuality(storage?: Pick<Storage, "getItem">): PhotoQuality {
  try { return normalizePhotoQuality((storage ?? globalThis.localStorage)?.getItem(PHOTO_QUALITY_KEY)); } catch { return "standard"; }
}
export function savePhotoQuality(value: PhotoQuality, storage?: Pick<Storage, "setItem">): boolean {
  try { (storage ?? globalThis.localStorage).setItem(PHOTO_QUALITY_KEY, normalizePhotoQuality(value)); return true; } catch { return false; }
}

/** Photos that may be recompressed. GIFs, SVGs and documents never are; PNG
 * and WebP only when they have no transparency (checked after decoding). */
export const recompressibleType = (mime: string) => /^image\/(jpeg|jpg|png|webp|heic|heif|avif|bmp)$/i.test(mime);
export const mayHaveAlpha = (mime: string) => /^image\/(png|webp|avif)$/i.test(mime);

export function fitWithin(width: number, height: number, maxSide: number): { width: number; height: number } {
  const longest = Math.max(width, height);
  if (longest <= maxSide) return { width, height };
  const k = maxSide / longest;
  return { width: Math.max(1, Math.round(width * k)), height: Math.max(1, Math.round(height * k)) };
}

export type PhotoPlan = { action: "keep" } | { action: "encode"; width: number; height: number; quality: number };

/** What to do with a picked photo: keep it, or re-encode it as JPEG (EXIF
 * stripped, orientation applied) at the size and quality of the chosen mode. */
export function photoPlan(file: { type: string }, size: { width: number; height: number }, quality: PhotoQuality, hasAlpha = false): PhotoPlan {
  const mime = file.type.toLowerCase();
  if (!recompressibleType(mime) || hasAlpha || !(size.width > 0 && size.height > 0)) return { action: "keep" };
  const limit = PHOTO_LIMITS[quality];
  const fitted = fitWithin(size.width, size.height, limit.maxSide);
  const smaller = fitted.width === size.width && fitted.height === size.height;
  // Already small enough: JPEGs are re-encoded only to strip EXIF; PNG/WebP without EXIF stay as they are.
  if (smaller && /^image\/(png|webp)$/.test(mime)) return { action: "keep" };
  return { action: "encode", width: fitted.width, height: fitted.height, quality: limit.quality };
}

function hasTransparency(ctx: CanvasRenderingContext2D, width: number, height: number): boolean {
  // Sample a downscaled copy to keep this cheap for large pictures.
  const w = Math.min(width, 256), h = Math.min(height, 256);
  const probe = document.createElement("canvas");
  probe.width = w; probe.height = h;
  const p = probe.getContext("2d", { willReadFrequently: true });
  if (!p) return true;
  p.drawImage(ctx.canvas, 0, 0, w, h);
  const data = p.getImageData(0, 0, w, h).data;
  for (let i = 3; i < data.length; i += 4) if (data[i] < 255) return true;
  return false;
}

/** Applies the plan in the browser. Any failure returns the original file. */
export async function preparePhoto(file: File, quality: PhotoQuality): Promise<{ file: File; hd: boolean }> {
  const hd = quality === "hd";
  if (!recompressibleType(file.type) || typeof createImageBitmap !== "function") return { file, hd: false };
  let bitmap: ImageBitmap | undefined;
  try {
    bitmap = await createImageBitmap(file, { imageOrientation: "from-image" } as ImageBitmapOptions);
    const source = document.createElement("canvas");
    source.width = bitmap.width; source.height = bitmap.height;
    const sctx = source.getContext("2d");
    if (!sctx) return { file, hd: false };
    sctx.drawImage(bitmap, 0, 0);
    const alpha = mayHaveAlpha(file.type) && hasTransparency(sctx, bitmap.width, bitmap.height);
    const plan = photoPlan(file, { width: bitmap.width, height: bitmap.height }, quality, alpha);
    if (plan.action === "keep") return { file, hd: hd && !alpha && file.type !== "image/gif" };
    const out = document.createElement("canvas");
    out.width = plan.width; out.height = plan.height;
    const ctx = out.getContext("2d");
    if (!ctx) return { file, hd: false };
    ctx.fillStyle = "#fff"; // JPEG has no alpha
    ctx.fillRect(0, 0, plan.width, plan.height);
    ctx.imageSmoothingQuality = "high";
    ctx.drawImage(source, 0, 0, plan.width, plan.height);
    const blob = await new Promise<Blob | null>(resolve => out.toBlob(resolve, "image/jpeg", plan.quality));
    if (!blob || !blob.size) return { file, hd: false };
    const name = file.name.replace(/\.[A-Za-z0-9]{1,5}$/, "") + ".jpg";
    return { file: new File([blob], name, { type: "image/jpeg", lastModified: file.lastModified }), hd };
  } catch {
    return { file, hd: false };
  } finally {
    bitmap?.close();
  }
}
