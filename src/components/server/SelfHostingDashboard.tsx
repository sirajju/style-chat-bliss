import { useCallback, useEffect, useState } from "react";
import { Activity, Database, HardDrive, RefreshCw, Server, ShieldCheck } from "lucide-react";
import { Button } from "@/components/ui/button";
import { useAxios } from "@/hooks/use-axios";

type ServerStatus = {
  ok: boolean;
  uptimeSeconds: number;
  goVersion: string;
  goroutines: number;
  allocBytes: number;
  sysBytes: number;
  mediaUsedBytes: number;
  mediaQuotaBytes: number;
  stickerCount: number;
  stickerQuota: number;
  packCount: number;
  packQuota: number;
  vaultCount: number;
  vaultQuota: number;
  transferCount: number;
  transferQuota: number;
};

const fmtBytes = (n: number) => {
  if (n >= 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(1)} MB`;
  return `${Math.max(1, Math.round(n / 1024))} KB`;
};

const fmtUptime = (sec: number) => {
  const d = Math.floor(sec / 86400);
  const h = Math.floor((sec % 86400) / 3600);
  const m = Math.floor((sec % 3600) / 60);
  if (d > 0) return `${d}d ${h}h`;
  if (h > 0) return `${h}h ${m}m`;
  return `${Math.max(0, m)}m ${sec % 60}s`;
};

/** P3.6 — Read-only self-hosting status & caller storage overview inside Settings → About. */
export function SelfHostingDashboard({ disabled }: { disabled?: boolean }) {
  const { fetch } = useAxios();
  const [data, setData] = useState<ServerStatus | null>(null);
  const [failed, setFailed] = useState(false);
  const [loading, setLoading] = useState(false);

  const load = useCallback(async () => {
    if (disabled) return;
    setLoading(true);
    setFailed(false);
    try {
      const r = await fetch("/server/status");
      if (r.status === 200 && r.data && typeof r.data === "object") {
        setData(r.data as ServerStatus);
      } else {
        setFailed(true);
      }
    } catch {
      setFailed(true);
    } finally {
      setLoading(false);
    }
  }, [disabled, fetch]);

  useEffect(() => {
    void load();
  }, [load]);

  if (disabled) return null;

  const pct = data && data.mediaQuotaBytes > 0 ? Math.min(100, Math.round((data.mediaUsedBytes / data.mediaQuotaBytes) * 100)) : 0;

  return (
    <div className="space-y-3 rounded-xl border border-border bg-muted/30 p-3">
      <div className="flex items-center justify-between gap-2">
        <div className="flex items-center gap-2">
          <Server className="h-4 w-4 text-[var(--bliss-selected-text)]" />
          <h4 className="text-sm font-semibold">Self-hosting status</h4>
        </div>
        <Button type="button" variant="outline" size="sm" className="min-h-8 px-2.5 text-xs" disabled={loading} onClick={() => void load()}>
          <RefreshCw className={`mr-1 h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} /> Refresh
        </Button>
      </div>

      {failed && <p className="text-xs text-destructive">Couldn&apos;t load server status right now.</p>}

      {data && (
        <div className="space-y-3">
          <div className="grid grid-cols-2 gap-2 text-xs">
            <div className="flex items-center gap-2 rounded-lg border border-border bg-card p-2.5">
              <ShieldCheck className="h-4 w-4 shrink-0 text-[var(--bliss-selected-text)]" />
              <div className="min-w-0">
                <p className="text-muted-foreground">Health</p>
                <p className="font-semibold text-foreground">{data.ok ? "Healthy" : "Degraded"}</p>
              </div>
            </div>
            <div className="flex items-center gap-2 rounded-lg border border-border bg-card p-2.5">
              <Activity className="h-4 w-4 shrink-0 text-muted-foreground" />
              <div className="min-w-0">
                <p className="text-muted-foreground">Uptime</p>
                <p className="font-semibold text-foreground">{fmtUptime(data.uptimeSeconds)}</p>
              </div>
            </div>
            <div className="flex items-center gap-2 rounded-lg border border-border bg-card p-2.5">
              <Database className="h-4 w-4 shrink-0 text-muted-foreground" />
              <div className="min-w-0">
                <p className="text-muted-foreground">Heap / Sys</p>
                <p className="truncate font-semibold text-foreground">{fmtBytes(data.allocBytes)} / {fmtBytes(data.sysBytes)}</p>
              </div>
            </div>
            <div className="flex items-center gap-2 rounded-lg border border-border bg-card p-2.5">
              <HardDrive className="h-4 w-4 shrink-0 text-muted-foreground" />
              <div className="min-w-0">
                <p className="text-muted-foreground">Runtime</p>
                <p className="truncate font-semibold text-foreground">{data.goVersion} · {data.goroutines}g</p>
              </div>
            </div>
          </div>

          <div className="space-y-1.5 rounded-lg border border-border bg-card p-3 text-xs">
            <div className="flex items-center justify-between">
              <span className="font-medium text-foreground">Your media storage</span>
              <span className="tabular-nums text-muted-foreground">{fmtBytes(data.mediaUsedBytes)} / {fmtBytes(data.mediaQuotaBytes)}</span>
            </div>
            <div className="h-2 overflow-hidden rounded-full bg-muted">
              <div className="h-full rounded-full bg-[var(--bliss-focus)] transition-all" style={{ width: `${pct}%` }} />
            </div>
            <div className="flex flex-wrap gap-x-4 gap-y-1 pt-1 text-muted-foreground">
              <span>Stickers: {data.stickerCount}/{data.stickerQuota}</span>
              <span>Packs: {data.packCount}/{data.packQuota}</span>
              <span>Vault: {data.vaultCount}/{data.vaultQuota}</span>
              <span>Transfers: {data.transferCount}/{data.transferQuota}</span>
            </div>
          </div>

          <p className="text-[11px] text-muted-foreground">
            Read-only overview scoped to your quotas. Secrets, file paths, logs, and other accounts are never exposed here.
          </p>
        </div>
      )}
    </div>
  );
}
