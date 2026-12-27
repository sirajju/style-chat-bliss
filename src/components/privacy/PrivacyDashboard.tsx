import { detectPlatform } from "@/lib/platform";
import { useCallback, useEffect, useState } from "react";
import { Ban, Bell, KeyRound, Lock, RefreshCw, Search, ShieldCheck, Smartphone } from "lucide-react";
import { Button } from "@/components/ui/button";
import { useAxios } from "@/hooks/use-axios";
import { getAppLockConfig } from "@/lib/app-lock";
import { getSearchIndexCount } from "@/lib/local-search";

type Snapshot = {
  devices: number | null;
  recoveryKey: boolean | null;
  recoveryCode: boolean | null;
  showPresence: boolean | null;
  readReceipts: boolean | null;
  blocked: number | null;
  pushEnabled: boolean | null;
  appLock: boolean;
  indexedMessages: number | null;
};

const EMPTY: Snapshot = {
  devices: null,
  recoveryKey: null,
  recoveryCode: null,
  showPresence: null,
  readReceipts: null,
  blocked: null,
  pushEnabled: null,
  appLock: false,
  indexedMessages: null,
};

function StatTile({
  icon: Icon,
  label,
  value,
  tone = "neutral",
}: {
  icon: typeof ShieldCheck;
  label: string;
  value: string;
  tone?: "good" | "neutral" | "muted";
}) {
  const pill =
    tone === "good"
      ? "bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]"
      : "bg-muted text-muted-foreground";
  return (
    <div className="flex items-start gap-2.5 rounded-xl border border-border bg-card p-3">
      <span className={`grid h-8 w-8 shrink-0 place-items-center rounded-lg ${pill}`}>
        <Icon className="h-4 w-4" aria-hidden="true" />
      </span>
      <div className="min-w-0 flex-1">
        <p className="truncate text-xs text-muted-foreground">{label}</p>
        <p className="truncate text-sm font-semibold text-foreground">{value}</p>
      </div>
    </div>
  );
}

/** P3.5 — Unified privacy & security overview aggregating live server and device state. */
export function PrivacyDashboard({ accountId, disabled }: { accountId: string | null; disabled?: boolean }) {
  const { fetch } = useAxios();
  const [snap, setSnap] = useState<Snapshot>(() => ({ ...EMPTY, appLock: !!getAppLockConfig(accountId) }));
  const [loading, setLoading] = useState(false);

  const refresh = useCallback(async () => {
    if (disabled || !accountId) return;
    setLoading(true);
    try {
      const [devR, recR, presR, rcptR, blkR, pushR, idxCount, secR] = await Promise.all([
        fetch("/devices"),
        fetch("/e2ee/recovery"),
        fetch("/privacy"),
        fetch("/privacy/read-receipts"),
        fetch("/blocks"),
        fetch(detectPlatform() === "android" ? "/android/push" : "/push"),
        getSearchIndexCount(accountId),
        fetch("/security"),
      ]);
      const recoveryCode = secR.status === 200 && typeof secR.data?.recoveryCode === "boolean" ? secR.data.recoveryCode as boolean : null;
      const devList = devR.status === 200 && Array.isArray(devR.data) ? (devR.data as { recovery?: boolean }[]) : null;
      const activeDevices = devList ? devList.filter(d => !d.recovery).length : null;
      const recoveryKey =
        recR.status === 200 && recR.data && typeof recR.data === "object"
          ? Boolean((recR.data as { deviceId?: string }).deviceId)
          : recR.status === 404
            ? false
            : null;
      const showPresence =
        presR.status === 200 && presR.data && typeof presR.data === "object"
          ? Boolean((presR.data as { showPresence?: boolean }).showPresence)
          : null;
      const readReceipts =
        rcptR.status === 200 && rcptR.data && typeof rcptR.data === "object"
          ? Boolean((rcptR.data as { enabled?: boolean }).enabled)
          : null;
      const blocked = blkR.status === 200 && Array.isArray(blkR.data) ? blkR.data.length : null;
      const pushEnabled =
        pushR.status === 200 && pushR.data && typeof pushR.data === "object"
          ? Boolean((pushR.data as { enabled?: boolean }).enabled)
          : null;

      setSnap({
        devices: activeDevices,
        recoveryKey,
        recoveryCode,
        showPresence,
        readReceipts,
        blocked,
        pushEnabled,
        appLock: !!getAppLockConfig(accountId),
        indexedMessages: idxCount,
      });
    } finally {
      setLoading(false);
    }
  }, [accountId, disabled, fetch]);

  useEffect(() => {
    void refresh();
  }, [refresh]);

  if (disabled || !accountId) return null;

  return (
    <div className="space-y-3 rounded-xl border border-border bg-muted/30 p-3">
      <div className="flex items-center justify-between gap-2">
        <div>
          <h4 className="text-sm font-semibold text-foreground">Privacy dashboard</h4>
          <p className="text-xs text-muted-foreground">Live overview across your account and this device.</p>
        </div>
        <Button type="button" variant="outline" size="sm" className="min-h-8 shrink-0 px-2.5 text-xs" disabled={loading} onClick={() => void refresh()}>
          <RefreshCw className={`mr-1 h-3.5 w-3.5 ${loading ? "animate-spin" : ""}`} /> Refresh
        </Button>
      </div>
      <div className="grid grid-cols-2 gap-2">
        <StatTile
          icon={Smartphone}
          label="Linked devices"
          value={snap.devices === null ? "Unavailable" : `${snap.devices} active`}
          tone={snap.devices !== null && snap.devices > 0 ? "good" : "neutral"}
        />
        <StatTile
          icon={KeyRound}
          label="Recovery key"
          value={snap.recoveryKey === null ? "Unavailable" : snap.recoveryKey ? "Configured" : "Not set"}
          tone={snap.recoveryKey ? "good" : "neutral"}
        />
        <StatTile
          icon={KeyRound}
          label="Recovery code"
          value={snap.recoveryCode === null ? "Unavailable" : snap.recoveryCode ? "Saved" : "Not set"}
          tone={snap.recoveryCode ? "good" : "neutral"}
        />
        <StatTile
          icon={Lock}
          label="App lock"
          value={snap.appLock ? "On (this device)" : "Off"}
          tone={snap.appLock ? "good" : "neutral"}
        />
        <StatTile
          icon={ShieldCheck}
          label="Connection status"
          value={snap.showPresence === null ? "Unavailable" : snap.showPresence ? "Visible" : "Hidden"}
          tone={snap.showPresence === false ? "good" : "neutral"}
        />
        <StatTile
          icon={ShieldCheck}
          label="Read receipts"
          value={snap.readReceipts === null ? "Unavailable" : snap.readReceipts ? "Shared" : "Hidden"}
          tone={snap.readReceipts === false ? "good" : "neutral"}
        />
        <StatTile
          icon={Ban}
          label="Blocked contacts"
          value={snap.blocked === null ? "Unavailable" : `${snap.blocked}`}
        />
        <StatTile
          icon={Bell}
          label={detectPlatform() === "android" ? "Android push registration" : "Web Push"}
          value={snap.pushEnabled === null ? "Unavailable" : snap.pushEnabled ? "Enabled" : "Off"}
        />
        <StatTile
          icon={Search}
          label="Local search index"
          value={snap.indexedMessages === null ? "Unavailable" : `${snap.indexedMessages} msgs`}
        />
      </div>
      <p className="text-[11px] text-muted-foreground">
        Manage individual controls below, or open Notifications / Local search in Settings. Unverified devices are never trusted automatically.
      </p>
    </div>
  );
}
