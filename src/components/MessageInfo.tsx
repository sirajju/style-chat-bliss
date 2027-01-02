import { useCallback, useEffect, useState } from "react";
import { Check, CheckCheck } from "lucide-react";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { useAxios } from "@/hooks/use-axios";
import type { Chat, Message } from "@/pages/Index";
import { messageSummary, when } from "./StarredMessages";

type Recipient = { id: string; name: string; avatar?: string; delivered: boolean; read: boolean; deliveredAt?: number; readAt?: number };
type Info = { sentAt: number; recipients: Recipient[] };

const initials = (name: string) => name.split(/\s+/).map(w => Array.from(w)[0]).slice(0, 2).join("").toUpperCase();

function Person({ r, at }: { r: Recipient; at?: number }) {
  return (
    <li className="flex items-center gap-3 py-2">
      <Avatar className="h-9 w-9"><AvatarImage src={r.avatar} alt="" /><AvatarFallback name={r.name} className="text-xs">{initials(r.name)}</AvatarFallback></Avatar>
      <span className="min-w-0 flex-1">
        <span className="block truncate text-sm font-medium">{r.name}</span>
        {at ? <span className="block text-xs text-muted-foreground">{when(at)}</span> : null}
      </span>
    </li>
  );
}

function Section({ icon, title, people, pick }: { icon: React.ReactNode; title: string; people: Recipient[]; pick: (r: Recipient) => number | undefined }) {
  if (!people.length) return null;
  return (
    <section className="rounded-xl border border-border px-4 py-2">
      <h3 className="flex items-center gap-2 pt-1 text-xs font-semibold uppercase tracking-wide text-muted-foreground">{icon}{title}<span className="ml-auto font-normal normal-case">{people.length}</span></h3>
      <ul className="divide-y divide-border">{people.map(r => <Person key={r.id} r={r} at={pick(r)} />)}</ul>
    </section>
  );
}

/** Who has received and read one of your messages, and when. */
export function MessageInfo({ chat, message, onOpenChange }: { chat: Chat; message: Message | null; onOpenChange: (open: boolean) => void }) {
  const { fetch } = useAxios();
  const [info, setInfo] = useState<Info | null>(null);
  const [failed, setFailed] = useState(false);
  const id = message?.id;

  const load = useCallback(async () => {
    if (!id) return;
    const r = await fetch(`/chats/${encodeURIComponent(chat.id)}/messages/${encodeURIComponent(id)}/info`);
    if (r.status === 200 && r.data?.recipients) { setInfo(r.data as Info); setFailed(false); } else setFailed(true);
  }, [fetch, chat.id, id]);
  useEffect(() => { setInfo(null); }, [id]);
  // Reload when the ticks change while the dialog is open.
  useEffect(() => { void load(); }, [load, message?.status]);

  const people = info?.recipients ?? [];
  const read = people.filter(r => r.read);
  const delivered = people.filter(r => r.delivered && !r.read);
  const waiting = people.filter(r => !r.delivered);
  const blue = <CheckCheck className="h-4 w-4 text-sky-500" aria-hidden="true" />;
  const grey = <CheckCheck className="h-4 w-4" aria-hidden="true" />;

  return (
    <Dialog open={!!message} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[90dvh] max-w-md overflow-y-auto">
        <DialogHeader className="text-left">
          <DialogTitle>Message info</DialogTitle>
          <DialogDescription>{info ? `${chat.self ? "Saved" : "Sent"} ${when(info.sentAt)}` : chat.self ? "Saved message" : "Delivery and read status"}</DialogDescription>
        </DialogHeader>
        {message && (
          <div className="flex justify-end rounded-xl bg-muted/50 p-3">
            <p className="max-w-[85%] rounded-lg bg-emerald-100 px-3 py-2 text-sm text-emerald-950 shadow-sm dark:bg-emerald-900/60 dark:text-emerald-50">
              <span className="line-clamp-6 whitespace-pre-wrap break-words">{messageSummary(message) || " "}</span>
            </p>
          </div>
        )}
        {failed && <p className="text-sm text-muted-foreground">Couldn't load message info. <button type="button" className="font-medium text-emerald-700 underline dark:text-emerald-400" onClick={() => void load()}>Try again</button></p>}
        {!info && !failed && <p className="text-sm text-muted-foreground">Loading…</p>}
        {info && !chat.group && people[0] && (
          <section className="divide-y divide-border rounded-xl border border-border">
            <div className="flex items-center gap-3 px-4 py-3">{blue}<span className="flex-1 text-sm">Read</span><span className="text-xs text-muted-foreground">{people[0].read ? (people[0].readAt ? when(people[0].readAt) : "Yes") : "—"}</span></div>
            <div className="flex items-center gap-3 px-4 py-3">{grey}<span className="flex-1 text-sm">Delivered</span><span className="text-xs text-muted-foreground">{people[0].delivered ? (people[0].deliveredAt ? when(people[0].deliveredAt) : "Yes") : "—"}</span></div>
          </section>
        )}
        {info && chat.group && (
          <div className="space-y-3">
            <Section icon={blue} title="Read by" people={read} pick={r => r.readAt} />
            <Section icon={grey} title="Delivered to" people={delivered} pick={r => r.deliveredAt} />
            <Section icon={<Check className="h-4 w-4" aria-hidden="true" />} title="Waiting" people={waiting} pick={() => undefined} />
          </div>
        )}
        {info && <p className="text-xs text-muted-foreground">{chat.self ? "Saved to your private chat. Delivery and read receipts do not apply." : "People who turned off read receipts appear as delivered."}</p>}
      </DialogContent>
    </Dialog>
  );
}
