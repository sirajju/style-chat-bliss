import { useState } from "react";
import { BiometricLockSetting } from "./BiometricLockSetting";
import { removeBiometric } from "@/lib/native-biometric";
import { Lock, Unlock } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useToast } from "@/hooks/use-toast";
import {
  APP_LOCK_TIMEOUTS,
  clearAppLockConfig,
  createAppLockConfig,
  getAppLockConfig,
  saveAppLockConfig,
  validatePin,
  verifyAppLockPin,
  type AppLockConfig,
} from "@/lib/app-lock";

export const APP_LOCK_CHANGED = "bliss:app-lock-changed";
export const APP_LOCK_NOW = "bliss:app-lock-now";

/** P3.4 — App lock settings inside Settings → Privacy. */
export function AppLockSettings({ accountId, disabled }: { accountId: string | null; disabled?: boolean }) {
  const { toast } = useToast();
  const [config, setConfig] = useState<AppLockConfig | null>(() => getAppLockConfig(accountId));
  const [pin, setPin] = useState("");
  const [confirmPin, setConfirmPin] = useState("");
  const [timeoutMinutes, setTimeoutMinutes] = useState<number>(() => getAppLockConfig(accountId)?.timeoutMinutes ?? 5);
  const [disablePin, setDisablePin] = useState("");
  const [showDisable, setShowDisable] = useState(false);
  const [busy, setBusy] = useState(false);

  if (disabled || !accountId) {
    return (
      <div className="rounded-xl border border-border p-3 text-sm text-muted-foreground">
        Sign in to configure App lock on this device.
      </div>
    );
  }

  const notify = () => window.dispatchEvent(new Event(APP_LOCK_CHANGED));

  const enable = async () => {
    const check = validatePin(pin);
    if (!check.ok) {
      toast({ title: check.error || "Invalid PIN.", variant: "destructive" });
      return;
    }
    if (pin !== confirmPin) {
      toast({ title: "PINs do not match", variant: "destructive" });
      return;
    }
    setBusy(true);
    try {
      const next = await createAppLockConfig(pin, timeoutMinutes);
      saveAppLockConfig(accountId, next);
      setConfig(next);
      setPin("");
      setConfirmPin("");
      notify();
      toast({ title: "App lock enabled on this device" });
    } finally {
      setBusy(false);
    }
  };

  const updateTimeout = (minutes: number) => {
    setTimeoutMinutes(minutes);
    if (!config) return;
    const next = { ...config, timeoutMinutes: minutes };
    saveAppLockConfig(accountId, next);
    setConfig(next);
    notify();
  };

  const disable = async () => {
    if (!config) return;
    setBusy(true);
    try {
      const ok = await verifyAppLockPin(config, disablePin);
      if (!ok) {
        toast({ title: "Wrong PIN", variant: "destructive" });
        return;
      }
      let keyRemoved = true;
      try { await removeBiometric(accountId, config); } catch { keyRemoved = false; }
      clearAppLockConfig(accountId);
      setConfig(null);
      setDisablePin("");
      setShowDisable(false);
      notify();
      toast({ title: "App lock turned off", description: keyRemoved ? undefined : "The old biometric key could not be removed, but a new PIN uses a different enrollment." });
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="space-y-3 rounded-xl border border-border p-3">
      <div className="flex items-start gap-2.5">
        <Lock className="mt-0.5 h-4 w-4 shrink-0 text-[var(--bliss-selected-text)]" />
        <div className="min-w-0 flex-1">
          <h4 className="text-sm font-medium text-foreground">App lock (this device)</h4>
          <p className="text-xs text-muted-foreground">
            Adds a local privacy screen on this device. It does not replace encryption or session sign-in.
          </p>
        </div>
      </div>

      {!config ? (
        <div className="space-y-2.5">
          <Input
            type="password"
            inputMode="numeric"
            autoComplete="off"
            value={pin}
            onChange={e => setPin(e.target.value)}
            placeholder="New PIN (4–12 digits)"
            aria-label="New app lock PIN"
            className="h-10"
          />
          <Input
            type="password"
            inputMode="numeric"
            autoComplete="off"
            value={confirmPin}
            onChange={e => setConfirmPin(e.target.value)}
            placeholder="Confirm PIN"
            aria-label="Confirm app lock PIN"
            className="h-10"
          />
          <select
            value={timeoutMinutes}
            onChange={e => setTimeoutMinutes(Number(e.target.value))}
            aria-label="Auto-lock timeout"
            className="h-10 w-full rounded-md border border-border bg-background px-3 text-sm"
          >
            {APP_LOCK_TIMEOUTS.map(t => (
              <option key={t.minutes} value={t.minutes}>{t.label}</option>
            ))}
          </select>
          <Button type="button" className="min-h-10 w-full" disabled={busy} onClick={() => void enable()}>
            Enable app lock
          </Button>
        </div>
      ) : (
        <div className="space-y-2.5">
          <select
            value={timeoutMinutes}
            onChange={e => updateTimeout(Number(e.target.value))}
            aria-label="Auto-lock timeout"
            className="h-10 w-full rounded-md border border-border bg-background px-3 text-sm"
          >
            {APP_LOCK_TIMEOUTS.map(t => (
              <option key={t.minutes} value={t.minutes}>{t.label}</option>
            ))}
          </select>
          <div className="flex flex-wrap gap-2">
            <Button type="button" variant="outline" size="sm" className="min-h-9" onClick={() => window.dispatchEvent(new Event(APP_LOCK_NOW))}>
              <Lock className="mr-1.5 h-3.5 w-3.5" /> Lock now
            </Button>
            {!showDisable && (
              <Button type="button" variant="ghost" size="sm" className="min-h-9 text-destructive hover:text-destructive" onClick={() => setShowDisable(true)}>
                Turn off
              </Button>
            )}
          </div>
          <BiometricLockSetting key={config.salt} account={accountId} config={config} disabled={busy || showDisable} />
          {showDisable && (
            <div className="space-y-2 rounded-lg border border-destructive/40 bg-destructive/5 p-2.5">
              <Input
                type="password"
                inputMode="numeric"
                autoComplete="off"
                value={disablePin}
                onChange={e => setDisablePin(e.target.value)}
                placeholder="Enter current PIN to turn off"
                aria-label="Current PIN"
                className="h-9"
              />
              <div className="flex justify-end gap-2">
                <Button type="button" variant="outline" size="sm" className="h-8" onClick={() => { setShowDisable(false); setDisablePin(""); }}>Cancel</Button>
                <Button type="button" variant="destructive" size="sm" className="bliss-danger-button h-8" disabled={busy} onClick={() => void disable()}>
                  <Unlock className="mr-1 h-3.5 w-3.5" /> Turn off
                </Button>
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
