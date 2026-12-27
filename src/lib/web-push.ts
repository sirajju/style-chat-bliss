import { withPermissionHint } from "./permission-hint";

type Fetch = (url: string, options?: { method?: string; data?: unknown }) => Promise<{ status: number; data?: unknown }>;

export const webPushSupported = () =>
  window.isSecureContext && "serviceWorker" in navigator && "PushManager" in window && "Notification" in window;

/** Which step failed, so the message can say what to do. */
export class PushSetupError extends Error {
  constructor(readonly step: "permission" | "service" | "subscribe" | "server", readonly detail = "") { super(step); }
}

export function pushSetupMessage(error: unknown): string {
  if (!(error instanceof PushSetupError)) return "Push setup failed. Check browser support and network access.";
  const brave = "brave" in navigator;
  const text = {
    permission: "Notifications are blocked for this site. Allow them from the lock icon next to the address, then try again.",
    service: "Push setup failed: the browser could not start Bliss's background worker. Reload the page and try again.",
    subscribe: brave
      ? "Brave blocks push until you turn on \u201cUse Google services for push messaging\u201d in Settings \u203a Privacy and security. Turn it on, restart Brave, then try again."
      : "Push setup failed: this browser's push service refused. Check that notifications aren't blocked for this site.",
    server: "Push setup failed: the server didn't accept this browser's push address.",
  }[error.step];
  return text + (error.detail ? ` (${error.detail})` : "");
}

const describe = (e: unknown) => e instanceof Error ? [e.name !== "Error" ? e.name : "", e.message].filter(Boolean).join(": ") : "";

/** Asks for notifications (with the pointing hint) and subscribes this browser to Web Push. */
export async function enableWebPush(fetch: Fetch, publicKey?: string): Promise<void> {
  let key = publicKey;
  if (!key) {
    const r = await fetch("/push");
    key = (r.data as { publicKey?: string } | undefined)?.publicKey;
    if (r.status !== 200 || !key) throw new PushSetupError("server", `HTTP ${r.status}`);
  }
  if ((await withPermissionHint("notifications", () => Notification.requestPermission())) !== "granted")
    throw new PushSetupError("permission");
  let registration: ServiceWorkerRegistration;
  try {
    await navigator.serviceWorker.register("/bliss-push.js", { updateViaCache: "none" });
    registration = await navigator.serviceWorker.ready;
  } catch (e) { throw new PushSetupError("service", describe(e)); }
  const applicationServerKey = Uint8Array.from(atob(key.replace(/-/g, "+").replace(/_/g, "/")), c => c.charCodeAt(0));
  const options = { userVisibleOnly: true, applicationServerKey };
  let sub: PushSubscription;
  try {
    try { sub = await registration.pushManager.subscribe(options); }
    catch {
      // A subscription made earlier with another server key blocks a new one: drop it and try once more.
      await (await registration.pushManager.getSubscription())?.unsubscribe();
      sub = await registration.pushManager.subscribe(options);
    }
  } catch (e) { throw new PushSetupError("subscribe", describe(e)); }
  const { endpoint, keys } = sub.toJSON();
  const r = await fetch("/push", { method: "PUT", data: { endpoint, keys } });
  if (r.status !== 200) throw new PushSetupError("server", `HTTP ${r.status}${endpoint ? " \u00b7 " + new URL(endpoint).hostname : ""}`);
}

/**
 * Notifications are already allowed: make sure this browser is subscribed, without any prompt.
 * Resolves "on" when it already was, "new" when it was just turned on, false when push isn't available.
 */
export async function ensureWebPush(fetch: Fetch): Promise<"on" | "new" | false> {
  if (!webPushSupported() || Notification.permission !== "granted") return false;
  const r = await fetch("/push");
  const data = r.data as { publicKey?: string; enabled?: boolean } | undefined;
  if (r.status !== 200 || !data?.publicKey) return false;
  const registration = await navigator.serviceWorker.getRegistration("/");
  if (data.enabled && await registration?.pushManager.getSubscription()) return "on";
  await enableWebPush(fetch, data.publicKey);
  return "new";
}
