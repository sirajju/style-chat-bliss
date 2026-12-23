import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { Fingerprint, Lock, Unlock } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { BlissMark } from "@/components/BlissLogo";
import {
  clearAppLockConfig, clearFailedUnlocks, getAppLockConfig, lockoutRemainingMs,
  recordFailedUnlock, saveAppLockConfig, shouldAutoLock, verifyAppLockPin,
  type AppLockConfig,
} from "@/lib/app-lock";
import { authenticateBiometric, biometricStatus, currentPinConfig, nativeBiometricSupported, removeBiometric, type BiometricStatus } from "@/lib/native-biometric";
import { APP_LOCK_CHANGED, APP_LOCK_NOW } from "./AppLockSettings";

/** Local privacy screen; neither PIN nor biometric unlock replaces session authentication. */
export function AppLockGate({ accountId, onSignOut, onLockChange }: { accountId: string | null; onSignOut: () => Promise<boolean>; onLockChange?: (locked: boolean) => void }) {
  const [config, setConfig] = useState(() => getAppLockConfig(accountId));
  const [locked, setLocked] = useState(() => !!getAppLockConfig(accountId));
  const [pin, setPin] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [bio, setBio] = useState<BiometricStatus | null>(null);
  const task = useRef<AbortController | null>(null);
  const mounted = useRef(true);
  const overlay = useRef<HTMLDivElement>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const visible = !!config && locked && !!accountId;

  useEffect(() => {
    mounted.current = true;
    task.current?.abort(); task.current = null;
    const next = getAppLockConfig(accountId);
    setConfig(next); setLocked(!!next); setPin(""); setError(""); setBusy(false); setBio(null);
    return () => { mounted.current = false; task.current?.abort(); };
  }, [accountId]);

  useEffect(() => {
    const sync = () => {
      task.current?.abort(); task.current = null; setBusy(false);
      const next = getAppLockConfig(accountId);
      setConfig(next);
      if (!next) setLocked(false);
    };
    const lockNow = () => {
      if (getAppLockConfig(accountId)) {
        task.current?.abort(); task.current = null; setBusy(false);
        setLocked(true); setPin(""); setError("");
      }
    };
    window.addEventListener(APP_LOCK_CHANGED, sync);
    window.addEventListener(APP_LOCK_NOW, lockNow);
    return () => {
      window.removeEventListener(APP_LOCK_CHANGED, sync);
      window.removeEventListener(APP_LOCK_NOW, lockNow);
    };
  }, [accountId]);

  useEffect(() => {
    if (!config || locked || config.timeoutMinutes <= 0) return;
    let lastActive = Date.now();
    const touch = () => { lastActive = Date.now(); };
    const check = () => {
      if (shouldAutoLock(config, lastActive)) { setLocked(true); setPin(""); setError(""); }
    };
    const timer = window.setInterval(check, 10_000);
    window.addEventListener("pointerdown", touch, { passive: true });
    window.addEventListener("keydown", touch, { passive: true });
    window.addEventListener("bliss:android-resume", check);
    document.addEventListener("visibilitychange", check);
    return () => {
      window.clearInterval(timer);
      window.removeEventListener("pointerdown", touch);
      window.removeEventListener("keydown", touch);
      window.removeEventListener("bliss:android-resume", check);
      document.removeEventListener("visibilitychange", check);
    };
  }, [config, locked]);

  useEffect(() => {
    if (!visible || !accountId || !config || !nativeBiometricSupported()) { setBio(null); return; }
    let live = true;
    const check = async () => {
      const status = await biometricStatus(accountId, config);
      if (live && currentPinConfig(accountId, config)) setBio(status);
    };
    void check();
    const resumed = () => { if (!task.current) void check(); };
    window.addEventListener("bliss:android-resume", resumed);
    return () => { live = false; window.removeEventListener("bliss:android-resume", resumed); };
  }, [visible, accountId, config?.salt, config?.hash, config?.iterations]);

  useLayoutEffect(() => { onLockChange?.(visible); }, [visible, onLockChange]);
  // Lock is a separate body portal. Inert the entire underlying workspace and
  // other portals, including ones that were open before the lock appeared.
  useLayoutEffect(() => {
    if (!visible || !overlay.current) return;
    const node = overlay.current;
    const previous = new Map<HTMLElement, boolean>();
    const protect = () => {
      for (const child of Array.from(document.body.children)) {
        if (!(child instanceof HTMLElement) || child === node || child.contains(node)) continue;
        if (!previous.has(child)) previous.set(child, child.inert);
        child.inert = true;
      }
    };
    protect();
    const observer = new MutationObserver(protect);
    observer.observe(document.body, { childList: true });
    const guard = (event: FocusEvent) => {
      if (!node.contains(event.target as Node)) { event.stopImmediatePropagation(); heading.current?.focus({ preventScroll: true }); }
    };
    document.addEventListener("focusin", guard, true);
    heading.current?.focus({ preventScroll: true });
    return () => {
      observer.disconnect(); document.removeEventListener("focusin", guard, true);
      for (const [child, wasInert] of previous) child.inert = wasInert;
    };
  }, [visible]);

  if (!config || !locked || !accountId) return null;

  const startAttempt = () => {
    if (task.current) return null;
    const current = currentPinConfig(accountId, config);
    if (!current) { setError("App lock changed. Reload Bliss and try again."); return null; }
    const wait = lockoutRemainingMs(current);
    if (wait > 0) { setError(`Too many attempts. Try again in ${Math.ceil(wait / 1000)}s.`); return null; }
    const controller = new AbortController();
    task.current = controller; setBusy(true); setError("");
    return { controller, current };
  };
  const endAttempt = (controller: AbortController) => {
    if (task.current === controller) { task.current = null; if (mounted.current) setBusy(false); }
  };
  const unlockScreen = (current: AppLockConfig, controller: AbortController) => {
    const latest = currentPinConfig(accountId, current);
    if (controller.signal.aborted || !mounted.current || !latest || lockoutRemainingMs(latest) > 0) return;
    const clean = clearFailedUnlocks(latest);
    saveAppLockConfig(accountId, clean); setConfig(clean); setLocked(false); setPin(""); setError("");
  };
  const unlock = async () => {
    const start = startAttempt(); if (!start) return;
    const { controller, current } = start;
    try {
      const ok = await verifyAppLockPin(current, pin);
      const latest = currentPinConfig(accountId, current);
      if (controller.signal.aborted || !latest || !mounted.current) return;
      if (ok) unlockScreen(current, controller);
      else {
        const updated = recordFailedUnlock(latest);
        saveAppLockConfig(accountId, updated); setConfig(updated); setPin("");
        const rem = lockoutRemainingMs(updated);
        setError(rem > 0 ? `Too many attempts. Try again in ${Math.ceil(rem / 1000)}s.` : "Incorrect PIN.");
      }
    } finally { endAttempt(controller); }
  };
  const unlockBiometric = async () => {
    const start = startAttempt(); if (!start) return;
    const { controller, current } = start;
    try {
      const result = await authenticateBiometric("unlock", accountId, current, controller.signal);
      if (controller.signal.aborted || !mounted.current) return;
      if (result.authenticated) unlockScreen(current, controller);
      else {
        setError(result.reason || "Use your Bliss PIN to unlock.");
        const next = await biometricStatus(accountId, current);
        if (!controller.signal.aborted && mounted.current) setBio(next);
      }
    } catch (err) {
      if (!controller.signal.aborted && mounted.current) setError(err instanceof Error ? err.message : "Biometrics unavailable. Use your PIN.");
    } finally { endAttempt(controller); }
  };
  const forgot = async () => {
    if (task.current) return;
    const controller = new AbortController();
    task.current = controller; setBusy(true); setError("");
    try {
      // Never erase the PIN gate while the authenticated session is still active.
      if (!await onSignOut()) { if (mounted.current) setError("Could not sign out. Reconnect and try again; Bliss remains locked."); return; }
      await removeBiometric(accountId, config).catch(() => {});
      clearAppLockConfig(accountId);
      window.location.href = "/login";
    } catch { if (mounted.current) setError("Could not sign out. Bliss remains locked."); }
    finally { endAttempt(controller); }
  };

  return createPortal(
    <div ref={overlay} className="pointer-events-auto fixed inset-0 z-[100] flex items-center justify-center overflow-y-auto bg-background p-6" data-bliss-app-locked role="dialog" aria-modal="true" aria-labelledby="bliss-lock-title" onKeyDown={event => {
      event.stopPropagation();
      if (event.key !== "Tab") return;
      const items = Array.from(overlay.current?.querySelectorAll<HTMLElement>('button:not(:disabled),input:not(:disabled)') ?? []);
      const first = items[0], last = items[items.length - 1];
      if (first && last && (event.shiftKey ? document.activeElement === first || document.activeElement === heading.current : document.activeElement === last)) {
        event.preventDefault(); (event.shiftKey ? last : first).focus();
      }
    }}>
      <div className="w-full max-w-sm space-y-5 rounded-2xl border border-border bg-card p-6 text-center shadow-lg">
        <div className="mx-auto grid h-14 w-14 place-items-center"><BlissMark className="h-12 w-12" /></div>
        <div className="space-y-1">
          <h2 ref={heading} tabIndex={-1} id="bliss-lock-title" className="flex items-center justify-center gap-1.5 text-lg font-semibold outline-none"><Lock className="h-4 w-4 text-muted-foreground" /> Bliss is locked</h2>
          <p className="text-xs text-muted-foreground">{bio?.enabled && bio.available ? "Use biometrics or enter your Bliss PIN." : "Enter your Bliss PIN to unlock this device."}</p>
        </div>
        <div className="space-y-2.5">
          {bio?.enabled && bio.available && <Button type="button" variant="outline" className="h-12 w-full gap-2" disabled={busy} onClick={() => void unlockBiometric()}><Fingerprint className="h-5 w-5" aria-hidden="true" /> Unlock with biometrics</Button>}
          {bio?.enabled && !bio.available && <p className="text-xs text-muted-foreground">{bio.reason}</p>}
          <Input type="password" inputMode="numeric" autoComplete="off" value={pin} disabled={busy} onChange={e => setPin(e.target.value)} onKeyDown={e => { if (e.key === "Enter" && pin.trim()) void unlock(); }} placeholder="PIN" aria-label="Enter PIN" className="h-11 text-center text-lg tracking-widest" />
          {error && <p role="alert" className="text-xs text-destructive">{error}</p>}
          <Button type="button" className="h-11 w-full" disabled={busy || !pin.trim()} onClick={() => void unlock()}><Unlock className="mr-1.5 h-4 w-4" /> Unlock with PIN</Button>
        </div>
        <button type="button" disabled={busy} onClick={() => void forgot()} className="text-xs text-muted-foreground underline underline-offset-2 hover:text-foreground disabled:opacity-50">Forgot PIN? Sign out instead</button>
      </div>
    </div>,
    document.body
  );
}
