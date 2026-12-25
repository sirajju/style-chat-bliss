/** Why this account can't be used: waiting for the owner's approval, or banned (with the owner's reason). */
export type AccountGate = { kind: "pending" | "banned"; reason: string };

const KEY = "bliss:account-gate";

/** Reads the server's 403 answer. Anything that isn't a pending or banned account is not a gate. */
export function accountGate(status: number, data: unknown): AccountGate | null {
  const body = (data ?? {}) as { code?: unknown; reason?: unknown };
  if (status === 202 && body.code === "REGISTER_PENDING") return { kind: "pending", reason: "" };
  if (status !== 403) return null;
  if (body.code === "ACCOUNT_PENDING") return { kind: "pending", reason: "" };
  if (body.code === "ACCOUNT_BANNED") return { kind: "banned", reason: typeof body.reason === "string" ? body.reason.slice(0, 300) : "" };
  return null;
}

export function rememberGate(gate: AccountGate) {
  try { sessionStorage.setItem(KEY, JSON.stringify(gate)); } catch { /* private mode: the page falls back to the banned text */ }
}

export function recalledGate(): AccountGate {
  try {
    const saved = JSON.parse(sessionStorage.getItem(KEY) ?? "null");
    if (saved && (saved.kind === "pending" || saved.kind === "banned")) return { kind: saved.kind, reason: String(saved.reason ?? "").slice(0, 300) };
  } catch { /* fall through */ }
  return { kind: "banned", reason: "" };
}

export type Maintenance = { message: string; until: number };

export function maintenanceFrom(status: number, data: unknown): Maintenance | null {
  const body = (data ?? {}) as { code?: unknown; message?: unknown; until?: unknown };
  if (status !== 503 || body.code !== "MAINTENANCE") return null;
  return { message: typeof body.message === "string" ? body.message.slice(0, 500) : "", until: typeof body.until === "number" ? body.until : 0 };
}
