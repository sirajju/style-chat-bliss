/**
 * Every message of every chat, kept on this browser (like WhatsApp Web) so a conversation opens
 * from local data. IndexedDB `bliss-messages-v1`; each row's JSON is encrypted at rest with a
 * per-account non-extractable AES-256-GCM key, the AAD bound to owner, chat and message id.
 * `owner` is the signed-in user's id, so accounts never share rows.
 */

const DB_NAME = "bliss-messages-v1";
const KEYS = "keys";
const MESSAGES = "messages";
const META = "meta";

export type StoredRow<M = unknown> = {
  chat: string;
  message: M;
  /** The message as the server sent it, kept because it couldn't be decrypted yet. */
  raw?: boolean;
};

type Record_ = { owner: string; chat: string; id: string; iv: string; data: string; raw?: true };
type Meta = { owner: string; cursor: string; syncedAt: number };

const enc = new TextEncoder();
const dec = new TextDecoder();

function toB64(bytes: Uint8Array): string {
  let s = "";
  for (let i = 0; i < bytes.length; i += 0x8000) s += String.fromCharCode(...bytes.subarray(i, i + 0x8000));
  return btoa(s);
}

function fromB64(b64: string): Uint8Array {
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

const aad = (owner: string, chat: string, id: string) => enc.encode(`bliss-messages-v1:${owner}:${chat}:${id}`);

export const generateStoreKey = (): Promise<CryptoKey> =>
  crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"]);

export async function sealRow(key: CryptoKey, owner: string, row: StoredRow<{ id: string }>): Promise<Record_> {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const data = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: aad(owner, row.chat, row.message.id) }, key, enc.encode(JSON.stringify(row.message))));
  return { owner, chat: row.chat, id: row.message.id, iv: toB64(iv), data: toB64(data), ...(row.raw ? { raw: true as const } : {}) };
}

export async function openRow<M>(key: CryptoKey, owner: string, record: Record_): Promise<StoredRow<M>> {
  if (record.owner !== owner) throw new Error("Account mismatch.");
  const plain = await crypto.subtle.decrypt({ name: "AES-GCM", iv: fromB64(record.iv), additionalData: aad(owner, record.chat, record.id) }, key, fromB64(record.data));
  const message = JSON.parse(dec.decode(plain)) as M & { id?: string };
  if (message?.id !== record.id) throw new Error("Row mismatch.");
  return { chat: record.chat, message, ...(record.raw ? { raw: true } : {}) };
}

let dbPromise: Promise<IDBDatabase | null> | null = null;

function openDb(): Promise<IDBDatabase | null> {
  if (typeof indexedDB === "undefined") return Promise.resolve(null);
  if (dbPromise) return dbPromise;
  dbPromise = new Promise(resolve => {
    try {
      const req = indexedDB.open(DB_NAME, 1);
      req.onupgradeneeded = () => {
        const db = req.result;
        if (!db.objectStoreNames.contains(KEYS)) db.createObjectStore(KEYS);
        if (!db.objectStoreNames.contains(META)) db.createObjectStore(META, { keyPath: "owner" });
        if (!db.objectStoreNames.contains(MESSAGES)) {
          const store = db.createObjectStore(MESSAGES, { keyPath: ["owner", "chat", "id"] });
          store.createIndex("owner", "owner");
          store.createIndex("chat", ["owner", "chat"]);
        }
      };
      req.onsuccess = () => {
        const db = req.result;
        db.onversionchange = () => { db.close(); dbPromise = null; };
        db.onclose = () => { dbPromise = null; };
        resolve(db);
      };
      req.onerror = () => { dbPromise = null; resolve(null); };
      req.onblocked = () => { dbPromise = null; resolve(null); };
    } catch {
      dbPromise = null;
      resolve(null);
    }
  });
  return dbPromise;
}

function request<T>(req: IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => { req.onsuccess = () => resolve(req.result); req.onerror = () => reject(req.error); });
}

function done(tx: IDBTransaction): Promise<void> {
  return new Promise((resolve, reject) => { tx.oncomplete = () => resolve(); tx.onerror = tx.onabort = () => reject(tx.error); });
}

const keys = new Map<string, Promise<CryptoKey | null>>();

function ownerKey(db: IDBDatabase, owner: string, create: boolean): Promise<CryptoKey | null> {
  const cached = keys.get(owner);
  if (cached) return cached;
  const p = (async () => {
    const existing = await request(db.transaction(KEYS, "readonly").objectStore(KEYS).get(owner)) as CryptoKey | undefined;
    if (existing || !create) return existing ?? null;
    const key = await generateStoreKey();
    const tx = db.transaction(KEYS, "readwrite");
    tx.objectStore(KEYS).put(key, owner);
    await done(tx);
    return key;
  })().catch(() => null);
  keys.set(owner, p);
  void p.then(k => { if (!k) keys.delete(owner); });
  return p;
}

/** Everything stored for the account, plus the sync cursor (null before the first full download). */
export async function loadMessages<M>(owner: string): Promise<{ rows: StoredRow<M>[]; cursor: string | null; dropped: { chat: string; id: string }[] }> {
  const empty = { rows: [], cursor: null, dropped: [] };
  const db = await openDb();
  if (!db) return empty;
  try {
    const key = await ownerKey(db, owner, false);
    const tx = db.transaction([MESSAGES, META], "readonly");
    const [records, meta] = await Promise.all([
      request(tx.objectStore(MESSAGES).index("owner").getAll(owner)) as Promise<Record_[]>,
      request(tx.objectStore(META).get(owner)) as Promise<Meta | undefined>,
    ]);
    // Rows without the key can't be read: start over.
    if (!key) return records.length || meta ? (await clearMessageStore(owner), empty) : empty;
    const rows: StoredRow<M>[] = [];
    const dropped: { chat: string; id: string }[] = [];
    await Promise.all(records.map(async r => {
      try { rows.push(await openRow<M>(key, owner, r)); } catch { dropped.push({ chat: r.chat, id: r.id }); }
    }));
    return { rows, cursor: meta?.cursor ?? null, dropped };
  } catch {
    return empty;
  }
}

/** Writes rows (and optionally the new cursor) in one transaction. */
export async function putMessages(owner: string, rows: StoredRow<{ id: string }>[], cursor?: string): Promise<boolean> {
  if (!rows.length && cursor === undefined) return true;
  const db = await openDb();
  if (!db) return false;
  try {
    const key = await ownerKey(db, owner, true);
    if (!key) return false;
    // Encrypt first: a transaction commits as soon as it waits on anything else.
    const records = await Promise.all(rows.map(r => sealRow(key, owner, r)));
    const tx = db.transaction([MESSAGES, META], "readwrite");
    const store = tx.objectStore(MESSAGES);
    for (const r of records) store.put(r);
    if (cursor !== undefined) tx.objectStore(META).put({ owner, cursor, syncedAt: Date.now() } satisfies Meta);
    await done(tx);
    return true;
  } catch {
    return false;
  }
}

export async function removeMessages(owner: string, chat: string, ids: string[]): Promise<void> {
  if (!ids.length) return;
  const db = await openDb();
  if (!db) return;
  try {
    const tx = db.transaction(MESSAGES, "readwrite");
    const store = tx.objectStore(MESSAGES);
    for (const id of ids) store.delete([owner, chat, id]);
    await done(tx);
  } catch { /* best effort */ }
}

function deleteByIndex(store: IDBObjectStore, index: string, range: IDBKeyRange) {
  const req = store.index(index).openKeyCursor(range);
  req.onsuccess = () => { const c = req.result; if (c) { store.delete(c.primaryKey); c.continue(); } };
}

export async function forgetStoredChat(owner: string, chat: string): Promise<void> {
  const db = await openDb();
  if (!db) return;
  try {
    const tx = db.transaction(MESSAGES, "readwrite");
    deleteByIndex(tx.objectStore(MESSAGES), "chat", IDBKeyRange.only([owner, chat]));
    await done(tx);
  } catch { /* best effort */ }
}

/** Forgets the account's stored messages, cursor and key on this browser. */
export async function clearMessageStore(owner: string): Promise<void> {
  keys.delete(owner);
  const db = await openDb();
  if (!db) return;
  try {
    const tx = db.transaction([MESSAGES, META, KEYS], "readwrite");
    deleteByIndex(tx.objectStore(MESSAGES), "owner", IDBKeyRange.only(owner));
    tx.objectStore(META).delete(owner);
    tx.objectStore(KEYS).delete(owner);
    await done(tx);
  } catch { /* best effort */ }
  keys.delete(owner);
}
