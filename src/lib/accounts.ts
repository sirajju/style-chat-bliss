/**
 * Several accounts in one browser (N58 §5). The server keeps one session cookie
 * per slot (bliss_session, bliss_session_1 … _4); a request picks its slot with
 * the `X-Bliss-Account` header, or `bliss_account` in the URL for <img>,
 * <video>, EventSource and downloads. Missing means slot 0.
 *
 * The active slot is fixed for the life of the page: switching accounts writes
 * the new slot and reloads, so no state of the previous account can render.
 */
import axios from "axios";

export const ACCOUNTS_KEY = "bliss:accounts";
export const ACTIVE_ACCOUNT_KEY = "bliss:active-account";
export const MAX_ACCOUNTS = 5;
export const ACCOUNT_HEADER = "X-Bliss-Account";
export const ACCOUNT_PARAM = "bliss_account";

export type AccountEntry = { slot: number; id: string; name: string; email: string };

export const validSlot = (v: unknown): v is number => Number.isInteger(v) && (v as number) >= 0 && (v as number) < MAX_ACCOUNTS;
const text = (v: unknown, max: number) => typeof v === "string" ? v.slice(0, max) : "";

/** Validated list, one entry per slot and per user, ordered by slot. */
export function parseAccounts(raw: unknown): AccountEntry[] {
  let value = raw;
  if (typeof raw === "string") { try { value = JSON.parse(raw); } catch { return []; } }
  if (!Array.isArray(value)) return [];
  const out: AccountEntry[] = [];
  for (const item of value.slice(0, 20)) {
    if (!item || typeof item !== "object") continue;
    const { slot, id } = item as Record<string, unknown>;
    if (!validSlot(slot) || typeof id !== "string" || !id || id.length > 128) continue;
    if (out.some(a => a.slot === slot || a.id === id)) continue;
    out.push({ slot, id, name: text((item as Record<string, unknown>).name, 200), email: text((item as Record<string, unknown>).email, 254) });
  }
  return out.sort((a, b) => a.slot - b.slot);
}

/** The lowest slot no signed-in account uses, or null when all five are taken. */
export function freeSlot(list: readonly Pick<AccountEntry, "slot">[]): number | null {
  for (let slot = 0; slot < MAX_ACCOUNTS; slot++) if (!list.some(a => a.slot === slot)) return slot;
  return null;
}

/** Records the account signed in on a slot. When the same user is already
 * signed in on another slot, that slot is reported and the list is unchanged. */
export function upsertAccount(list: readonly AccountEntry[], entry: AccountEntry): { list: AccountEntry[]; duplicateOf?: number } {
  const other = list.find(a => a.id === entry.id && a.slot !== entry.slot);
  if (other) return { list: [...list], duplicateOf: other.slot };
  return { list: parseAccounts([...list.filter(a => a.slot !== entry.slot), entry]) };
}

export const removeAccount = (list: readonly AccountEntry[], slot: number) => list.filter(a => a.slot !== slot);

/** Where to go after the active slot signs out: another signed-in account, else sign-in. */
export function slotAfterSignOut(list: readonly AccountEntry[], removed: number): number | null {
  return list.find(a => a.slot !== removed)?.slot ?? null;
}

/** Adds `bliss_account=<slot>` to a URL for slots other than 0. */
export function withAccount(url: string, slot: number = ACTIVE_SLOT): string {
  if (!slot || !validSlot(slot) || !url || url.startsWith("data:") || url.startsWith("blob:")) return url;
  const hash = url.indexOf("#");
  const base = hash >= 0 ? url.slice(0, hash) : url, tail = hash >= 0 ? url.slice(hash) : "";
  if (new RegExp(`[?&]${ACCOUNT_PARAM}=`).test(base)) return url;
  return `${base}${base.includes("?") ? "&" : "?"}${ACCOUNT_PARAM}=${slot}${tail}`;
}

/** Request headers selecting the slot (none for slot 0, which stays unchanged on the wire). */
export const accountHeaders = (slot: number = ACTIVE_SLOT): Record<string, string> => slot && validSlot(slot) ? { [ACCOUNT_HEADER]: String(slot) } : {};

// ---- storage ----

const session = (): Storage | undefined => { try { return globalThis.sessionStorage; } catch { return undefined; } };
const local = (): Storage | undefined => { try { return globalThis.localStorage; } catch { return undefined; } };

/** This tab's slot first (two tabs may use different accounts), else the last one used. */
export function readActiveSlot(tab = session(), shared = local()): number {
  for (const s of [tab, shared]) {
    try {
      const raw = s?.getItem(ACTIVE_ACCOUNT_KEY);
      if (raw !== null && raw !== undefined && raw !== "") { const n = Number(raw); if (validSlot(n)) return n; }
    } catch { /* storage disabled */ }
  }
  return 0;
}

export function readAccounts(storage = local()): AccountEntry[] {
  try { return parseAccounts(storage?.getItem(ACCOUNTS_KEY) ?? "[]"); } catch { return []; }
}
export function writeAccounts(list: readonly AccountEntry[], storage = local()) {
  try { storage?.setItem(ACCOUNTS_KEY, JSON.stringify(parseAccounts(list))); } catch { /* storage disabled: the list is rebuilt on sign-in */ }
}

/** The slot every request of this page uses. */
export const ACTIVE_SLOT: number = readActiveSlot();

/** Remembers the slot and reloads into it (never renders two accounts' data). */
export function switchToSlot(slot: number, path = "/chat") {
  if (!validSlot(slot)) return;
  try { session()?.setItem(ACTIVE_ACCOUNT_KEY, String(slot)); } catch { /* reload still uses localStorage */ }
  try { local()?.setItem(ACTIVE_ACCOUNT_KEY, String(slot)); } catch { /* best effort */ }
  window.location.assign(path);
}

/** Slot the "Add account" flow came from, so sign-in can offer a way back. */
export const ADD_ACCOUNT_RETURN_KEY = "bliss:add-account-return";

// ---- transport ----

let installed = false;
/** Sends the active slot with every API request: Axios instances (created after
 * this runs, since every client imports the API base first) and window.fetch. */
export function installAccountTransport(apiBase: string, slot = ACTIVE_SLOT) {
  if (installed || typeof window === "undefined" || !slot) return;
  installed = true;
  axios.defaults.headers.common[ACCOUNT_HEADER] = String(slot);
  const absoluteBase = new URL(apiBase, window.location.href).href.replace(/\/+$/, "");
  const original = window.fetch.bind(window);
  window.fetch = (input: RequestInfo | URL, init?: RequestInit) => {
    try {
      const url = typeof input === "string" ? input : input instanceof URL ? input.href : input.url;
      const absolute = new URL(url, window.location.href).href;
      if (absolute === absoluteBase || absolute.startsWith(absoluteBase + "/") || absolute.startsWith(absoluteBase + "?")) {
        const headers = new Headers(init?.headers ?? (input instanceof Request ? input.headers : undefined));
        if (!headers.has(ACCOUNT_HEADER)) headers.set(ACCOUNT_HEADER, String(slot));
        return original(input, { ...init, headers });
      }
    } catch { /* fall through unchanged */ }
    return original(input, init);
  };
}

/** A one-time notice shown after the page reloads into another account. */
export const ACCOUNT_NOTICE_KEY = "bliss:account-notice";
