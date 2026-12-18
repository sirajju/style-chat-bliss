/**
 * End-to-end encryption for message content (WebCrypto only, no dependencies).
 *
 * Each browser is a "device" with two P-256 key pairs whose private halves are
 * non-extractable and live only in this browser's IndexedDB:
 *   - ECDH  ("enc"): receives message keys
 *   - ECDSA ("sig"): signs what this device sends
 *
 * Sending: a random AES-256-GCM content key encrypts the payload (AAD binds it
 * to the chat and sender device). The content key is wrapped for every active
 * device of every participant with ECDH(ephemeral, device) -> HKDF -> AES-GCM.
 * The whole envelope is signed with the sender device's ECDSA key, so the
 * server can neither read, alter, move nor forge messages.
 *
 * Not provided (honest limits): forward secrecy / post-compromise recovery of
 * a ratchet, and protection against a server that hands out a fake device key
 * to someone who never compares safety numbers.
 */

export interface DeviceKey {
  id: string;
  userId: string;
  enc: string; // raw P-256 public key, base64url
  sig: string;
  revoked?: boolean;
}

export interface Envelope {
  v: 1;
  s: string; // sender device id
  epk: string; // ephemeral ECDH public key
  iv: string;
  ct: string;
  k: { d: string; iv: string; w: string }[];
  sig: string;
}

export interface Payload {
  t?: string;
  [key: string]: unknown;
}

interface StoredDevice {
  userId: string;
  deviceId?: string;
  enc: CryptoKeyPair;
  sig: CryptoKeyPair;
}

const ENC = { name: "ECDH", namedCurve: "P-256" } as const;
const SIG = { name: "ECDSA", namedCurve: "P-256" } as const;
const te = new TextEncoder();
const td = new TextDecoder();

export const b64 = (buf: ArrayBuffer | Uint8Array) => {
  const bytes = buf instanceof Uint8Array ? buf : new Uint8Array(buf);
  let s = "";
  for (let i = 0; i < bytes.length; i++) s += String.fromCharCode(bytes[i]);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
};
export const unb64 = (s: string) => {
  const bin = atob(s.replace(/-/g, "+").replace(/_/g, "/") + "===".slice((s.length + 3) % 4));
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
};
const concat = (...parts: Uint8Array[]) => {
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let o = 0;
  for (const p of parts) { out.set(p, o); o += p.length; }
  return out;
};

export const e2eeSupported = () => typeof indexedDB !== "undefined" && !!globalThis.crypto?.subtle;

// ---- IndexedDB storage (one record per signed-in user) ----

function idb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open("bliss-e2ee", 1);
    req.onupgradeneeded = () => req.result.createObjectStore("devices", { keyPath: "userId" });
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  });
}
async function idbDo<T>(mode: IDBTransactionMode, fn: (s: IDBObjectStore) => IDBRequest<T>): Promise<T> {
  const db = await idb();
  try {
    return await new Promise<T>((resolve, reject) => {
      const tx = db.transaction("devices", mode);
      const req = fn(tx.objectStore("devices"));
      tx.oncomplete = () => resolve(req.result);
      tx.onerror = tx.onabort = () => reject(tx.error);
    });
  } finally {
    db.close();
  }
}
const loadStored = (userId: string) => idbDo<StoredDevice | undefined>("readonly", s => s.get(userId) as IDBRequest<StoredDevice | undefined>);
const saveStored = (d: StoredDevice) => idbDo("readwrite", s => s.put(d));
export const forgetDevice = (userId: string) => idbDo("readwrite", s => s.delete(userId));

/** This browser's keys for the user, created on first use. */
export async function localDevice(userId: string): Promise<StoredDevice> {
  const existing = await loadStored(userId);
  if (existing) return existing;
  const enc = await crypto.subtle.generateKey(ENC, false, ["deriveBits"]) as CryptoKeyPair;
  const sig = await crypto.subtle.generateKey(SIG, false, ["sign", "verify"]) as CryptoKeyPair;
  const d: StoredDevice = { userId, enc, sig };
  await saveStored(d);
  return d;
}
export async function setDeviceId(userId: string, deviceId: string) {
  const d = await localDevice(userId);
  if (d.deviceId !== deviceId) await saveStored({ ...d, deviceId });
}
export async function publicKeys(d: StoredDevice) {
  return {
    enc: b64(await crypto.subtle.exportKey("raw", d.enc.publicKey)),
    sig: b64(await crypto.subtle.exportKey("raw", d.sig.publicKey)),
  };
}

// ---- primitives ----

const importEnc = (raw: string) => crypto.subtle.importKey("raw", unb64(raw), ENC, false, []);
const importSig = (raw: string) => crypto.subtle.importKey("raw", unb64(raw), SIG, false, ["verify"]);
const rand = (n: number) => crypto.getRandomValues(new Uint8Array(n));

async function wrapKey(priv: CryptoKey, pub: CryptoKey, salt: Uint8Array) {
  const bits = await crypto.subtle.deriveBits({ name: "ECDH", public: pub }, priv, 256);
  const hk = await crypto.subtle.importKey("raw", bits, "HKDF", false, ["deriveKey"]);
  return crypto.subtle.deriveKey({ name: "HKDF", hash: "SHA-256", salt, info: te.encode("bliss-e2ee-v1 wrap") }, hk,
    { name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"]);
}

/** Bytes covered by the signature: everything except the signature itself. */
function signed(chatId: string, e: Omit<Envelope, "sig">) {
  const keys = [...e.k].sort((a, b) => a.d.localeCompare(b.d)).map(k => `${k.d}.${k.iv}.${k.w}`).join(",");
  return te.encode(["bliss-e2ee-v1", chatId, e.s, e.epk, e.iv, e.ct, keys].join("|"));
}
const aad = (chatId: string, sender: string) => te.encode(`bliss-e2ee-v1|${chatId}|${sender}`);

// ---- encrypt / decrypt ----

export async function encryptPayload(chatId: string, me: StoredDevice, recipients: DeviceKey[], payload: Payload): Promise<Envelope> {
  if (!me.deviceId) throw new Error("device not registered");
  const active = recipients.filter(d => !d.revoked);
  if (!active.some(d => d.id === me.deviceId)) throw new Error("own device missing from recipients");
  const content = await crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, true, ["encrypt"]);
  const iv = rand(12);
  const ct = await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: aad(chatId, me.deviceId) }, content, te.encode(JSON.stringify(payload)));
  const rawContent = new Uint8Array(await crypto.subtle.exportKey("raw", content));
  const eph = await crypto.subtle.generateKey(ENC, true, ["deriveBits"]) as CryptoKeyPair;
  const epk = new Uint8Array(await crypto.subtle.exportKey("raw", eph.publicKey));
  const k = await Promise.all(active.map(async d => {
    const kek = await wrapKey(eph.privateKey, await importEnc(d.enc), concat(epk, unb64(d.enc)));
    const kiv = rand(12);
    const w = await crypto.subtle.encrypt({ name: "AES-GCM", iv: kiv, additionalData: te.encode(d.id) }, kek, rawContent);
    return { d: d.id, iv: b64(kiv), w: b64(w) };
  }));
  const body: Omit<Envelope, "sig"> = { v: 1, s: me.deviceId, epk: b64(epk), iv: b64(iv), ct: b64(ct), k };
  const sig = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, me.sig.privateKey, signed(chatId, body));
  return { ...body, sig: b64(sig) };
}

export type Decrypted =
  | { ok: true; payload: Payload; sender: DeviceKey }
  | { ok: false; reason: "not-for-device" | "unknown-sender" | "bad-signature" | "corrupt" };

export async function decryptEnvelope(chatId: string, me: StoredDevice, e: Envelope, devices: Map<string, DeviceKey>): Promise<Decrypted> {
  try {
    if (e?.v !== 1) return { ok: false, reason: "corrupt" };
    const sender = devices.get(e.s);
    if (!sender) return { ok: false, reason: "unknown-sender" };
    const { sig, ...body } = e;
    const valid = await crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, await importSig(sender.sig), unb64(sig), signed(chatId, body));
    if (!valid) return { ok: false, reason: "bad-signature" };
    const mine = me.deviceId ? e.k.find(k => k.d === me.deviceId) : undefined;
    if (!mine) return { ok: false, reason: "not-for-device" };
    const myPub = new Uint8Array(await crypto.subtle.exportKey("raw", me.enc.publicKey));
    const kek = await wrapKey(me.enc.privateKey, await importEnc(e.epk), concat(unb64(e.epk), myPub));
    const raw = await crypto.subtle.decrypt({ name: "AES-GCM", iv: unb64(mine.iv), additionalData: te.encode(mine.d) }, kek, unb64(mine.w));
    const content = await crypto.subtle.importKey("raw", raw, "AES-GCM", false, ["decrypt"]);
    const pt = await crypto.subtle.decrypt({ name: "AES-GCM", iv: unb64(e.iv), additionalData: aad(chatId, e.s) }, content, unb64(e.ct));
    return { ok: true, payload: JSON.parse(td.decode(pt)) as Payload, sender };
  } catch {
    return { ok: false, reason: "corrupt" };
  }
}

// ---- safety numbers ----

/**
 * A 60-digit code two people compare to confirm no one swapped keys. It covers
 * both users' active device signing keys, so it changes when either side links
 * or removes a device.
 */
export async function safetyNumber(a: { userId: string; keys: string[] }, b: { userId: string; keys: string[] }): Promise<string> {
  const part = async (p: { userId: string; keys: string[] }) => {
    let h = te.encode(p.userId + "|" + [...p.keys].sort().join(","));
    for (let i = 0; i < 1024; i++) h = new Uint8Array(await crypto.subtle.digest("SHA-512", concat(h, te.encode(p.userId))));
    let digits = "";
    for (let i = 0; i < 30; i += 5) {
      const n = ((h[i] * 2 ** 32) + (h[i + 1] << 24 >>> 0) + (h[i + 2] << 16) + (h[i + 3] << 8) + h[i + 4]) % 100000;
      digits += String(n).padStart(5, "0");
    }
    return digits;
  };
  const [x, y] = await Promise.all([part(a), part(b)]);
  return a.userId < b.userId ? x + y : y + x;
}
