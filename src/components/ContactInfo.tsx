import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { API_BASE } from "@/lib/api-base";
import { withAccount } from "@/lib/accounts";
import { Ban, Check, ChevronRight, Copy, FileText, Link2, Lock, Mail, MapPin, MessageCircle, Phone, ShieldCheck, Timer, Users } from "lucide-react";
import { Sheet, SheetContent, SheetDescription, SheetHeader, SheetTitle } from "@/components/ui/sheet";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import { isVisual, LINK_PATTERN } from "@/lib/media";
import { LoadingMediaImage } from "./media/LoadingMediaImage";
import { MediaGalleryDialog } from "./media/MediaGalleryDialog";
import { SoundPicker } from "./notifications/SoundPicker";
import { galleryPreviewPlan } from "@/lib/media-presentation";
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
  const plan = galleryPreviewPlan(a, true);
  const src = useMediaSrc(chatId, m.id, a, plan.thumb, plan.enabled);
  return (
    <button type="button" onClick={onOpen} aria-label={`Open ${a.name}`}
      className="relative aspect-square min-h-11 min-w-0 overflow-hidden rounded-lg bg-muted bliss-row-focus">
      <LoadingMediaImage src={src} preview={a.viewOnce ? undefined : a.placeholder} alt="" thumbnailOnly
        expected={plan.enabled} video={plan.video} lazy />
      {plan.video && <span className="pointer-events-none absolute bottom-1 right-1 rounded-md bg-black/75 px-1.5 py-0.5 text-xs font-medium text-white">Video</span>}
    </button>
  );
}

function Detail({ icon: Icon, label, value }: { icon: typeof Mail; label: string; value: string }) {
  const [copied, setCopied] = useState(false);
  const { toast } = useToast();
  const timer = useRef<ReturnType<typeof setTimeout>>();
  useEffect(() => () => clearTimeout(timer.current), []);
  return (
    <div className="flex items-center gap-3 py-3">
      <Icon className="h-5 w-5 shrink-0 text-muted-foreground" aria-hidden="true" />
      <span className="min-w-0 flex-1">
        <span className="block text-sm text-muted-foreground">{label}</span>
        <span className="block [overflow-wrap:anywhere] text-base font-medium">{value}</span>
      </span>
      <Button size="icon" variant="ghost" className="h-11 w-11 shrink-0" aria-label={`Copy ${label.toLowerCase()}`}
        onClick={async () => {
          try {
            if (!navigator.clipboard) throw new Error("Clipboard unavailable");
            await navigator.clipboard.writeText(value);
            setCopied(true); clearTimeout(timer.current); timer.current = setTimeout(() => setCopied(false), 1500);
          } catch { toast({ title: "Couldn’t copy", description: "Select the text to copy it instead.", variant: "destructive" }); }
        }}>
        {copied ? <Check className="h-5 w-5 text-emerald-600 dark:text-emerald-300" /> : <Copy className="h-5 w-5" />}
        <span role="status" className="sr-only">{copied ? "Copied" : ""}</span>
      </Button>
    </div>
  );
}

const section = "border-t border-border py-4";
const row = "bliss-row-focus flex min-h-11 w-full min-w-0 items-center gap-3 rounded-lg px-2 py-3 text-left hover:bg-accent";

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
  const [loading, setLoading] = useState(false);
  const [bigPhoto, setBigPhoto] = useState(false);
  const [galleryOpen, setGalleryOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const direct = !chat.group;
  const origin = useRef<HTMLElement | null>(null);
  const handoff = useRef(false);

  const scope = open ? JSON.stringify([chat.id, userId ?? null]) : null;
  const [shownScope, setShownScope] = useState(scope);
  // Clear at render time so reopening/switching contacts cannot paint old
  // profile details while the next authenticated request is pending.
  if (shownScope !== scope) {
    setShownScope(scope); setProfile(null); setFailed(false); setLoading(false); setBusy(false); setBigPhoto(false);
  }
  const request = useRef<AbortController | null>(null);
  const lifetime = useRef<symbol | null>(null);
  const load = useCallback(async () => {
    const session = lifetime.current;
    if (!scope || !session) return;
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    setLoading(true);
    try {
      const r = await fetch(`/chats/${encodeURIComponent(chat.id)}/profile${userId ? "?user=" + encodeURIComponent(userId) : ""}`, { signal: controller.signal });
      if (controller.signal.aborted || lifetime.current !== session || request.current !== controller) return;
      if (r.status === 200 && typeof r.data?.id === "string" && (!userId || r.data.id === userId) &&
          typeof r.data.name === "string" && typeof r.data.blocked === "boolean" && Array.isArray(r.data.commonGroups)) {
        setProfile(r.data as Profile); setFailed(false);
      } else { setProfile(null); setFailed(true); }
    } catch {
      if (!controller.signal.aborted && lifetime.current === session && request.current === controller) { setProfile(null); setFailed(true); }
    } finally {
      if (request.current === controller && lifetime.current === session) { request.current = null; setLoading(false); }
    }
  }, [fetch, chat.id, userId, scope]);
  useEffect(() => {
    if (!scope) return;
    lifetime.current = Symbol();
    void load();
    return () => { lifetime.current = null; request.current?.abort(); request.current = null; };
  }, [scope, load]);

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
    if (!profile || busy || !lifetime.current) return;
    const session = lifetime.current;
    if (!profile.blocked && !window.confirm(`Block ${profile.name}? They won't be able to message or call you.`)) return;
    setBusy(true);
    const r = await fetch(`/chats/${encodeURIComponent(chat.id)}/block`, { method: profile.blocked ? "DELETE" : "POST" });
    if (lifetime.current !== session) return;
    setBusy(false);
    if (r.status === 200) { setProfile(null); toast({ title: profile.blocked ? `${profile.name} unblocked` : `${profile.name} blocked` }); void load(); }
    else toast({ title: "Couldn't update block", variant: "destructive" });
  };

  const message = async () => {
    if (!profile || busy || !lifetime.current) return;
    const session = lifetime.current;
    if (profile.directChat) { handoff.current = true; onOpenChange(false); onOpenChat(profile.directChat); return; }
    if (!profile.email) { toast({ title: `${profile.name} keeps their email private`, description: "Ask them to start a chat with you." }); return; }
    setBusy(true);
    const r = await fetch("/chats", { method: "POST", data: { email: profile.email } });
    if (lifetime.current !== session) return;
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
        if (handoff.current) event.preventDefault();
        else if (origin.current?.isConnected) { event.preventDefault(); origin.current.focus(); }
      }} overlayClassName="bg-black/45 data-[state=closed]:hidden" closeClassName="right-3 top-2 grid h-11 w-11 place-items-center rounded-lg opacity-100 data-[state=open]:bg-transparent hover:bg-accent [&_svg]:h-5 [&_svg]:w-5"
        className="bliss-contact-sheet flex w-full flex-col gap-0 overflow-hidden bg-background p-0 sm:max-w-md data-[state=closed]:hidden motion-reduce:animate-none">
        <SheetHeader className="shrink-0 border-b border-border px-5 py-4 pr-16 text-left">
          <SheetTitle>Contact info</SheetTitle>
          <SheetDescription className="sr-only">Profile, shared media and settings for {name || "this contact"}</SheetDescription>
        </SheetHeader>
        <div className="min-h-0 flex-1 overflow-y-auto overscroll-contain px-4 pb-6 sm:px-5">
          <section className="grid min-w-0 grid-cols-[auto_minmax(0,1fr)] items-center gap-x-4 gap-y-3 py-6" data-contact-identity>
            <button type="button" disabled={!profile?.avatar} onClick={() => setBigPhoto(true)} aria-label={profile?.avatar ? `View ${name}'s photo` : "No profile photo"}
              className="rounded-full focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 disabled:cursor-default">
              <Avatar className="h-20 w-20 sm:h-24 sm:w-24">
                <AvatarImage src={profile?.avatar} alt="" />
                <AvatarFallback className="bg-[var(--bliss-selected)] text-3xl font-semibold text-[var(--bliss-selected-text)]">{initials(name || "?")}</AvatarFallback>
              </Avatar>
            </button>
            <div className="min-w-0 space-y-2">
              <h2 className="[overflow-wrap:anywhere] text-2xl font-semibold tracking-tight">{name || "…"}</h2>
              {profile?.blocked && <p className="inline-flex rounded-full bg-red-100 px-2 py-0.5 text-sm font-medium text-red-700 dark:bg-red-950/60 dark:text-red-300">Blocked</p>}
              {profile && !direct && <Button variant="outline" className="min-h-11" disabled={busy} onClick={() => void message()}><MessageCircle className="mr-1 h-5 w-5" />Message</Button>}
            </div>
            {profile?.email && <div className="col-span-2 min-w-0">
              <p className="text-sm text-muted-foreground">Email</p>
              <p data-contact-email dir="ltr" className="select-text [overflow-wrap:anywhere] text-base font-medium leading-relaxed">{profile.email}</p>
            </div>}
            {!profile && !failed && <div role="status" className="col-span-2 space-y-2">
              <p className="sr-only">Loading contact profile…</p>
              <div aria-hidden="true" className="h-4 w-3/4 rounded-full bg-muted motion-safe:animate-pulse"/>
            </div>}
          </section>

          {failed && <div className="flex flex-wrap items-center gap-3 border-t border-border py-4 text-sm text-muted-foreground">
            <p role="status" className="min-w-0 flex-1">Couldn’t load this profile.</p>
            <Button type="button" variant="outline" className="h-11" aria-disabled={loading} onClick={loading ? undefined : () => void load()}>{loading ? "Retrying…" : "Try again"}</Button>
          </div>}

          {profile && (profile.about || profile.infoHidden) && (
            <section className={section}>
              <h3 className="text-sm font-semibold text-muted-foreground">About</h3>
              <p className="mt-1 whitespace-pre-wrap [overflow-wrap:anywhere] text-base">{profile.about || `${profile.name} keeps their details private.`}</p>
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
              <span className="flex items-center gap-1"><FileText className="h-4 w-4" aria-hidden="true" />{shared.docs} docs</span>
              <span className="flex items-center gap-1"><Link2 className="h-4 w-4" aria-hidden="true" />{shared.links} links</span>
              <span className="ml-auto">From loaded messages</span>
            </div>
            {messages.some(m => m.attachment && !m.deleted && !m.attachment.viewOnce && !m.attachment.kind) && (
              <Button type="button" variant="outline" className="mt-3 min-h-11 w-full justify-between" onClick={() => setGalleryOpen(true)}>
                <span>Browse media gallery</span>
                <ChevronRight className="h-4 w-4 text-muted-foreground" aria-hidden="true" />
              </Button>
            )}
          </section>

          <section className={section + " divide-y divide-border"}>
            {chat.encrypted !== undefined && (
              <button type="button" className={row} onClick={() => { handoff.current = true; onOpenChange(false); onVerify(); }}>
                {chat.encrypted ? <Lock className="h-5 w-5 shrink-0 text-emerald-600 dark:text-emerald-300" aria-hidden="true" /> : <ShieldCheck className="h-5 w-5 shrink-0 text-muted-foreground" aria-hidden="true" />}
                <span className="min-w-0 flex-1">
                  <span className="block text-base font-medium">Encryption</span>
                  <span className="block text-sm text-muted-foreground">{chat.encrypted ? "Messages are end-to-end encrypted. Tap to verify." : "Not encrypted yet. Tap to see why."}</span>
                </span>
                <ChevronRight className="h-5 w-5 shrink-0 text-muted-foreground" aria-hidden="true" />
              </button>
            )}
            {direct && (
              <div className="py-3">
                <SoundPicker chatId={chat.id} muted={!!chat.mutedUntil} />
              </div>
            )}
            {direct && (
              <div className="flex items-center gap-3 py-3">
                <Timer className="h-5 w-5 shrink-0 text-muted-foreground" aria-hidden="true" />
                <span className="min-w-0 flex-1">
                  <span className="block text-base font-medium">Disappearing messages</span>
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
                      <span className="grid h-11 w-11 shrink-0 place-items-center rounded-full bg-muted text-muted-foreground"><Users className="h-4 w-4" /></span>
                      <span className="min-w-0 flex-1 [overflow-wrap:anywhere] text-base">{g.name}</span>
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
                <Ban className="h-5 w-5 shrink-0" aria-hidden="true" />
                <span className="min-w-0 [overflow-wrap:anywhere] text-base font-medium">{profile.blocked ? `Unblock ${profile.name}` : `Block ${profile.name}`}</span>
              </button>
            </section>
          )}
        </div>
      </SheetContent>
      <Dialog open={bigPhoto} onOpenChange={setBigPhoto}>
        <DialogContent className="max-w-sm">
          <DialogHeader><DialogTitle className="[overflow-wrap:anywhere]">{name}</DialogTitle></DialogHeader>
          {profile?.avatar && <div className="relative aspect-square w-full overflow-hidden rounded-xl bg-muted">
            <LoadingMediaImage src={profile.avatar.startsWith("/profile/photos/") ? withAccount(API_BASE + profile.avatar) : profile.avatar} alt={`${name}'s profile photo`} />
          </div>}
        </DialogContent>
      </Dialog>
      <MediaGalleryDialog
        chatId={chat.id}
        open={galleryOpen}
        onOpenChange={setGalleryOpen}
        messages={messages}
        title={name ? `${name} · Media` : "Media gallery"}
        onOpenVisual={id => { handoff.current = true; onOpenChange(false); onOpenMedia(id); }}
      />
    </Sheet>
  );
}
