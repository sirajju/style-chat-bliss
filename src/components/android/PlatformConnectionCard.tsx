import { AndroidDeviceEnrollment } from "./AndroidDeviceEnrollment";
import { clearNativeShares } from "@/lib/android-media-picker";
import { useState } from "react";
import { RefreshCw, RotateCcw, ShieldCheck, Smartphone } from "lucide-react";
import { useAxios } from "@/hooks/use-axios";
import { isValidReleasePayload } from "@/lib/android-update";
import { clearNativePush } from "@/lib/android-push";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useToast } from "@/hooks/use-toast";
import {
  clearServerOrigin,
  getPlatformCapabilities,
  getSavedServerOrigin,
  saveServerOrigin,
} from "@/lib/platform";

/** P3.7 / A1 — Platform capability report and (on Android) explicit HTTPS server origin control. */
export function PlatformConnectionCard() {
  const { toast } = useToast();
  const { fetch } = useAxios();
  const caps = getPlatformCapabilities();
  const [saved, setSaved] = useState<string | null>(() => getSavedServerOrigin());
  const [origin, setOrigin] = useState(() => getSavedServerOrigin() || "");
  const [checkingUpdate, setCheckingUpdate] = useState(false);
  const [updateMsg, setUpdateMsg] = useState("");

  const checkRelease = async () => {
    setCheckingUpdate(true);
    setUpdateMsg("");
    try {
      const r = await fetch("/android/release");
      if (r.status !== 200) { setUpdateMsg("Couldn't check release metadata."); return; }
      const checked = isValidReleasePayload(r.data);
      if (!checked.ok || !checked.value) { setUpdateMsg(checked.error || "No signed Android release configured yet."); return; }
      setUpdateMsg(`Latest signed release: v${checked.value.version} (SHA-256 verified before install).`);
    } catch {
      setUpdateMsg("Couldn't check for updates.");
    } finally {
      setCheckingUpdate(false);
    }
  };

  const save = async () => {
    const res = saveServerOrigin(origin);
    if (!res.ok) {
      toast({ title: res.error || "Invalid server address.", variant: "destructive" });
      return;
    }
    const next = getSavedServerOrigin();
    if (next !== saved) { await Promise.all([clearNativePush(), clearNativeShares()]); await fetch("/android/push", { method: "DELETE", timeout: 3000 }); }
    setSaved(next);
    setOrigin(next || "");
    toast({ title: "Server address saved", description: "Reconnecting to the new server…" });
    window.setTimeout(() => window.location.reload(), 600);
  };

  const reset = async () => {
    await Promise.all([clearNativePush(), clearNativeShares()]);
    await fetch("/android/push", { method: "DELETE", timeout: 3000 });
    clearServerOrigin();
    setSaved(null);
    setOrigin("");
    toast({ title: "Server address cleared" });
    window.setTimeout(() => window.location.reload(), 600);
  };

  return (
    <div className="space-y-3 rounded-xl border border-border bg-muted/30 p-3">
      <div className="flex items-start gap-2">
        <Smartphone className="mt-0.5 h-4 w-4 shrink-0 text-[var(--bliss-selected-text)]" />
        <div className="min-w-0 flex-1">
          <h4 className="text-sm font-semibold text-foreground">Platform &amp; connection</h4>
          <p className="text-xs text-muted-foreground">
            Running as <span className="font-medium text-foreground">{caps.platform === "android" ? "Android app" : "Web / PWA"}</span>.
            {caps.bundledAssets ? " Assets bundled locally." : " Same-origin web connection."}
          </p>
        </div>
      </div>

      <div className="flex items-start gap-2 rounded-lg border border-border bg-card p-2.5 text-xs">
        <ShieldCheck className="mt-0.5 h-4 w-4 shrink-0 text-muted-foreground" />
        <div className="min-w-0 flex-1 text-muted-foreground">
          <p className="font-medium text-foreground">Android-only view-once: Not active</p>
          <p>Requires hardware-backed device attestation (planned A2/A3). Ordinary web view-once remains unchanged.</p>
        </div>
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2">
        <Button type="button" variant="outline" size="sm" className="min-h-9 text-xs" disabled={checkingUpdate} onClick={() => void checkRelease()}>
          <RefreshCw className={`mr-1.5 h-3.5 w-3.5 ${checkingUpdate ? "animate-spin" : ""}`} /> Check for Android release
        </Button>
        {updateMsg && <span className="text-xs text-muted-foreground">{updateMsg}</span>}
      </div>

      <AndroidDeviceEnrollment />

      {caps.serverSelectable && (
        <div className="space-y-2">
          <div className="flex gap-2">
            <Input
              value={origin}
              onChange={e => setOrigin(e.target.value)}
              placeholder="https://192.168.1.230:8090"
              aria-label="Bliss server address"
              className="h-10 flex-1 font-mono text-xs"
            />
            <Button type="button" size="sm" className="min-h-10" onClick={save}>
              Save
            </Button>
          </div>
          {saved && (
            <Button type="button" variant="ghost" size="sm" className="min-h-8 px-2 text-xs" onClick={reset}>
              <RotateCcw className="mr-1 h-3 w-3" /> Reset server address
            </Button>
          )}
        </div>
      )}
    </div>
  );
}
