import { useId, useState } from "react";
import type { Message } from "@/pages/Index";
import { MessageMetadata } from "./MessageMetadata";
import { MediaTimestamp } from "./media/MediaTimestamp";
import { Check, Copy, ExternalLink, Mail, MapPin, MessageCircle, Phone } from "lucide-react";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { coords, mapsUrl, OPEN_CHAT, type Card, type ContactCard, type LocationCard } from "@/lib/cards";

const initials = (name: string) => name.split(/\s+/).map(w => Array.from(w)[0]).slice(0, 2).join("").toUpperCase();

function useCopy() {
  const [copied, setCopied] = useState(false);
  return [copied, (text: string) => void navigator.clipboard?.writeText(text).then(() => { setCopied(true); setTimeout(() => setCopied(false), 1500); })] as const;
}

/** A map-like tile drawn locally: no map service learns where anyone is. */
function MapTile({ own }: { own: boolean }) {
  const id = "grid" + useId().replace(/[^a-zA-Z0-9]/g, "");
  return (
    <svg viewBox="0 0 240 110" className={`block h-[110px] w-full ${own ? "bliss-own-inset" : "bg-emerald-50 dark:bg-emerald-950/40"}`} aria-hidden="true">
      <defs><pattern id={id} width="24" height="24" patternUnits="userSpaceOnUse"><path d="M24 0H0V24" fill="none" stroke="currentColor" strokeOpacity="0.12" /></pattern></defs>
      <rect width="240" height="110" fill={`url(#${id})`} className={own ? "bliss-own-muted" : "text-emerald-900 dark:text-emerald-200"} />
      <path d="M0 78 C60 60 90 96 150 70 S220 40 240 52" fill="none" strokeWidth="9" className={own ? "stroke-[var(--bliss-own-border)]" : "stroke-white dark:stroke-white/15"} />
      <path d="M96 0 C104 40 88 70 110 110" fill="none" strokeWidth="6" className={own ? "stroke-[var(--bliss-own-border)]" : "stroke-white/90 dark:stroke-white/10"} />
      <circle cx="120" cy="52" r="15" className="fill-red-500/20" />
      <path d="M120 26c-8.3 0-15 6.5-15 14.6C105 52 120 66 120 66s15-14 15-25.4C135 32.5 128.3 26 120 26z" className="fill-red-500 stroke-white" strokeWidth="2" />
      <circle cx="120" cy="40.5" r="5" className="fill-white" />
    </svg>
  );
}

function LocationBubble({ card, own, message }: { card: LocationCard; own: boolean; message?: Message }) {
  const [copied, copy] = useCopy();
  const btn = `inline-flex items-center gap-1.5 rounded-md px-2 py-1 text-xs font-medium ${own ? "bliss-own-hover" : "hover:bg-accent"}`;
  return (
    <div data-message-body className="-mx-1 -mt-1 w-64 max-w-full overflow-hidden rounded-lg">
      <div className="relative">
        <a href={mapsUrl(card)} target="_blank" rel="noopener noreferrer nofollow" aria-label="Open location in OpenStreetMap" className="block">
          <MapTile own={own} />
        </a>
        {message && <MediaTimestamp message={message} />}
      </div>
      <div className="px-2 pt-2">
        <p className="flex items-center gap-1.5 text-sm font-semibold"><MapPin className="h-4 w-4 shrink-0" aria-hidden="true" /><span className="break-words">{card.label || "Shared location"}</span></p>
        <p className={`mt-0.5 font-mono text-xs ${own ? "bliss-own-muted" : "text-muted-foreground"}`}>{coords(card)}{card.acc ? ` · ±${card.acc < 1000 ? Math.round(card.acc) + " m" : (card.acc / 1000).toFixed(1) + " km"}` : ""}</p>
        <div className="mt-1.5 flex flex-wrap gap-1">
          <a href={mapsUrl(card)} target="_blank" rel="noopener noreferrer nofollow" className={btn}><ExternalLink className="h-3.5 w-3.5" />Open in Maps</a>
          <button type="button" className={btn} onClick={() => copy(coords(card))}>{copied ? <Check className="h-3.5 w-3.5" /> : <Copy className="h-3.5 w-3.5" />}{copied ? "Copied" : "Copy"}</button>
        </div>
      </div>
    </div>
  );
}

function ContactBubble({ card, own, message }: { card: ContactCard; own: boolean; message?: Message }) {
  const { fetch } = useAxios();
  const { toast } = useToast();
  const [busy, setBusy] = useState(false);
  const [copied, copy] = useCopy();
  const startChat = async () => {
    if (!card.email) return;
    setBusy(true);
    const r = await fetch("/chats", { method: "POST", data: { email: card.email } });
    setBusy(false);
    if (r.status === 200 && r.data?.id) window.dispatchEvent(new CustomEvent(OPEN_CHAT, { detail: { id: String(r.data.id) } }));
    else toast({ title: r.status === 404 ? `${card.name} isn't on Bliss yet` : "Couldn't start a chat", description: r.status === 404 ? "Or the email belongs to you." : "Please try again.", variant: r.status === 404 ? undefined : "destructive" });
  };
  const btn = `flex flex-1 items-center justify-center gap-1.5 py-2 text-xs font-semibold ${own ? "bliss-own-hover" : "hover:bg-accent"} disabled:opacity-60`;
  const details = [card.phone, card.email].filter(Boolean).join("\n");
  return (
    <div data-message-body className="-mx-1 -mt-1 w-64 max-w-full">
      <div className="flex items-center gap-3 px-1 py-1.5">
        <span className={`grid h-11 w-11 shrink-0 place-items-center rounded-full text-sm font-semibold ${own ? "bliss-own-control" : "bg-gradient-to-br from-emerald-400 to-teal-500 text-white"}`}>{initials(card.name)}</span>
        <span className="min-w-0 flex-1">
          <span className="flex min-w-0 flex-wrap items-baseline justify-between gap-x-1.5">
            <span data-message-content className="min-w-0 break-words text-sm font-semibold [overflow-wrap:anywhere]">{card.name}</span>
            {message && <MessageMetadata message={message} className="ml-auto" />}
          </span>
          {card.phone && <span className={`flex items-center gap-1 text-xs ${own ? "bliss-own-muted" : "text-muted-foreground"}`}><Phone className="h-3 w-3 shrink-0" />{card.phone}</span>}
          {card.email && <span className={`flex items-center gap-1 break-all text-xs ${own ? "bliss-own-muted" : "text-muted-foreground"}`}><Mail className="h-3 w-3 shrink-0" />{card.email}</span>}
        </span>
      </div>
      <div className={`mt-1 flex divide-x border-t ${own ? "divide-[var(--bliss-own-border)] border-[var(--bliss-own-border)]" : "divide-border border-border"}`}>
        {card.email && !own && <button type="button" className={btn} disabled={busy} onClick={() => void startChat()}><MessageCircle className="h-3.5 w-3.5" />Message</button>}
        <button type="button" className={btn} onClick={() => copy(`${card.name}\n${details}`)}>{copied ? <Check className="h-3.5 w-3.5" /> : <Copy className="h-3.5 w-3.5" />}{copied ? "Copied" : "Copy"}</button>
      </div>
    </div>
  );
}

export function CardBubble({ card, own, message }: { card: Card; own: boolean; message?: Message }) {
  if (card.type === "location") return <LocationBubble card={card} own={own} message={message} />;
  if (card.type === "contact") return <ContactBubble card={card} own={own} message={message} />;
  return null;
}
