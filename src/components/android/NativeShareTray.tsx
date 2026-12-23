import { useEffect, useRef, useState } from "react";
import { Share2, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { useToast } from "@/hooks/use-toast";
import type { Chat } from "@/pages/Index";
import { nativeMediaAvailable, nativeShareStatus, importNativeShare, discardNativeShare, type NativeShareSummary, type NativeShareContent } from "@/lib/android-media-picker";
import { formatSize } from "@/lib/media";

export type SharedAttachments = { id: string; files: File[] };

export function NativeShareTray({ chats, locked, canReview, onAccept }: {
  chats: Chat[];
  locked: boolean;
  canReview: boolean;
  onAccept: (chat: Chat, content: NativeShareContent) => string | undefined;
}) {
  const { toast } = useToast();
  const [pending, setPending] = useState<NativeShareSummary | null>(null);
  const [open, setOpen] = useState(false);
  const [content, setContent] = useState<NativeShareContent | null>(null);
  const [search, setSearch] = useState("");
  const [recipient, setRecipient] = useState("");
  const [error, setError] = useState("");
  const [loading, setLoading] = useState(false);
  const controller = useRef<AbortController | null>(null);
  const sequence = useRef(0);
  const live = useRef(true);
  const available = nativeMediaAvailable();
  const refresh = async () => {
    const version = ++sequence.current;
    const item = await nativeShareStatus();
    if (live.current && version === sequence.current) setPending(item);
  };
  useEffect(() => {
    live.current = true;
    if (!available) return;
    const check = () => { if (!document.hidden) void refresh(); };
    check();
    window.addEventListener("bliss:android-share", check);
    window.addEventListener("bliss:android-resume", check);
    document.addEventListener("visibilitychange", check);
    const timer = window.setInterval(check, 10000);
    return () => {
      live.current = false; sequence.current++; controller.current?.abort();
      window.removeEventListener("bliss:android-share", check);
      window.removeEventListener("bliss:android-resume", check);
      document.removeEventListener("visibilitychange", check);
      window.clearInterval(timer);
    };
  }, [available]);

  const close = () => {
    controller.current?.abort();
    setOpen(false); setContent(null); setError(""); setRecipient(""); setSearch("");
  };
  useEffect(() => { if (locked || !canReview) close(); }, [locked, canReview]);

  const review = async () => {
    if (!pending || controller.current || locked || !canReview) return;
    if (document.querySelector('[data-bliss-app-locked],[role="dialog"][data-state="open"],[role="menu"][data-state="open"],[role="alertdialog"][data-state="open"],[data-bliss-escape-layer],[data-bliss-switch-blocked]')) {
      toast({ title: "Finish or close the current action first." }); return;
    }
    const selected = pending;
    const task = new AbortController();
    controller.current = task;
    setOpen(true); setLoading(true); setContent(null); setError(""); setRecipient(""); setSearch("");
    sequence.current++; setPending(null);
    try {
      const result = await importNativeShare(selected.id, task.signal);
      if (task.signal.aborted || document.querySelector("[data-bliss-app-locked]")) return;
      setContent(result);
    } catch (err) {
      if (!task.signal.aborted) setError(err instanceof Error ? err.message : "Could not import the share.");
    } finally {
      if (controller.current === task) {
        controller.current = null;
        if (live.current) { setLoading(false); void refresh(); }
      }
    }
  };
  const discard = async () => {
    if (!pending) return;
    const id = pending.id;
    sequence.current++; setPending(null);
    await discardNativeShare(id);
    if (live.current) void refresh();
  };
  const candidates = chats.filter(c => !c.blocked);
  const destination = candidates.find(c => c.id === recipient);
  const filtered = candidates.filter(c => (c.name + (c.self ? " message yourself you" : "")).toLowerCase().includes(search.toLowerCase()));
  if (!available || locked || !canReview) return null;
  return <>
    {pending && <div className="flex shrink-0 items-center gap-2 border-b border-border bg-card px-3 py-2 text-sm" role="status">
      <Share2 className="h-4 w-4 shrink-0 text-[var(--bliss-selected-text)]" aria-hidden="true" />
      <span className="min-w-0 flex-1 truncate font-medium">Shared to Bliss{pending.count ? ` · ${pending.count} file${pending.count === 1 ? "" : "s"}` : ""}{pending.hasText ? " · text" : ""}</span>
      <Button size="sm" variant="outline" disabled={loading} onClick={() => void review()}>Review</Button>
      <Button size="icon" variant="ghost" className="h-9 w-9 shrink-0" aria-label="Discard incoming share" onClick={() => void discard()}><X className="h-4 w-4" /></Button>
    </div>}
    {open && <Dialog open onOpenChange={next => { if (!next) close(); }}>
      <DialogContent onCloseAutoFocus={event => event.preventDefault()} className="max-h-[90dvh] w-[calc(100%-1rem)] max-w-md overflow-y-auto rounded-2xl p-4">
        <DialogHeader className="pr-6 text-left">
          <DialogTitle>Share to Bliss</DialogTitle>
          <DialogDescription>Choose a conversation to open a draft. Nothing is sent until you confirm in the chat.</DialogDescription>
        </DialogHeader>
        {loading && <div role="status" className="flex items-center gap-2 text-sm"><span className="flex-1">Preparing shared content…</span><Button variant="ghost" size="sm" onClick={close}>Cancel</Button></div>}
        {content && <>
          {content.text && <div className="max-h-32 overflow-auto whitespace-pre-wrap break-words rounded-xl bg-muted p-3 text-sm">{content.text}</div>}
          {!!content.files.length && <ul className="max-h-28 space-y-1 overflow-auto text-sm">{content.files.map((file, i) => <li key={i} className="flex min-w-0 gap-2 rounded-lg bg-muted/60 p-2"><span className="min-w-0 flex-1 truncate">{file.name}</span><span className="shrink-0 text-muted-foreground">{formatSize(file.size)}</span></li>)}</ul>}
          {content.skipped > 0 && <p role="status" className="text-sm text-muted-foreground">Some items could not be imported. Files must be readable, up to 25 MiB each, 30 files and 100 MiB total; text up to 16 KB.</p>}
          {!content.text.trim() && !content.files.length ? <p role="alert" className="text-sm text-destructive">No supported content was imported. Share it again from the source app.</p> : <>
            <Input aria-label="Search conversations" placeholder="Search conversations" value={search} onChange={e => setSearch(e.target.value)} />
            <div role="group" aria-label="Choose conversation" className="max-h-48 space-y-1 overflow-auto">
              {filtered.map(chat => <button key={chat.id} type="button" aria-pressed={recipient === chat.id} onClick={() => {setRecipient(chat.id);setError("");}} className={`flex min-h-11 w-full items-center gap-2 rounded-xl px-3 py-2 text-left text-sm hover:bg-muted focus-visible:outline focus-visible:outline-2 ${recipient === chat.id ? "bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)] font-semibold" : ""}`}>
                <span className="min-w-0 flex-1 truncate">{chat.name}{chat.self ? " (You)" : ""}</span>
                {recipient === chat.id && <span aria-hidden="true">✓</span>}
              </button>)}
              {!filtered.length && <p className="p-2 text-sm text-muted-foreground">No eligible conversations.</p>}
            </div>
            {content.text && <p className="text-xs text-muted-foreground">Text is appended to any existing message draft. Attachments open in the normal preview.</p>}
            <Button disabled={!destination} onClick={() => {
              if (!destination || locked || document.querySelector("[data-bliss-app-locked]")) return;
              const failure = onAccept(destination, content);
              if (failure) setError(failure); else close();
            }}>Open draft</Button>
          </>}
        </>}
        {error && <p role="alert" className="text-sm text-destructive">{error}</p>}
      </DialogContent>
    </Dialog>}
  </>;
}
