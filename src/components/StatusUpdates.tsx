import { PackedEmojiText } from "@/components/emoji/PackedEmoji";
import { useEffect, useRef, useState } from "react";
import { Camera, CircleDashed, ImagePlus, LockKeyhole, X } from "lucide-react";
import { Button } from "./ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle, DialogTrigger } from "./ui/dialog";
import { Textarea } from "./ui/textarea";
import { useAxios } from "@/hooks/use-axios";
import { e2ee } from "@/lib/e2ee-client";
import type { Envelope } from "@/lib/e2ee";
import type { Chat } from "@/pages/Index";
import { activePeerStatusCount, activeStatus } from "@/lib/status-indicator";
import { publishStatus, STATUS_MEDIA_TYPES, STATUS_FONTS, STATUS_PAPERS, validStatusFile, validStatusText, type StatusContent, type StatusStage } from "@/lib/status-media";
import { chunkedVideoEnabled } from "@/lib/video-chunks";
import { formatSize } from "@/lib/media";
import { nativeMediaAvailable, pickNativeMedia } from "@/lib/android-media-picker";
import { StatusMediaViewer } from "./StatusMediaViewer";
import { StatusReplyBar, type StatusTarget } from "./StatusReplyBar";
import { useToast } from "@/hooks/use-toast";
import { OPEN_STATUS, statusId } from "@/lib/cards";

type Update = { author: string; name: string; chat: string; envelope: Envelope; created: number; own: boolean; media?: string };
type OpenUpdate = Update & { content: StatusContent | null };
const replyTarget = (item: OpenUpdate): StatusTarget | undefined => item.own || !item.content ? undefined : {
  chat: item.chat, owner: item.author, created: item.created,
  kind: item.content.media ? (item.content.media.mime.startsWith("video/") ? "video" : "image") : "text",
  preview: item.content.text,
};
const phaseLabel = (stage: StatusStage) => stage.phase === "preparing" ? "Encrypting media…" :
  stage.phase === "uploading" ? `Uploading ${stage.percent ?? 0}%` :
  stage.phase === "sharing" ? "Encrypting for selected contacts…" : "Saving status…";

function StatusPreview({ file, onRemove, disabled }: { file: File; onRemove: () => void; disabled: boolean }) {
  const [preview, setPreview] = useState<{ file: File; url: string } | null>(null);
  const [failed, setFailed] = useState(false);
  useEffect(() => {
    const url = URL.createObjectURL(file);
    setPreview({ file, url });
    setFailed(false);
    return () => URL.revokeObjectURL(url);
  }, [file]);
  const src = preview?.file === file ? preview.url : undefined;
  return <div className="overflow-hidden rounded-xl border border-border">
    <div className="relative flex h-44 items-center justify-center bg-black text-white sm:h-52">
      {failed ? <p className="p-3 text-sm">Preview unavailable. Try a supported photo or video.</p> : src && (file.type.startsWith("video/") ?
        <video src={src} controls playsInline preload="metadata" className="h-full w-full object-contain" aria-label="Selected video preview" onError={() => setFailed(true)} /> :
        <img src={src} alt="Selected photo preview" className="h-full w-full object-contain" onError={() => setFailed(true)} />)}
    </div>
    <div className="flex min-w-0 items-center justify-between gap-2 px-3 py-2">
      <div className="min-w-0"><p className="truncate text-sm font-medium">{file.name}</p><p className="text-xs text-muted-foreground">{formatSize(file.size)}</p></div>
      <Button type="button" size="icon" variant="ghost" disabled={disabled} onClick={onRemove} aria-label="Remove selected media"><X className="h-4 w-4" /></Button>
    </div>
  </div>;
}

export function StatusUpdates({ chats }: { chats: Chat[] }) {
  const [open, setOpen] = useState(false);
  const [list, setList] = useState<OpenUpdate[]>([]);
  const [activeCount, setActiveCount] = useState(0);
  const [loadState, setLoadState] = useState<"loading" | "ready" | "error">("loading");
  const [text, setText] = useState("");
  const [file, setFile] = useState<File | null>(null);
  const [audience, setAudience] = useState<string[]>([]);
  const [error, setError] = useState("");
  const [stage, setStage] = useState<StatusStage | null>(null);
  const [revision, setRevision] = useState(0);
  const input = useRef<HTMLInputElement>(null);
  const mutation = useRef<AbortController | null>(null);
  const picker = useRef<AbortController | null>(null);
  const [picking, setPicking] = useState(false);
  const mounted = useRef(true);
  const nativeMedia = nativeMediaAvailable();
  const { fetch } = useAxios();
  const { toast } = useToast();
  const [focus, setFocus] = useState<string | null>(null);
  // A status quote in a chat asks to open its status, if it still exists.
  useEffect(() => {
    const show = async (e: Event) => {
      const detail = (e as CustomEvent<{ status: string; handled?: boolean }>).detail;
      if (!detail || detail.handled) return;
      detail.handled = true;
      const r = await fetch("/updates");
      const items = r.status === 200 && Array.isArray(r.data) ? (r.data as Update[]).filter(item => activeStatus(item, Date.now() / 1000)) : null;
      if (!items) { toast({ title: "Couldn't load status updates", variant: "destructive" }); return; }
      if (!items.some(item => statusId(item.author, item.created) === detail.status)) { toast({ title: "This status is no longer available" }); return; }
      setFocus(detail.status);
      setOpen(true);
    };
    window.addEventListener(OPEN_STATUS, show);
    return () => window.removeEventListener(OPEN_STATUS, show);
  }, [fetch, toast]);
  useEffect(() => {
    if (!focus || !open || loadState !== "ready") return;
    const el = document.querySelector<HTMLElement>(`[data-status-id="${CSS.escape(focus)}"]`);
    el?.scrollIntoView({ block: "center", behavior: "smooth" });
    el?.focus({ preventScroll: true });
    setFocus(null);
  }, [focus, open, loadState, list]);
  const contacts = chats.filter(c => !c.group && !c.self && !c.blocked);
  const busy = stage !== null || picking;
  useEffect(() => { mounted.current = true; return () => { mounted.current = false; mutation.current?.abort(); picker.current?.abort(); }; }, []);
  const chooseMedia = async (source: "gallery" | "camera") => {
    if (!nativeMedia) { input.current?.click(); return; }
    if (picker.current || mutation.current) return;
    const controller = new AbortController();
    picker.current = controller;
    setPicking(true); setError("");
    try {
      const result = await pickNativeMedia(source, false, controller.signal);
      if (controller.signal.aborted || document.querySelector("[data-bliss-app-locked]")) return;
      const selected = result.files[0];
      if (selected && validStatusFile(selected)) setFile(selected);
      else if (selected || result.skipped) setError("Choose a supported photo or video up to 25 MiB.");
    } catch (err) {
      if (!controller.signal.aborted) setError(err instanceof Error ? err.message : "Could not import media.");
    } finally {
      if (picker.current === controller) { picker.current = null; if (mounted.current) setPicking(false); }
    }
  };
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
        if (r.status !== 200 || !Array.isArray(r.data)) throw Error("Status unavailable");
        const now = Date.now() / 1000;
        const items = (r.data as Update[]).filter(item => activeStatus(item, now));
        setActiveCount(activePeerStatusCount(items, now));
        // No envelope decryption or media fetching for the sidebar indicator.
        if (!open) return;
        // Remove unauthorized/expired/replaced viewers immediately, before decryption.
        const ids = new Set(items.map(item => `${item.author}:${item.envelope?.sig}:${item.media ?? ""}`));
        setList(previous => previous.filter(item => ids.has(`${item.author}:${item.envelope?.sig}:${item.media ?? ""}`)));
        const decrypted: OpenUpdate[] = [];
        for (let i = 0; i < items.length; i += 8) {
          const batch = await Promise.all(items.slice(i, i + 8).map(async item => ({
            ...item, content: await e2ee.openStatus(item.chat, item.author, item.envelope, item.media).catch(() => null),
          })));
          if (!live || controller.signal.aborted) return;
          decrypted.push(...batch);
        }
        setList(decrypted.filter(item => activeStatus(item, Date.now() / 1000)));
        setLoadState("ready");
      } catch {
        if (!live || controller.signal.aborted) return;
        setActiveCount(0);
        if (open) { setList([]); setLoadState("error"); }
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
    if (mutation.current || picker.current) return;
    if (!remove && audience.some(id => !contacts.some(c => c.id === id))) {
      setAudience(previous => previous.filter(id => contacts.some(c => c.id === id)));
      setError("A selected contact is no longer available. Review your audience.");
      return;
    }
    const controller = new AbortController();
    mutation.current = controller;
    setStage({ phase: remove ? "committing" : "preparing" });
    setError("");
    try {
      if (remove) {
        const r = await fetch("/updates", { method: "DELETE", signal: controller.signal });
        if (r.status !== 200) {
          setError("Unable to confirm deletion. Check the current status before trying again.");
          setRevision(v => v + 1);
          return;
        }
      } else {
        const outcome = await publishStatus(fetch, (id, payload) => e2ee.encryptStatus(id, payload), {
          file, text, audience, chunkedVideo: chunkedVideoEnabled(e2ee.currentUser()), signal: controller.signal, progress: setStage,
        });
        if (outcome !== "sent") {
          if (outcome === "uncertain") {
            setError("Sharing wasn't confirmed. Check the current status before trying again; your draft is kept.");
            setRevision(v => v + 1);
          } else if (outcome === "failed") setError("Couldn't share securely. Check your connection and selected contacts. Your draft is kept.");
          else setError("Sharing cancelled. Your draft is kept.");
          return;
        }
      }
      setText("");
      setFile(null);
      setAudience([]);
      setRevision(v => v + 1);
    } finally {
      mutation.current = null;
      setStage(null);
    }
  }

  const canShare = (!!file || !!text.trim()) && validStatusText(text);
  return (
    <Dialog open={open} onOpenChange={show => {
      if (!show && mutation.current) return;
      if (!show) picker.current?.abort();
      setOpen(show);
      setError("");
      setList([]);
      setLoadState("loading");
      setAudience([]);
      setText("");
      setFile(null);
    }}>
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
      <DialogContent className="max-h-[90dvh] w-[calc(100%-1rem)] gap-4 overflow-y-auto rounded-xl p-4 sm:max-w-lg sm:p-6"
        onEscapeKeyDown={e => { if (mutation.current) e.preventDefault(); }} onPointerDownOutside={e => { if (mutation.current) e.preventDefault(); }}>
        <DialogHeader className="pr-6 text-left">
          <DialogTitle>Status updates</DialogTitle>
          <DialogDescription>Share an encrypted text, photo or video for 24 hours. Posting replaces your previous status.</DialogDescription>
        </DialogHeader>
        <div className="space-y-3">
          <input ref={input} type="file" accept={STATUS_MEDIA_TYPES.join(",")} hidden onChange={e => {
            const selected = e.target.files?.[0]; e.target.value = "";
            if (!selected) return;
            if (!validStatusFile(selected)) { setError("Choose a supported photo or video up to 25 MiB."); return; }
            setFile(selected);setError("");
          }} />
          {!file && <div className="flex flex-wrap gap-2">
            <Button type="button" variant="outline" disabled={busy} onClick={() => void chooseMedia("gallery")} className="h-12 min-w-0 flex-1 justify-start gap-2 rounded-xl">
              <ImagePlus className="h-5 w-5 shrink-0 text-emerald-600 dark:text-emerald-400" aria-hidden="true" /> Add photo or video
            </Button>
            {nativeMedia && <Button type="button" variant="outline" disabled={busy} onClick={() => void chooseMedia("camera")} className="h-12 gap-2 rounded-xl"><Camera className="h-5 w-5" aria-hidden="true" /> Camera</Button>}
          </div>}
          {picking && <div className="flex items-center gap-2 text-sm" role="status"><span className="flex-1">Preparing selected media…</span><Button variant="ghost" size="sm" onClick={() => picker.current?.abort()}>Cancel import</Button></div>}
          {file && <StatusPreview file={file} disabled={busy} onRemove={() => setFile(null)} />}
          <label htmlFor="status-text" className="block text-sm font-medium">{file ? "Caption (optional)" : "Text update"}</label>
          <Textarea id="status-text" placeholder={file ? "Add a caption…" : "What’s on your mind?"} maxLength={500} value={text} disabled={busy} onChange={e => setText(e.target.value)} className="min-h-20 resize-y" />
          {canShare && <fieldset className="space-y-1 rounded-xl border border-border px-2 pb-2">
            <legend className="px-2 text-sm font-semibold">Share with ({audience.length}/10)</legend>
            <p className="px-2 pb-1 text-xs text-muted-foreground">Only selected contacts can open the update.</p>
            <div className="max-h-40 overflow-y-auto">
              {!contacts.length && <p className="px-2 py-2 text-sm text-muted-foreground">Start a direct chat to share a status.</p>}
              {contacts.map(c => <label key={c.id} className="flex min-h-10 items-center gap-3 rounded-lg p-2 text-sm hover:bg-accent">
                <input type="checkbox" className="h-4 w-4 shrink-0 accent-emerald-600" disabled={busy || (!audience.includes(c.id) && audience.length >= 10)} checked={audience.includes(c.id)}
                  onChange={e => setAudience(e.target.checked ? [...audience, c.id] : audience.filter(id => id !== c.id))} />
                <span className="min-w-0 break-words">{c.name}</span>
              </label>)}
            </div>
          </fieldset>}
          {stage ? <div role="status" className="space-y-2 rounded-xl bg-muted p-3 text-sm">
            <p>{phaseLabel(stage)}</p>
            {stage.phase === "uploading" && <progress className="w-full accent-emerald-600" value={stage.percent ?? 0} max={100} aria-label="Status upload progress" />}
            {stage.phase !== "committing" && <Button size="sm" variant="outline" onClick={() => mutation.current?.abort()}>Cancel sharing</Button>}
          </div> : <Button className="w-full" disabled={busy || !canShare || !audience.length} onClick={() => void update(false)}><LockKeyhole className="h-4 w-4" aria-hidden="true" /> Share status</Button>}
          {error && <p role="alert" className="rounded-lg bg-muted p-2 text-sm text-foreground">{error}</p>}
        </div>
        <section aria-label="Active updates" className="space-y-3 border-t border-border pt-4">
          <h3 className="text-sm font-semibold">Active updates</h3>
          {loadState === "loading" && <p role="status" className="text-sm text-muted-foreground">Loading updates…</p>}
          {loadState === "error" && <div role="alert" className="flex items-center gap-2 text-sm text-muted-foreground">Could not load status updates.
            <Button size="sm" variant="outline" onClick={() => { setLoadState("loading"); setRevision(v => v + 1); }}>Retry</Button></div>}
          {loadState === "ready" && !list.length && <p className="text-sm text-muted-foreground">No active updates.</p>}
          {list.map(item => <article key={`${item.author}:${item.envelope?.sig}:${item.media ?? ""}`} data-status-id={statusId(item.author, item.created)} tabIndex={-1} className="space-y-2 rounded-xl border border-border p-3 break-words outline-none focus-visible:ring-2 focus-visible:ring-ring">
            <strong className="block text-sm">{item.own ? "My status" : item.name}</strong>
            {!item.content ? <p className="text-sm text-muted-foreground">This device can't decrypt this update.</p> : item.content.media ?
              <StatusMediaViewer name={item.own ? "My status" : item.name} created={item.created} media={item.content.media} caption={item.content.text} replyTarget={replyTarget(item)} /> :
              <p className="whitespace-pre-wrap rounded-lg px-4 py-6 text-center text-lg text-white"
                style={{ background: STATUS_PAPERS[item.content.paper ?? 0], fontFamily: STATUS_FONTS[item.content.font ?? 0], fontWeight: item.content.font === 4 ? 900 : undefined }}>
                <PackedEmojiText text={item.content.text} /></p>}
            <span className="block text-xs text-muted-foreground">Expires {new Date((item.created + 86400) * 1000).toLocaleString()}</span>
            {item.own && <Button size="sm" variant="outline" className="bliss-danger-row" disabled={busy} onClick={() => void update(true)}>Delete status</Button>}
            {replyTarget(item) && <StatusReplyBar target={replyTarget(item)!} />}
          </article>)}
        </section>
      </DialogContent>
    </Dialog>
  );
}
