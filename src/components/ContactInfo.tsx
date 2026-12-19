import { useEffect, useMemo, useRef, useState } from "react";
import { Ban, Check, ChevronRight, Copy, FileText, Link2, Lock, Mail, MapPin, MessageCircle, Phone, ShieldCheck, Timer, Users } from "lucide-react";
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { isVisual, LINK_PATTERN } from "@/lib/media";
import { useMediaSrc } from "@/lib/e2ee-files";
import { timerLabel } from "@/lib/disappearing";
import type { Chat, Message } from "@/pages/Index";

type Profile = {
  id: string; name: string; avatar?: string; about?: string; email?: string; phone?: string; location?: string;
  blocked: boolean; infoHidden?: boolean; commonGroups: { id: string; name: string }[]; directChat?: string;
};

const initials = (name: string) => name.split(/\s+/).map(w => Array.from(w)[0]).slice(0, 2).join("").toUpperCase();

function Thumb({ chatId, m, onOpen }: { chatId: string; m: Message; onOpen: () => void }) {
  const a = m.attachment!;
  const src = useMediaSrc(chatId, m.id, a, !!a.thumb, true);
  return (
    <button type="button" onClick={onOpen} aria-label={`Open ${a.name}`}
      className="relative aspect-square overflow-hidden rounded-lg bg-muted bliss-row-focus">
      {a.placeholder && <img src={a.placeholder} alt="" aria-hidden="true" className="absolute inset-0 h-full w-full scale-110 object-cover blur-md" />}
      {src && (a.thumb || !(a.mime || "").startsWith("video/")) && <img src={src} alt="" className="absolute inset-0 h-full w-full object-cover" />}
    </button>
  );
}

function Detail({ icon: Icon, label, value }: { icon: typeof Mail; label: string; value: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <div className="flex items-center gap-3 py-3">
      <Icon className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden="true" />
      <span className="min-w-0 flex-1">
        <span className="block text-sm text-muted-foreground">{label}</span>
        <span className="block break-all text-sm font-medium">{value}</span>
      </span>
      <Button size="icon" variant="ghost" className="h-10 w-10 shrink-0" aria-label={`Copy ${label.toLowerCase()}`}
        onClick={() => { void navigator.clipboard?.writeText(value).then(() => { setCopied(true); setTimeout(() => setCopied(false), 1500); }); }}>
        {copied ? <Check className="h-4 w-4 text-emerald-600" /> : <Copy className="h-4 w-4" />}
      </Button>
    </div>
  );
}

const section = "border-t border-border py-4";
const row = "bliss-row-focus flex w-full min-w-0 items-center gap-3 rounded-lg px-2 py-3 text-left hover:bg-accent";

interface Props {
  chat: Chat;
  /** A group member; in a direct chat leave it out for the other person. */
  userId?: string;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  /** Loaded messages of the current chat (for shared media). */
  messages: Message[];
  onOpenMedia: (messageId: string) => void;
  onOpenChat: (chatId: string) => void;
  onVerify: () => void;
}

/** WhatsApp-style contact info: photo, about, details, shared media, groups in common. */
export function ContactInfo({ chat, userId, open, onOpenChange, messages, onOpenMedia, onOpenChat, onVerify }: Props) {
  const { fetch } = useAxios();
  const { toast } = useToast();
  const [profile, setProfile] = useState<Profile | null>(null);
  const [failed, setFailed] = useState(false);
  const [bigPhoto, setBigPhoto] = useState(false);
  const [busy, setBusy] = useState(false);
  const direct = !chat.group;
  const origin = useRef<HTMLElement | null>(null);
  const handoff = useRef(false);

  const load = useMemo(() => async () => {
    setFailed(false);
    const r = await fetch(`/chats/${encodeURIComponent(chat.id)}/profile${userId ? "?user=" + encodeURIComponent(userId) : ""}`);
    if (r.status === 200 && r.data?.id) setProfile(r.data as Profile); else setFailed(true);
  }, [fetch, chat.id, userId]);
  useEffect(() => { if (open) { setProfile(null); void load(); } }, [open, load]);

  // Shared media, links and documents from this chat's loaded messages (theirs and yours, as in WhatsApp).
  const shared = useMemo(() => {
    const live = messages.filter(m => !m.deleted && !m.system && (!chat.group || m.isOwn || m.authorId === profile?.id));
    return {
      media: live.filter(isVisual).reverse(),
      docs: live.filter(m => m.attachment && !m.attachment.kind && !m.attachment.viewOnce && !isVisual(m)).length,
      links: live.filter(m => !m.attachment && new RegExp(LINK_PATTERN.source, "i").test(m.text)).length,
    };
  }, [messages, chat.group, profile?.id]);

  const toggleBlock = async () => {
    if (!profile) return;
    if (!profile.blocked && !window.confirm(`Block ${profile.name}? They won't be able to message or call you.`)) return;
    setBusy(true);
    const r = await fetch(`/chats/${encodeURIComponent(chat.id)}/block`, { method: profile.blocked ? "DELETE" : "POST" });
    setBusy(false);
    if (r.status === 200) { toast({ title: profile.blocked ? `${profile.name} unblocked` : `${profile.name} blocked` }); void load(); }
    else toast({ title: "Couldn't update block", variant: "destructive" });
  };

  const message = async () => {
    if (!profile) return;
    if (profile.directChat) { handoff.current = true; onOpenChange(false); onOpenChat(profile.directChat); return; }
    if (!profile.email) { toast({ title: `${profile.name} keeps their email private`, description: "Ask them to start a chat with you." }); return; }
    setBusy(true);
    const r = await fetch("/chats", { method: "POST", data: { email: profile.email } });
    setBusy(false);
    if ((r.status === 200 || r.status === 201) && r.data?.id) { handoff.current = true; onOpenChange(false); onOpenChat(String(r.data.id)); }
    else toast({ title: "Couldn't start a chat", variant: "destructive" });
  };

  const name = profile?.name ?? (direct ? chat.name : "");
  return (
    <Sheet open={open} onOpenChange={onOpenChange}>
      <SheetContent side="right" onOpenAutoFocus={() => {
        origin.current = document.activeElement instanceof HTMLElement ? document.activeElement : null;
        handoff.current = false;
      }} onCloseAutoFocus={event => {
        if (!handoff.current && origin.current?.isConnected) { event.preventDefault(); origin.current.focus(); }
      }} overlayClassName="bg-black/45" closeClassName="right-3 top-2 grid h-11 w-11 place-items-center rounded-lg opacity-100 data-[state=open]:bg-transparent hover:bg-accent"
        className="flex w-full flex-col gap-0 overflow-hidden bg-background p-0 sm:max-w-md">
        <SheetHeader className="shrink-0 border-b border-border px-5 py-4 pr-16 text-left">
          <SheetTitle>Contact info</SheetTitle>
          <SheetDescription className="sr-only">Profile, shared media and settings for {name || "this contact"}</SheetDescription>
        </SheetHeader>
        <div className="min-h-0 flex-1 overflow-y-auto overscroll-contain px-5 pb-6">
          <section className="flex flex-wrap items-center gap-4 py-6">
            <button type="button" disabled={!profile?.avatar} onClick={() => setBigPhoto(true)} aria-label={profile?.avatar ? `View ${name}'s photo` : "No profile photo"}
              className="rounded-full focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 disabled:cursor-default">
              <Avatar className="h-24 w-24">
                <AvatarImage src={profile?.avatar} alt="" />
                <AvatarFallback className="bg-[var(--bliss-selected)] text-3xl font-semibold text-[var(--bliss-selected-text)]">{initials(name || "?")}</AvatarFallback>
              </Avatar>
            </button>
            <div className="min-w-[8rem] flex-1 space-y-1"><h2 className="[overflow-wrap:anywhere] text-2xl font-semibold tracking-tight">{name || "…"}</h2>
            {profile?.email && <p className="break-all text-sm text-muted-foreground">{profile.email}</p>}
            {profile?.blocked && <p className="rounded-full bg-red-100 px-2 py-0.5 text-xs font-medium text-red-700 dark:bg-red-950/60 dark:text-red-300">Blocked</p>}
            {profile && !direct && (
              <Button size="sm" variant="outline" className="mt-1" disabled={busy} onClick={() => void message()}><MessageCircle className="mr-2 h-4 w-4" />Message</Button>
            )}
          </div></section>

          {failed && <p className="border-t border-border py-4 text-sm text-muted-foreground">Couldn't load this profile. <button type="button" className="font-medium text-emerald-700 underline dark:text-emerald-400" onClick={() => void load()}>Try again</button></p>}

          {profile && (profile.about || profile.infoHidden) && (
            <section className={section}>
              <h3 className="text-sm font-semibold text-muted-foreground">About</h3>
              <p className="mt-1 whitespace-pre-wrap break-words text-sm">{profile.about || `${profile.name} keeps their details private.`}</p>
            </section>
          )}

          {profile && (profile.phone || profile.location) && (
            <section className={section + " divide-y divide-border"}>
              {profile.phone && <Detail icon={Phone} label="Phone" value={profile.phone} />}
              {profile.location && <Detail icon={MapPin} label="Location" value={profile.location} />}
            </section>
          )}

          <section className={section}>
            <div className="flex items-center justify-between">
              <h3 className="text-sm font-semibold text-muted-foreground">Media, links and docs</h3>
              <span className="text-sm text-muted-foreground">{shared.media.length + shared.docs + shared.links || "None"}</span>
            </div>
            {shared.media.length > 0 && (
              <div className="grid grid-cols-4 gap-2 pt-3">
                {shared.media.slice(0, 8).map(m => <Thumb key={m.id} chatId={chat.id} m={m} onOpen={() => { handoff.current = true; onOpenChange(false); onOpenMedia(m.id); }} />)}
              </div>
            )}
            <div className="flex flex-wrap items-center gap-x-4 gap-y-2 pt-3 text-sm text-muted-foreground">
              <span className="flex items-center gap-1"><FileText className="h-3.5 w-3.5" aria-hidden="true" />{shared.docs} docs</span>
              <span className="flex items-center gap-1"><Link2 className="h-3.5 w-3.5" aria-hidden="true" />{shared.links} links</span>
              <span className="ml-auto">From loaded messages</span>
            </div>
          </section>

          <section className={section + " divide-y divide-border"}>
            {chat.encrypted !== undefined && (
              <button type="button" className={row} onClick={() => { handoff.current = true; onOpenChange(false); onVerify(); }}>
                {chat.encrypted ? <Lock className="h-4 w-4 shrink-0 text-emerald-600" aria-hidden="true" /> : <ShieldCheck className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden="true" />}
                <span className="min-w-0 flex-1">
                  <span className="block text-sm font-medium">Encryption</span>
                  <span className="block text-sm text-muted-foreground">{chat.encrypted ? "Messages are end-to-end encrypted. Tap to verify." : "Not encrypted yet. Tap to see why."}</span>
                </span>
                <ChevronRight className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden="true" />
              </button>
            )}
            {direct && (
              <div className="flex items-center gap-3 py-3">
                <Timer className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                <span className="min-w-0 flex-1">
                  <span className="block text-sm font-medium">Disappearing messages</span>
                  <span className="block text-sm text-muted-foreground">{timerLabel(chat.disappearing) || "Off"} · change it from ⋮</span>
                </span>
              </div>
            )}
          </section>

          {profile && profile.commonGroups.length > 0 && (
            <section className={section}>
              <h3 className="text-sm font-semibold text-muted-foreground">{profile.commonGroups.length} {profile.commonGroups.length === 1 ? "group" : "groups"} in common</h3>
              <ul className="py-1">
                {profile.commonGroups.map(g => (
                  <li key={g.id}>
                    <button type="button" className={row} onClick={() => { handoff.current = true; onOpenChange(false); onOpenChat(g.id); }}>
                      <span className="grid h-9 w-9 shrink-0 place-items-center rounded-full bg-muted text-muted-foreground"><Users className="h-4 w-4" /></span>
                      <span className="min-w-0 flex-1 truncate text-sm">{g.name}</span>
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          )}

          {profile && direct && (
            <section className={section}>
              <h3 className="mb-1 text-sm font-semibold text-muted-foreground">Safety</h3>
              <button type="button" className={row + (profile.blocked ? "" : " bliss-danger-row")} disabled={busy} onClick={() => void toggleBlock()}>
                <Ban className="h-4 w-4 shrink-0" aria-hidden="true" />
                <span className="text-sm font-medium">{profile.blocked ? `Unblock ${profile.name}` : `Block ${profile.name}`}</span>
              </button>
            </section>
          )}
        </div>
      </SheetContent>
      <Dialog open={bigPhoto} onOpenChange={setBigPhoto}>
        <DialogContent className="max-w-sm">
          <DialogHeader><DialogTitle className="break-all">{name}</DialogTitle></DialogHeader>
          {profile?.avatar && <img src={profile.avatar} alt={`${name}'s profile photo`} className="aspect-square w-full rounded-xl object-cover" />}
        </DialogContent>
      </Dialog>
    </Sheet>
  );
}
