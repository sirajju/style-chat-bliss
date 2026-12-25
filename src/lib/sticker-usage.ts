/** Local, per-account sticker usage for the Recent and Most used rows.
 *
 * Kept apart from emoji history on purpose: entries are opaque sticker keys,
 * never message text, URLs or sticker bytes. Saved stickers use `s:<id>`,
 * built-in Blip stickers use `e:<id>`. Nothing here leaves the device and
 * every account's entries are removed on sign-out. */

export type StickerUse = { count: number; last: number };
export type StickerUsage = Record<string, StickerUse>;

export const MAX_STICKER_USAGE = 50;
export const STICKER_ROW_SIZE = 8;
export const SAVED_STICKER_PREFIX = "s:";
export const BUILTIN_STICKER_PREFIX = "e:";

const KEY_PATTERN = /^[se]:[A-Za-z0-9._-]{1,128}$/;
const USAGE_PREFIX = "bliss.sticker-usage.v1.";
const CONFIRM_PREFIX = "bliss.sticker-confirm.v1.";

export const savedStickerKey = (id: string) => SAVED_STICKER_PREFIX + id;
export const builtinStickerKey = (id: string) => BUILTIN_STICKER_PREFIX + id;
export const validStickerKey = (key: unknown): key is string => typeof key === "string" && KEY_PATTERN.test(key);

const byLast = (a: [string, StickerUse], b: [string, StickerUse]) => b[1].last - a[1].last || a[0].localeCompare(b[0]);
const byCount = (a: [string, StickerUse], b: [string, StickerUse]) => b[1].count - a[1].count || byLast(a, b);

function cap(entries: [string, StickerUse][]): StickerUsage {
  return Object.fromEntries(entries.sort(byLast).slice(0, MAX_STICKER_USAGE));
}

export function normalizeStickerUsage(value: unknown): StickerUsage {
  if (!value || typeof value !== "object" || Array.isArray(value)) return {};
  const entries: [string, StickerUse][] = [];
  // Bound work even for corrupt or oversized storage.
  for (const [key, raw] of Object.entries(value as Record<string, unknown>).slice(0, 512)) {
    if (!validStickerKey(key) || !raw || typeof raw !== "object") continue;
    const { count, last } = raw as Partial<StickerUse>;
    if (typeof count !== "number" || typeof last !== "number" || !Number.isFinite(count) || !Number.isFinite(last) || count < 1 || last < 0) continue;
    entries.push([key, { count: Math.min(Math.floor(count), 1_000_000), last: Math.floor(last) }]);
  }
  return cap(entries);
}

export function recordStickerUse(usage: StickerUsage, key: string, now = Date.now()): StickerUsage {
  if (!validStickerKey(key)) return usage;
  const previous = usage[key];
  const next: [string, StickerUse][] = Object.entries(usage).filter(([k]) => k !== key);
  next.push([key, { count: Math.min((previous?.count ?? 0) + 1, 1_000_000), last: Math.max(now, previous?.last ?? 0) }]);
  return cap(next);
}

/** Most recently sent first. */
export function recentStickers(usage: StickerUsage, limit = STICKER_ROW_SIZE): string[] {
  return Object.entries(usage).sort(byLast).slice(0, limit).map(([key]) => key);
}

/** Highest count first (ties: most recent), skipping keys already shown elsewhere. */
export function mostUsedStickers(usage: StickerUsage, limit = STICKER_ROW_SIZE, exclude: readonly string[] = []): string[] {
  const skip = new Set(exclude);
  return Object.entries(usage).filter(([key]) => !skip.has(key)).sort(byCount).slice(0, limit).map(([key]) => key);
}

/** Drop saved stickers that were deleted and built-ins that no longer exist. */
export function pruneStickerUsage(usage: StickerUsage, saved: ReadonlySet<string>, builtin: ReadonlySet<string>): StickerUsage {
  let changed = false;
  const kept: [string, StickerUse][] = [];
  for (const entry of Object.entries(usage)) {
    const [key] = entry;
    const id = key.slice(2);
    const keep = key.startsWith(SAVED_STICKER_PREFIX) ? saved.has(id) : builtin.has(id);
    if (keep) kept.push(entry); else changed = true;
  }
  return changed ? Object.fromEntries(kept) : usage;
}

export function removeStickerUse(usage: StickerUsage, key: string): StickerUsage {
  if (!(key in usage)) return usage;
  const next = { ...usage };
  delete next[key];
  return next;
}

const scope = (account: string | null) => account ? "account:" + encodeURIComponent(account) : "preview";
export const stickerUsageKey = (account: string | null) => USAGE_PREFIX + scope(account);
export const stickerConfirmKey = (account: string | null) => CONFIRM_PREFIX + scope(account);

export function parseStickerUsage(value: string | null): StickerUsage {
  try { return normalizeStickerUsage(JSON.parse(value && value.length <= 20000 ? value : "null")); }
  catch { return {}; }
}
export function readStickerUsage(account: string | null, storage?: Pick<Storage, "getItem">): StickerUsage {
  try { return parseStickerUsage((storage ?? localStorage).getItem(stickerUsageKey(account))); }
  catch { return {}; }
}
export function writeStickerUsage(account: string | null, usage: StickerUsage, storage?: Pick<Storage, "setItem">): boolean {
  try { (storage ?? localStorage).setItem(stickerUsageKey(account), JSON.stringify(normalizeStickerUsage(usage))); return true; }
  catch { return false; }
}

/** "Confirm stickers and GIFs before sending" — on unless switched off. */
export function readConfirmStickers(account: string | null, storage?: Pick<Storage, "getItem">): boolean {
  try { return (storage ?? localStorage).getItem(stickerConfirmKey(account)) !== "0"; }
  catch { return true; }
}
export function saveConfirmStickers(account: string | null, on: boolean, storage?: Pick<Storage, "setItem">): boolean {
  try { (storage ?? localStorage).setItem(stickerConfirmKey(account), on ? "1" : "0"); return true; }
  catch { return false; }
}

/** Sign-out: forget sticker usage for every account on this device. */
export function clearAllStickerUsage(storage?: Pick<Storage, "key" | "length" | "removeItem">) {
  try {
    const s = storage ?? localStorage;
    const keys: string[] = [];
    for (let i = 0; i < s.length; i++) { const k = s.key(i); if (k?.startsWith(USAGE_PREFIX)) keys.push(k); }
    for (const k of keys) s.removeItem(k);
  } catch { /* storage unavailable */ }
}
