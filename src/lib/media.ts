import type { Message } from "@/pages/Index";

export type Attachment = NonNullable<Message["attachment"]>;
export type MediaKind = "image" | "video" | "audio" | "document";

import { API_BASE } from "./api-base.ts";
import { withAccount } from "./accounts.ts";

/** URL of an attachment for inline display (cookie-authenticated, same origin). */
export function mediaUrl(chatId: string, messageId: string, thumb = false) {
  return withAccount(`${API_BASE}/chats/${encodeURIComponent(chatId)}/messages/${encodeURIComponent(messageId)}/media${thumb ? "?thumb=1" : ""}`);
}

/** How an attachment renders. The server decides what may be shown inline. */
export function mediaKind(a: Attachment): MediaKind {
  const mime = a.mime || "";
  if (!a.inline) return "document";
  if (mime.startsWith("image/")) return "image";
  if (mime.startsWith("video/") && a.width) return "video";
  if (mime.startsWith("audio/") || mime === "application/ogg" || mime === "video/webm") return "audio";
  return mime.startsWith("video/") ? "video" : "document";
}

export const isVisual = (m: Message) => !!m.attachment && !m.deleted && !m.attachment.kind && !m.attachment.viewOnce && ["image", "video"].includes(mediaKind(m.attachment));

/** Legacy plain uploads put a generated file label in text; it is not a
 * caption. Encrypted caption text is recovered from the same file envelope. */
export function attachmentCaption(message: Message): string {
  const attachment = message.attachment;
  if (!attachment || message.deleted || message.e2eeError || attachment.viewOnce || attachment.kind) return "";
  if (!attachment.encrypted && !message.encrypted && message.text === "Attachment: " + attachment.name) return "";
  return message.text.trim();
}

export function formatSize(bytes: number) {
  if (bytes >= 1048576) return (bytes / 1048576).toFixed(1) + " MB";
  return Math.max(1, Math.ceil(bytes / 1024)) + " KB";
}

export function formatDuration(ms?: number) {
  if (!ms || !Number.isFinite(ms)) return "0:00";
  const total = Math.round(ms / 1000);
  const h = Math.floor(total / 3600), m = Math.floor((total % 3600) / 60), s = total % 60;
  return (h ? h + ":" + String(m).padStart(2, "0") : String(m)) + ":" + String(s).padStart(2, "0");
}

/** Waveform bar heights (0–1) from the base64url value stored with a voice note. */
export function decodeWaveform(value?: string): number[] {
  if (!value) return [];
  try {
    const raw = atob(value.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((value.length + 3) % 4));
    return Array.from(raw, c => c.charCodeAt(0) / 255);
  } catch {
    return [];
  }
}

/** Display box for a photo or video: true aspect ratio, clamped like WhatsApp. */
export function tileSize(a: Attachment, maxWidth = 280, maxHeight = 340) {
  const ratio = a.width && a.height ? Math.min(2, Math.max(0.5, a.width / a.height)) : 4 / 3;
  let width = maxWidth, height = width / ratio;
  if (height > maxHeight) { height = maxHeight; width = height * ratio; }
  return { width: Math.round(width), height: Math.round(height) };
}

export const LINK_PATTERN = /https?:\/\/[^\s<>"'`]+/gi;

/** Splits text into plain and link parts; links lose trailing punctuation. */
export function linkify(text: string): { text: string; href?: string }[] {
  const parts: { text: string; href?: string }[] = [];
  let last = 0;
  for (const match of text.matchAll(LINK_PATTERN)) {
    let url = match[0];
    while (/[.,!?:;'"\]}>]$/.test(url) || (url.endsWith(")") && (url.match(/\(/g) || []).length < (url.match(/\)/g) || []).length)) url = url.slice(0, -1);
    const start = match.index ?? 0;
    if (start > last) parts.push({ text: text.slice(last, start) });
    parts.push({ text: url, href: url });
    last = start + url.length;
  }
  if (last < text.length) parts.push({ text: text.slice(last) });
  return parts;
}

/** Remembers which voice notes this browser has played. */
const PLAYED_KEY = "bliss.played";
export function wasPlayed(id: string) {
  try { return (JSON.parse(localStorage.getItem(PLAYED_KEY) || "[]") as string[]).includes(id); } catch { return false; }
}
export function markPlayed(id: string) {
  try {
    const list = (JSON.parse(localStorage.getItem(PLAYED_KEY) || "[]") as string[]).filter(x => x !== id);
    list.push(id);
    localStorage.setItem(PLAYED_KEY, JSON.stringify(list.slice(-500)));
  } catch { /* storage unavailable */ }
}

/** Whether text contains a web link (non-global, so safe to call repeatedly). */
export const hasLink = (text: string) => /https?:\/\/[^\s<>"'`]/i.test(text);

/** Own messages may be deleted for everyone up to 60 hours after sending. */
export function canDeleteMessageForEveryone(message: Message, now = Date.now() / 1000) {
  return message.isOwn && !message.deleted && (message.sentAt === undefined || now - message.sentAt < 60 * 3600);
}
