/**
 * P3.7 / A1 — Shared-source platform adapter for web/PWA and future Capacitor Android.
 *
 * Security invariants:
 * - Never disables TLS validation or accepts arbitrary origins.
 * - Never reports native-only view-once capability as enabled unless verified
 *   by the server through hardware-backed device attestation (A2/A3, pending).
 * - On web/PWA, defaults cleanly to the existing same-origin `/api` contract.
 */

export type BlissPlatform = "web" | "android";

export type PlatformCapabilities = {
  platform: BlissPlatform;
  bundledAssets: boolean;
  /** Always false on web; native A2/A3 server-verified attestation is not implemented yet. */
  nativeSecureViewOnce: false;
  biometricLockAvailable: boolean;
  serverSelectable: boolean;
};

/** The mobile web and installed app share the authenticated entry point. */
export function usesAppEntry(narrow: boolean, platform: BlissPlatform = detectPlatform(), standalone = typeof window !== "undefined" && window.matchMedia?.("(display-mode: standalone)").matches === true): boolean {
  return platform === "android" || narrow || standalone;
}

/** Whether "/" skips the landing page: only inside the Android app or an installed web app. A phone browser sees the landing page, with its download. */
export function skipsLanding(platform: BlissPlatform = detectPlatform(), standalone = typeof window !== "undefined" && window.matchMedia?.("(display-mode: standalone)").matches === true): boolean {
  return platform === "android" || standalone;
}

const SERVER_ORIGIN_KEY = "bliss.server-origin";

export function detectPlatform(): BlissPlatform {
  if (typeof window === "undefined") return "web";
  const w = window as unknown as { Capacitor?: { getPlatform?: () => string } };
  try {
    if (w.Capacitor?.getPlatform?.() === "android") return "android";
  } catch { /* fall back to web */ }
  return "web";
}

/** Validates an explicit self-hosted/LAN server origin (HTTPS required outside loopback). */
export function validateServerOrigin(input: string): { ok: boolean; origin?: string; error?: string } {
  const trimmed = input.trim();
  if (!trimmed) return { ok: false, error: "Enter a server address." };
  let url: URL;
  try {
    url = new URL(trimmed);
  } catch {
    return { ok: false, error: "Enter a valid URL (for example https://192.168.1.230:8090)." };
  }
  if (url.protocol !== "https:" && url.protocol !== "http:") {
    return { ok: false, error: "Only http:// or https:// server addresses are allowed." };
  }
  if (url.username || url.password) {
    return { ok: false, error: "Do not include credentials in the server address." };
  }
  if (url.pathname !== "/" || url.search || url.hash) {
    return { ok: false, error: "Use the base server origin only (no path, query, or fragment)." };
  }
  const host = url.hostname.toLowerCase();
  const isLoopback = host === "localhost" || host === "127.0.0.1" || host === "::1";
  if (url.protocol === "http:" && !isLoopback) {
    return { ok: false, error: "Use HTTPS for non-local servers." };
  }
  return { ok: true, origin: url.origin };
}

export function getSavedServerOrigin(): string | null {
  try {
    const raw = localStorage.getItem(SERVER_ORIGIN_KEY);
    if (!raw) return null;
    const check = validateServerOrigin(raw);
    return check.ok && check.origin ? check.origin : null;
  } catch {
    return null;
  }
}

export function saveServerOrigin(origin: string): { ok: boolean; error?: string } {
  const check = validateServerOrigin(origin);
  if (!check.ok || !check.origin) return { ok: false, error: check.error || "Invalid server origin." };
  try {
    localStorage.setItem(SERVER_ORIGIN_KEY, check.origin);
    return { ok: true };
  } catch {
    return { ok: false, error: "Couldn't save the server address on this device." };
  }
}

export function clearServerOrigin() {
  try { localStorage.removeItem(SERVER_ORIGIN_KEY); } catch { /* storage unavailable */ }
}

/** Resolves the API base URL without changing web/PWA default behavior. */
export function resolveApiBase(fallback = "/api"): string {
  if (detectPlatform() === "android") {
    const saved = getSavedServerOrigin();
    if (saved) return `${saved}/api`;
  }
  return fallback;
}

export function getPlatformCapabilities(): PlatformCapabilities {
  const platform = detectPlatform();
  return {
    platform,
    bundledAssets: platform === "android",
    // Never claim native-only view-once enforcement before A2/A3 attestation lands.
    nativeSecureViewOnce: false,
    biometricLockAvailable: false,
    serverSelectable: platform === "android",
  };
}
