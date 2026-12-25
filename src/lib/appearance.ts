import type { Accent, Wallpaper } from "@/contexts/ThemeContext";

import { API_BASE } from "./api-base.ts";
import { withAccount } from "./accounts.ts";

export const ACCENTS: { id: Accent; label: string; swatch: string }[] = [
  { id: "emerald", label: "Emerald", swatch: "#0f766e" },
  { id: "blue", label: "Ocean", swatch: "#0369a1" },
  { id: "violet", label: "Violet", swatch: "#7e22ce" },
  { id: "rose", label: "Rose", swatch: "#be185d" },
  { id: "amber", label: "Sunset", swatch: "#c2410c" },
  { id: "slate", label: "Graphite", swatch: "#374151" },
];

export const WALLPAPER_COLORS = [
  "#e9e4dc", "#d7e9e4", "#dbe6f4", "#e8e0f3", "#f4dfe4", "#f6e7cf",
  "#cfd8dc", "#1f2c33", "#0f3d3e", "#1b2a4a", "#3b1f3f", "#2b2b2b",
];

export const GRADIENTS: Record<string, string> = {
  g1: "linear-gradient(160deg, #a8edea 0%, #fed6e3 100%)",
  g2: "linear-gradient(160deg, #d4fc79 0%, #96e6a1 100%)",
  g3: "linear-gradient(160deg, #84fab0 0%, #8fd3f4 100%)",
  g4: "linear-gradient(160deg, #fbc2eb 0%, #a6c1ee 100%)",
  g5: "linear-gradient(160deg, #fddb92 0%, #d1fdff 100%)",
  g6: "linear-gradient(160deg, #0f2027 0%, #203a43 50%, #2c5364 100%)",
  g7: "linear-gradient(160deg, #232526 0%, #414345 100%)",
  g8: "linear-gradient(160deg, #42275a 0%, #734b6d 100%)",
};

export const wallpaperUrl = (id: string) => withAccount(`${API_BASE}/appearance/wallpapers/${encodeURIComponent(id)}`);

export function wallpaperFor(chatWallpapers: Record<string, Wallpaper> | undefined, fallback: Wallpaper, chatId?: string): Wallpaper {
  return (chatId && chatWallpapers?.[chatId]) || fallback;
}

/** Light backgrounds keep dark text readable; used to pick the preview text colour. */
export function isLightColor(hex: string) {
  const n = parseInt(hex.slice(1), 16);
  const [r, g, b] = [(n >> 16) & 255, (n >> 8) & 255, n & 255];
  return 0.299 * r + 0.587 * g + 0.114 * b > 150;
}

/** Shrinks a chosen picture to at most 2048 px and re-encodes it as JPEG for upload. */
export async function prepareWallpaper(file: File): Promise<Blob> {
  if (!/^image\/(png|jpeg|webp)$/.test(file.type) || file.size > 25 * 1024 * 1024) throw new Error("Choose a JPG, PNG or WebP image up to 25 MB.");
  const bitmap = await createImageBitmap(file);
  try {
    const k = Math.min(1, 2048 / Math.max(bitmap.width, bitmap.height));
    const w = Math.max(64, Math.round(bitmap.width * k)), h = Math.max(64, Math.round(bitmap.height * k));
    if (w * h > 5_000_000) throw new Error("This picture is too large.");
    const canvas = document.createElement("canvas");
    canvas.width = w; canvas.height = h;
    const ctx = canvas.getContext("2d");
    if (!ctx) throw new Error("Could not prepare the picture.");
    ctx.drawImage(bitmap, 0, 0, w, h);
    for (const quality of [0.85, 0.75, 0.6]) {
      const blob = await new Promise<Blob | null>(resolve => canvas.toBlob(resolve, "image/jpeg", quality));
      if (blob && blob.size <= 3 * 1024 * 1024) return blob;
    }
    throw new Error("This picture is too large.");
  } finally {
    bitmap.close();
  }
}
