import { useEffect, useState } from "react";
import { Button } from "@/components/ui/button";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";

type Blocked = { chatId: string; name: string };

/** People you blocked, with a way to unblock them. */
export function BlockedContacts({ disabled = false }: { disabled?: boolean }) {
  const { fetch, loading } = useAxios<Blocked[]>();
  const { toast } = useToast();
  const [list, setList] = useState<Blocked[] | null>(null);

  useEffect(() => {
    if (disabled) return;
    void fetch("/blocks").then(r => { if (r.status === 200 && Array.isArray(r.data)) setList(r.data); });
  }, [fetch, disabled]);

  const unblock = async (b: Blocked) => {
    const r = await fetch(`/chats/${encodeURIComponent(b.chatId)}/block`, { method: "DELETE" });
    if (r.status === 200) setList(l => (l || []).filter(x => x.chatId !== b.chatId));
    else toast({ title: "Could not unblock", variant: "destructive" });
  };

  return (
    <section className="space-y-2">
      <h3 className="text-sm font-semibold">Blocked contacts</h3>
      {disabled ? <p className="text-xs text-muted-foreground">Sign in to manage blocked contacts.</p>
        : list === null ? <p className="text-xs text-muted-foreground">Loading…</p>
        : list.length === 0 ? <p className="text-xs text-muted-foreground">You haven't blocked anyone. Block someone from the menu in your chat with them.</p>
        : <ul className="divide-y divide-border rounded-lg border border-border">
            {list.map(b => (
              <li key={b.chatId} className="flex items-center justify-between gap-2 p-3">
                <span className="min-w-0 truncate text-sm">{b.name}</span>
                <Button size="sm" variant="outline" disabled={loading} onClick={() => void unblock(b)}>Unblock</Button>
              </li>
            ))}
          </ul>}
      <p className="text-xs text-muted-foreground">Blocked people can't message or call you, or see your photo or when you're online.</p>
    </section>
  );
}
