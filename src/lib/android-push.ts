import { API_BASE } from "./api-base.ts";
import { detectPlatform } from "./platform.ts";

type Status = { configured: boolean; permitted: boolean; binding: string; scope: string };
type Request = (path: string, config?: { method?: string; data?: unknown }) => Promise<{ status: number; data?: any }>;
type NativePlugin = {
  status(): Promise<Status>;
  prepare(): Promise<{ token: string }>;
  refresh(input: { binding: string }): Promise<{ token: string }>;
  activate(input: { binding: string; scope: string }): Promise<void>;
  clear(): Promise<void>;
  test(): Promise<void>;
};

function plugin(): NativePlugin | undefined {
  if (detectPlatform() !== "android") return;
  return (window as unknown as { Capacitor?: { Plugins?: { BlissNotifications?: NativePlugin } } }).Capacitor?.Plugins?.BlissNotifications;
}
export const nativePushScope = (account: string) => API_BASE + "|" + account;
let revision = 0;
let tail: Promise<unknown> = Promise.resolve();
function ordered<T>(run: () => Promise<T>): Promise<T> {
  const next = tail.then(run, run);
  tail = next.catch(() => {});
  return next;
}

export async function androidPushStatus(): Promise<Status | null> {
  try { return await plugin()?.status() ?? null; } catch { return null; }
}

/** Invalidate in-flight enrolment before logout or server/account switching. */
export async function clearNativePush(): Promise<void> {
  revision++;
  try { await plugin()?.clear(); } catch { /* server logout also revokes the registration */ }
}

export function enableNativePush(account: string, request: Request): Promise<void> {
  return ordered(async () => {
    const bridge = plugin();
    if (!bridge) throw Error("Install an Android build with native notification support.");
    const generation = ++revision;
    const scope = nativePushScope(account);
    const { token } = await bridge.prepare();
    if (generation !== revision) throw Error("Notification setup was cancelled.");
    const binding = crypto.randomUUID();
    const response = await request("/android/push", { method: "PUT", data: { token, binding } });
    if (response.status !== 200) throw Error("The Bliss server could not register notifications.");
    // Never activate an old account after a sign-out or server switch.
    if (generation !== revision) throw Error("Notification setup was cancelled.");
    try {
      await bridge.activate({ binding, scope });
      if (generation !== revision) await bridge.clear();
    } catch {
      await bridge.clear().catch(() => {});
      await request("/android/push", { method: "DELETE" });
      throw Error("Could not enable notifications on Android.");
    }
  });
}

export function disableNativePush(request: Request): Promise<void> {
  return ordered(async () => {
    ++revision;
    // Local suppression comes first, even when the server cannot be reached.
    const bridge = plugin();
    if (bridge) await bridge.clear();
    const result = await request("/android/push", { method: "DELETE" });
    if (result.status !== 200) throw Error("Alerts are off on this phone. Server deregistration could not be confirmed.");
  });
}

let lastSync = 0;
let lastAccount = "";
/** Rotate FCM tokens only for an already enabled, matching authenticated session. */
export function reconcileNativePush(account: string, request: Request): Promise<void> {
  if (!plugin()) return Promise.resolve();
  const scope = nativePushScope(account);
  if (scope === lastAccount && Date.now() - lastSync < 30000) return Promise.resolve();
  lastAccount = scope; lastSync = Date.now();
  return ordered(async () => {
    const bridge = plugin();
    if (!bridge) return;
    const generation = revision;
    const status = await bridge.status();
    if (!status.binding) return;
    if (status.scope !== scope) { await clearNativePush(); return; }
    if (!status.permitted || !status.configured) {
      await clearNativePush();
      await request("/android/push", { method: "DELETE" });
      return;
    }
    const server = await request("/android/push");
    if (generation !== revision || server.status !== 200) return;
    if (!server.data?.available || !server.data?.enabled || server.data.binding !== status.binding) {
      await clearNativePush(); return;
    }
    const { token } = await bridge.refresh({ binding: status.binding });
    if (generation === revision) await request("/android/push", { method: "PUT", data: { token, binding: status.binding, refresh: true } });
  }).catch(() => { /* no permission prompt or registration on a transient failure */ });
}

export async function testNativePush(): Promise<void> {
  const bridge = plugin();
  if (!bridge) throw Error("Native notification support is unavailable.");
  await bridge.test();
}
