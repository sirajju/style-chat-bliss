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
  const [text, setText] = useState("");
  const [audience, setAudience] = useState<string[]>([]);
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [revision, setRevision] = useState(0);
  const { fetch } = useAxios();
  const contacts = chats.filter((c) => !c.group && !c.blocked);
  useEffect(() => {
    if (!open) return;
    let live = true;
    const refresh = async () => {
      const r = await fetch("/updates");
      if (!live) return;
      if (r.status !== 200) {
        setList([]);
        setError("Could not load status updates.");
        return;
      }
      const items = await Promise.all(
        (r.data as Update[]).map(async (item) => ({
          ...item,
          text: await e2ee.openStatus(item.chat, item.author, item.envelope),
        })),
      );
      if (live) setList(items);
    };
    void refresh();
    const timer = setInterval(refresh, 30000);
    return () => {
      live = false;
      clearInterval(timer);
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
        setAudience([]);
        setText("");
      }}
    >
      <DialogTrigger asChild>
        <Button className="justify-start gap-2 w-full" variant="ghost">
          <CircleDashed size={18} className="text-teal-600" />
          Status updates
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
