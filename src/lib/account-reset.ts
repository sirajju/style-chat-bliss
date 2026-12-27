/** Reset account (N58 §6): the server keeps the sign-in and wipes everything
 * else; this browser then forgets that account's local data. Device keys stay. */
import { clearAccountDrafts } from "./chat-drafts.ts";
import { clearSearchIndex } from "./local-search.ts";
import { clearMessageStore } from "./message-store.ts";
import { stickerUsageKey } from "./sticker-usage.ts";
import { emojiHistoryKey } from "./emoji-history.ts";

export const RESET_CONFIRM_WORD = "RESET";
/** Read once by the chat list after the reload. */
export const RESET_NOTICE_KEY = "bliss:account-reset";
export const RESET_NOTICE = "Your account was reset";

export type ResetOutcome = { ok: true } | { ok: false; message: string; field?: "password" | "confirm" };

export const resetReady = (password: string, confirm: string) => password.length > 0 && confirm.trim() === RESET_CONFIRM_WORD;

/** Maps the server's answer to what the page shows. */
export function resetOutcome(status: number, code?: string): ResetOutcome {
  if (status === 204 || status === 200) return { ok: true };
  if (status === 403 && code === "WRONG_PASSWORD") return { ok: false, field: "password", message: "That password isn't right." };
  // Server codes: 400 CONFIRM_REQUIRED, 403 WRONG_PASSWORD, 429 TRY_AGAIN_LATER.
  if (status === 400 && (code === "CONFIRM_REQUIRED" || code === "INVALID_JSON")) return { ok: false, field: "confirm", message: `Type ${RESET_CONFIRM_WORD} to confirm.` };
  if (status === 400 && code === "INVALID_ACCOUNT_SLOT") return { ok: false, message: "This account isn't signed in on this browser any more. Switch accounts and try again." };
  if (status === 429 || code === "TRY_AGAIN_LATER") return { ok: false, message: "Too many attempts. Wait a few minutes and try again." };
  if (status === 401) return { ok: false, message: "Your session ended. Sign in again." };
  if (status === 0) return { ok: false, message: "Couldn't reach Bliss. Check your connection and try again." };
  return { ok: false, message: "Couldn't reset your account. Nothing was changed; try again." };
}

/** localStorage keys that belong to one account (or to message ids of its chats). */
export function accountStorageKeys(owner: string, keys: readonly string[]): string[] {
  const exact = new Set([stickerUsageKey(owner), emojiHistoryKey(owner)]);
  const shared = new Set(["bliss.voice-transcripts", "bliss.played", "bliss.effects.played", "bliss.gifts.opened"]);
  return keys.filter(k => exact.has(k) || shared.has(k) || k.startsWith(`bliss-devices:${owner}:`) || k.startsWith("bliss-verified:"));
}

function deleteOwnerRows(dbName: string, owner: string): Promise<void> {
  return new Promise(resolve => {
    if (typeof indexedDB === "undefined") { resolve(); return; }
    let req: IDBOpenDBRequest;
    try { req = indexedDB.open(dbName); } catch { resolve(); return; }
    // Never create a database just to clear it.
    req.onupgradeneeded = () => req.transaction?.abort();
    req.onerror = () => resolve();
    req.onblocked = () => resolve();
    req.onsuccess = () => {
      const db = req.result;
      try {
        const stores = Array.from(db.objectStoreNames);
        if (!stores.length) { db.close(); resolve(); return; }
        const tx = db.transaction(stores, "readwrite");
        for (const name of stores) {
          const store = tx.objectStore(name);
          if (name === "jobs" && store.indexNames.contains("owner")) {
            const cursor = store.index("owner").openKeyCursor(IDBKeyRange.only(owner));
            cursor.onsuccess = () => { const c = cursor.result; if (c) { store.delete(c.primaryKey); c.continue(); } };
          } else if (name === "keys" || name === "archives") store.delete(owner);
        }
        tx.oncomplete = tx.onerror = tx.onabort = () => { db.close(); resolve(); };
      } catch { db.close(); resolve(); }
    };
  });
}

/** Forgets this account's offline data on this browser: stored messages, search index, outbox,
 * imported archives, drafts, recent stickers and emoji, media and E2EE caches.
 * The E2EE device keys stay, so this browser remains a linked device. */
export async function wipeLocalAccountData(owner: string) {
  await Promise.all([
    clearSearchIndex(owner).catch(() => undefined),
    clearMessageStore(owner).catch(() => undefined),
    deleteOwnerRows("bliss-outbox-v1", owner),
    deleteOwnerRows("bliss-imports", owner),
  ]);
  clearAccountDrafts();
  try {
    const keys: string[] = [];
    for (let i = 0; i < localStorage.length; i++) { const k = localStorage.key(i); if (k) keys.push(k); }
    for (const k of accountStorageKeys(owner, keys)) localStorage.removeItem(k);
  } catch { /* storage unavailable */ }
}

/** After a reset (here or on another session): wipe, note it, reload to the empty chat list. */
export async function finishAccountReset(owner: string | null) {
  if (owner) await wipeLocalAccountData(owner);
  try { sessionStorage.setItem(RESET_NOTICE_KEY, "1"); } catch { /* notice is optional */ }
  window.location.assign("/chat");
}
