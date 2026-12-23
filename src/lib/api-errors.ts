/**
 * Turns API failures into specific, user-facing messages and safe
 * development diagnostics.
 *
 * A browser engine deliberately reports DNS, TLS, refused connections and
 * CORS refusals as the same opaque network error, so the app cannot tell those
 * apart. What it can tell apart (no response, timeout, server refusal codes,
 * HTTP status) is reported precisely.
 *
 * Diagnostics never include request or response bodies, headers, cookies,
 * query strings, passwords, tokens, keys or message content: only the method,
 * the URL path, the status, the server's error code and the transport error
 * name.
 */

export type ApiFailure = { status: number; code?: string; detail?: string };

const hostOf = (server: string) => {
  try { return new URL(server).host; } catch { return ""; }
};

export function apiErrorMessage(failure: ApiFailure, server = ""): string {
  const at = hostOf(server) ? ` at ${hostOf(server)}` : "";
  const { status, code, detail } = failure;
  if (code === "SERVER_NOT_CONFIGURED") return "Choose your Bliss server first (Server address below).";
  if (status === 0) {
    if (detail === "ECONNABORTED" || detail === "ETIMEDOUT") return `The Bliss server${at} took too long to respond. Check your connection and try again.`;
    return `Can't reach the Bliss server${at}. Check the server address, your network or VPN, and that the server's HTTPS certificate is trusted on this device.`;
  }
  if (code === "CROSS_SITE_REQUEST" || code === "ORIGIN_NOT_ALLOWED")
    return `The server${at} refused this app's origin. The server owner must allow it with BLISS_APP_ORIGINS (see docs/ANDROID.md).`;
  if (status === 429 || code === "TRY_AGAIN_LATER") return "Too many attempts. Try again in 15 minutes.";
  if (status >= 500) return `The Bliss server${at} had a problem (${code || "HTTP " + status}). Try again shortly.`;
  return `Something went wrong (${code || "HTTP " + status}).`;
}

/** Strips query and fragment so names or search terms never reach the log. */
export function safePath(url: string): string {
  return String(url || "").split(/[?#]/, 1)[0];
}

export function apiDiagnostic(method: string, url: string, failure: ApiFailure, base = ""): string {
  const parts = [`[bliss-api] ${(method || "GET").toUpperCase()} ${safePath(url)} -> ${failure.status || "no response"}`];
  if (failure.code) parts.push(failure.code);
  if (failure.detail) parts.push(`(${failure.detail})`);
  if (/^https?:\/\//i.test(base)) parts.push(`server=${safePath(base)}`);
  return parts.join(" ");
}
