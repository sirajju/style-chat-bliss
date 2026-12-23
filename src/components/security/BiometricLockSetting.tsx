import { useEffect, useRef, useState } from "react";
import { Fingerprint } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useToast } from "@/hooks/use-toast";
import { detectPlatform } from "@/lib/platform";
import { lockoutRemainingMs, verifyAppLockPin, type AppLockConfig } from "@/lib/app-lock";
import { authenticateBiometric, biometricStatus, currentPinConfig, removeBiometric, type BiometricStatus } from "@/lib/native-biometric";

export function BiometricLockSetting({ account, config, disabled }: { account: string; config: AppLockConfig; disabled?: boolean }) {
  const { toast } = useToast();
  const [status, setStatus] = useState<BiometricStatus | null>(null);
  const [confirm, setConfirm] = useState<"enroll" | "remove" | null>(null);
  const [pin, setPin] = useState("");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const task = useRef<AbortController | null>(null);
  const mounted = useRef(true);
  const android = detectPlatform() === "android";
  const refresh = async () => {
    const next = await biometricStatus(account, config);
    if (mounted.current && currentPinConfig(account, config)) setStatus(next);
  };
  useEffect(() => {
    mounted.current = true;
    if (!android) return;
    void refresh();
    const resumed = () => { if (!task.current) void refresh(); };
    window.addEventListener("bliss:android-resume", resumed);
    return () => {
      mounted.current = false; task.current?.abort();
      window.removeEventListener("bliss:android-resume", resumed);
    };
  }, [android, account, config.salt, config.hash, config.iterations]);

  const apply = async () => {
    if (!confirm || disabled || task.current) return;
    const controller = new AbortController();
    task.current = controller;
    setBusy(true); setError("");
    const entered = pin;
    setPin("");
    try {
      const current = currentPinConfig(account, config);
      if (!current || lockoutRemainingMs(current) > 0 || !await verifyAppLockPin(current, entered)) {
        if (!controller.signal.aborted) setError("Enter the correct current Bliss PIN. If locked out, wait and try again.");
        return;
      }
      if (controller.signal.aborted || !currentPinConfig(account, config) || document.querySelector("[data-bliss-app-locked]")) return;
      if (confirm === "enroll") {
        const result = await authenticateBiometric("enroll", account, config, controller.signal);
        if (controller.signal.aborted) return;
        if (!result.authenticated) { setError(result.reason || "Biometric setup cancelled."); return; }
        if (document.querySelector("[data-bliss-app-locked]")) { await removeBiometric(account, config); return; }
        toast({ title: "Biometric unlock enabled" });
      } else {
        await removeBiometric(account, config);
        if (controller.signal.aborted) return;
        toast({ title: "Biometric unlock turned off" });
      }
      setConfirm(null);
    } catch (err) {
      if (!controller.signal.aborted) setError(err instanceof Error ? err.message : "Could not change biometric unlock.");
    } finally {
      if (task.current === controller) {
        task.current = null;
        if (mounted.current) { setBusy(false); void refresh(); }
      }
    }
  };

  if (!android) return null;
  return <div className="space-y-2.5 rounded-xl border border-border bg-muted/30 p-3">
    <div className="flex items-start gap-2">
      <Fingerprint className="mt-0.5 h-5 w-5 shrink-0 text-[var(--bliss-selected-text)]" aria-hidden="true" />
      <div className="min-w-0 flex-1">
        <h5 className="text-sm font-medium">Biometric unlock</h5>
        <p className="text-xs text-muted-foreground">Use Android's enrolled strong fingerprint or face recognition. Your Bliss PIN remains the fallback.</p>
        <p className="mt-1 text-xs font-medium">{status ? status.enabled ? "Enabled" : "Off" : "Checking Android biometrics…"}</p>
        {status?.reason && <p className="text-xs text-muted-foreground">{status.reason}</p>}
      </div>
    </div>
    {status && !confirm && <Button type="button" variant="outline" className="min-h-10 w-full" disabled={disabled || busy || (!status.enabled && !status.available)} onClick={() => { setError(""); setConfirm(status.enabled ? "remove" : "enroll"); }}>
      {status.enabled ? "Turn off biometric unlock" : "Enable biometric unlock"}
    </Button>}
    {confirm && <div className="space-y-2">
      <label htmlFor="bio-confirm-pin" className="block text-xs font-medium">Confirm current Bliss PIN</label>
      <Input id="bio-confirm-pin" type="password" inputMode="numeric" autoComplete="off" value={pin} disabled={disabled || busy} onChange={ev => setPin(ev.target.value)} onKeyDown={ev => { if (ev.key === "Enter") void apply(); }} />
      <div className="flex flex-wrap justify-end gap-2">
        <Button type="button" variant="ghost" disabled={disabled || busy} onClick={() => { setConfirm(null); setPin(""); setError(""); }}>Cancel</Button>
        <Button type="button" disabled={disabled || busy || !pin.trim()} onClick={() => void apply()}>{busy ? "Confirming…" : confirm === "enroll" ? "Continue" : "Turn off"}</Button>
      </div>
    </div>}
    {error && <p role="alert" className="text-xs text-destructive">{error}</p>}
  </div>;
}
