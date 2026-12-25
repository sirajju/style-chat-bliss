/**
 * Single source of truth for the API base URL used by every request: Axios
 * clients, window.fetch, EventSource and <img>/<video> URLs.
 *
 * - Web/PWA: VITE_API_BASE_URL or the same-origin "/api" (unchanged).
 * - Android (Capacitor, bundled at https://localhost): the server chosen on the
 *   device (Login → Server, or Settings → About), else the build-time
 *   VITE_API_BASE_URL. A relative base there would hit the bundled assets, not
 *   a server, so it is reported as "not configured".
 *
 * Resolved once per page load; changing the server reloads the app.
 */
import { detectPlatform, resolveApiBase } from "./platform.ts";
import { installAccountTransport } from "./accounts.ts";

export function buildTimeApiBase(): string {
  return (import.meta.env?.VITE_API_BASE_URL || "/api").replace(/\/+$/, "") || "/api";
}

export function resolveRuntimeApiBase(): string {
  return resolveApiBase(buildTimeApiBase());
}

export const API_BASE: string = resolveRuntimeApiBase();
// Several accounts (N58): every request carries the active slot. Runs before
// any client module creates its Axios instance, because they all import this.
installAccountTransport(API_BASE);

/** Android build with no usable server: the user must pick one before signing in. */
export function apiServerMissing(base = API_BASE): boolean {
  return detectPlatform() === "android" && !/^https?:\/\//i.test(base);
}

/** Origin of the API server for display ("https://host"), or "" when same-origin. */
export function apiServerOrigin(base = API_BASE): string {
  try { return /^https?:\/\//i.test(base) ? new URL(base).origin : ""; } catch { return ""; }
}

export const apiUrl = (path: string) => API_BASE + (path.startsWith("/") ? path : "/" + path);
