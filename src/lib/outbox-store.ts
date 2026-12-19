import { MAX_OUTBOX, newOutboxKey, type StoredOutbox } from "./outbox-core";

const DB_NAME = "bliss-outbox-v1";
function request<T>(r: IDBRequest<T>): Promise<T> {
  return new Promise((resolve, reject) => {
    r.onsuccess = () => resolve(r.result);
    r.onerror = () => reject(r.error ?? Error("Outbox storage failed"));
  });
}
function completed(tx: IDBTransaction) {
  return new Promise<void>((resolve, reject) => {
    tx.oncomplete = () => resolve();
    tx.onabort = tx.onerror = () => reject(tx.error ?? Error("Outbox transaction failed"));
  });
}
export function outboxSupported() {
  return !!(globalThis.isSecureContext && globalThis.crypto?.subtle && globalThis.indexedDB && navigator.locks?.request);
}
export function outboxLock(owner: string) { return "bliss-outbox:" + owner; }

export async function openOutboxStore(owner: string, create = true) {
  if (!outboxSupported()) throw Error("Secure outbox storage is unavailable");
  const open = indexedDB.open(DB_NAME, 1);
  open.onupgradeneeded = () => {
    const db = open.result;
    db.createObjectStore("keys");
    db.createObjectStore("jobs", { keyPath: ["owner", "id"] }).createIndex("owner", "owner");
  };
  const db = await request(open);
  db.onversionchange = () => db.close();
  // Serialize key creation across same-origin tabs. Never regenerate a missing
  // key for existing ciphertext, or silently start a plaintext queue.
  let key: CryptoKey | null;
  try {
    key = await navigator.locks.request(outboxLock(owner), async () => {
      const tx = db.transaction(["keys","jobs"],"readonly");
      const [existing, count] = await Promise.all([
        request(tx.objectStore("keys").get(owner)) as Promise<CryptoKey | undefined>,
        request(tx.objectStore("jobs").index("owner").count(owner)),
      ]);
      if (existing) {
        if (existing.extractable || existing.algorithm.name !== "AES-GCM" || existing.type !== "secret") throw Error("Invalid outbox key");
        return existing;
      }
      if (count) throw Error("Outbox key is missing");
      if (!create) return null;
      const generated = await newOutboxKey();
      const write = db.transaction("keys","readwrite");
      const done = completed(write);
      write.objectStore("keys").add(generated, owner);
      await done;
      return generated;
    });
  } catch (error) { db.close(); throw error; }

  if (!key) { db.close(); return null; }
  return {
    key,
    close: () => db.close(),
    list: async () => request(db.transaction("jobs").objectStore("jobs").index("owner").getAll(owner)) as Promise<StoredOutbox[]>,
    add: async (job: StoredOutbox) => {
      if (job.owner !== owner) throw Error("Account changed");
      // Count and insertion in one readwrite transaction, including across tabs.
      const tx = db.transaction("jobs","readwrite");
      const done = completed(tx);
      const store = tx.objectStore("jobs");
      const count = store.index("owner").count(owner);
      count.onsuccess = () => {
        if (count.result >= MAX_OUTBOX) tx.abort(); else store.add(job);
      };
      await done;
    },
    update: async (job: StoredOutbox) => {
      if (job.owner !== owner) throw Error("Account changed");
      const tx = db.transaction("jobs","readwrite");
      const done = completed(tx);
      tx.objectStore("jobs").put(job);
      await done;
    },
    remove: async (id: string) => {
      const tx = db.transaction("jobs","readwrite");
      const done = completed(tx);
      tx.objectStore("jobs").delete([owner,id]);
      await done;
    },
  };
}
export type OutboxStore = NonNullable<Awaited<ReturnType<typeof openOutboxStore>>>;
