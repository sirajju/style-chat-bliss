import { useEffect, useMemo, useRef, useState, type ReactNode, type PointerEvent as ReactPointerEvent } from "react";
import * as DialogPrimitive from "@radix-ui/react-dialog";
import { ChevronLeft, ChevronRight, Download, X } from "lucide-react";
import type { Message } from "@/pages/Index";
import { attachmentCaption, isVisual, mediaKind } from "@/lib/media";
import { galleryPreviewPlan } from "@/lib/media-presentation";
import { LoadingMediaImage } from "./LoadingMediaImage";
import { useMediaSrc, useTrackedMediaSrc } from "@/lib/e2ee-files";
import { TrackedVideo } from "./TrackedVideo";
import { DownloadProgressRow, type ActiveDownload } from "./MediaTransferIndicator";

const NONE = { name: "", size: 0 };

function StripThumb({ chatId, m }: { chatId: string; m: Message }) {
  const plan = galleryPreviewPlan(m.attachment, false);
  const src = useMediaSrc(chatId, m.id, m.attachment ?? NONE, plan.thumb, plan.enabled);
  return <span className="relative block h-full w-full bg-zinc-900"><LoadingMediaImage src={src}
    preview={m.attachment?.viewOnce ? undefined : m.attachment?.placeholder} alt="" thumbnailOnly expected={plan.enabled} video={plan.video} surface="viewer" lazy /></span>;
}

interface Props {
  chatId: string;
  items: Message[]; // photos and videos of the chat, oldest first
  startId: string;
  onClose: () => void;
  onDownload: (messageId: string) => void;
  download?: ActiveDownload | null;
  onCancelDownload?: () => void;
  /** Message actions for the current item (reply, forward, delete…). */
  renderActions?: (message: Message) => ReactNode;
  senderName: (message: Message) => string;
}

type Pointer = { x: number; y: number };

/** Full-screen photo and video viewer: swipe or arrow keys between the chat's media, pinch or double-tap to zoom. */
export function MediaViewer({ chatId, items, startId, onClose, onDownload, renderActions, senderName, download, onCancelDownload }: Props) {
  // Use the exact authorized message identity, not its mutable list index.
  // If a message is removed/expired, close instead of substituting another.
  const media = useMemo(() => items.filter(isVisual), [items]);
  const [activeId, setActiveId] = useState(startId);
  const index = media.findIndex(m => m.id === activeId);
  const [zoom, setZoom] = useState({ scale: 1, x: 0, y: 0 });
  const pointers = useRef(new Map<number, Pointer>());
  const gesture = useRef<{ start: Pointer; zoom: typeof zoom; distance?: number; moved: boolean } | null>(null);
  const lastTap = useRef(0);
  const current = media[index];

  useEffect(() => { if (!current) onClose(); }, [current, onClose]);
  useEffect(() => {
    setZoom({ scale: 1, x: 0, y: 0 });
    pointers.current.clear(); gesture.current = null; lastTap.current = 0;
  }, [activeId]);
  const go = (step: number) => setActiveId(id => {
    const i = media.findIndex(m => m.id === id);
    return i < 0 ? id : media[Math.min(media.length - 1, Math.max(0, i + step))]?.id ?? id;
  });

  const video = !!current?.attachment && mediaKind(current.attachment) === "video";
  const full = useTrackedMediaSrc(chatId, current?.id ?? "", current?.attachment ?? NONE, false, !!current?.attachment, !video, video);
  const posterSrc = useMediaSrc(chatId, current?.id ?? "", current?.attachment ?? NONE, true, !!current?.attachment?.thumb);
  if (!current?.attachment) return null;
  const fullSrc = full.src;

  const distance = () => {
    const [a, b] = [...pointers.current.values()];
    return a && b ? Math.hypot(a.x - b.x, a.y - b.y) : 0;
  };
  const onPointerDown = (e: ReactPointerEvent) => {
    if (video) return;
    e.currentTarget.setPointerCapture(e.pointerId);
    pointers.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
    gesture.current = { start: { x: e.clientX, y: e.clientY }, zoom, distance: pointers.current.size === 2 ? distance() : undefined, moved: false };
  };
  const onPointerMove = (e: ReactPointerEvent) => {
    const g = gesture.current;
    if (!g || !pointers.current.has(e.pointerId)) return;
    pointers.current.set(e.pointerId, { x: e.clientX, y: e.clientY });
    if (g.distance && pointers.current.size === 2) {
      g.moved = true;
      setZoom({ ...g.zoom, scale: Math.min(4, Math.max(1, g.zoom.scale * (distance() / g.distance))) });
      return;
    }
    const dx = e.clientX - g.start.x, dy = e.clientY - g.start.y;
    if (Math.abs(dx) > 6 || Math.abs(dy) > 6) g.moved = true;
    if (g.zoom.scale > 1) setZoom({ ...g.zoom, x: g.zoom.x + dx, y: g.zoom.y + dy });
  };
  const onPointerUp = (e: ReactPointerEvent) => {
    const g = gesture.current;
    pointers.current.delete(e.pointerId);
    if (!g || pointers.current.size) return;
    gesture.current = null;
    const dx = e.clientX - g.start.x;
    if (g.zoom.scale === 1 && !g.distance && Math.abs(dx) > 60) { go(dx < 0 ? 1 : -1); return; }
    if (!g.moved) {
      const now = Date.now();
      if (now - lastTap.current < 300) setZoom(z => (z.scale > 1 ? { scale: 1, x: 0, y: 0 } : { scale: 2.5, x: 0, y: 0 }));
      lastTap.current = now;
    }
    if (zoom.scale <= 1) setZoom({ scale: 1, x: 0, y: 0 });
  };

  return (
    <DialogPrimitive.Root open onOpenChange={open => { if (!open) onClose(); }}>
      <DialogPrimitive.Portal>
        <DialogPrimitive.Overlay className="fixed inset-0 z-50 bg-black/95" />
        <DialogPrimitive.Content aria-describedby={undefined}
          onKeyDown={e => { if (e.target instanceof HTMLVideoElement || e.defaultPrevented) return; if (e.key === "ArrowRight") go(1); if (e.key === "ArrowLeft") go(-1); }}
          className="fixed inset-0 z-50 flex flex-col bg-black/95 text-white outline-none">
          <div className="flex items-center gap-2 px-3 py-2 pt-[max(0.5rem,env(safe-area-inset-top))]">
            <DialogPrimitive.Close aria-label="Close" className="grid h-11 w-11 shrink-0 place-items-center rounded-full hover:bg-white/10 focus-visible:outline focus-visible:outline-2"><X className="h-5 w-5" /></DialogPrimitive.Close>
            <div className="min-w-0 flex-1">
              <DialogPrimitive.Title className="truncate text-base font-semibold">{senderName(current)}</DialogPrimitive.Title>
              <p className="text-xs text-white/70">{current.timestamp} · {index + 1} of {media.length}</p>
            </div>
            <button type="button" aria-label="Download" disabled={!!download} onClick={() => onDownload(current.id)} className="grid h-11 w-11 shrink-0 place-items-center rounded-full hover:bg-white/10 focus-visible:outline focus-visible:outline-2 disabled:opacity-50"><Download className="h-5 w-5" /></button>
            {renderActions && <div className="[&_button]:!opacity-100 [&_button]:min-h-11 [&_button]:min-w-11 [&_button]:text-white [&_svg]:!text-white">{renderActions(current)}</div>}
          </div>
          {download && onCancelDownload && <DownloadProgressRow download={download} onCancel={onCancelDownload} darkSurface />}
          <div data-media-stage className="relative flex min-h-0 flex-1 touch-none select-none items-center justify-center overflow-hidden"
            onPointerDown={onPointerDown} onPointerMove={onPointerMove} onPointerUp={onPointerUp} onPointerCancel={onPointerUp}
            onDoubleClick={() => !video && setZoom(z => (z.scale > 1 ? { scale: 1, x: 0, y: 0 } : { scale: 2.5, x: 0, y: 0 }))}>
            {video ? (
              <TrackedVideo key={current.id} src={fullSrc} poster={posterSrc || undefined} preview={current.attachment.placeholder} name={current.attachment.name} progress={full.progress} onFailed={full.fallback} />
            ) : (
              <LoadingMediaImage key={current.id} src={fullSrc} preview={current.attachment.placeholder} poster={posterSrc || undefined} surface="viewer" alt={current.attachment.name} progress={full.progress}
                style={{ transform: `translate(${zoom.x}px, ${zoom.y}px) scale(${zoom.scale})`, transition: gesture.current ? "none" : undefined }} />
            )}
            {index > 0 && (
              <button type="button" aria-label="Previous" onClick={() => go(-1)} onPointerDown={e => e.stopPropagation()}
                className="absolute left-2 hidden h-11 w-11 place-items-center rounded-full bg-black/60 hover:bg-black/80 focus-visible:outline focus-visible:outline-2 sm:grid"><ChevronLeft className="h-6 w-6" /></button>
            )}
            {index < media.length - 1 && (
              <button type="button" aria-label="Next" onClick={() => go(1)} onPointerDown={e => e.stopPropagation()}
                className="absolute right-2 hidden h-11 w-11 place-items-center rounded-full bg-black/60 hover:bg-black/80 focus-visible:outline focus-visible:outline-2 sm:grid"><ChevronRight className="h-6 w-6" /></button>
            )}
          </div>
          {attachmentCaption(current) && <p data-attachment-caption dir="auto" className="max-h-[25dvh] overflow-y-auto whitespace-pre-wrap break-words px-4 py-3 text-center text-sm">{attachmentCaption(current)}</p>}
          <div className="overflow-x-auto px-3 pb-[max(0.75rem,env(safe-area-inset-bottom))] pt-1">
            <div className="mx-auto flex w-max gap-1.5">
            {media.length > 1 && media.slice(Math.max(0, index - 6), index + 7).map(m => (
              <button key={m.id} type="button" aria-label={`Show ${m.attachment?.name}`} aria-current={m.id === current.id || undefined} onClick={() => setActiveId(m.id)}
                className={`h-11 w-11 shrink-0 overflow-hidden rounded-md border-2 focus-visible:outline focus-visible:outline-2 focus-visible:outline-white ${m.id === current.id ? "border-white" : "border-transparent opacity-60"}`}>
                <StripThumb chatId={chatId} m={m} />
              </button>
            ))}
            </div>
          </div>
        </DialogPrimitive.Content>
      </DialogPrimitive.Portal>
    </DialogPrimitive.Root>
  );
}
