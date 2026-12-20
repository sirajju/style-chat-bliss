import { useState } from "react";
import { RotateCcw, ShieldCheck, Smartphone } from "lucide-react";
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
  const caps = getPlatformCapabilities();
  const [saved, setSaved] = useState<string | null>(() => getSavedServerOrigin());
  const [origin, setOrigin] = useState(() => getSavedServerOrigin() || "");

  const save = () => {
    const res = saveServerOrigin(origin);
    if (!res.ok) {
      toast({ title: res.error || "Invalid server address.", variant: "destructive" });
      return;
    }
    const next = getSavedServerOrigin();
    setSaved(next);
    setOrigin(next || "");
    toast({ title: "Server address saved", description: "Reload the app to connect to the new server." });
  };

  const reset = () => {
    clearServerOrigin();
    setSaved(null);
    setOrigin("");
    toast({ title: "Server address cleared" });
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
