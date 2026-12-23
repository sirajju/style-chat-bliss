/**
 * P3.2 — Local encrypted full-history search (on-device, zero server plaintext).
 *
 * Security model:
 * - Stored exclusively in browser IndexedDB (`bliss-local-search-v1`).
 * - A non-extractable AES-256-GCM key is generated per account and kept in IDB.
 * - Every message text entry is encrypted with a fresh 12-byte IV and AAD bound
 *   to `bliss-search-v1:<ownerId>:<chatId>:<messageId>`.
 * - Queries and decrypted text never leave the device.
 * - Revoking/clearing removes the account's indexed rows immediately.
 */

const DB_NAME = "bliss-local-search-v1";
const DB_VERSION = 1;
const STORE_KEYS = "keys";
const STORE_DOCS = "docs";
const MAX_INDEXED_PER_ACCOUNT = 2000;
const MAX_TEXT_CHARS = 4000;

export type SearchDocPlain = {
  chatId: string;
  messageId: string;
  text: string;
  sentAt: number;
};

export type SearchDocEncrypted = {
  pk: string; // `${ownerId}:${chatId}:${messageId}`
  ownerId: string;
  chatId: string;
  messageId: string;
  sentAt: number;
  nonce: string;
  ciphertext: string;
};

export type SearchHit = SearchDocPlain & {
  score: number;
  snippet: string;
};

const enc = new TextEncoder();
const dec = new TextDecoder();

function toB64(bytes: Uint8Array): string {
  let s = "";
  for (let i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i]);
  return btoa(s);
}

function fromB64(b64: string): Uint8Array {
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export function normalizeSearchText(input: string): string {
  let out = "";
  for (const ch of input) {
    const code = ch.codePointAt(0) ?? 0;
    if (code >= 0x20 && code !== 0x7f) out += ch;
    else if (ch === "\n" || ch === "\r" || ch === "\t") out += " ";
  }
  return out.replace(/\s+/g, " ").trim().slice(0, MAX_TEXT_CHARS);
}

export function tokenizeSearchQuery(query: string): string[] {
  const normalized = normalizeSearchText(query).toLowerCase();
  if (!normalized) return [];
  const seen = new Set<string>();
  const out: string[] = [];
  for (const tok of normalized.split(" ")) {
    if (!tok || seen.has(tok)) continue;
    seen.add(tok);
    out.push(tok);
    if (out.length >= 12) break;
  }
  return out;
}

export function makeSnippet(text: string, tokens: string[], maxLen = 140): string {
  const clean = normalizeSearchText(text);
  if (clean.length <= maxLen || !tokens.length) return clean.slice(0, maxLen);
  const lower = clean.toLowerCase();
  const idx = lower.indexOf(tokens[0]);
  if (idx < 0) return clean.slice(0, maxLen);
  const start = Math.max(0, idx - 36);
  const end = Math.min(clean.length, start + maxLen);
  return `${start > 0 ? "…" : ""}${clean.slice(start, end)}${end < clean.length ? "…" : ""}`;
}

export function matchAndRankDocs(docs: SearchDocPlain[], query: string, limit = 60): SearchHit[] {
  const tokens = tokenizeSearchQuery(query);
  if (!tokens.length) return [];
  const fullQuery = tokens.join(" ");
  const hits: SearchHit[] = [];
  for (const doc of docs) {
    const lower = doc.text.toLowerCase();
    let matched = true;
    let score = 0;
    for (const tok of tokens) {
      const idx = lower.indexOf(tok);
      if (idx < 0) {
        matched = false;
        break;
      }
      score += idx === 0 ? 4 : 2;
    }
    if (!matched) continue;
    if (lower.includes(fullQuery)) score += 6;
    hits.push({ ...doc, score, snippet: makeSnippet(doc.text, tokens) });
  }
  hits.sort((a, b) => b.score - a.score || b.sentAt - a.sentAt || b.messageId.localeCompare(a.messageId));
  return hits.slice(0, limit);
}

function searchAad(ownerId: string, chatId: string, messageId: string): Uint8Array {
  return enc.encode(`bliss-search-v1:${ownerId}:${chatId}:${messageId}`);
}

export async function generateSearchKey(): Promise<CryptoKey> {
  return crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"]);
}

export async function encryptSearchDoc(
  key: CryptoKey,
  ownerId: string,
  doc: SearchDocPlain,
): Promise<SearchDocEncrypted> {
  const nonce = new Uint8Array(12);
  crypto.getRandomValues(nonce);
  const payload = enc.encode(normalizeSearchText(doc.text));
  const cipher = new Uint8Array(
    await crypto.subtle.encrypt(
      { name: "AES-GCM", iv: nonce, additionalData: searchAad(ownerId, doc.chatId, doc.messageId) },
      key,
      payload,
    ),
  );
  return {
    pk: `${ownerId}:${doc.chatId}:${doc.messageId}`,
    ownerId,
    chatId: doc.chatId,
    messageId: doc.messageId,
    sentAt: doc.sentAt,
    nonce: toB64(nonce),
    ciphertext: toB64(cipher),
  };
}

export async function decryptSearchDoc(
  key: CryptoKey,
  ownerId: string,
  row: SearchDocEncrypted,
): Promise<SearchDocPlain> {
  if (row.ownerId !== ownerId) throw new Error("Account mismatch.");
  const plainBuf = await crypto.subtle.decrypt(
    { name: "AES-GCM", iv: fromB64(row.nonce), additionalData: searchAad(ownerId, row.chatId, row.messageId) },
    key,
    fromB64(row.ciphertext),
  );
  return {
    chatId: row.chatId,
    messageId: row.messageId,
    text: dec.decode(plainBuf),
    sentAt: row.sentAt,
  };
}

function openSearchDb(): Promise<IDBDatabase | null> {
  if (typeof indexedDB === "undefined") return Promise.resolve(null);
  return new Promise(resolve => {
    try {
      const req = indexedDB.open(DB_NAME, DB_VERSION);
      req.onupgradeneeded = () => {
        const db = req.result;
        if (!db.objectStoreNames.contains(STORE_KEYS)) db.createObjectStore(STORE_KEYS);
        if (!db.objectStoreNames.contains(STORE_DOCS)) {
          const store = db.createObjectStore(STORE_DOCS, { keyPath: "pk" });
          store.createIndex("by_owner", "ownerId", { unique: false });
        }
      };
      req.onsuccess = () => resolve(req.result);
      req.onerror = () => resolve(null);
      req.onblocked = () => resolve(null);
    } catch {
      resolve(null);
    }
  });
}

async function getOrCreateKey(db: IDBDatabase, ownerId: string): Promise<CryptoKey | null> {
  const existing = await new Promise<CryptoKey | undefined>(resolve => {
    try {
      const req = db.transaction(STORE_KEYS, "readonly").objectStore(STORE_KEYS).get(ownerId);
      req.onsuccess = () => resolve(req.result as CryptoKey | undefined);
      req.onerror = () => resolve(undefined);
    } catch {
      resolve(undefined);
    }
  });
  if (existing) return existing;
  try {
    const key = await generateSearchKey();
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_KEYS, "readwrite");
      tx.objectStore(STORE_KEYS).put(key, ownerId);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error);
    });
    return key;
  } catch {
    return null;
  }
}

function listOwnerRows(db: IDBDatabase, ownerId: string): Promise<SearchDocEncrypted[]> {
  return new Promise(resolve => {
    try {
      const req = db.transaction(STORE_DOCS, "readonly").objectStore(STORE_DOCS).index("by_owner").getAll(ownerId);
      req.onsuccess = () => resolve(Array.isArray(req.result) ? (req.result as SearchDocEncrypted[]) : []);
      req.onerror = () => resolve([]);
    } catch {
      resolve([]);
    }
  });
}

/** Passively encrypts and stores newly decrypted messages for this account only. */
export async function indexDecryptedMessages(
  ownerId: string | null,
  chatId: string,
  messages: { id: string; text?: string; sentAt?: number; deleted?: boolean; e2eeError?: boolean; system?: string; attachment?: { viewOnce?: boolean } }[],
): Promise<void> {
  if (!ownerId || !chatId || !messages.length) return;
  const eligible = messages.filter(m =>
    m.id &&
    !m.deleted &&
    !m.e2eeError &&
    !m.system &&
    !m.attachment?.viewOnce &&
    typeof m.text === "string" &&
    normalizeSearchText(m.text).length >= 2,
  );
  if (!eligible.length) return;
  const db = await openSearchDb();
  if (!db) return;
  try {
    const key = await getOrCreateKey(db, ownerId);
    if (!key) return;
    const encrypted: SearchDocEncrypted[] = [];
    for (const m of eligible) {
      encrypted.push(
        await encryptSearchDoc(key, ownerId, {
          chatId,
          messageId: m.id,
          text: m.text || "",
          sentAt: typeof m.sentAt === "number" && Number.isFinite(m.sentAt) ? m.sentAt : 0,
        }),
      );
    }
    const existing = await listOwnerRows(db, ownerId);
    const keepMap = new Map<string, SearchDocEncrypted>();
    for (const row of existing) keepMap.set(row.pk, row);
    for (const row of encrypted) keepMap.set(row.pk, row);
    const allSorted = Array.from(keepMap.values()).sort((a, b) => b.sentAt - a.sentAt);
    const toDelete = allSorted.slice(MAX_INDEXED_PER_ACCOUNT).map(r => r.pk);
    await new Promise<void>(resolve => {
      const tx = db.transaction(STORE_DOCS, "readwrite");
      const store = tx.objectStore(STORE_DOCS);
      for (const row of encrypted) store.put(row);
      for (const pk of toDelete) store.delete(pk);
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    });
  } catch {
    /* local index is best-effort */
  } finally {
    db.close();
  }
}

export async function getSearchIndexCount(ownerId: string | null): Promise<number> {
  if (!ownerId) return 0;
  const db = await openSearchDb();
  if (!db) return 0;
  try {
    return (await listOwnerRows(db, ownerId)).length;
  } finally {
    db.close();
  }
}

export async function runLocalEncryptedSearch(ownerId: string | null, query: string): Promise<SearchHit[]> {
  if (!ownerId || !tokenizeSearchQuery(query).length) return [];
  const db = await openSearchDb();
  if (!db) return [];
  try {
    const key = await getOrCreateKey(db, ownerId);
    if (!key) return [];
    const rows = await listOwnerRows(db, ownerId);
    const docs: SearchDocPlain[] = [];
    for (const row of rows) {
      try {
        docs.push(await decryptSearchDoc(key, ownerId, row));
      } catch {
        /* skip tampered or mismatched entries */
      }
    }
    return matchAndRankDocs(docs, query);
  } finally {
    db.close();
  }
}

export async function removeChatFromSearchIndex(ownerId: string | null, chatId: string): Promise<void> {
  if (!ownerId || !chatId) return;
  const db = await openSearchDb();
  if (!db) return;
  try {
    const rows = (await listOwnerRows(db, ownerId)).filter(r => r.chatId === chatId);
    if (!rows.length) return;
    await new Promise<void>(resolve => {
      const tx = db.transaction(STORE_DOCS, "readwrite");
      const store = tx.objectStore(STORE_DOCS);
      for (const r of rows) store.delete(r.pk);
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    });
  } finally {
    db.close();
  }
}

export async function clearSearchIndex(ownerId: string | null): Promise<void> {
  if (!ownerId) return;
  const db = await openSearchDb();
  if (!db) return;
  try {
    const rows = await listOwnerRows(db, ownerId);
    await new Promise<void>(resolve => {
      const tx = db.transaction([STORE_DOCS, STORE_KEYS], "readwrite");
      const store = tx.objectStore(STORE_DOCS);
      for (const r of rows) store.delete(r.pk);
      tx.objectStore(STORE_KEYS).delete(ownerId);
      tx.oncomplete = () => resolve();
      tx.onerror = () => resolve();
    });
  } finally {
    db.close();
  }
}
