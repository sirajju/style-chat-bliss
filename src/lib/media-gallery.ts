/**
 * P2.5 — Advanced media gallery filtering, sorting, and pagination.
 * Pure helpers with explicit safety exclusions: deleted, errored, sticker/gif
 * metadata items, and view-once items are never included in the gallery.
 */

export type GalleryMediaType = "all" | "image" | "video" | "audio" | "document";

export type GalleryAttachment = {
  name: string;
  mime?: string;
  size?: number;
  width?: number;
  height?: number;
  duration?: number;
  inline?: boolean;
  viewOnce?: boolean;
  kind?: string;
};

export type GallerySourceMessage = {
  id: string;
  text: string;
  sentAt?: number;
  deleted?: boolean;
  e2eeError?: boolean;
  attachment?: GalleryAttachment;
};

export type GalleryItem = {
  messageId: string;
  name: string;
  caption: string;
  type: Exclude<GalleryMediaType, "all">;
  mime: string;
  size: number;
  sentAt: number;
  duration?: number;
  width?: number;
  height?: number;
};

export type GalleryFilter = {
  type?: GalleryMediaType;
  query?: string;
  /** YYYY-MM-DD inclusive start in local calendar time. */
  fromDate?: string;
  /** YYYY-MM-DD inclusive end in local calendar time. */
  toDate?: string;
};

export type GalleryPage<T> = {
  items: T[];
  page: number;
  pageSize: number;
  totalItems: number;
  totalPages: number;
};

export function classifyGalleryType(a: GalleryAttachment): Exclude<GalleryMediaType, "all"> {
  const mime = (a.mime || "").toLowerCase();
  if (!a.inline) return "document";
  if (mime.startsWith("image/")) return "image";
  if (mime.startsWith("video/") && a.width) return "video";
  if (mime.startsWith("audio/") || mime === "application/ogg" || mime === "video/webm") return "audio";
  return mime.startsWith("video/") ? "video" : "document";
}

function parseLocalDayBoundary(dateStr: string | undefined, endOfDay: boolean): number | null {
  if (!dateStr) return null;
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(dateStr.trim());
  if (!m) return null;
  const year = Number(m[1]);
  const month = Number(m[2]) - 1;
  const day = Number(m[3]);
  const d = endOfDay
    ? new Date(year, month, day, 23, 59, 59, 999)
    : new Date(year, month, day, 0, 0, 0, 0);
  if (Number.isNaN(d.getTime()) || d.getFullYear() !== year || d.getMonth() !== month || d.getDate() !== day) {
    return null;
  }
  return Math.floor(d.getTime() / 1000);
}

/** Extracts safe, non-view-once gallery items ordered newest first. */
export function buildGalleryItems(messages: GallerySourceMessage[]): GalleryItem[] {
  const out: GalleryItem[] = [];
  for (const m of messages) {
    const a = m.attachment;
    if (!a || m.deleted || m.e2eeError || a.viewOnce || a.kind) continue;
    const type = classifyGalleryType(a);
    const caption = m.text === `Attachment: ${a.name}` ? "" : (m.text || "").trim();
    out.push({
      messageId: m.id,
      name: a.name || "file",
      caption,
      type,
      mime: a.mime || "",
      size: typeof a.size === "number" && Number.isFinite(a.size) ? a.size : 0,
      sentAt: typeof m.sentAt === "number" && Number.isFinite(m.sentAt) ? m.sentAt : 0,
      duration: a.duration,
      width: a.width,
      height: a.height,
    });
  }
  out.sort((a, b) => b.sentAt - a.sentAt || b.messageId.localeCompare(a.messageId));
  return out;
}

export function filterGalleryItems(items: GalleryItem[], filter: GalleryFilter): GalleryItem[] {
  const type = filter.type && filter.type !== "all" ? filter.type : null;
  const q = (filter.query || "").trim().toLowerCase();
  const fromSec = parseLocalDayBoundary(filter.fromDate, false);
  const toSec = parseLocalDayBoundary(filter.toDate, true);
  return items.filter(item => {
    if (type && item.type !== type) return false;
    if (q) {
      const hay = `${item.name} ${item.caption}`.toLowerCase();
      if (!hay.includes(q)) return false;
    }
    if (fromSec !== null && (item.sentAt <= 0 || item.sentAt < fromSec)) return false;
    if (toSec !== null && (item.sentAt <= 0 || item.sentAt > toSec)) return false;
    return true;
  });
}

export function paginateGallery<T>(items: T[], page: number, pageSize = 24): GalleryPage<T> {
  const safeSize = Math.max(1, Math.min(100, Math.floor(pageSize)));
  const totalItems = items.length;
  const totalPages = Math.max(1, Math.ceil(totalItems / safeSize));
  const safePage = Math.max(1, Math.min(totalPages, Math.floor(page) || 1));
  const start = (safePage - 1) * safeSize;
  return {
    items: items.slice(start, start + safeSize),
    page: safePage,
    pageSize: safeSize,
    totalItems,
    totalPages,
  };
}
