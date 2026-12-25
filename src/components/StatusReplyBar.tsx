import { useEffect, useRef, useState } from "react";
import { Check, Loader2, Send } from "lucide-react";
import { Input } from "./ui/input";
import { Button } from "./ui/button";
import { useToast } from "@/hooks/use-toast";
import { STATUS_REACTIONS, STATUS_THUMB_MAX_B64, requestCardSend, statusReplyCard, type StatusKind } from "@/lib/cards";

/** A small JPEG preview (max 96 px, at most 6 KB) of a loaded status photo. */
export async function statusThumb(src: string): Promise<string | undefined> {
  try {
    const img = new Image();
    img.decoding = "async";
    img.src = src;
    await img.decode();
    const k = Math.min(1, 96 / Math.max(img.naturalWidth, img.naturalHeight));
    const canvas = document.createElement("canvas");
    canvas.width = Math.max(1, Math.round(img.naturalWidth * k));
    canvas.height = Math.max(1, Math.round(img.naturalHeight * k));
    canvas.getContext("2d")?.drawImage(img, 0, 0, canvas.width, canvas.height);
    for (const q of [0.7, 0.5, 0.35]) {
      const b64 = canvas.toDataURL("image/jpeg", q).split(",")[1] ?? "";
      if (b64 && b64.length <= STATUS_THUMB_MAX_B64) return b64;
    }
  } catch { /* the quote falls back to a coloured square */ }
  return undefined;
}

export type StatusTarget = { chat: string; owner: string; created: number; kind: StatusKind; preview: string };

/** Reply field and quick reactions under someone else's status (N58 §1). The
 * reply goes to the direct chat with the status owner as a status card. */
export function StatusReplyBar({ target, thumb, onPause }: { target: StatusTarget; thumb?: () => Promise<string | undefined>; onPause?: (paused: boolean) => void }) {
  const { toast } = useToast();
  const [text, setText] = useState("");
  const [sending, setSending] = useState<string | null>(null);
  const [sent, setSent] = useState(false);
  const timer = useRef<number>();
  useEffect(() => () => window.clearTimeout(timer.current), []);
  const send = async (emoji?: string) => {
    const body = emoji ? "" : text.trim();
    if (sending || (!emoji && !body)) return;
    setSending(emoji ?? "reply");
    onPause?.(true);
    try {
      const card = statusReplyCard({ owner: target.owner, created: target.created, kind: target.kind, preview: target.preview, thumb: thumb ? await thumb() : undefined, emoji });
      const ok = !!card && await requestCardSend(target.chat, card, body);
      if (!ok) { toast({ title: emoji ? "Reaction not sent" : "Reply not sent", description: "Check your connection and try again.", variant: "destructive" }); return; }
      if (!emoji) setText("");
      setSent(true);
      window.clearTimeout(timer.current);
      timer.current = window.setTimeout(() => setSent(false), 1600);
    } finally {
      setSending(null);
      onPause?.(false);
    }
  };
  return (
    <div className="space-y-2" data-status-reply>
      <div className="flex items-center gap-1" role="group" aria-label="React to this status">
        {STATUS_REACTIONS.map(emoji => (
          <button key={emoji} type="button" disabled={!!sending} onClick={() => void send(emoji)} aria-label={`React ${emoji}`}
            className="grid h-9 w-9 place-items-center rounded-full text-xl transition-transform hover:scale-110 hover:bg-accent disabled:opacity-60 focus-visible:outline focus-visible:outline-2">
            {sending === emoji ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> : emoji}
          </button>
        ))}
        {sent && <span role="status" className="ml-auto inline-flex items-center gap-1 text-xs font-medium text-emerald-700 dark:text-emerald-400"><Check className="h-3.5 w-3.5" aria-hidden="true" />Sent</span>}
      </div>
      <form className="flex items-center gap-2" onSubmit={e => { e.preventDefault(); void send(); }}>
        <Input value={text} maxLength={4000} placeholder="Reply…" aria-label="Reply to this status" disabled={!!sending}
          onFocus={() => onPause?.(true)} onBlur={() => { if (!sending) onPause?.(false); }} onChange={e => setText(e.target.value)} />
        <Button type="submit" size="icon" className="shrink-0 bg-emerald-600 hover:bg-emerald-700" disabled={!!sending || !text.trim()} aria-label="Send reply">
          {sending === "reply" ? <Loader2 className="h-4 w-4 animate-spin" aria-hidden="true" /> : <Send className="h-4 w-4" aria-hidden="true" />}
        </Button>
      </form>
    </div>
  );
}
