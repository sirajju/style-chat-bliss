import { useState, type CSSProperties, type ReactNode } from "react";
import { Play, Maximize2, ImageOff, Loader2 } from "lucide-react";
import { Attachment, formatDuration, formatSize, mediaKind, tileSize } from "@/lib/media";
import { useMediaSrc } from "@/lib/e2ee-files";
import { MediaTimestamp, type MediaMetadata } from "./MediaTimestamp";

interface Props {
  chatId: string;
  messageId: string;
  attachment: Attachment;
  onOpen: (messageId: string) => void;
  /** Fixed box (album cells); otherwise the true aspect ratio is used. */
  box?: Pick<CSSProperties, "width" | "height" | "aspectRatio">;
  overlay?: ReactNode;
  metadata?: MediaMetadata;
}

/** Photo or video in a message: blurred placeholder, then thumbnail; videos play inline. */
export function MediaTile({ chatId, messageId, attachment, onOpen, box, overlay, metadata }: Props) {
  const video = mediaKind(attachment) === "video";
  const [loaded, setLoaded] = useState(false);
  const [failed, setFailed] = useState(false);
  const [playing, setPlaying] = useState(false);
  const tile = tileSize(attachment);
  const size = box ?? { width: tile.width, maxWidth: "100%", aspectRatio: `${tile.width} / ${tile.height}` };
  // Photos without a thumbnail load the original (bounded by the 25 MB upload limit).
  const thumbSrc = useMediaSrc(chatId, messageId, attachment, true, !!attachment.thumb);
  const fullSrc = useMediaSrc(chatId, messageId, attachment, false, !attachment.thumb && !video);
  const videoSrc = useMediaSrc(chatId, messageId, attachment, false, playing);
  const src = attachment.thumb ? thumbSrc : video ? "" : fullSrc;
  const label = `${video ? "Video" : "Photo"}: ${attachment.name}`;

  if (playing) {
    return (
      <div data-media-frame className="relative max-w-full overflow-hidden rounded-xl bg-black" style={size}>
        {videoSrc ? <video src={videoSrc} poster={src || undefined} controls autoPlay playsInline preload="metadata"
          className="h-full w-full object-contain" aria-label={label} onError={() => { setPlaying(false); setFailed(true); }} />
          : <span className="absolute inset-0 grid place-items-center text-white/80">{videoSrc === null ? <ImageOff className="h-7 w-7" /> : <Loader2 className="h-7 w-7 animate-spin" aria-label="Decrypting video" />}</span>}
        <button type="button" aria-label="Open full screen" onClick={() => onOpen(messageId)}
          className="absolute right-2 top-2 z-20 rounded-full bg-black/55 p-1.5 text-white hover:bg-black/75 focus-visible:outline focus-visible:outline-2">
          <Maximize2 className="h-4 w-4" />
        </button>
        {metadata && <MediaTimestamp {...metadata} playing />}
      </div>
    );
  }

  return (
    <div data-media-frame className="relative max-w-full" style={size}>
      <button type="button" data-reply-swipe-tap aria-label={label} onClick={() => (video && !overlay ? setPlaying(true) : onOpen(messageId))}
        className="group/tile absolute inset-0 block h-full w-full overflow-hidden rounded-xl bg-muted focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2">
        {attachment.placeholder && !loaded && (
          <img src={attachment.placeholder} alt="" aria-hidden="true" className="absolute inset-0 h-full w-full scale-110 object-cover blur-lg" />
        )}
        {src && !failed && (
          <img src={src} alt="" loading="lazy" decoding="async" onLoad={() => setLoaded(true)} onError={() => setFailed(true)}
            className={`absolute inset-0 h-full w-full object-cover transition-opacity duration-300 ${loaded ? "opacity-100" : "opacity-0"}`} />
        )}
        {(failed || src === null || (!src && !attachment.placeholder)) && (
          <span className="absolute inset-0 grid place-items-center text-muted-foreground">
            {video ? <Play className="h-8 w-8" /> : <ImageOff className="h-7 w-7" />}
          </span>
        )}
        {video && (
          <>
            <span className="absolute left-1/2 top-1/2 grid h-12 w-12 -translate-x-1/2 -translate-y-1/2 place-items-center rounded-full bg-black/55 text-white transition group-hover/tile:bg-black/70">
              <Play className="ml-0.5 h-6 w-6 fill-current" />
            </span>
            <span data-media-duration className={`absolute left-1.5 rounded-md bg-black/80 px-1.5 py-0.5 text-[11px] font-medium text-white ${metadata ? "top-1.5" : "bottom-1.5"}`}>
              {attachment.duration ? formatDuration(attachment.duration) + " · " : ""}{formatSize(attachment.size)}
            </span>
          </>
        )}
        {overlay}
      </button>
      {metadata && <MediaTimestamp {...metadata} />}
    </div>
  );
}
