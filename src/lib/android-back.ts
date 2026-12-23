/**
 * Android Back is app navigation, not WebView history. Keep the native event
 * and the ordinary keyboard Escape path separate so one press closes one layer.
 */
export const ANDROID_BACK_EVENT = "bliss:android-back";
type BackHandler = () => boolean;

export function createBackStack() {
  const handlers = new Map<symbol, { priority: number; run: BackHandler }>();
  return {
    register(priority: number, run: BackHandler) {
      const key = Symbol();
      handlers.set(key, { priority, run });
      return () => { handlers.delete(key); };
    },
    handle() {
      for (const { run } of [...handlers.values()].reverse().sort((a, b) => b.priority - a.priority)) {
        if (run()) return true;
      }
      return false;
    },
  };
}

export const androidBackStack = createBackStack();
const overlayEscapes = new WeakMap<Event, "dialog" | "custom">();
export function isAndroidOverlayEscape(event: Event): boolean {
  return overlayEscapes.has(event);
}
export function isAndroidDialogEscape(event: Event): boolean {
  return overlayEscapes.get(event) === "dialog";
}

const DIALOGS = '[role="dialog"][data-state="open"],[role="alertdialog"][data-state="open"],[role="menu"][data-state="open"],[role="listbox"][data-state="open"]';
const CUSTOM = "[data-bliss-escape-layer]";

/** Dispatch through existing overlay Escape handlers, never click arbitrary controls. */
export function handleAndroidBack(doc: Document = document): boolean {
  if (doc.querySelector("[data-bliss-app-locked]")) return true;
  const dialog = doc.querySelector(DIALOGS);
  const custom = doc.querySelector(CUSTOM);
  if (dialog || custom) {
    const event = new KeyboardEvent("keydown", { key: "Escape", code: "Escape", bubbles: true, cancelable: true });
    overlayEscapes.set(event, dialog ? "dialog" : "custom");
    (doc.activeElement ?? doc.body).dispatchEvent(event);
    return true; // even if a busy or non-dismissible overlay refuses to close
  }
  return androidBackStack.handle();
}

/** Only explicit app routes are allowed; never replay arbitrary WebView history. */
export function androidBackRoute(path: string, hasInAppHistory: boolean): "/login" | "history" | null {
  if (path === "/register" || path === "/forgot-password") return "/login";
  if (path === "/privacy" || path === "/terms") return hasInAppHistory ? "history" : "/login";
  return null;
}
