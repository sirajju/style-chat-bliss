import { useEffect, useState } from "react";
import { Laptop } from "lucide-react";
import { Button } from "@/components/ui/button";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { e2ee } from "@/lib/e2ee-client";

type Device = { id: string; label: string; created: number; lastSeen: number; recovery?: boolean };
const day = (t: number) => new Date(t * 1000).toLocaleDateString([], { day: "numeric", month: "short", year: "numeric" });

/** Browsers that hold this account's encryption keys. */
export function LinkedDevices({ disabled = false }: { disabled?: boolean }) {
  const { fetch, loading } = useAxios<Device[]>();
  const { toast } = useToast();
  const [list, setList] = useState<Device[] | null>(null);
  const [current, setCurrent] = useState<string | null>(null);

  useEffect(() => {
    if (disabled) return;
    void e2ee.currentDeviceId().then(setCurrent);
    void fetch("/devices").then(r => { if (r.status === 200 && Array.isArray(r.data)) setList(r.data.filter(d => !d.recovery)); });
  }, [fetch, disabled]);

  const unlink = async (d: Device) => {
    if (!window.confirm(`Unlink ${d.label || "this browser"}? It won't be able to read new messages. Contacts will see that your security code changed.`)) return;
    const r = await fetch(`/devices/${encodeURIComponent(d.id)}`, { method: "DELETE" });
    if (r.status === 200) setList(l => (l || []).filter(x => x.id !== d.id));
    else toast({ title: "Could not unlink", variant: "destructive" });
  };

  return (
    <section className="space-y-2">
      <h3 className="text-sm font-semibold">Linked devices</h3>
      {disabled ? <p className="text-xs text-muted-foreground">Sign in to see linked devices.</p>
        : list === null ? <p className="text-xs text-muted-foreground">Loading…</p>
        : list.length === 0 ? <p className="text-xs text-muted-foreground">No devices yet.</p>
        : <ul className="divide-y divide-border rounded-lg border border-border">
            {list.map(d => (
              <li key={d.id} className="flex items-center gap-3 p-3">
                <span className="grid h-9 w-9 shrink-0 place-items-center rounded-full bg-muted text-muted-foreground"><Laptop className="h-4 w-4" /></span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm font-medium">{d.label || "Browser"}{d.id === current && <span className="ml-2 text-xs font-normal text-emerald-700 dark:text-emerald-400">This browser</span>}</span>
                  <span className="block text-xs text-muted-foreground">Linked {day(d.created)} · Last active {day(d.lastSeen)}</span>
                </span>
                {d.id !== current && <Button size="sm" variant="outline" disabled={loading} onClick={() => void unlink(d)}>Unlink</Button>}
              </li>
            ))}
          </ul>}
      <p className="text-xs text-muted-foreground">Each browser has its own encryption keys, stored only on that browser. A newly linked browser can't read messages sent before it was linked unless you enter your recovery key. Clearing this browser's site data removes its keys.</p>
    </section>
  );
}
