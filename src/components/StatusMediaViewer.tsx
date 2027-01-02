import { useEffect, useRef, useState } from "react";
import { StatusReplyBar, statusThumb, type StatusTarget } from "./StatusReplyBar";
import { Image, Video, LoaderCircle } from "lucide-react";
import { Button } from "./ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle, DialogTrigger } from "./ui/dialog";
import { PackedEmojiText } from "./emoji/PackedEmoji";
import { downloadStatusMedia, statusMediaUrl, type StatusMedia } from "@/lib/status-media";
import { openVideoStream } from "@/lib/video-stream";
import { initialTransfer, transferLabel, transferPercent, type TransferProgress } from "@/lib/media-transfer";

export function StatusMediaViewer({ name, created, media, caption, replyTarget }: { name: string; created: number; media: StatusMedia; caption: string; replyTarget?: StatusTarget }) {
  const player = useRef<HTMLVideoElement>(null);
  const resume = useRef(false);
  const [open, setOpen] = useState(false);
  const [retry, setRetry] = useState(0);
  const [source, setSource] = useState<string | null>(null);
  const [failed, setFailed] = useState(false);
  const [fullDownload, setFullDownload] = useState(false);
  const [progress, setProgress] = useState<TransferProgress>(initialTransfer);
  const video = media.mime.startsWith("video/");
  const expiry = (created + 86400) * 1000;
  const { id, mime, size, k, iv, v } = media;

  useEffect(() => {
    if (!open) return;
    let live = true;
    let objectUrl: string | undefined;
    const controller = new AbortController();
    const checkExpiry = () => {
      if (Date.now() >= expiry) { controller.abort(); setOpen(false); }
    };
    checkExpiry();
    if (controller.signal.aborted) return;
    const timer = window.setTimeout(checkExpiry, Math.max(0, expiry - Date.now()));
    document.addEventListener("visibilitychange", checkExpiry);
    setSource(null);
    setFailed(false);
    setProgress(initialTransfer);
    void (async () => {
      if (v === 2 && video && !fullDownload) {
        const stream = await openVideoStream({ url: statusMediaUrl(id), key: { k, iv, v }, size, mime }, controller.signal);
        if (!live || controller.signal.aborted || Date.now() >= expiry) return;
        if (stream) { setSource(stream); return; }
      }
      const blob = await downloadStatusMedia({ id, mime, size, k, iv, v }, controller.signal, value => {
        if (live && !controller.signal.aborted) setProgress(value);
      });
      if (!live || controller.signal.aborted || Date.now() >= expiry) return;
      objectUrl = URL.createObjectURL(blob);
      setSource(objectUrl);
    })().catch(() => {
      if (live && !controller.signal.aborted) setFailed(true);
    });
    return () => {
      live = false;
      controller.abort();
      window.clearTimeout(timer);
      document.removeEventListener("visibilitychange", checkExpiry);
      if (objectUrl) URL.revokeObjectURL(objectUrl);
    };
  }, [open, retry, expiry, id, mime, size, k, iv, v, video, fullDownload]);

  const percent = transferPercent(progress);
  const Icon = video ? Video : Image;
  return <Dialog open={open} onOpenChange={value => {
    if (value && Date.now() >= expiry) return;
    setOpen(value);
    if (!value) { setSource(null); setFailed(false); setFullDownload(false); }
  }}>
    <DialogTrigger asChild>
      <Button variant="outline" className="h-12 w-full justify-start gap-2 rounded-xl" aria-label={`View ${name}'s ${video ? "video" : "photo"} status`}>
        <Icon className="h-5 w-5 text-emerald-600 dark:text-emerald-400" aria-hidden="true" />
        <span>View {video ? "video" : "photo"}</span>
      </Button>
    </DialogTrigger>
    <DialogContent className="flex h-[min(88dvh,780px)] w-[calc(100%-1rem)] max-w-4xl flex-col gap-3 rounded-[28px] p-3 sm:p-4">
      <DialogHeader className="pr-8 text-left">
        <DialogTitle className="truncate">{name}</DialogTitle>
        <DialogDescription>Encrypted {video ? "video" : "photo"} status</DialogDescription>
      </DialogHeader>
      <div className="relative flex min-h-0 flex-1 items-center justify-center overflow-hidden rounded-xl bg-black text-white">
        {failed ? <div role="alert" className="space-y-3 p-4 text-center">
          <p>Couldn't open this media. It may have expired, been removed, or use an unsupported format.</p>
          <Button variant="secondary" onClick={() => setRetry(n => n + 1)}>Retry</Button>
        </div> : !source ? <div role="status" className="flex flex-col items-center gap-3 p-4 text-sm">
          <LoaderCircle aria-hidden="true" className="h-7 w-7 animate-spin motion-reduce:animate-none" />
          <span>{transferLabel(progress)}</span>
          {percent !== undefined && <progress className="w-44 accent-emerald-500" value={percent} max={100} aria-label="Status download progress" />}
        </div> : video ? <video ref={player} src={source} controls playsInline preload="metadata" className="h-full w-full object-contain" aria-label="Video status" onError={() => { if (source.startsWith("/bliss-video/") && !fullDownload) { setSource(null); setFullDownload(true); } else setFailed(true); }} /> :
          <img src={source} alt={caption || "Photo status"} className="h-full w-full object-contain" onError={() => setFailed(true)} />}
      </div>
      {caption && <p className="max-h-[24dvh] overflow-y-auto whitespace-pre-wrap break-words text-sm"><PackedEmojiText text={caption} /></p>}
      <span className="text-xs text-muted-foreground">Expires {new Date(expiry).toLocaleString()}</span>
      {replyTarget && <StatusReplyBar target={replyTarget} thumb={!video && source ? () => statusThumb(source) : undefined}
        onPause={paused => {
          const v = player.current;
          if (!v) return;
          if (paused) { resume.current = !v.paused; v.pause(); }
          else if (resume.current) { resume.current = false; void v.play().catch(() => undefined); }
        }} />}
    </DialogContent>
  </Dialog>;
}
