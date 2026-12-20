/**
 * P3.1 — Bliss Vault (zero-knowledge encrypted personal notes).
 *
 * Threat model:
 * - Every note (title + body) is encrypted in the browser with AES-256-GCM
 *   using a key derived from the user's vault passphrase (PBKDF2-SHA256, 300k).
 * - Additional Authenticated Data (AAD) binds `bliss-vault-v1:<ownerId>:<noteId>`
 *   so ciphertext cannot be swapped between notes or accounts.
 * - The passphrase never leaves memory and is never persisted to disk/storage.
 * - The server only stores opaque salt, iterations, nonce, and ciphertext.
 * - If the passphrase is lost, encrypted notes cannot be recovered.
 */

export const VAULT_ITERATIONS = 300_000;
export const MAX_VAULT_NOTES = 200;
export const MAX_VAULT_TITLE_CHARS = 120;
export const MAX_VAULT_BODY_CHARS = 40_000;
export const MIN_VAULT_PASSPHRASE_LEN = 8;

export type VaultEncryptedNote = {
  id: string;
  salt: string;
  iterations: number;
  nonce: string;
  ciphertext: string;
  created?: number;
  updated?: number;
};

export type VaultNotePlain = {
  id: string;
  title: string;
  body: string;
  updatedAt: number;
};

export type VaultBackupFile = {
  version: 1;
  exportedAt: number;
  notes: VaultEncryptedNote[];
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

function vaultAad(ownerId: string, noteId: string): Uint8Array {
  return enc.encode(`bliss-vault-v1:${ownerId}:${noteId}`);
}

export function validateVaultPassphrase(passphrase: string): { ok: boolean; error?: string } {
  if (!passphrase || passphrase.length < MIN_VAULT_PASSPHRASE_LEN) {
    return { ok: false, error: `Use a passphrase of at least ${MIN_VAULT_PASSPHRASE_LEN} characters.` };
  }
  if (passphrase.length > 256) {
    return { ok: false, error: "Passphrase is too long." };
  }
  return { ok: true };
}

export function makeVaultNoteId(): string {
  const bytes = new Uint8Array(12);
  crypto.getRandomValues(bytes);
  let out = "vn_";
  for (const b of bytes) out += b.toString(16).padStart(2, "0");
  return out;
}

async function deriveVaultKey(passphrase: string, salt: Uint8Array, iterations: number, usage: KeyUsage[]): Promise<CryptoKey> {
  const material = await crypto.subtle.importKey("raw", enc.encode(passphrase), "PBKDF2", false, ["deriveKey"]);
  return crypto.subtle.deriveKey(
    { name: "PBKDF2", salt, iterations, hash: "SHA-256" },
    material,
    { name: "AES-GCM", length: 256 },
    false,
    usage,
  );
}

export async function encryptVaultNote(
  ownerId: string,
  passphrase: string,
  note: { id: string; title: string; body: string },
  iterations = VAULT_ITERATIONS,
): Promise<VaultEncryptedNote> {
  const check = validateVaultPassphrase(passphrase);
  if (!check.ok) throw new Error(check.error || "Invalid passphrase.");
  const title = note.title.trim().slice(0, MAX_VAULT_TITLE_CHARS);
  const body = note.body.slice(0, MAX_VAULT_BODY_CHARS);
  if (!title && !body.trim()) throw new Error("Write a title or note before saving.");
  const salt = new Uint8Array(16);
  const nonce = new Uint8Array(12);
  crypto.getRandomValues(salt);
  crypto.getRandomValues(nonce);
  const key = await deriveVaultKey(passphrase, salt, iterations, ["encrypt"]);
  const plaintext = enc.encode(JSON.stringify({ title, body }));
  const cipher = new Uint8Array(
    await crypto.subtle.encrypt(
      { name: "AES-GCM", iv: nonce, additionalData: vaultAad(ownerId, note.id) },
      key,
      plaintext,
    ),
  );
  return {
    id: note.id,
    salt: toB64(salt),
    iterations,
    nonce: toB64(nonce),
    ciphertext: toB64(cipher),
  };
}

export async function decryptVaultNote(
  ownerId: string,
  passphrase: string,
  row: VaultEncryptedNote,
): Promise<VaultNotePlain> {
  const salt = fromB64(row.salt);
  const nonce = fromB64(row.nonce);
  const cipher = fromB64(row.ciphertext);
  const key = await deriveVaultKey(passphrase, salt, row.iterations, ["decrypt"]);
  const plainBuf = await crypto.subtle.decrypt(
    { name: "AES-GCM", iv: nonce, additionalData: vaultAad(ownerId, row.id) },
    key,
    cipher,
  );
  const parsed = JSON.parse(dec.decode(plainBuf)) as { title?: unknown; body?: unknown };
  return {
    id: row.id,
    title: typeof parsed.title === "string" ? parsed.title : "Untitled note",
    body: typeof parsed.body === "string" ? parsed.body : "",
    updatedAt: typeof row.updated === "number" ? row.updated : 0,
  };
}

/** Creates an encrypted-only backup archive (contains zero plaintext or keys). */
export function serializeVaultBackup(notes: VaultEncryptedNote[]): string {
  const payload: VaultBackupFile = {
    version: 1,
    exportedAt: Date.now(),
    notes: notes.slice(0, MAX_VAULT_NOTES).map(n => ({
      id: n.id,
      salt: n.salt,
      iterations: n.iterations,
      nonce: n.nonce,
      ciphertext: n.ciphertext,
      created: n.created,
      updated: n.updated,
    })),
  };
  return JSON.stringify(payload, null, 2);
}

/** Validates an exported encrypted vault JSON backup without decrypting it. */
export function parseVaultBackup(raw: string): { ok: boolean; value?: VaultBackupFile; error?: string } {
  let data: unknown;
  try {
    data = JSON.parse(raw);
  } catch {
    return { ok: false, error: "That isn't a valid JSON backup file." };
  }
  if (!data || typeof data !== "object" || Array.isArray(data)) {
    return { ok: false, error: "Invalid vault backup structure." };
  }
  const obj = data as { version?: unknown; exportedAt?: unknown; notes?: unknown };
  if (obj.version !== 1 || !Array.isArray(obj.notes)) {
    return { ok: false, error: "Unsupported vault backup version." };
  }
  if (obj.notes.length > MAX_VAULT_NOTES) {
    return { ok: false, error: `Backup exceeds the ${MAX_VAULT_NOTES}-note limit.` };
  }
  const notes: VaultEncryptedNote[] = [];
  for (const item of obj.notes) {
    if (!item || typeof item !== "object" || Array.isArray(item)) {
      return { ok: false, error: "Backup contains a malformed note." };
    }
    const n = item as Partial<VaultEncryptedNote>;
    if (
      typeof n.id !== "string" ||
      typeof n.salt !== "string" ||
      typeof n.nonce !== "string" ||
      typeof n.ciphertext !== "string" ||
      typeof n.iterations !== "number" ||
      n.iterations < 100_000 ||
      n.iterations > 1_000_000
    ) {
      return { ok: false, error: "Backup contains invalid encrypted fields." };
    }
    notes.push({
      id: n.id,
      salt: n.salt,
      iterations: n.iterations,
      nonce: n.nonce,
      ciphertext: n.ciphertext,
      created: typeof n.created === "number" ? n.created : undefined,
      updated: typeof n.updated === "number" ? n.updated : undefined,
    });
  }
  return {
    ok: true,
    value: {
      version: 1,
      exportedAt: typeof obj.exportedAt === "number" ? obj.exportedAt : Date.now(),
      notes,
    },
  };
}
