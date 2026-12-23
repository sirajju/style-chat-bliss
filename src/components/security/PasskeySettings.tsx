import { useCallback, useEffect, useState } from "react";
import { KeyRound, Trash2, Plus } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useAxios } from "@/hooks/use-axios";
import { toast } from "@/hooks/use-toast";
import { apiServerOrigin } from "@/lib/api-base";
import {
  checkPasskeySupport,
  registerPasskey,
  setRegisteredPasskeyHint,
  type PasskeyRecord,
  type PasskeySupport,
} from "@/lib/passkey";

function formatDate(unixSeconds: number): string {
  if (!unixSeconds) return "Never used";
  try {
    return new Date(unixSeconds * 1000).toLocaleDateString(undefined, {
      month: "short",
      day: "numeric",
      year: "numeric",
    });
  } catch {
    return "";
  }
}

export function PasskeySettings() {
  const { fetch } = useAxios();
  const origin = apiServerOrigin();
  const [support, setSupport] = useState<PasskeySupport>({ supported: false, mode: "none", reason: "" });
  const [items, setItems] = useState<PasskeyRecord[]>([]);
  const [loadingList, setLoadingList] = useState(true);
  const [working, setWorking] = useState(false);
  const [label, setLabel] = useState("");
  const [confirmId, setConfirmId] = useState<string | null>(null);
  const [error, setError] = useState("");

  const loadList = useCallback(async () => {
    setLoadingList(true);
    const res = await fetch("/auth/passkey/list", { method: "GET", withCredentials: true });
    if (res.status === 200 && Array.isArray(res.data)) {
      const next = res.data as PasskeyRecord[];
      setItems(next);
      setRegisteredPasskeyHint(origin, next.length > 0);
      setError("");
    } else {
      setError("Could not load saved passkeys.");
    }
    setLoadingList(false);
  }, [fetch, origin]);

  useEffect(() => {
    void checkPasskeySupport().then(setSupport);
    void loadList();
  }, [loadList]);

  const handleAdd = async (e: React.FormEvent) => {
    e.preventDefault();
    if (working || !support.supported) return;
    setWorking(true);
    setError("");
    const result = await registerPasskey(label, fetch, origin);
    setWorking(false);
    if (result.cancelled) return;
    if (result.ok === false) {
      setError(result.error || "Could not add passkey.");
      return;
    }
    setLabel("");
    toast({
      title: "Passkey saved",
      description: "Bliss will prompt for your passkey automatically on sign-in.",
    });
    await loadList();
  };

  const handleDelete = async (id: string) => {
    if (working) return;
    setWorking(true);
    setError("");
    const res = await fetch(`/auth/passkey/${encodeURIComponent(id)}`, {
      method: "DELETE",
      withCredentials: true,
    });
    setWorking(false);
    setConfirmId(null);
    if (res.status !== 200) {
      setError("Could not remove this passkey.");
      return;
    }
    toast({ title: "Passkey removed" });
    await loadList();
  };

  return (
    <div className="space-y-3 border-b border-border pb-4">
      <div className="flex items-start gap-3">
        <div className="mt-0.5 grid h-9 w-9 shrink-0 place-items-center rounded-xl bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]">
          <KeyRound className="h-4 w-4" aria-hidden="true" />
        </div>
        <div className="min-w-0 flex-1">
          <h3 className="font-medium text-foreground">Passkeys</h3>
          <p className="text-sm text-muted-foreground">
            Sign in faster with fingerprint, face unlock, or your device PIN. Bliss prompts for your passkey automatically on login when one is registered.
          </p>
        </div>
      </div>

      {!support.supported && support.reason && (
        <p className="rounded-xl border border-border bg-muted/50 px-3 py-2 text-xs text-muted-foreground">
          {support.reason}
        </p>
      )}

      {support.supported && (
        <form onSubmit={handleAdd} className="flex flex-col gap-2 sm:flex-row">
          <Input
            value={label}
            onChange={(e) => setLabel(e.target.value)}
            placeholder="Label (e.g. My phone, Laptop)"
            maxLength={80}
            className="h-11 flex-1"
            aria-label="Passkey label"
          />
          <Button type="submit" disabled={working} className="h-11 shrink-0 gap-2">
            <Plus className="h-4 w-4" aria-hidden="true" />
            {working ? "Adding…" : "Add passkey"}
          </Button>
        </form>
      )}

      {loadingList ? (
        <p className="text-sm text-muted-foreground">Loading passkeys…</p>
      ) : items.length === 0 ? (
        <p className="text-sm text-muted-foreground">No passkeys saved yet.</p>
      ) : (
        <ul className="divide-y divide-border rounded-xl border border-border bg-card">
          {items.map((item) => (
            <li key={item.id} className="flex flex-wrap items-center justify-between gap-2 px-3 py-2.5">
              <div className="min-w-0 flex-1">
                <p className="truncate text-sm font-medium text-foreground">{item.label || "Passkey"}</p>
                <p className="text-xs text-muted-foreground">
                  Added {formatDate(item.created)} · {item.lastUsed ? `Last used ${formatDate(item.lastUsed)}` : "Never used"}
                </p>
              </div>
              {confirmId === item.id ? (
                <div className="flex shrink-0 items-center gap-1.5">
                  <Button
                    type="button"
                    size="sm"
                    variant="destructive"
                    disabled={working}
                    className="bliss-danger-button h-9"
                    onClick={() => void handleDelete(item.id)}
                  >
                    Confirm
                  </Button>
                  <Button
                    type="button"
                    size="sm"
                    variant="ghost"
                    disabled={working}
                    className="h-9"
                    onClick={() => setConfirmId(null)}
                  >
                    Cancel
                  </Button>
                </div>
              ) : (
                <Button
                  type="button"
                  size="icon"
                  variant="ghost"
                  disabled={working}
                  aria-label={`Remove ${item.label || "passkey"}`}
                  className="h-10 w-10 shrink-0 text-muted-foreground hover:text-[var(--bliss-danger-text)]"
                  onClick={() => setConfirmId(item.id)}
                >
                  <Trash2 className="h-4 w-4" aria-hidden="true" />
                </Button>
              )}
            </li>
          ))}
        </ul>
      )}

      {error && (
        <p role="alert" className="text-sm text-[var(--bliss-danger-text)]">
          {error}
        </p>
      )}
    </div>
  );
}
