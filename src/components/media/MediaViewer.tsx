import { useEffect, useRef, useState, type ReactNode, type PointerEvent as ReactPointerEvent } from "react";
import * as DialogPrimitive from "@radix-ui/react-dialog";
import { ChevronLeft, ChevronRight, Download, X } from "lucide-react";
import type { Message } from "@/pages/Index";
import { attachmentCaption, mediaKind } from "@/lib/media";
import { LoadingMediaImage } from "./LoadingMediaImage";
import { useMediaSrc, useTrackedMediaSrc } from "@/lib/e2ee-files";
import { TrackedVideo } from "./TrackedVideo";
import { DownloadProgressRow, type ActiveDownload } from "./MediaTransferIndicator";

const NONE = { name: "", size: 0 };

function StripThumb({ chatId, m }: { chatId: string; m: Message }) {
  const src = useMediaSrc(chatId, m.id, m.attachment ?? NONE, true, !!m.attachment?.thumb);
  return <span className="relative block h-full w-full bg-white/10"><LoadingMediaImage src={src} preview={m.attachment?.placeholder} alt="" thumbnailOnly /></span>;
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
  const [index, setIndex] = useState(() => Math.max(0, items.findIndex(m => m.id === startId)));
  const [zoom, setZoom] = useState({ scale: 1, x: 0, y: 0 });
  const pointers = useRef(new Map<number, Pointer>());
  const gesture = useRef<{ start: Pointer; zoom: typeof zoom; distance?: number; moved: boolean } | null>(null);
  const lastTap = useRef(0);
  const current = items[Math.min(index, items.length - 1)];

  useEffect(() => { if (!current) onClose(); }, [current, onClose]);
  useEffect(() => setZoom({ scale: 1, x: 0, y: 0 }), [index]);
  const go = (step: number) => setIndex(i => Math.min(items.length - 1, Math.max(0, i + step)));

  const video = !!current?.attachment && mediaKind(current.attachment) === "video";
  const full = useTrackedMediaSrc(chatId, current?.id ?? "", current?.attachment ?? NONE, false, !!current?.attachment, !video);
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
          onKeyDown={e => { if (e.key === "ArrowRight") go(1); if (e.key === "ArrowLeft") go(-1); }}
          className="fixed inset-0 z-50 flex flex-col text-white outline-none">
          <div className="flex items-center gap-2 px-3 py-2 pt-[max(0.5rem,env(safe-area-inset-top))]">
            <DialogPrimitive.Close aria-label="Close" className="rounded-full p-2 hover:bg-white/10 focus-visible:outline focus-visible:outline-2"><X className="h-5 w-5" /></DialogPrimitive.Close>
            <div className="min-w-0 flex-1">
              <DialogPrimitive.Title className="truncate text-sm font-semibold">{senderName(current)}</DialogPrimitive.Title>
              <p className="text-xs text-white/70">{current.timestamp} · {index + 1} of {items.length}</p>
            </div>
            <button type="button" aria-label="Download" disabled={!!download} onClick={() => onDownload(current.id)} className="rounded-full p-2 hover:bg-white/10 focus-visible:outline focus-visible:outline-2 disabled:opacity-50"><Download className="h-5 w-5" /></button>
            {renderActions && <div className="[&_button]:!opacity-100 [&_button]:text-white [&_svg]:!text-white">{renderActions(current)}</div>}
          </div>
          {download && onCancelDownload && <DownloadProgressRow download={download} onCancel={onCancelDownload} darkSurface />}
          <div className="relative flex min-h-0 flex-1 touch-none select-none items-center justify-center overflow-hidden"
            onPointerDown={onPointerDown} onPointerMove={onPointerMove} onPointerUp={onPointerUp} onPointerCancel={onPointerUp}
            onDoubleClick={() => !video && setZoom(z => (z.scale > 1 ? { scale: 1, x: 0, y: 0 } : { scale: 2.5, x: 0, y: 0 }))}>
            {video ? (
              <TrackedVideo key={current.id} src={fullSrc} poster={posterSrc || undefined} name={current.attachment.name} progress={full.progress} />
            ) : (
              <LoadingMediaImage key={current.id} src={fullSrc} preview={posterSrc || current.attachment.placeholder} alt={current.attachment.name} progress={full.progress}
                style={{ transform: `translate(${zoom.x}px, ${zoom.y}px) scale(${zoom.scale})`, transition: gesture.current ? "none" : "transform 150ms ease-out" }} />
            )}
            {index > 0 && (
              <button type="button" aria-label="Previous" onClick={() => go(-1)} onPointerDown={e => e.stopPropagation()}
                className="absolute left-2 hidden rounded-full bg-black/50 p-2 hover:bg-black/70 focus-visible:outline focus-visible:outline-2 sm:block"><ChevronLeft className="h-6 w-6" /></button>
            )}
            {index < items.length - 1 && (
              <button type="button" aria-label="Next" onClick={() => go(1)} onPointerDown={e => e.stopPropagation()}
                className="absolute right-2 hidden rounded-full bg-black/50 p-2 hover:bg-black/70 focus-visible:outline focus-visible:outline-2 sm:block"><ChevronRight className="h-6 w-6" /></button>
            )}
          </div>
          {attachmentCaption(current) && <p data-attachment-caption dir="auto" className="max-h-[25dvh] overflow-y-auto whitespace-pre-wrap break-words px-4 py-3 text-center text-sm">{attachmentCaption(current)}</p>}
          <div className="flex justify-center gap-1.5 overflow-x-auto px-3 pb-[max(0.75rem,env(safe-area-inset-bottom))] pt-1">
            {items.length > 1 && items.slice(Math.max(0, index - 6), index + 7).map(m => (
              <button key={m.id} type="button" aria-label={`Show ${m.attachment?.name}`} onClick={() => setIndex(items.indexOf(m))}
                className={`h-11 w-11 shrink-0 overflow-hidden rounded-md border-2 ${m.id === current.id ? "border-white" : "border-transparent opacity-60"}`}>
                <StripThumb chatId={chatId} m={m} />
              </button>
            ))}
          </div>
        </DialogPrimitive.Content>
      </DialogPrimitive.Portal>
    </DialogPrimitive.Root>
  );
}
