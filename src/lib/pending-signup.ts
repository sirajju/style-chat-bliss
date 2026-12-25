/** A sign-up waiting for its emailed code. Kept for the tab only, never with the password. */
export type PendingSignup = { firstName: string; lastName: string; email: string; challenge: string; at: number };

const KEY = "bliss:pending-signup";
const LIFETIME = 10 * 60 * 1000; // codes expire after 10 minutes

export function rememberPendingSignup(p: Omit<PendingSignup, "at">, now = Date.now()) {
  try { sessionStorage.setItem(KEY, JSON.stringify({ ...p, at: now })); } catch { /* private mode: no resume */ }
}

export function forgetPendingSignup() {
  try { sessionStorage.removeItem(KEY); } catch { /* nothing saved */ }
}

/** The saved sign-up, if it is still young enough for its code to work. */
export function pendingSignup(now = Date.now()): PendingSignup | null {
  try {
    const p = JSON.parse(sessionStorage.getItem(KEY) ?? "null");
    if (!p || typeof p.email !== "string" || typeof p.challenge !== "string" || p.challenge.length !== 64) return null;
    if (typeof p.at !== "number" || now - p.at > LIFETIME) { forgetPendingSignup(); return null; }
    return { firstName: String(p.firstName ?? ""), lastName: String(p.lastName ?? ""), email: p.email, challenge: p.challenge, at: p.at };
  } catch { return null; }
}
