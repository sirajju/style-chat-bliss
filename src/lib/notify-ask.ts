// Notifications are on by default, like WhatsApp: Bliss asks each time it opens until they're allowed,
// and turns Web Push on by itself once the browser allows notifications.

const offKey = "bliss.push-off";
/** Coming back after this long away counts as opening Bliss again. */
export const ASK_AGAIN_AFTER_MS = 10 * 60 * 1000;

/** The person switched Web Push off in Settings on this browser: don't ask, don't turn it back on. */
export function pushTurnedOff(): boolean {
  try { return localStorage.getItem(offKey) === "1"; } catch { return false; }
}

export function setPushTurnedOff(off: boolean) {
  try {
    if (off) localStorage.setItem(offKey, "1");
    else localStorage.removeItem(offKey);
  } catch { /* private mode */ }
}

export type NotifyStep = "none" | "ask" | "blocked" | "subscribe";

/**
 * What Bliss does as it opens: ask (the browser can still show its prompt), explain how to unblock (it can't),
 * quietly subscribe to push (already allowed), or nothing.
 */
export function notifyStep(o: { permission: NotificationPermission | null; turnedOff: boolean; dismissed: boolean }): NotifyStep {
  if (o.permission === null || o.turnedOff) return "none";
  if (o.permission === "granted") return "subscribe";
  if (o.dismissed) return "none";
  return o.permission === "default" ? "ask" : "blocked";
}

/** Whether coming back to Bliss counts as opening it again. */
export const openedAgain = (hiddenAt: number, now: number) => hiddenAt > 0 && now - hiddenAt >= ASK_AGAIN_AFTER_MS;
