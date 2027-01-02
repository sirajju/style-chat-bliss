import { useEffect, useState } from "react";
import { Check, Loader2, LogOut, UserPlus } from "lucide-react";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Button } from "@/components/ui/button";
import axios from "axios";
import { useToast } from "@/hooks/use-toast";
import { API_BASE } from "@/lib/api-base";
import { clearMessageStore } from "@/lib/message-store";
import {
  ACCOUNT_HEADER, ACTIVE_SLOT, ADD_ACCOUNT_RETURN_KEY, MAX_ACCOUNTS, freeSlot, readAccounts, removeAccount,
  switchToSlot, withAccount, writeAccounts, type AccountEntry,
} from "@/lib/accounts";

type Extra = { avatar?: string; unread?: number };
// Requests for other slots must not trip this tab's "session expired" handling.
const http = axios.create({ baseURL: API_BASE, withCredentials: true, timeout: 15000, validateStatus: () => true });
const fetch = (url: string, config: { method?: string; headers: Record<string, string>; signal?: AbortSignal }) =>
  http(url, config).catch(() => ({ status: 0, data: null as unknown }));
const initials = (name: string) => name.trim().split(/\s+/).slice(0, 2).map(w => Array.from(w)[0]).join("").toUpperCase();

/** Settings › Accounts: everyone signed in on this browser (up to five). */
export function AccountsPanel({ onSignOutActive }: { onSignOutActive: () => Promise<void> | void }) {
  const { toast } = useToast();
  const [accounts, setAccounts] = useState<AccountEntry[]>(readAccounts);
  const [extra, setExtra] = useState<Record<number, Extra>>({});
  const [busy, setBusy] = useState<string | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    for (const a of accounts) {
      const headers = { [ACCOUNT_HEADER]: String(a.slot) };
      void Promise.all([
        fetch("/profile", { headers, signal: controller.signal }),
        a.slot === ACTIVE_SLOT ? Promise.resolve(null) : fetch("/chats", { headers, signal: controller.signal }),
      ]).then(([profile, chats]) => {
        if (controller.signal.aborted) return;
        if (profile.status === 401 || chats?.status === 401) {
          // That slot's session ended elsewhere: it is no longer signed in here.
          const next = removeAccount(readAccounts(), a.slot);
          writeAccounts(next); setAccounts(next);
          return;
        }
        const avatar = profile.status === 200 && typeof profile.data?.avatar === "string" && profile.data.avatar.startsWith("/profile/photos/") ? withAccount(API_BASE + profile.data.avatar, a.slot) : undefined;
        const unread = Array.isArray(chats?.data) ? (chats!.data as { unreadCount?: number; markedUnread?: boolean; mutedUntil?: number }[]).reduce((n, c) => n + (c.unreadCount || (c.markedUnread ? 1 : 0)), 0) : undefined;
        setExtra(prev => ({ ...prev, [a.slot]: { avatar, unread } }));
      });
    }
    return () => controller.abort();
    // Reload only when an account is added or removed, not on every render.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [accounts.length]);

  const add = () => {
    const slot = freeSlot(accounts);
    if (slot === null) { toast({ title: `Up to ${MAX_ACCOUNTS} accounts can be signed in` }); return; }
    setBusy("add");
    try { sessionStorage.setItem(ADD_ACCOUNT_RETURN_KEY, String(ACTIVE_SLOT)); } catch { /* the sign-in page falls back to the first account */ }
    switchToSlot(slot, "/login");
  };
  const signOut = async (a: AccountEntry) => {
    if (busy) return;
    setBusy("out:" + a.slot);
    try {
      if (a.slot === ACTIVE_SLOT) { await onSignOutActive(); return; }
      const r = await fetch("/auth/logout", { method: "POST", headers: { [ACCOUNT_HEADER]: String(a.slot) } });
      if (r.status !== 200 && r.status !== 401) { toast({ title: "Sign out failed", variant: "destructive" }); return; }
      void clearMessageStore(a.id);
      const next = removeAccount(readAccounts(), a.slot);
      writeAccounts(next); setAccounts(next);
      toast({ title: `Signed out of ${a.name || a.email}` });
    } finally { setBusy(null); }
  };

  return (
    <div className="space-y-4">
      <ul className="space-y-1">
        {accounts.map(a => {
          const active = a.slot === ACTIVE_SLOT;
          const info = extra[a.slot];
          return (
            <li key={a.slot} className={`flex items-center gap-3 rounded-xl px-2 py-2 ${active ? "bg-[var(--bliss-selected)]" : "hover:bg-accent"}`}>
              <button type="button" disabled={active || !!busy} onClick={() => { setBusy("switch:" + a.slot); switchToSlot(a.slot); }}
                aria-label={active ? `${a.name}, current account` : `Switch to ${a.name || a.email}`}
                className="flex min-w-0 flex-1 items-center gap-3 rounded-lg text-left focus-visible:outline focus-visible:outline-2 disabled:cursor-default">
                <span className="relative shrink-0">
                  <Avatar className="h-11 w-11"><AvatarImage src={info?.avatar} alt="" /><AvatarFallback name={a.name || a.email}>{initials(a.name || a.email) || "?"}</AvatarFallback></Avatar>
                  {!active && !!info?.unread && <span className="absolute -right-1 -top-1 min-w-5 rounded-full bg-emerald-600 px-1.5 text-center text-[11px] font-bold leading-5 text-white">{info.unread > 99 ? "99+" : info.unread}</span>}
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate font-medium">{a.name || a.email}</span>
                  <span className="block truncate text-xs text-muted-foreground">{a.email}</span>
                </span>
                {busy === "switch:" + a.slot ? <Loader2 className="h-4 w-4 shrink-0 animate-spin" aria-hidden="true" /> : active && <span className="inline-flex shrink-0 items-center gap-1 text-xs font-semibold text-[var(--bliss-selected-text)]"><Check className="h-3.5 w-3.5" aria-hidden="true" />Active</span>}
              </button>
              <Button type="button" variant="ghost" size="icon" className="shrink-0 text-muted-foreground" disabled={!!busy} aria-label={`Sign out of ${a.name || a.email}`} onClick={() => void signOut(a)}>
                {busy === "out:" + a.slot ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> : <LogOut className="h-4 w-4" aria-hidden="true" />}
              </Button>
            </li>
          );
        })}
      </ul>
      <Button type="button" variant="outline" className="w-full gap-2" disabled={!!busy || accounts.length >= MAX_ACCOUNTS} onClick={add}>
        {busy === "add" ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> : <UserPlus className="h-4 w-4" aria-hidden="true" />}Add account
      </Button>
      <p className="text-xs text-muted-foreground">
        Up to {MAX_ACCOUNTS} accounts can stay signed in on this browser. Each keeps its own chats, keys and offline data.
        Alerts come only from the account open in this tab; switch accounts to see the others' new messages.
      </p>
    </div>
  );
}
