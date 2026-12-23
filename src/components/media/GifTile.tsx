import { useEffect, useRef, useState } from "react";
import { Play } from "lucide-react";
import { useMediaSrc } from "@/lib/e2ee-files";
import type { Message } from "@/pages/Index";
import { LoadingMediaImage, MediaLoadingSurface, MediaLoadingFeedback } from "./LoadingMediaImage";
import { mediaLoadPhase, type DecodeState } from "@/lib/media-presentation";
import { MediaTimestamp, type MediaMetadata } from "./MediaTimestamp";

type Attachment = NonNullable<Message["attachment"]>;

const reducedMotion = () => typeof window !== "undefined" && window.matchMedia("(prefers-reduced-motion: reduce)").matches;

function fit(a: Attachment, max: number) {
  const w = a.width || 240, h = a.height || 180;
  const k = Math.min(1, max / w, max / h);
  return { width: Math.max(120, Math.round(w * k)), height: Math.max(80, Math.round(h * k)) };
}

/** A sent GIF: a silent looping video that plays while visible. */
export function GifTile({ chatId, messageId, attachment, metadata }: { chatId: string; messageId: string; attachment: Attachment; metadata?: MediaMetadata }) {
  const video = useRef<HTMLVideoElement>(null);
  const [playing, setPlaying] = useState(!reducedMotion());
  const size = fit(attachment, 260);
  const src = useMediaSrc(chatId, messageId, attachment);

  const [decoded, setDecoded] = useState<DecodeState>({ source: src, phase: "loading" });
  if (decoded.source !== src) setDecoded({ source: src, phase: "loading" });
  const phase = mediaLoadPhase(src, decoded);
  const failed = phase === "error";
  const ready = () => setDecoded({ source: src, phase: "ready" });

  useEffect(() => {
    const el = video.current;
    if (!el || !src || failed) return;
    if (!playing) { el.pause(); return; }
    const io = new IntersectionObserver(([entry]) => { if (entry.isIntersecting) void el.play().catch(() => setPlaying(false)); else el.pause(); });
    io.observe(el);
    return () => io.disconnect();
  }, [playing, src, failed]);

  return (
    <div data-media-frame className="relative max-w-full" style={{ width: size.width, aspectRatio: `${size.width} / ${size.height}` }}>
      <button type="button" data-reply-swipe-tap onClick={failed ? undefined : () => setPlaying(p => !p)} aria-disabled={failed} aria-pressed={playing} aria-label={playing ? "Pause GIF" : "Play GIF"}
        className="absolute inset-0 block h-full w-full overflow-hidden rounded-xl bg-muted focus-visible:outline focus-visible:outline-2">
        {phase !== "ready" && <MediaLoadingSurface />}
        {src && !failed && <video key={src} ref={video} src={src} muted loop playsInline preload="auto"
          onLoadedData={ready} onCanPlay={ready} onError={() => setDecoded({ source: src, phase: "error" })}
          className={`h-full w-full object-cover ${phase === "ready" ? "opacity-100" : "opacity-0"}`} />}
        <MediaLoadingFeedback phase={phase} video thumbnail />
        <span className="absolute left-2 top-2 rounded bg-black/55 px-1.5 py-0.5 text-[10px] font-bold tracking-wide text-white">GIF</span>
        {!playing && phase === "ready" && <span className="absolute inset-0 grid place-items-center"><span className="grid h-11 w-11 place-items-center rounded-full bg-black/55 text-white"><Play className="h-5 w-5" /></span></span>}
      </button>
      {metadata && <MediaTimestamp {...metadata} />}
    </div>
  );
}

/** A sent sticker, shown without a bubble. */
export function StickerImage({ chatId, messageId, attachment, metadata }: { chatId: string; messageId: string; attachment: Attachment; metadata?: MediaMetadata }) {
  const w = attachment.width || 512, h = attachment.height || 512;
  const k = 150 / Math.max(w, h);
  const width = Math.round(w * k), height = Math.round(h * k);
  const src = useMediaSrc(chatId, messageId, attachment);
  return (
    <div data-media-frame className="relative max-w-full" style={{ width, aspectRatio: `${width} / ${height}` }}>
      <LoadingMediaImage src={src} alt="Sticker" fit="contain" thumbnailOnly lazy />
      {metadata && <MediaTimestamp {...metadata} />}
    </div>
  );
}
