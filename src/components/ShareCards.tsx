import { useEffect, useState } from "react";
import { Loader2, LocateFixed, MapPin, UserRound } from "lucide-react";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useAxios } from "@/hooks/use-axios";
import { coords, type Card, type ContactCard, type LocationCard } from "@/lib/cards";
import type { Chat } from "@/pages/Index";

type Send = (card: Card, caption?: string) => Promise<boolean> | boolean;

/** Asks the browser for the current position and sends it as a location card. */
export function ShareLocationDialog({ open, onOpenChange, onSend }: { open: boolean; onOpenChange: (open: boolean) => void; onSend: Send }) {
  const [state, setState] = useState<"locating" | "ready" | "denied" | "error">("locating");
  const [spot, setSpot] = useState<LocationCard | null>(null);
  const [label, setLabel] = useState("");
  const [sending, setSending] = useState(false);

  const locate = () => {
    setState("locating");
    if (!navigator.geolocation) { setState("error"); return; }
    navigator.geolocation.getCurrentPosition(
      p => { setSpot({ type: "location", lat: p.coords.latitude, lng: p.coords.longitude, acc: Math.round(p.coords.accuracy) }); setState("ready"); },
      e => setState(e.code === e.PERMISSION_DENIED ? "denied" : "error"),
      { enableHighAccuracy: true, timeout: 15000, maximumAge: 30000 },
    );
  };
  useEffect(() => { if (open) { setSpot(null); setLabel(""); locate(); } }, [open]);

  const send = async () => {
    if (!spot) return;
    setSending(true);
    const ok = await onSend({ ...spot, label: label.trim() || undefined });
    setSending(false);
    if (ok) onOpenChange(false);
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-w-sm">
        <DialogHeader className="text-left">
          <span className="mb-1 grid h-11 w-11 place-items-center rounded-full bg-red-100 text-red-600 dark:bg-red-950/50 dark:text-red-300"><MapPin className="h-5 w-5" /></span>
          <DialogTitle>Send your location</DialogTitle>
          <DialogDescription>Shares where you are right now, once. It isn't updated as you move.</DialogDescription>
        </DialogHeader>
        {state === "locating" && <p className="flex items-center gap-2 text-sm text-muted-foreground"><Loader2 className="h-4 w-4 animate-spin" />Finding your location…</p>}
        {state === "denied" && <p className="text-sm text-muted-foreground">Location access is blocked for this site. Allow it in your browser's site settings, then try again.</p>}
        {state === "error" && <p className="text-sm text-muted-foreground">Couldn't get your location. Check that location services are on.</p>}
        {state === "ready" && spot && (
          <div className="space-y-3">
            <div className="rounded-lg border border-border p-3">
              <p className="font-mono text-sm">{coords(spot)}</p>
              <p className="text-xs text-muted-foreground">Accurate to about {spot.acc && spot.acc >= 1000 ? (spot.acc / 1000).toFixed(1) + " km" : (spot.acc ?? "?") + " m"}</p>
            </div>
            <label className="block space-y-1 text-sm font-medium">
              <span>Name this place <span className="font-normal text-muted-foreground">(optional)</span></span>
              <Input value={label} maxLength={200} placeholder="e.g. Main gate" onChange={e => setLabel(e.target.value)} onKeyDown={e => { if (e.key === "Enter") void send(); }} />
            </label>
          </div>
        )}
        <DialogFooter className="gap-2 sm:gap-0">
          {(state === "denied" || state === "error") && <Button variant="outline" onClick={locate}><LocateFixed className="mr-2 h-4 w-4" />Try again</Button>}
          <Button className="bg-emerald-600 hover:bg-emerald-700" disabled={state !== "ready" || sending} onClick={() => void send()}>
            {sending ? <Loader2 className="mr-2 h-4 w-4 animate-spin" /> : <MapPin className="mr-2 h-4 w-4" />}Send location
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  );
}

type Person = { key: string; name: string; avatar?: string; source: "me" | string };
const initials = (name: string) => name.split(/\s+/).map(w => Array.from(w)[0]).slice(0, 2).join("").toUpperCase();

/** Picks yourself or someone you chat with and sends their details as a contact card. */
export function ShareContactDialog({ open, onOpenChange, chats, onSend }: { open: boolean; onOpenChange: (open: boolean) => void; chats: Chat[]; onSend: Send }) {
  const { fetch } = useAxios();
  const [picked, setPicked] = useState<Person | null>(null);
  const [card, setCard] = useState<ContactCard | null>(null);
  const [include, setInclude] = useState({ phone: true, email: true });
  const [state, setState] = useState<"idle" | "loading" | "private" | "error">("idle");
  const [query, setQuery] = useState("");
  const [sending, setSending] = useState(false);
  useEffect(() => { if (open) { setPicked(null); setCard(null); setQuery(""); setState("idle"); } }, [open]);

  const people: Person[] = [{ key: "me", name: "My contact card", source: "me" },
    ...chats.filter(c => !c.group && !c.self).map(c => ({ key: c.id, name: c.name, avatar: c.avatar, source: c.id }))]
    .filter(p => p.name.toLowerCase().includes(query.trim().toLowerCase()));

  const pick = async (p: Person) => {
    setPicked(p); setCard(null); setState("loading"); setInclude({ phone: true, email: true });
    const r = await fetch(p.source === "me" ? "/profile" : `/chats/${encodeURIComponent(p.source)}/profile`);
    if (r.status !== 200 || !r.data?.name) { setState("error"); return; }
    const d = r.data as { name: string; phone?: string; email?: string };
    if (!d.phone && !d.email) { setState("private"); return; }
    setCard({ type: "contact", name: d.name, phone: d.phone || undefined, email: d.email || undefined });
    setState("idle");
  };

  const final: ContactCard | null = card && { ...card, phone: include.phone ? card.phone : undefined, email: include.email ? card.email : undefined };
  const sendable = !!final && (!!final.phone || !!final.email);
  const send = async () => {
    if (!final || !sendable) return;
    setSending(true);
    const ok = await onSend(final);
    setSending(false);
    if (ok) onOpenChange(false);
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="max-h-[90dvh] max-w-sm overflow-y-auto">
        <DialogHeader className="text-left">
          <DialogTitle>Share a contact</DialogTitle>
          <DialogDescription>Send yourself or someone you chat with. Only details they let you see can be shared.</DialogDescription>
        </DialogHeader>
        {!picked ? (
          <div className="space-y-2">
            <Input value={query} placeholder="Search" aria-label="Search contacts" onChange={e => setQuery(e.target.value)} />
            <ul className="max-h-72 overflow-y-auto">
              {people.map(p => (
                <li key={p.key}>
                  <button type="button" onClick={() => void pick(p)} className="flex w-full items-center gap-3 rounded-lg px-2 py-2 text-left hover:bg-accent focus-visible:outline focus-visible:outline-2">
                    <Avatar className="h-9 w-9"><AvatarImage src={p.avatar} alt="" /><AvatarFallback className="text-xs">{p.source === "me" ? <UserRound className="h-4 w-4" /> : initials(p.name)}</AvatarFallback></Avatar>
                    <span className="truncate text-sm font-medium">{p.name}</span>
                  </button>
                </li>
              ))}
              {!people.length && <li className="px-2 py-4 text-sm text-muted-foreground">No matches.</li>}
            </ul>
          </div>
        ) : (
          <div className="space-y-3">
            {state === "loading" && <p className="flex items-center gap-2 text-sm text-muted-foreground"><Loader2 className="h-4 w-4 animate-spin" />Loading…</p>}
            {state === "private" && <p className="text-sm text-muted-foreground">{picked.name} keeps their phone and email private, so there's nothing to share.</p>}
            {state === "error" && <p className="text-sm text-muted-foreground">Couldn't load this contact.</p>}
            {card && (
              <div className="rounded-lg border border-border p-3">
                <p className="font-semibold">{card.name}</p>
                {card.phone && <label className="mt-2 flex items-center gap-2 text-sm"><input type="checkbox" className="accent-emerald-600" checked={include.phone} onChange={e => setInclude(v => ({ ...v, phone: e.target.checked }))} />{card.phone}</label>}
                {card.email && <label className="mt-1 flex items-center gap-2 break-all text-sm"><input type="checkbox" className="accent-emerald-600" checked={include.email} onChange={e => setInclude(v => ({ ...v, email: e.target.checked }))} />{card.email}</label>}
                {!sendable && <p className="mt-2 text-xs text-muted-foreground">Keep at least one detail.</p>}
              </div>
            )}
            <Button variant="ghost" size="sm" onClick={() => setPicked(null)}>Choose someone else</Button>
          </div>
        )}
        {picked && (
          <DialogFooter>
            <Button className="bg-emerald-600 hover:bg-emerald-700" disabled={!sendable || sending} onClick={() => void send()}>
              {sending && <Loader2 className="mr-2 h-4 w-4 animate-spin" />}Send contact
            </Button>
          </DialogFooter>
        )}
      </DialogContent>
    </Dialog>
  );
}
