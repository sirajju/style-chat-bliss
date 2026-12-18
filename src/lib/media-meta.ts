/**
 * Measures a file before upload: dimensions, a JPEG thumbnail (a video's
 * poster frame), a tiny blurred placeholder, duration and an audio waveform.
 * Everything runs in the sender's browser; the server only validates the
 * result. Any failure just means the message shows without that detail.
 */
export interface MediaMeta {
  width?: number;
  height?: number;
  duration?: number; // milliseconds
  thumb?: Blob;
  placeholder?: string; // base64 JPEG, no data: prefix
  waveform?: string; // base64url bar heights
}

const THUMB_SIDE = 480;
const PLACEHOLDER_SIDE = 20;
const WAVEFORM_BARS = 64;
const MAX_DECODE_BYTES = 12 * 1024 * 1024;

function withTimeout<T>(work: Promise<T>, ms: number): Promise<T> {
  return new Promise((resolve, reject) => {
    const timer = window.setTimeout(() => reject(new Error("timeout")), ms);
    work.then(v => { window.clearTimeout(timer); resolve(v); }, e => { window.clearTimeout(timer); reject(e); });
  });
}

function scaled(source: CanvasImageSource, width: number, height: number, side: number) {
  const k = Math.min(1, side / Math.max(width, height));
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(width * k));
  canvas.height = Math.max(1, Math.round(height * k));
  const ctx = canvas.getContext("2d");
  if (!ctx) throw new Error("no canvas");
  ctx.fillStyle = "#fff"; // transparent PNGs become white, not black, as JPEG
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.drawImage(source, 0, 0, canvas.width, canvas.height);
  return canvas;
}

const toJpeg = (canvas: HTMLCanvasElement, quality: number) =>
  new Promise<Blob>((resolve, reject) => canvas.toBlob(b => (b ? resolve(b) : reject(new Error("encode"))), "image/jpeg", quality));

async function previews(source: CanvasImageSource, width: number, height: number): Promise<MediaMeta> {
  const meta: MediaMeta = { width, height };
  const thumb = await toJpeg(scaled(source, width, height, THUMB_SIDE), 0.72);
  if (thumb.size <= 240 * 1024) meta.thumb = thumb;
  for (const quality of [0.5, 0.3]) {
    const data = scaled(source, width, height, PLACEHOLDER_SIDE).toDataURL("image/jpeg", quality).split(",")[1];
    if (data && data.length <= 2000) { meta.placeholder = data; break; }
  }
  return meta;
}

async function describeImage(file: File): Promise<MediaMeta> {
  const bitmap = await createImageBitmap(file);
  try {
    return await previews(bitmap, bitmap.width, bitmap.height);
  } finally {
    bitmap.close();
  }
}

async function describeVideo(file: File): Promise<MediaMeta> {
  const url = URL.createObjectURL(file);
  const video = document.createElement("video");
  video.muted = true;
  video.playsInline = true;
  video.preload = "metadata";
  try {
    await new Promise<void>((resolve, reject) => {
      video.onloadedmetadata = () => resolve();
      video.onerror = () => reject(new Error("video"));
      video.src = url;
    });
    const duration = Number.isFinite(video.duration) ? Math.round(video.duration * 1000) : undefined;
    if (!video.videoWidth || !video.videoHeight) return { duration }; // audio-only container
    await new Promise<void>((resolve, reject) => {
      video.onseeked = () => resolve();
      video.onerror = () => reject(new Error("seek"));
      video.currentTime = Math.min(1, (video.duration || 0) / 10);
    });
    return { ...(await previews(video, video.videoWidth, video.videoHeight)), duration };
  } finally {
    video.removeAttribute("src");
    video.load();
    URL.revokeObjectURL(url);
  }
}

async function describeAudio(file: File): Promise<MediaMeta> {
  if (file.size > MAX_DECODE_BYTES) return {};
  const AudioCtx = window.AudioContext || (window as unknown as { webkitAudioContext?: typeof AudioContext }).webkitAudioContext;
  if (!AudioCtx) return {};
  const ctx = new AudioCtx();
  try {
    const buffer = await ctx.decodeAudioData(await file.arrayBuffer());
    const data = buffer.getChannelData(0);
    const step = Math.max(1, Math.floor(data.length / WAVEFORM_BARS));
    const bars: number[] = [];
    for (let i = 0; i < WAVEFORM_BARS && i * step < data.length; i++) {
      let sum = 0;
      for (let j = i * step; j < Math.min(data.length, (i + 1) * step); j++) sum += data[j] * data[j];
      bars.push(Math.sqrt(sum / step));
    }
    const peak = Math.max(...bars, 1e-6);
    const bytes = bars.map(v => Math.max(8, Math.round((v / peak) * 255)));
    const waveform = btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
    return { duration: Math.round(buffer.duration * 1000) || undefined, waveform };
  } finally {
    void ctx.close();
  }
}

export async function describeMedia(file: File): Promise<MediaMeta> {
  const type = file.type.split(";")[0];
  try {
    if (/^image\/(png|jpeg|gif|webp)$/.test(type)) return await withTimeout(describeImage(file), 10000);
    if (type.startsWith("video/")) return await withTimeout(describeVideo(file), 10000);
    if (type.startsWith("audio/")) return await withTimeout(describeAudio(file), 10000);
  } catch {
    /* send without previews */
  }
  return {};
}

/** Query parameters for the upload request, excluding the thumbnail id. */
export function metaParams(meta: MediaMeta): Record<string, string> {
  const p: Record<string, string> = {};
  if (meta.width && meta.height) { p.w = String(Math.round(meta.width)); p.h = String(Math.round(meta.height)); }
  if (meta.duration && meta.duration > 0) p.duration = String(Math.min(meta.duration, 86_400_000));
  if (meta.placeholder) p.placeholder = meta.placeholder;
  if (meta.waveform) p.waveform = meta.waveform;
  return p;
}
