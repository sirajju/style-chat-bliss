import { PackedEmojiText } from "@/components/emoji/PackedEmoji";
import { useCallback, useEffect, useState } from "react";
import { Star, StarOff, Users } from "lucide-react";
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle, SheetTrigger } from "@/components/ui/sheet";
import { Button } from "@/components/ui/button";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { e2ee } from "@/lib/e2ee-client";
import type { Message } from "@/pages/Index";
import { cardLabel } from "@/lib/cards";
import { REVEAL_MESSAGE } from "@/lib/message-sync";

type Raw = Omit<Message, "timestamp"> & { timestamp: number };
type Entry = { chatId: string; chatName: string; group: boolean; message: Raw };

/** A short description of a message for lists: its text, or what it carries. */
export function messageSummary(m: Pick<Message, "text" | "attachment" | "e2eeError" | "card">): string {
  if (m.e2eeError) return "🔒 Encrypted message";
  if (m.card) return m.text ? `${cardLabel(m.card)} · ${m.text}` : cardLabel(m.card);
  const a = m.attachment;
  if (!a) return m.text;
  let label: string;
  if (a.kind === "sticker") label = "Sticker";
  else if (a.kind === "gif") label = "GIF";
  else if (a.viewOnce) label = "View once " + ((a.mime || "").startsWith("video/") ? "video" : "photo");
  else if ((a.mime || "").startsWith("image/")) label = "📷 Photo";
  else if ((a.mime || "").startsWith("video/")) label = "🎥 Video";
  else if ((a.mime || "").startsWith("audio/")) label = a.waveform ? "🎤 Voice message" : "🎵 Audio";
  else label = "📄 " + a.name;
  return m.text ? `${label} · ${m.text}` : label;
}

export function when(seconds: number): string {
  const d = new Date(seconds * 1000);
  const today = new Date();
  const yesterday = new Date(); yesterday.setDate(today.getDate() - 1);
  const time = d.toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
  if (d.toDateString() === today.toDateString()) return "Today, " + time;
  if (d.toDateString() === yesterday.toDateString()) return "Yesterday, " + time;
  return d.toLocaleDateString([], { day: "numeric", month: "short", year: d.getFullYear() === today.getFullYear() ? undefined : "numeric" }) + ", " + time;
}

/** Scrolls an open chat to a message and flashes it; waits for it to render. */
export function jumpToMessage(id: string, onMissing?: () => void, root: ParentNode = document) {
  const started = Date.now();
  window.dispatchEvent(new CustomEvent(REVEAL_MESSAGE, { detail: { id } }));
  const look = () => {
    if (root instanceof HTMLElement && !root.isConnected) return;
    const el = root.querySelector<HTMLElement>(`[data-message="${CSS.escape(id)}"]`);
    if (el) {
      const reduce = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
      el.scrollIntoView({ block: "center", behavior: reduce ? "instant" : "smooth" });
      el.animate([{ outline: "3px solid rgb(var(--teal-600))", backgroundColor: "rgb(var(--teal-600) / .2)" }, { outline: "3px solid transparent", backgroundColor: "transparent" }], { duration: reduce ? 1800 : 2400, easing: reduce ? "steps(1,end)" : "ease-out" });
    } else if (Date.now() - started < 5000) setTimeout(look, 250);
    else onMissing?.();
  };
  setTimeout(look, 200);
}

/** Sidebar button and panel listing your starred messages from every chat. */
export function StarredMessages({ onOpen }: { onOpen: (chatId: string, messageId: string) => void }) {
  const { fetch } = useAxios();
  const { toast } = useToast();
  const [open, setOpen] = useState(false);
  const [items, setItems] = useState<Entry[] | null>(null);
  const [failed, setFailed] = useState(false);

  const load = useCallback(async () => {
    setFailed(false);
    const r = await fetch("/starred");
    if (r.status !== 200 || !Array.isArray(r.data)) { setFailed(true); return; }
    const list = r.data as Entry[];
    // Decrypt per chat; end-to-end encrypted text only exists in this browser.
    const byChat = new Map<string, Entry[]>();
    for (const e of list) byChat.set(e.chatId, [...(byChat.get(e.chatId) || []), e]);
    await Promise.all([...byChat].map(async ([chatId, entries]) => {
      const plain = await e2ee.decryptMessages(chatId, entries.map(e => e.message as unknown as Message));
      plain.forEach((m, i) => { entries[i].message = m as unknown as Raw; });
    }));
    setItems(list);
  }, [fetch]);
  useEffect(() => { if (open) void load(); }, [open, load]);

  const unstar = async (e: Entry) => {
    setItems(prev => prev?.filter(x => x !== e) ?? null);
    const r = await fetch(`/chats/${encodeURIComponent(e.chatId)}/messages/${encodeURIComponent(e.message.id)}/flags`, { method: "PUT", data: { bookmarked: false } });
    if (r.status !== 200) { toast({ title: "Couldn't unstar the message", variant: "destructive" }); void load(); }
  };

  return (
    <Sheet open={open} onOpenChange={setOpen}>
      <SheetTrigger asChild>
        <Button size="icon" variant="ghost" aria-label="Starred messages" className="h-10 w-10 rounded-lg text-muted-foreground hover:bg-accent">
          <Star className="h-4 w-4" />
        </Button>
      </SheetTrigger>
      <SheetContent side="left" className="flex w-full flex-col gap-0 p-0 sm:max-w-md">
        <SheetHeader className="border-b border-border px-4 py-4 text-left">
          <SheetTitle className="flex items-center gap-2"><Star className="h-4 w-4 fill-amber-400 text-amber-400" />Starred messages</SheetTitle>
          <SheetDescription>Only you can see what you star.</SheetDescription>
        </SheetHeader>
        <div className="flex-1 overflow-y-auto p-2">
          {failed && <p className="p-4 text-sm text-muted-foreground">Couldn't load starred messages. <button type="button" className="font-medium text-emerald-700 underline dark:text-emerald-400" onClick={() => void load()}>Try again</button></p>}
          {!failed && items === null && <p className="p-4 text-sm text-muted-foreground">Loading…</p>}
          {items?.length === 0 && (
            <div className="flex flex-col items-center gap-3 px-6 py-16 text-center">
              <span className="grid h-14 w-14 place-items-center rounded-full bg-amber-100 text-amber-600 dark:bg-amber-900/40 dark:text-amber-300"><Star className="h-6 w-6" /></span>
              <p className="font-medium">No starred messages</p>
              <p className="text-sm text-muted-foreground">Open a message's menu and choose Star to find it here later.</p>
            </div>
          )}
          <ul className="space-y-1">
            {items?.map(e => {
              const m = e.message;
              const who = m.isOwn ? "You" : e.group ? m.author || "Someone" : e.chatName;
              return (
                <li key={e.chatId + ":" + m.id} className="group flex items-start gap-2 rounded-xl p-1 hover:bg-accent">
                  <button type="button" className="min-w-0 flex-1 rounded-lg p-2 text-left focus-visible:outline focus-visible:outline-2"
                    onClick={() => { setOpen(false); onOpen(e.chatId, m.id); }}>
                    <span className="flex items-center gap-1.5 text-xs text-muted-foreground">
                      {e.group && <Users className="h-3 w-3 shrink-0" aria-hidden="true" />}
                      <span className="truncate font-medium text-foreground">{who}{e.group || m.isOwn ? ` · ${e.chatName}` : ""}</span>
                      <span className="ml-auto shrink-0">{when(m.timestamp)}</span>
                    </span>
                    <span className={`mt-1.5 block w-fit max-w-full rounded-lg px-3 py-2 text-sm shadow-sm ${m.isOwn ? "ml-auto bg-emerald-100 text-emerald-950 dark:bg-emerald-900/60 dark:text-emerald-50" : "bg-card"}`}>
                      <span className="line-clamp-4 whitespace-pre-wrap break-words"><PackedEmojiText text={messageSummary(m as unknown as Message) || " "} /></span>
                    </span>
                  </button>
                  <Button size="icon" variant="ghost" className="mt-1 h-8 w-8 shrink-0 text-muted-foreground opacity-100 md:opacity-0 md:group-hover:opacity-100 md:focus-visible:opacity-100"
                    aria-label="Unstar message" onClick={() => void unstar(e)}>
                    <StarOff className="h-4 w-4" />
                  </Button>
                </li>
              );
            })}
          </ul>
        </div>
      </SheetContent>
    </Sheet>
  );
}
