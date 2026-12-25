// Recognising animated WebP stickers (as WhatsApp ships them) so they can be
// uploaded as they are instead of being flattened to a still PNG.

export const STICKER_MIN_SIDE = 64;
export const STICKER_MAX_SIDE = 512;
export const STICKER_MAX_BYTES = 1024 * 1024; // the server's upload limit

/**
 * The canvas size of an animated WebP (RIFF/WEBP whose first chunk is VP8X
 * with the animation flag), or null for anything else. The RIFF size must match
 * the data, as the server checks.
 */
export function animatedWebpSize(data: Uint8Array): { width: number; height: number } | null {
  if (data.length < 30) return null;
  const view = new DataView(data.buffer, data.byteOffset, data.byteLength);
  const tag = (at: number) => String.fromCharCode(data[at], data[at + 1], data[at + 2], data[at + 3]);
  if (tag(0) !== "RIFF" || tag(8) !== "WEBP" || view.getUint32(4, true) !== data.length - 8) return null;
  if (tag(12) !== "VP8X" || view.getUint32(16, true) !== 10 || (data[20] & 0x02) === 0) return null;
  const u24 = (at: number) => data[at] | (data[at + 1] << 8) | (data[at + 2] << 16);
  return { width: u24(24) + 1, height: u24(27) + 1 };
}

/** Whether an animated WebP can be sent as it is (size and dimensions within the server's limits). */
export function isUploadableAnimatedWebp(data: Uint8Array): boolean {
  if (data.length > STICKER_MAX_BYTES) return false;
  const size = animatedWebpSize(data);
  return !!size && [size.width, size.height].every(s => s >= STICKER_MIN_SIDE && s <= STICKER_MAX_SIDE);
}
