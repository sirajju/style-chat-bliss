import { useEffect, useState } from "react";
import { Lock, Unlock } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { BlissMark } from "@/components/BlissLogo";
import {
  clearAppLockConfig,
  clearFailedUnlocks,
  getAppLockConfig,
  lockoutRemainingMs,
  recordFailedUnlock,
  saveAppLockConfig,
  shouldAutoLock,
  verifyAppLockPin,
} from "@/lib/app-lock";
import { APP_LOCK_CHANGED, APP_LOCK_NOW } from "./AppLockSettings";

/** P3.4 — Full-screen PIN lock overlay covering the chat workspace when locked. */
export function AppLockGate({ accountId, onSignOut, onLockChange }: { accountId: string | null; onSignOut: () => void; onLockChange?: (locked: boolean) => void }) {
  const [config, setConfig] = useState(() => getAppLockConfig(accountId));
  const [locked, setLocked] = useState(() => !!getAppLockConfig(accountId));
  const [pin, setPin] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const next = getAppLockConfig(accountId);
    setConfig(next);
    setLocked(!!next);
    setPin("");
    setError("");
  }, [accountId]);

  useEffect(() => {
    const sync = () => {
      const next = getAppLockConfig(accountId);
      setConfig(next);
      if (!next) setLocked(false);
    };
    const lockNow = () => {
      if (getAppLockConfig(accountId)) {
        setLocked(true);
        setPin("");
        setError("");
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
    const timer = window.setInterval(() => {
      if (shouldAutoLock(config, lastActive)) {
        setLocked(true);
        setPin("");
        setError("");
      }
    }, 10_000);
    window.addEventListener("pointerdown", touch, { passive: true });
    window.addEventListener("keydown", touch, { passive: true });
    return () => {
      window.clearInterval(timer);
      window.removeEventListener("pointerdown", touch);
      window.removeEventListener("keydown", touch);
    };
  }, [config, locked]);

  useEffect(() => { onLockChange?.(!!config && locked && !!accountId); }, [config, locked, accountId, onLockChange]);

  if (!config || !locked || !accountId) return null;

  const unlock = async () => {
    const waitMs = lockoutRemainingMs(config);
    if (waitMs > 0) {
      setError(`Too many attempts. Try again in ${Math.ceil(waitMs / 1000)}s.`);
      return;
    }
    setBusy(true);
    setError("");
    try {
      const ok = await verifyAppLockPin(config, pin);
      if (ok) {
        const clean = clearFailedUnlocks(config);
        saveAppLockConfig(accountId, clean);
        setConfig(clean);
        setLocked(false);
        setPin("");
      } else {
        const updated = recordFailedUnlock(config);
        saveAppLockConfig(accountId, updated);
        setConfig(updated);
        const rem = lockoutRemainingMs(updated);
        setError(rem > 0 ? `Too many attempts. Try again in ${Math.ceil(rem / 1000)}s.` : "Incorrect PIN.");
      }
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="fixed inset-0 z-[100] flex items-center justify-center bg-background/95 p-6 backdrop-blur-sm" data-bliss-app-locked role="dialog" aria-modal="true" aria-label="Bliss is locked">
      <div className="w-full max-w-sm space-y-5 rounded-2xl border border-border bg-card p-6 text-center shadow-lg">
        <div className="mx-auto grid h-14 w-14 place-items-center">
          <BlissMark className="h-12 w-12" />
        </div>
        <div className="space-y-1">
          <h2 className="flex items-center justify-center gap-1.5 text-lg font-semibold">
            <Lock className="h-4 w-4 text-muted-foreground" /> Bliss is locked
          </h2>
          <p className="text-xs text-muted-foreground">Enter your PIN to unlock this browser.</p>
        </div>
        <div className="space-y-2.5">
          <Input
            type="password"
            inputMode="numeric"
            autoComplete="off"
            value={pin}
            onChange={e => setPin(e.target.value)}
            onKeyDown={e => { if (e.key === "Enter") void unlock(); }}
            placeholder="PIN"
            aria-label="Enter PIN"
            className="h-11 text-center text-lg tracking-widest"
          />
          {error && <p role="alert" className="text-xs text-destructive">{error}</p>}
          <Button type="button" className="h-11 w-full" disabled={busy || !pin.trim()} onClick={() => void unlock()}>
            <Unlock className="mr-1.5 h-4 w-4" /> Unlock
          </Button>
        </div>
        <button
          type="button"
          onClick={() => { clearAppLockConfig(accountId); onSignOut(); }}
          className="text-xs text-muted-foreground underline underline-offset-2 hover:text-foreground"
        >
          Forgot PIN? Sign out instead
        </button>
      </div>
    </div>
  );
}
