import { PackedEmojiText } from "@/components/emoji/PackedEmoji";
import { useEffect, useState } from "react";
import { CircleDashed } from "lucide-react";
import { Button } from "./ui/button";
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from "./ui/dialog";
import { Textarea } from "./ui/textarea";
import { useAxios } from "@/hooks/use-axios";
import { e2ee } from "@/lib/e2ee-client";
import type { Envelope } from "@/lib/e2ee";
import type { Chat } from "@/pages/Index";
import { activePeerStatusCount, activeStatus } from "@/lib/status-indicator";

type Update = {
  author: string;
  name: string;
  chat: string;
  envelope: Envelope;
  created: number;
  own: boolean;
  text: string;
};
export function StatusUpdates({ chats }: { chats: Chat[] }) {
  const [open, setOpen] = useState(false);
  const [list, setList] = useState<Update[]>([]);
  const [activeCount, setActiveCount] = useState(0);
  const [loadState, setLoadState] = useState<"loading" | "ready" | "error">("loading");
  const [text, setText] = useState("");
  const [audience, setAudience] = useState<string[]>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [revision, setRevision] = useState(0);
  const { fetch } = useAxios();
  const contacts = chats.filter((c) => !c.group && !c.self && !c.blocked);
  useEffect(() => {
    let live = true;
    let request: AbortController | null = null;
    const refresh = async () => {
      if (document.hidden || request || !live) return;
      const controller = new AbortController();
      request = controller;
      try {
        const r = await fetch("/updates", { signal: controller.signal });
        if (!live || controller.signal.aborted) return;
        if (r.status !== 200 || !Array.isArray(r.data)) {
          setActiveCount(0);
          if (open) setLoadState("error");
          return;
        }
        const now = Date.now() / 1000;
        const items = (r.data as Update[]).filter(item => activeStatus(item, now));
        setActiveCount(activePeerStatusCount(items, now));
        // The indicator uses only existing authorized metadata. Never decrypt
        // status contents in the background just to display a badge.
        if (!open) return;
        const decrypted = await Promise.all(items.map(async item => ({
          ...item, text: await e2ee.openStatus(item.chat, item.author, item.envelope),
        })));
        if (live && !controller.signal.aborted) {
          setList(decrypted);
          setLoadState("ready");
        }
      } catch {
        if (live && !controller.signal.aborted && open) setLoadState("error");
      } finally {
        if (request === controller) request = null;
      }
    };
    void refresh();
    const timer = setInterval(refresh, 30000);
    document.addEventListener("visibilitychange", refresh);
    window.addEventListener("online", refresh);
    return () => {
      live = false;
      request?.abort();
      clearInterval(timer);
      document.removeEventListener("visibilitychange", refresh);
      window.removeEventListener("online", refresh);
    };
  }, [open, revision, fetch]);
  async function update(remove: boolean) {
    setBusy(true);
    setError("");
    try {
      const entries = [];
      if (!remove)
        for (const chat of audience) {
          const envelope = await e2ee.encryptStatus(chat, text.trim());
          entries.push({ chat, envelope });
        }
      const r = await fetch(
        "/updates",
        remove ? { method: "DELETE" } : { method: "POST", data: { entries } },
      );
      if (r.status !== 201 && r.status !== 200) throw Error();
      setText("");
      setAudience([]);
      setRevision((v) => v + 1);
    } catch {
      setError(
        "Could not update your status. Check your connection and choose contacts with encryption enabled.",
      );
    } finally {
      setBusy(false);
    }
  }
  return (
    <Dialog
      open={open}
      onOpenChange={(show) => {
        setOpen(show);
        setError("");
        setList([]);
        setLoadState("loading");
        setAudience([]);
        setText("");
      }}
    >
      <DialogTrigger asChild>
        <Button className="h-11 w-full justify-start gap-3 rounded-xl px-3" variant="ghost">
          <span className="relative grid h-7 w-7 shrink-0 place-items-center">
            <CircleDashed className={`!h-6 !w-6 ${activeCount ? "text-[var(--bliss-focus)]" : "text-muted-foreground"}`} aria-hidden="true" />
            {activeCount > 0 && <span aria-hidden="true" className="absolute right-0 top-0 h-2.5 w-2.5 rounded-full bg-[var(--bliss-focus)] ring-2 ring-background" />}
          </span>
          <span className="flex-1 text-left">Status updates</span>
          {activeCount > 0 && <span data-status-indicator className="rounded-full bg-[var(--bliss-selected)] px-2 py-0.5 text-xs font-semibold text-[var(--bliss-selected-text)]">{activeCount} active</span>}
        </Button>
      </DialogTrigger>
      <DialogContent className="max-h-[90dvh] overflow-y-auto">
        <DialogHeader>
          <DialogTitle>Status updates</DialogTitle>
        </DialogHeader>
        <p className="text-sm text-muted-foreground">
          Share an encrypted text update for 24 hours. Posting replaces your
          previous status for everyone.
        </p>
        <Textarea
          placeholder="What’s on your mind?"
          maxLength={500}
          value={text}
          onChange={(e) => setText(e.target.value)}
        />
        {text.trim() && (
          <fieldset className="max-h-40 overflow-y-auto space-y-1">
            <legend>Share with ({audience.length}/10)</legend>
            {!contacts.length && <p>Start a direct chat to share a status.</p>}
            {contacts.map((c) => (
              <label
                key={c.id}
                className="flex gap-2 items-center p-2 break-all"
              >
                <input
                  type="checkbox"
                  disabled={
                    busy || (!audience.includes(c.id) && audience.length >= 10)
                  }
                  checked={audience.includes(c.id)}
                  onChange={(e) =>
                    setAudience(
                      e.target.checked
                        ? [...audience, c.id]
                        : audience.filter((id) => id !== c.id),
                    )
                  }
                />
                {c.name}
              </label>
            ))}
          </fieldset>
        )}
        <Button
          disabled={busy || !text.trim() || !audience.length}
          onClick={() => update(false)}
        >
          Share status
        </Button>
        {error && <p role="alert">{error}</p>}
        {loadState === "loading" && <p role="status" className="text-sm text-muted-foreground">Loading updates…</p>}
        {loadState === "error" && <div role="alert" className="flex items-center gap-2 text-sm text-muted-foreground">Could not load status updates.
          <Button size="sm" variant="outline" onClick={() => { setLoadState("loading"); setRevision(v => v + 1); }}>Retry</Button></div>}
        {loadState === "ready" && !list.length && <p className="text-sm text-muted-foreground">No active updates.</p>}
        {list.map((item) => (
          <article
            key={item.author}
            className="rounded-xl bg-muted p-4 break-words"
          >
            <strong>{item.own ? "My status" : item.name}</strong>
            <p className="whitespace-pre-wrap my-2"><PackedEmojiText text={item.text} /></p>
            <span className="text-xs text-muted-foreground">
              Expires {new Date((item.created + 86400) * 1000).toLocaleString()}
            </span>
            {item.own && (
              <Button
                size="sm"
                variant="outline"
                className="block mt-2"
                disabled={busy}
                onClick={() => update(true)}
              >
                Delete status
              </Button>
            )}
          </article>
        ))}
      </DialogContent>
    </Dialog>
  );
}
