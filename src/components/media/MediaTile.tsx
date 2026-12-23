import { useState, type CSSProperties, type ReactNode } from "react";
import { Play, Maximize2 } from "lucide-react";
import { Attachment, formatDuration, formatSize, mediaKind, tileSize } from "@/lib/media";
import { useTrackedMediaSrc } from "@/lib/e2ee-files";
import { MediaTimestamp, type MediaMetadata } from "./MediaTimestamp";
import { TrackedVideo } from "./TrackedVideo";
import { LoadingMediaImage } from "./LoadingMediaImage";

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
  const [playing, setPlaying] = useState(false);
  const tile = tileSize(attachment);
  const size = box ?? { width: tile.width, maxWidth: "100%", aspectRatio: `${tile.width} / ${tile.height}` };
  // Photos without a thumbnail load the original (bounded by the 25 MB upload limit).
  const thumb = useTrackedMediaSrc(chatId, messageId, attachment, true, !!attachment.thumb);
  const full = useTrackedMediaSrc(chatId, messageId, attachment, false, !attachment.thumb && !video);
  const videoTransfer = useTrackedMediaSrc(chatId, messageId, attachment, false, playing, false, true);
  const image = attachment.thumb ? thumb : full;
  const src = video && !attachment.thumb ? "" : image.src;
  const label = `${video ? "Video" : "Photo"}: ${attachment.name}`;

  if (playing) {
    return (
      <div data-media-frame className="relative max-w-full overflow-hidden rounded-xl bg-muted" style={size}>
        <TrackedVideo key={messageId} src={videoTransfer.src} poster={src || undefined} preview={attachment.viewOnce ? undefined : attachment.placeholder} name={label} progress={videoTransfer.progress} onFailed={videoTransfer.fallback} surface="theme" />
        <button type="button" aria-label="Open full screen" onClick={() => onOpen(messageId)}
          className="absolute right-2 top-2 z-20 grid h-11 w-11 place-items-center rounded-full bg-black/70 text-white hover:bg-black/75 focus-visible:outline focus-visible:outline-2">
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
        <LoadingMediaImage src={src} preview={attachment.viewOnce ? undefined : attachment.placeholder} alt="" fit="cover"
          expected={!attachment.viewOnce && (!video || !!attachment.thumb)} thumbnailOnly={video} video={video}
          corner={video} compact={!video} progress={image.progress} lazy />
        {video && (
          <>
            <span className="absolute left-1/2 top-1/2 grid h-12 w-12 -translate-x-1/2 -translate-y-1/2 place-items-center rounded-full bg-black/55 text-white transition group-hover/tile:bg-black/70">
              <Play className="ml-0.5 h-6 w-6 fill-current" />
            </span>
            <span data-media-duration className={`absolute left-1.5 rounded-md bg-black/80 px-1.5 py-0.5 text-xs font-medium text-white ${metadata ? "top-1.5" : "bottom-1.5"}`}>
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
