/**
 * P3.4 — App lock (optional device-local PIN & idle timeout).
 *
 * Security model (honest disclosure):
 * - Stores only a PBKDF2-SHA256 hash + random 16-byte salt per account on this
 *   browser; never stores a plaintext PIN.
 * - This is a casual-privacy screen lock for shared devices. It does NOT
 *   replace end-to-end encryption, browser storage security, or session auth.
 * - Signing out clears the lock overlay so users are never permanently trapped.
 */

export const APP_LOCK_ITERATIONS = 150_000;
export const APP_LOCK_TIMEOUTS = [
  { minutes: 0, label: "On reload only" },
  { minutes: 1, label: "After 1 minute" },
  { minutes: 5, label: "After 5 minutes" },
  { minutes: 15, label: "After 15 minutes" },
  { minutes: 30, label: "After 30 minutes" },
];
const MAX_FAILED_ATTEMPTS = 5;
const LOCKOUT_MS = 30_000;

export type AppLockConfig = {
  version: 1;
  salt: string;
  iterations: number;
  hash: string;
  timeoutMinutes: number;
  failedAttempts: number;
  lockedUntil: number;
};

const enc = new TextEncoder();

function keyFor(accountId: string) {
  return `bliss.applock.${accountId}`;
}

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

export function timingSafeEqualBytes(a: Uint8Array, b: Uint8Array): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a[i] ^ b[i];
  return diff === 0;
}

export function validatePin(pin: string): { ok: boolean; error?: string } {
  const clean = pin.trim();
  if (!/^\d{4,12}$/.test(clean)) {
    return { ok: false, error: "Enter a 4 to 12 digit PIN." };
  }
  return { ok: true };
}

export async function derivePinHash(pin: string, salt: Uint8Array, iterations = APP_LOCK_ITERATIONS): Promise<Uint8Array> {
  const mat = await crypto.subtle.importKey("raw", enc.encode(pin.trim()), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits({ name: "PBKDF2", salt, iterations, hash: "SHA-256" }, mat, 256);
  return new Uint8Array(bits);
}

export async function createAppLockConfig(pin: string, timeoutMinutes = 5, iterations = APP_LOCK_ITERATIONS): Promise<AppLockConfig> {
  const check = validatePin(pin);
  if (!check.ok) throw new Error(check.error || "Invalid PIN.");
  const salt = new Uint8Array(16);
  crypto.getRandomValues(salt);
  const hash = await derivePinHash(pin, salt, iterations);
  return {
    version: 1,
    salt: toB64(salt),
    iterations,
    hash: toB64(hash),
    timeoutMinutes,
    failedAttempts: 0,
    lockedUntil: 0,
  };
}

export async function verifyAppLockPin(config: AppLockConfig, pin: string): Promise<boolean> {
  try {
    const salt = fromB64(config.salt);
    const expected = fromB64(config.hash);
    const actual = await derivePinHash(pin, salt, config.iterations);
    return timingSafeEqualBytes(expected, actual);
  } catch {
    return false;
  }
}

export function recordFailedUnlock(config: AppLockConfig, now = Date.now()): AppLockConfig {
  const failedAttempts = (config.failedAttempts || 0) + 1;
  const lockedUntil = failedAttempts >= MAX_FAILED_ATTEMPTS ? now + LOCKOUT_MS : 0;
  return { ...config, failedAttempts, lockedUntil };
}

export function clearFailedUnlocks(config: AppLockConfig): AppLockConfig {
  return { ...config, failedAttempts: 0, lockedUntil: 0 };
}

export function lockoutRemainingMs(config: AppLockConfig, now = Date.now()): number {
  if (!config.lockedUntil || config.lockedUntil <= now) return 0;
  return config.lockedUntil - now;
}

export function shouldAutoLock(config: AppLockConfig | null, lastActiveAt: number, now = Date.now()): boolean {
  if (!config || config.timeoutMinutes <= 0) return false;
  return now - lastActiveAt >= config.timeoutMinutes * 60_000;
}

export function getAppLockConfig(accountId: string | null): AppLockConfig | null {
  if (!accountId) return null;
  try {
    const raw = JSON.parse(localStorage.getItem(keyFor(accountId)) || "null");
    if (!raw || typeof raw !== "object" || Array.isArray(raw)) return null;
    const c = raw as Partial<AppLockConfig>;
    if (c.version !== 1 || typeof c.salt !== "string" || typeof c.hash !== "string" || typeof c.iterations !== "number") {
      return null;
    }
    return {
      version: 1,
      salt: c.salt,
      iterations: c.iterations,
      hash: c.hash,
      timeoutMinutes: typeof c.timeoutMinutes === "number" ? c.timeoutMinutes : 5,
      failedAttempts: typeof c.failedAttempts === "number" ? c.failedAttempts : 0,
      lockedUntil: typeof c.lockedUntil === "number" ? c.lockedUntil : 0,
    };
  } catch {
    return null;
  }
}

export function saveAppLockConfig(accountId: string | null, config: AppLockConfig) {
  if (!accountId) return;
  try {
    localStorage.setItem(keyFor(accountId), JSON.stringify(config));
  } catch { /* storage unavailable */ }
}

export function clearAppLockConfig(accountId: string | null) {
  if (!accountId) return;
  try {
    localStorage.removeItem(keyFor(accountId));
  } catch { /* storage unavailable */ }
}
