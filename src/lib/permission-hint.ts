// While the browser shows its own permission prompt, Bliss dims the page and points at it, like WhatsApp Web.
export type PermissionKind = "notifications" | "camera" | "microphone" | "media";

type Listener = (kind: PermissionKind | null) => void;
const listeners = new Set<Listener>();
let current: PermissionKind | null = null;

export function onPermissionHint(listener: Listener): () => void {
  listeners.add(listener);
  listener(current);
  return () => { listeners.delete(listener); };
}

function show(kind: PermissionKind | null) {
  current = kind;
  listeners.forEach(listener => listener(kind));
}

/** True when the browser is going to ask (so the hint is worth showing). */
export async function willAsk(kind: PermissionKind): Promise<boolean> {
  if (kind === "notifications") return typeof Notification !== "undefined" && Notification.permission === "default";
  const names = kind === "media" ? ["camera", "microphone"] : [kind];
  try {
    const states = await Promise.all(names.map(name => navigator.permissions.query({ name: name as PermissionName })));
    return states.some(state => state.state === "prompt");
  } catch {
    return true; // Browsers without the camera/microphone query (Firefox) still ask.
  }
}

/** Runs [request] with the pointing hint on screen whenever the browser will show its prompt. */
export async function withPermissionHint<T>(kind: PermissionKind, request: () => Promise<T>): Promise<T> {
  const asks = await willAsk(kind).catch(() => false);
  if (asks) show(kind);
  try { return await request(); }
  finally { if (asks) show(null); }
}
