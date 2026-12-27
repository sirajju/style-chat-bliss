// The built-in "Blip" sticker pack: original drawings of a small round
// character, kept as SVG and turned into a 512 px PNG when sent.

import { API_BASE } from "./api-base.ts";
import { withAccount } from "./accounts.ts";
import { STICKER_MAX_BYTES, isUploadableAnimatedWebp } from "./webp.ts";
export const stickerUrl = (id: string) => withAccount(`${API_BASE}/stickers/${encodeURIComponent(id)}`);

const BODY = "M100 26c43 0 74 30 74 72 0 45-31 78-74 78S26 143 26 98s31-72 74-72z";
const INK = "#1f2937";

function blip(color: string, face: string, extra = "", behind = "") {
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 200 200">${behind}
<path d="${BODY}" transform="translate(0 5)" fill="#000" opacity=".14"/>
<path d="${BODY}" fill="${color}" stroke="#fff" stroke-width="9" stroke-linejoin="round"/>
<ellipse cx="74" cy="62" rx="18" ry="10" fill="#fff" opacity=".35" transform="rotate(-25 74 62)"/>
<g fill="none" stroke="${INK}" stroke-width="6" stroke-linecap="round" stroke-linejoin="round">${face}</g>${extra}</svg>`;
}

const cheeks = `<g stroke="none" fill="#fb7185" opacity=".55"><ellipse cx="62" cy="118" rx="11" ry="7"/><ellipse cx="138" cy="118" rx="11" ry="7"/></g>`;
const dotEyes = `<g stroke="none" fill="${INK}"><circle cx="78" cy="96" r="7"/><circle cx="122" cy="96" r="7"/></g>`;
const happyEyes = `<path d="M68 98q10-12 20 0M112 98q10-12 20 0"/>`;
const label = (text: string, color: string) =>
  `<g transform="rotate(-8 100 40)"><rect x="${100 - text.length * 11 - 10}" y="14" width="${text.length * 22 + 20}" height="38" rx="19" fill="#fff" stroke="${color}" stroke-width="4"/><text x="100" y="41" text-anchor="middle" font-family="system-ui,Segoe UI,Roboto,sans-serif" font-weight="800" font-size="24" fill="${color}">${text}</text></g>`;
const heart = (x: number, y: number, s: number, fill = "#ef4444") =>
  `<path transform="translate(${x} ${y}) scale(${s})" d="M0 -4c-3-7-14-6-14 2 0 7 14 14 14 14S14 5 14 -2c0-8-11-9-14-2z" fill="${fill}" stroke="none"/>`;

export const BUILTIN_STICKERS: { id: string; label: string; svg: string }[] = [
  { id: "hi", label: "Hi", svg: blip("#2dd4bf", happyEyes + `<path d="M82 124q18 16 36 0"/>` + cheeks,
    `<g transform="rotate(20 170 112)"><rect x="158" y="92" width="26" height="34" rx="13" fill="#2dd4bf" stroke="#fff" stroke-width="6"/></g><path d="M178 70l8-8M186 86h10" stroke="#f59e0b" stroke-width="5" stroke-linecap="round"/>` + label("Hi!", "#0f766e")) },
  { id: "love", label: "Love", svg: blip("#f472b6", `<path d="M84 128q16 12 32 0"/>`,
    heart(78, 96, 1.1) + heart(122, 96, 1.1) + heart(160, 50, .9) + heart(40, 60, .7) + heart(168, 150, .6)) },
  { id: "lol", label: "Laughing", svg: blip("#fbbf24", `<path d="M64 92l14 8-14 8M136 92l-14 8 14 8"/><path d="M76 120h48q0 30-24 30t-24-30z" fill="${INK}"/>`,
    `<path d="M50 112q-8 14 0 18q8-4 0-18zM150 112q-8 14 0 18q8-4 0-18z" fill="#38bdf8"/><path d="M90 140q10 6 20 0" stroke="#fb7185" stroke-width="6" fill="none" stroke-linecap="round"/>`) },
  { id: "sad", label: "Sad", svg: blip("#60a5fa", `<path d="M66 82l18 6M134 82l-18 6"/>` + dotEyes + `<path d="M84 136q16-14 32 0"/>`,
    `<path d="M124 108q-8 16 0 22q8-6 0-22z" fill="#e0f2fe" stroke="#0284c7" stroke-width="3"/>`) },
  { id: "wow", label: "Wow", svg: blip("#a78bfa", `<circle cx="78" cy="94" r="12"/><circle cx="122" cy="94" r="12"/><ellipse cx="100" cy="134" rx="12" ry="15" fill="${INK}"/>`,
    `<path d="M36 50l10 12M28 78h14M164 50l-10 12M172 78h-14" stroke="#f59e0b" stroke-width="5" stroke-linecap="round"/>`) },
  { id: "thumbs", label: "Thumbs up", svg: blip("#34d399", happyEyes + `<path d="M84 124q16 12 32 0"/>` + cheeks,
    `<g transform="translate(142 118) rotate(-10)"><rect x="0" y="16" width="40" height="34" rx="10" fill="#fde68a" stroke="#fff" stroke-width="5"/><path d="M8 18c0-14 6-22 12-22s6 8 4 22" fill="#fde68a" stroke="#fff" stroke-width="5" stroke-linejoin="round"/><path d="M8 28h26M8 38h26" stroke="#d97706" stroke-width="3" stroke-linecap="round"/></g>`) },
  { id: "sleepy", label: "Sleepy", svg: blip("#818cf8", `<path d="M68 98q10 8 20 0M112 98q10 8 20 0"/><path d="M92 132h16"/>`,
    `<text x="150" y="58" font-family="system-ui,sans-serif" font-weight="800" font-size="28" fill="#4f46e5" stroke="#fff" stroke-width="5" paint-order="stroke">Z</text><text x="168" y="34" font-family="system-ui,sans-serif" font-weight="800" font-size="20" fill="#4f46e5" stroke="#fff" stroke-width="4" paint-order="stroke">z</text>`) },
  { id: "party", label: "Party", svg: blip("#fb923c", happyEyes + `<path d="M80 122q20 22 40 0z" fill="${INK}"/>` + cheeks,
    `<g stroke="#fff" stroke-width="5" stroke-linejoin="round"><path d="M80 36l20-34 20 34z" fill="#8b5cf6"/></g><path d="M88 22l24 0M84 30l32 0" stroke="#fde047" stroke-width="4"/><circle cx="100" cy="2" r="6" fill="#fde047"/><g stroke="none"><rect x="30" y="40" width="8" height="8" fill="#22d3ee" transform="rotate(20 34 44)"/><rect x="160" y="30" width="8" height="8" fill="#f43f5e" transform="rotate(-20 164 34)"/><circle cx="176" cy="90" r="5" fill="#a3e635"/><circle cx="22" cy="100" r="5" fill="#facc15"/><rect x="150" y="160" width="8" height="8" fill="#a78bfa"/></g>`) },
  { id: "angry", label: "Angry", svg: blip("#f87171", `<path d="M64 80l24 10M136 80l-24 10"/>` + dotEyes + `<path d="M82 138q18-12 36 0"/>`,
    `<path d="M156 40v18M147 49h18M170 30l8-8" stroke="#b91c1c" stroke-width="6" stroke-linecap="round"/>`) },
  { id: "cool", label: "Cool", svg: blip("#22d3ee", `<path d="M86 128q16 10 30-4"/>`,
    `<g fill="${INK}"><rect x="56" y="84" width="38" height="24" rx="10"/><rect x="106" y="84" width="38" height="24" rx="10"/><rect x="92" y="90" width="16" height="6"/></g><path d="M64 90l10 0" stroke="#fff" stroke-width="4" stroke-linecap="round" opacity=".7"/>`) },
  { id: "thanks", label: "Thanks", svg: blip("#a3e635", happyEyes + `<path d="M84 122q16 14 32 0"/>` + cheeks, label("Thanks!", "#4d7c0f")) },
  { id: "ok", label: "OK", svg: blip("#38bdf8", `<path d="M68 98q10-10 20 0"/><circle cx="122" cy="96" r="7" fill="${INK}" stroke="none"/><path d="M82 124q20 14 38-2"/>` + cheeks, label("OK", "#0369a1")) },
];

async function loadImage(src: string): Promise<HTMLImageElement> {
  const img = new Image();
  img.decoding = "async";
  img.src = src;
  await img.decode();
  return img;
}

async function canvasPng(draw: (ctx: CanvasRenderingContext2D, size: number) => void, size = 512): Promise<Blob> {
  const canvas = document.createElement("canvas");
  canvas.width = size; canvas.height = size;
  const ctx = canvas.getContext("2d");
  if (!ctx) throw new Error("Could not prepare the sticker.");
  draw(ctx, size);
  const blob = await new Promise<Blob | null>(resolve => canvas.toBlob(resolve, "image/png"));
  if (!blob) throw new Error("Could not prepare the sticker.");
  return blob;
}

export const svgDataUrl = (svg: string) => "data:image/svg+xml;charset=utf-8," + encodeURIComponent(svg);

/** A built-in sticker as a 512 px PNG. */
export async function builtinStickerPng(svg: string): Promise<Blob> {
  const img = await loadImage(svgDataUrl(svg));
  return canvasPng((ctx, size) => ctx.drawImage(img, 0, 0, size, size));
}

/**
 * A picked or imported file ready to upload as a sticker. Animated WebP
 * stickers within the size limits are kept as they are so they stay animated;
 * everything else becomes a PNG.
 */
export async function stickerUpload(file: File): Promise<{ blob: Blob; type: "image/webp" | "image/png" }> {
  if (file.size <= STICKER_MAX_BYTES) {
    const bytes = new Uint8Array(await file.arrayBuffer());
    if (isUploadableAnimatedWebp(bytes)) return { blob: new Blob([bytes], { type: "image/webp" }), type: "image/webp" };
  }
  return { blob: await pictureToSticker(file), type: "image/png" };
}

/** Any picture as a sticker: fitted into 512 px with a transparent margin. */
export async function pictureToSticker(file: File): Promise<Blob> {
  if (!/^image\/(png|jpeg|webp|gif)$/.test(file.type) || file.size > 20 * 1024 * 1024) throw new Error("Choose a JPG, PNG, WebP or GIF picture up to 20 MB.");
  const bitmap = await createImageBitmap(file);
  try {
    // Photos compress poorly as PNG: shrink until it fits the 1 MB limit.
    for (const side of [512, 384, 320]) {
      const blob = await canvasPng((ctx, size) => {
        const inner = size - Math.round(size * 0.05);
        const k = Math.min(inner / bitmap.width, inner / bitmap.height);
        const w = bitmap.width * k, h = bitmap.height * k;
        ctx.drawImage(bitmap, (size - w) / 2, (size - h) / 2, w, h);
      }, side);
      if (blob.size <= 900 * 1024) return blob;
    }
    throw new Error("This picture is too detailed for a sticker.");
  } finally {
    bitmap.close();
  }
}
