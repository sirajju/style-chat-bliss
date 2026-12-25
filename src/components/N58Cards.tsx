import { useContext, useEffect, useState } from "react";
import { CalendarDays, CalendarPlus, Check, Loader2, MapPin, StickyNote } from "lucide-react";
import type { Message } from "@/pages/Index";
import { AccountIdContext } from "@/auth/Protected";
import { MessageMetadata } from "./MessageMetadata";
import { useToast } from "@/hooks/use-toast";
import { saveLocalBlob } from "@/lib/native-file-save";
import { isLocalMessage } from "@/lib/outbox";
import { STATUS_PAPERS } from "@/lib/status-media";
import {
  OPEN_STATUS, RSVP_LABELS, eventEnded, eventIcs, eventWhen, icsFileName, requestCardSend, rsvpCounts,
  type EventCard, type RsvpAnswer, type RsvpSummary, type StatusCard,
} from "@/lib/cards";

/** Re-renders once a minute so "Ended" appears on time. */
function useMinute() {
  const [now, setNow] = useState(() => Date.now() / 1000);
  useEffect(() => { const t = window.setInterval(() => setNow(Date.now() / 1000), 60_000); return () => window.clearInterval(t); }, []);
  return now;
}

/** Event bubble: title, when, place, note, RSVP counts and buttons, Add to calendar. */
export function EventBubble({ card, own, message, chatId, rsvp }: { card: EventCard; own: boolean; message: Message; chatId?: string; rsvp?: RsvpSummary }) {
  const now = useMinute();
  const { toast } = useToast();
  const [sending, setSending] = useState<RsvpAnswer | null>(null);
  const [saving, setSaving] = useState(false);
  const ended = eventEnded(card, now);
  const canAnswer = !!chatId && !ended && !isLocalMessage(message.id) && !message.deleted;
  const counts = rsvpCounts(rsvp);
  const muted = own ? "bliss-own-muted" : "text-muted-foreground";
  const answer = async (value: RsvpAnswer) => {
    if (!chatId || sending || rsvp?.mine === value) return;
    setSending(value);
    const sent = await requestCardSend(chatId, { type: "rsvp", event: message.id, answer: value });
    setSending(null);
    if (!sent) toast({ title: "RSVP not sent", description: "Check your connection and try again.", variant: "destructive" });
  };
  const addToCalendar = async () => {
    if (saving) return;
    setSaving(true);
    try {
      const blob = new Blob([eventIcs(card, message.id)], { type: "text/calendar;charset=utf-8" });
      await saveLocalBlob(blob, icsFileName(card));
    } catch {
      toast({ title: "Couldn't save the calendar file", variant: "destructive" });
    } finally { setSaving(false); }
  };
  const btn = `inline-flex min-h-9 flex-1 items-center justify-center gap-1 rounded-lg border px-2 py-1.5 text-xs font-semibold transition-colors disabled:opacity-60 focus-visible:outline focus-visible:outline-2 ${own ? "border-[var(--bliss-own-border)] bliss-own-hover" : "border-border hover:bg-accent"}`;
  const chosen = own ? "bliss-own-control" : "border-emerald-600 bg-emerald-600 text-white hover:bg-emerald-700";
  return (
    <div data-message-body data-event-card className="-mx-1 -mt-1 w-72 max-w-full">
      <div className="flex items-start gap-3 px-1 py-1.5">
        <span className={`grid h-11 w-11 shrink-0 place-items-center rounded-xl ${own ? "bliss-own-control" : "bg-gradient-to-br from-rose-400 to-orange-500 text-white"}`}><CalendarDays className="h-5 w-5" aria-hidden="true" /></span>
        <span className="min-w-0 flex-1">
          <span className="block break-words text-sm font-semibold [overflow-wrap:anywhere]" data-message-content>{card.title}</span>
          <span className={`block text-xs ${muted}`}>{eventWhen(card)}</span>
          {ended && <span className="mt-0.5 inline-block rounded-full bg-muted px-2 py-0.5 text-[11px] font-semibold text-muted-foreground">Ended</span>}
        </span>
      </div>
      {card.place && <p className={`flex items-start gap-1.5 px-1 text-xs ${muted}`}><MapPin className="mt-0.5 h-3.5 w-3.5 shrink-0" aria-hidden="true" /><span className="break-words [overflow-wrap:anywhere]">{card.place}</span></p>}
      {card.note && <p className="chat-text mt-1 flex items-start gap-1.5 whitespace-pre-wrap px-1 [overflow-wrap:anywhere]"><StickyNote className={`mt-1 h-3.5 w-3.5 shrink-0 ${muted}`} aria-hidden="true" /><span>{card.note}</span></p>}
      {counts && <p className={`mt-1.5 px-1 text-xs font-medium ${muted}`} data-rsvp-counts>{counts}</p>}
      {canAnswer && <div className="mt-2 flex gap-1.5 px-1" role="group" aria-label="Your RSVP">
        {(["going", "maybe", "no"] as const).map(value => (
          <button key={value} type="button" aria-pressed={rsvp?.mine === value} disabled={!!sending} onClick={() => void answer(value)}
            className={`${btn} ${rsvp?.mine === value ? chosen : ""}`}>
            {sending === value ? <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" /> : rsvp?.mine === value ? <Check className="h-3.5 w-3.5" aria-hidden="true" /> : null}
            {RSVP_LABELS[value]}
          </button>
        ))}
      </div>}
      <div className="mt-1.5 flex items-center justify-between gap-2 px-1">
        <button type="button" onClick={() => void addToCalendar()} disabled={saving}
          className={`inline-flex items-center gap-1.5 rounded-md px-2 py-1 text-xs font-medium disabled:opacity-60 ${own ? "bliss-own-hover" : "hover:bg-accent"}`}>
          {saving ? <Loader2 className="h-3.5 w-3.5 animate-spin" aria-hidden="true" /> : <CalendarPlus className="h-3.5 w-3.5" aria-hidden="true" />}Add to calendar
        </button>
        {!message.text && <MessageMetadata message={message} />}
      </div>
    </div>
  );
}

/** Quote block for a status reply or reaction, at the top of the bubble. */
export function StatusQuote({ card, own }: { card: StatusCard; own: boolean }) {
  const me = useContext(AccountIdContext);
  const mine = !!me && card.owner === me;
  const paper = STATUS_PAPERS[Array.from(card.status).reduce((n, c) => n + c.charCodeAt(0), 0) % STATUS_PAPERS.length];
  const { toast } = useToast();
  const open = () => {
    const detail = { status: card.status, owner: card.owner, handled: false };
    window.dispatchEvent(new CustomEvent(OPEN_STATUS, { detail }));
    if (!detail.handled) toast({ title: "Open Status updates in the chat list to see it." });
  };
  const kindLabel = card.kind === "image" ? "📷 Photo" : card.kind === "video" ? "🎥 Video" : "";
  return (
    <button type="button" data-status-quote onClick={e => { e.stopPropagation(); open(); }} aria-label={mine ? "Your status. Open it" : "Status. Open it"}
      className={`mb-2 flex w-full items-stretch gap-2 overflow-hidden rounded-lg border-l-[3px] text-left hover:brightness-95 focus-visible:outline focus-visible:outline-2 ${own ? "border-[var(--bliss-own-border)] bliss-own-inset" : "border-emerald-500 bg-emerald-50 dark:bg-emerald-950/30"}`}>
      <span className="min-w-0 flex-1 px-2.5 py-1.5">
        <span className={`block text-xs font-semibold ${own ? "bliss-own-muted" : "text-emerald-600 dark:text-emerald-400"}`}>{mine ? "You · Status" : "Status"}</span>
        <span className="chat-quote line-clamp-2 block opacity-90 [overflow-wrap:anywhere]">{card.preview || kindLabel || "Status update"}</span>
      </span>
      {card.thumb
        ? <img src={"data:image/jpeg;base64," + card.thumb} alt="" className="h-14 w-14 shrink-0 object-cover" />
        : <span aria-hidden="true" className="grid h-14 w-14 shrink-0 place-items-center overflow-hidden p-1 text-center text-[9px] leading-tight text-white" style={{ background: paper }}>
            <span className="line-clamp-3">{card.kind === "text" ? card.preview : kindLabel}</span>
          </span>}
    </button>
  );
}

/** A reaction to a status: the big emoji under the quote. */
export function StatusReaction({ card, message }: { card: StatusCard; message: Message }) {
  return (
    <div data-message-body className="relative pb-4">
      <p className="text-5xl leading-none" aria-label={`Reacted ${card.emoji} to status`}>{card.emoji}</p>
      <p className="mt-1 text-xs opacity-75">Reacted to status</p>
      <MessageMetadata message={message} className="absolute bottom-0 right-0 whitespace-nowrap" />
    </div>
  );
}
