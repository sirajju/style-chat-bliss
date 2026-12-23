/**
 * P3.3 — Device-to-device chat transfer (read-only encrypted pairing bundle).
 *
 * Security model:
 * - Fresh 8-char Crockford Base32 pairing code (`XXXX-XXXX`, 40 bits entropy
 *   combined with authenticated owner-only 15-minute ephemeral session relay).
 * - PBKDF2-SHA256 (300k rounds) -> AES-256-GCM with AAD bound to
 *   `bliss-transfer-v1:<ownerId>:<transferId>`.
 * - SHA-256 integrity hash verified after decryption.
 * - Transferred archives are strictly read-only on the receiving device and
 *   NEVER automatically merged into live chat history.
 */

export const TRANSFER_ITERATIONS = 300_000;
const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";

export type TransferMessageItem = {
  chatId: string;
  messageId: string;
  sender: string;
  text: string;
  sentAt: number;
};

export type TransferBundlePlain = {
  version: 1;
  exportedAt: number;
  messages: TransferMessageItem[];
};

export type TransferBundleEncrypted = {
  id: string;
  salt: string;
  iterations: number;
  nonce: string;
  ciphertext: string;
  sha256: string;
  created?: number;
  expires?: number;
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

function toHex(bytes: Uint8Array): string {
  let s = "";
  for (let i = 0; i < bytes.length; i++) s += bytes[i].toString(16).padStart(2, "0");
  return s;
}

export function generatePairingCode(): string {
  const bytes = new Uint8Array(8);
  crypto.getRandomValues(bytes);
  let out = "";
  for (let i = 0; i < 8; i++) out += ALPHABET[bytes[i] % ALPHABET.length];
  return `${out.slice(0, 4)}-${out.slice(4)}`;
}

export function normalizePairingCode(input: string): string {
  return input
    .toUpperCase()
    .replace(/[\s-]+/g, "")
    .replace(/O/g, "0")
    .replace(/[IL]/g, "1");
}

export function makeTransferId(): string {
  const bytes = new Uint8Array(10);
  crypto.getRandomValues(bytes);
  return `tr_${toHex(bytes)}`;
}

async function deriveTransferKey(code: string, salt: Uint8Array, iterations: number, usage: KeyUsage[]): Promise<CryptoKey> {
  const normalized = normalizePairingCode(code);
  if (normalized.length < 8) throw new Error("Enter the 8-character pairing code.");
  const mat = await crypto.subtle.importKey("raw", enc.encode(normalized), "PBKDF2", false, ["deriveKey"]);
  return crypto.subtle.deriveKey(
    { name: "PBKDF2", salt, iterations, hash: "SHA-256" },
    mat,
    { name: "AES-GCM", length: 256 },
    false,
    usage,
  );
}

function transferAad(ownerId: string, transferId: string): Uint8Array {
  return enc.encode(`bliss-transfer-v1:${ownerId}:${transferId}`);
}

export async function sha256Hex(data: Uint8Array): Promise<string> {
  const hash = await crypto.subtle.digest("SHA-256", data);
  return toHex(new Uint8Array(hash));
}

export async function encryptTransferBundle(
  ownerId: string,
  transferId: string,
  pairingCode: string,
  bundle: TransferBundlePlain,
  iterations = TRANSFER_ITERATIONS,
): Promise<TransferBundleEncrypted> {
  const raw = enc.encode(JSON.stringify(bundle));
  const sha256 = await sha256Hex(raw);
  const salt = new Uint8Array(16);
  const nonce = new Uint8Array(12);
  crypto.getRandomValues(salt);
  crypto.getRandomValues(nonce);
  const key = await deriveTransferKey(pairingCode, salt, iterations, ["encrypt"]);
  const cipher = new Uint8Array(
    await crypto.subtle.encrypt(
      { name: "AES-GCM", iv: nonce, additionalData: transferAad(ownerId, transferId) },
      key,
      raw,
    ),
  );
  return {
    id: transferId,
    salt: toB64(salt),
    iterations,
    nonce: toB64(nonce),
    ciphertext: toB64(cipher),
    sha256,
  };
}

export async function decryptTransferBundle(
  ownerId: string,
  pairingCode: string,
  row: TransferBundleEncrypted,
): Promise<TransferBundlePlain> {
  const key = await deriveTransferKey(pairingCode, fromB64(row.salt), row.iterations, ["decrypt"]);
  const plainBuf = await crypto.subtle.decrypt(
    { name: "AES-GCM", iv: fromB64(row.nonce), additionalData: transferAad(ownerId, row.id) },
    key,
    fromB64(row.ciphertext),
  );
  const raw = new Uint8Array(plainBuf);
  const digest = await sha256Hex(raw);
  if (digest !== row.sha256) throw new Error("Integrity check failed.");
  const parsed = JSON.parse(dec.decode(raw)) as Partial<TransferBundlePlain>;
  if (parsed.version !== 1 || !Array.isArray(parsed.messages)) {
    throw new Error("Unsupported transfer bundle.");
  }
  return {
    version: 1,
    exportedAt: typeof parsed.exportedAt === "number" ? parsed.exportedAt : 0,
    messages: parsed.messages,
  };
}

/** Reports which transferred message IDs already exist in a local set (never overwrites). */
export function detectTransferConflicts(
  incoming: TransferMessageItem[],
  existingKeys: Set<string>,
): { fresh: TransferMessageItem[]; conflicts: TransferMessageItem[] } {
  const fresh: TransferMessageItem[] = [];
  const conflicts: TransferMessageItem[] = [];
  for (const m of incoming) {
    if (existingKeys.has(`${m.chatId}:${m.messageId}`)) conflicts.push(m);
    else fresh.push(m);
  }
  return { fresh, conflicts };
}
