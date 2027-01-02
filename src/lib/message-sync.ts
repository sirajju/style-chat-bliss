/** Pure helpers for keeping every chat's messages on this browser (GET /sync/messages). */

/** The fields these helpers need; the app's Message satisfies it. */
export type SyncedRow = { id: string; timestamp: string; sentAt?: number; expiresAt?: number; system?: string };

export const SYNC_PAGE = 500;
/** Asks the open history to render back far enough to show a message ({ id }). */
export const REVEAL_MESSAGE = "bliss:reveal-message";
/** On a reload, a catch-up bigger than this covers the app with the progress screen. */
export const BLOCKING_CATCH_UP = 300;

/** Message ids are decimal integers; compare them numerically, falling back to text. */
export function compareIds(a: string, b: string): number {
  if (a === b) return 0;
  if (/^\d+$/.test(a) && /^\d+$/.test(b)) return a.length !== b.length ? a.length - b.length : a < b ? -1 : 1;
  return a < b ? -1 : 1;
}

export const timeLabel = (value: number | string) =>
  typeof value === "number" ? value ? new Date(value * 1000).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" }) : "" : value;

/** A server row (timestamp in Unix seconds) as the app keeps it: raw time in sentAt, a label in timestamp. */
export function mapServerRow<T extends { timestamp: number | string }>(row: T, label = timeLabel): Omit<T, "timestamp"> & { timestamp: string; sentAt?: number } {
  const sentAt = typeof row.timestamp === "number" ? row.timestamp : undefined;
  return { ...row, sentAt, timestamp: label(row.timestamp) };
}

/** 0..1 for the progress bar; nothing left means done. */
export function syncProgress(downloaded: number, remaining: number): number {
  const total = downloaded + Math.max(0, remaining);
  return total > 0 ? Math.min(1, downloaded / total) : 1;
}

export const progressPercent = (downloaded: number, remaining: number) => Math.floor(syncProgress(downloaded, remaining) * 100);

/** A reload shows stored messages at once; only a large catch-up blocks the screen. */
export const blocksCatchUp = (firstPage: number, remaining: number) => firstPage + remaining > BLOCKING_CATCH_UP;

/** Groups synced rows by their chat, keeping server order (oldest first within a chat). */
export function groupByChat<T extends { chat?: unknown }>(rows: T[]): Map<string, Omit<T, "chat">[]> {
  const out = new Map<string, Omit<T, "chat">[]>();
  for (const { chat, ...row } of rows) {
    if (typeof chat !== "string" || !chat) continue;
    const list = out.get(chat);
    if (list) list.push(row);
    else out.set(chat, [row]);
  }
  return out;
}

const sorted = <T extends SyncedRow>(list: T[]) => list.sort((a, b) => compareIds(a.id, b.id));

/** Inserts or replaces rows by id; the result is ordered by id. Returns `list` itself when nothing was given. */
export function upsertRows<T extends SyncedRow>(list: readonly T[], rows: readonly T[]): T[] {
  if (!rows.length) return list as T[];
  const last = list.at(-1);
  // Common case: rows newer than everything held.
  if (!last || rows.every(r => compareIds(r.id, last.id) > 0)) {
    const fresh = [...new Map(rows.map(r => [r.id, r])).values()];
    return [...list, ...sorted(fresh)];
  }
  const byId = new Map(list.map(m => [m.id, m]));
  for (const row of rows) byId.set(row.id, row);
  return sorted([...byId.values()]);
}

export function removeRows<T extends SyncedRow>(list: readonly T[], ids: Iterable<string>): T[] {
  const drop = new Set(ids);
  return drop.size && list.some(m => drop.has(m.id)) ? list.filter(m => !drop.has(m.id)) : list as T[];
}

/**
 * Merges the newest page(s) of a chat over what is held locally. Page rows win (status, edits,
 * deletes). A held row inside the page's id range that the server no longer returns was hidden
 * or expired and is dropped. Rows newer than both the page and what was held when the request
 * started (live arrivals) and rows older than the page are kept, unless the page reached the
 * start of the chat (`complete`), when older held rows are gone too (e.g. a cleared chat).
 */
export function mergeNewestPage<T extends SyncedRow>(local: readonly T[], page: readonly T[], options: { complete: boolean; heldNewest?: string }): { list: T[]; dropped: string[] } {
  const returned = new Set(page.map(m => m.id));
  let upper = page.at(-1)?.id;
  if (options.heldNewest && (!upper || compareIds(options.heldNewest, upper) > 0)) upper = options.heldNewest;
  const lower = options.complete ? undefined : page[0]?.id;
  const dropped: string[] = [];
  if (upper && (options.complete || lower)) {
    for (const m of local) {
      if (returned.has(m.id)) continue;
      if (compareIds(m.id, upper) > 0) continue;
      if (lower && compareIds(m.id, lower) < 0) continue;
      dropped.push(m.id);
    }
  }
  return { list: upsertRows(removeRows(local, dropped), page as T[]), dropped };
}

/** Disappearing messages whose time is up. */
export function expiredIds(list: readonly SyncedRow[], now: number): string[] {
  return list.filter(m => m.expiresAt && m.expiresAt <= now).map(m => m.id);
}

export type MessageOp = "new" | "edit" | "delete" | "restore" | "hide" | "react";

/** Applies one live message event to a chat's history; null when it carries nothing to apply. */
export function applyMessageEvent<T extends SyncedRow>(list: readonly T[], event: { op: MessageOp; id: string; message?: T }): { list: T[]; put?: T; drop?: string } | null {
  if (event.op === "hide") return { list: removeRows(list, [event.id]), drop: event.id };
  const m = event.message;
  if (!m || m.id !== event.id) return null;
  return { list: upsertRows(list, [m]), put: m };
}

/** How far one's own messages in a chat got: everyone has those up to `delivered`, and read those up to `read`. */
export type ReceiptEvent = { chat: string; delivered: string; read: string };

export function parseReceipt(data: unknown): ReceiptEvent | null {
  const x = data as Partial<ReceiptEvent> | null;
  return x && typeof x === "object" && typeof x.chat === "string" && x.chat && [x.delivered, x.read].every(v => typeof v === "string" && /^\d+$/.test(v)) ? x as ReceiptEvent : null;
}

/** Moves the ticks of one's own messages on, never back. Returns `list` itself when nothing changes. */
export function applyReceipt<T extends SyncedRow & { isOwn?: boolean; status?: string; deleted?: boolean }>(list: readonly T[], receipt: ReceiptEvent): { list: T[]; put: T[] } {
  const put: T[] = [];
  const next = list.map(m => {
    if (!m.isOwn || m.deleted || (m.status !== "sent" && m.status !== "delivered") || !/^\d+$/.test(m.id)) return m;
    const status = compareIds(m.id, receipt.read) <= 0 ? "read" : compareIds(m.id, receipt.delivered) <= 0 ? "delivered" : m.status;
    if (status === m.status) return m;
    const moved = { ...m, status };
    put.push(moved);
    return moved;
  });
  return put.length ? { list: next, put } : { list: list as T[], put };
}

/** Runs `work` over items with at most `limit` running at once. */
export async function eachLimited<T>(items: readonly T[], limit: number, work: (item: T) => Promise<void>): Promise<void> {
  let next = 0;
  const lane = async () => { while (next < items.length) await work(items[next++]); };
  await Promise.all(Array.from({ length: Math.min(limit, items.length) }, lane));
}

export type SyncPage<R> = { messages: R[]; next: string; remaining: number; done: boolean };

/** Validates a /sync/messages answer. */
export function parseSyncPage<R = Record<string, unknown>>(data: unknown): SyncPage<R> | null {
  if (!data || typeof data !== "object") return null;
  const { messages, next, remaining, done } = data as Record<string, unknown>;
  if (!Array.isArray(messages) || typeof next !== "string" || !/^\d+$/.test(next) || typeof done !== "boolean") return null;
  const left = typeof remaining === "number" && Number.isFinite(remaining) ? Math.max(0, remaining) : 0;
  return { messages: messages.filter(m => m && typeof m === "object" && typeof m.id === "string" && typeof m.chat === "string") as R[], next, remaining: left, done };
}
