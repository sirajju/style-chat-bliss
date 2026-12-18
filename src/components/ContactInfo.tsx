import { useEffect, useMemo, useState } from "react";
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
      className="relative aspect-square overflow-hidden rounded-lg bg-muted focus-visible:outline focus-visible:outline-2">
      {a.placeholder && <img src={a.placeholder} alt="" aria-hidden="true" className="absolute inset-0 h-full w-full scale-110 object-cover blur-md" />}
      {src && (a.thumb || !(a.mime || "").startsWith("video/")) && <img src={src} alt="" className="absolute inset-0 h-full w-full object-cover" />}
    </button>
  );
}

function Detail({ icon: Icon, label, value }: { icon: typeof Mail; label: string; value: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <div className="flex items-center gap-3 px-4 py-3">
      <Icon className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden="true" />
      <span className="min-w-0 flex-1">
        <span className="block break-all text-sm">{value}</span>
        <span className="block text-xs text-muted-foreground">{label}</span>
      </span>
      <Button size="icon" variant="ghost" className="h-8 w-8 shrink-0" aria-label={`Copy ${label.toLowerCase()}`}
        onClick={() => { void navigator.clipboard?.writeText(value).then(() => { setCopied(true); setTimeout(() => setCopied(false), 1500); }); }}>
        {copied ? <Check className="h-4 w-4 text-emerald-600" /> : <Copy className="h-4 w-4" />}
      </Button>
    </div>
  );
}

const card = "overflow-hidden rounded-xl border border-border bg-card";
const row = "flex w-full items-center gap-3 px-4 py-3 text-left hover:bg-accent focus-visible:bg-accent focus-visible:outline-none";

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
    if (profile.directChat) { onOpenChange(false); onOpenChat(profile.directChat); return; }
    if (!profile.email) { toast({ title: `${profile.name} keeps their email private`, description: "Ask them to start a chat with you." }); return; }
    setBusy(true);
    const r = await fetch("/chats", { method: "POST", data: { email: profile.email } });
    setBusy(false);
    if ((r.status === 200 || r.status === 201) && r.data?.id) { onOpenChange(false); onOpenChat(String(r.data.id)); }
    else toast({ title: "Couldn't start a chat", variant: "destructive" });
  };

  const name = profile?.name ?? (direct ? chat.name : "");
  return (
    <Sheet open={open} onOpenChange={onOpenChange}>
      <SheetContent side="right" className="w-full overflow-y-auto bg-muted/40 p-0 sm:max-w-md dark:bg-background">
        <SheetHeader className="sr-only">
          <SheetTitle>Contact info</SheetTitle>
          <SheetDescription>Profile, shared media and settings for {name || "this contact"}</SheetDescription>
        </SheetHeader>
        <div className="space-y-3 p-4 pt-10">
          <section className="flex flex-col items-center gap-2 rounded-xl border border-border bg-card px-4 py-6 text-center">
            <button type="button" disabled={!profile?.avatar} onClick={() => setBigPhoto(true)} aria-label={profile?.avatar ? `View ${name}'s photo` : undefined}
              className="rounded-full focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 disabled:cursor-default">
              <Avatar className="h-28 w-28">
                <AvatarImage src={profile?.avatar} alt="" />
                <AvatarFallback className="bg-gradient-to-br from-emerald-400 to-teal-500 text-3xl font-semibold text-white">{initials(name || "?")}</AvatarFallback>
              </Avatar>
            </button>
            <h2 className="break-all text-xl font-semibold">{name || "…"}</h2>
            {profile?.email && <p className="break-all text-sm text-muted-foreground">{profile.email}</p>}
            {profile?.blocked && <p className="rounded-full bg-red-100 px-2 py-0.5 text-xs font-medium text-red-700 dark:bg-red-950/60 dark:text-red-300">Blocked</p>}
            {profile && !direct && (
              <Button size="sm" variant="outline" className="mt-1" disabled={busy} onClick={() => void message()}><MessageCircle className="mr-2 h-4 w-4" />Message</Button>
            )}
          </section>

          {failed && <p className="rounded-xl border border-border bg-card p-4 text-sm text-muted-foreground">Couldn't load this profile. <button type="button" className="font-medium text-emerald-700 underline dark:text-emerald-400" onClick={() => void load()}>Try again</button></p>}

          {profile && (profile.about || profile.infoHidden) && (
            <section className={card + " px-4 py-3"}>
              <h3 className="text-xs font-medium text-muted-foreground">About</h3>
              <p className="mt-1 whitespace-pre-wrap break-words text-sm">{profile.about || `${profile.name} keeps their details private.`}</p>
            </section>
          )}

          {profile && (profile.phone || profile.location) && (
            <section className={card + " divide-y divide-border"}>
              {profile.phone && <Detail icon={Phone} label="Phone" value={profile.phone} />}
              {profile.location && <Detail icon={MapPin} label="Location" value={profile.location} />}
            </section>
          )}

          <section className={card}>
            <div className="flex items-center justify-between px-4 pt-3">
              <h3 className="text-xs font-medium text-muted-foreground">Media, links and docs</h3>
              <span className="text-xs text-muted-foreground">{shared.media.length + shared.docs + shared.links || "None"}</span>
            </div>
            {shared.media.length > 0 && (
              <div className="grid grid-cols-4 gap-1.5 px-4 pt-3">
                {shared.media.slice(0, 8).map(m => <Thumb key={m.id} chatId={chat.id} m={m} onOpen={() => { onOpenChange(false); onOpenMedia(m.id); }} />)}
              </div>
            )}
            <div className="flex gap-4 px-4 py-3 text-xs text-muted-foreground">
              <span className="flex items-center gap-1"><FileText className="h-3.5 w-3.5" aria-hidden="true" />{shared.docs} docs</span>
              <span className="flex items-center gap-1"><Link2 className="h-3.5 w-3.5" aria-hidden="true" />{shared.links} links</span>
              <span className="ml-auto">From loaded messages</span>
            </div>
          </section>

          <section className={card + " divide-y divide-border"}>
            {chat.encrypted !== undefined && (
              <button type="button" className={row} onClick={() => { onOpenChange(false); onVerify(); }}>
                {chat.encrypted ? <Lock className="h-4 w-4 shrink-0 text-emerald-600" aria-hidden="true" /> : <ShieldCheck className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden="true" />}
                <span className="min-w-0 flex-1">
                  <span className="block text-sm">Encryption</span>
                  <span className="block text-xs text-muted-foreground">{chat.encrypted ? "Messages are end-to-end encrypted. Tap to verify." : "Not encrypted yet. Tap to see why."}</span>
                </span>
                <ChevronRight className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden="true" />
              </button>
            )}
            {direct && (
              <div className="flex items-center gap-3 px-4 py-3">
                <Timer className="h-4 w-4 shrink-0 text-muted-foreground" aria-hidden="true" />
                <span className="min-w-0 flex-1">
                  <span className="block text-sm">Disappearing messages</span>
                  <span className="block text-xs text-muted-foreground">{timerLabel(chat.disappearing) || "Off"} · change it from ⋮</span>
                </span>
              </div>
            )}
          </section>

          {profile && profile.commonGroups.length > 0 && (
            <section className={card}>
              <h3 className="px-4 pt-3 text-xs font-medium text-muted-foreground">{profile.commonGroups.length} {profile.commonGroups.length === 1 ? "group" : "groups"} in common</h3>
              <ul className="py-1">
                {profile.commonGroups.map(g => (
                  <li key={g.id}>
                    <button type="button" className={row} onClick={() => { onOpenChange(false); onOpenChat(g.id); }}>
                      <span className="grid h-9 w-9 shrink-0 place-items-center rounded-full bg-muted text-muted-foreground"><Users className="h-4 w-4" /></span>
                      <span className="min-w-0 flex-1 truncate text-sm">{g.name}</span>
                    </button>
                  </li>
                ))}
              </ul>
            </section>
          )}

          {profile && direct && (
            <section className={card}>
              <button type="button" className={row + " text-red-600 dark:text-red-400"} disabled={busy} onClick={() => void toggleBlock()}>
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
