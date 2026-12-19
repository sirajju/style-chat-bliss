import { Pin, Star } from "lucide-react";
import type { Message } from "@/pages/Index";
import { MessageStatus } from "../MessageStatus";

export type MediaMetadata = { message: Message; showFlags?: boolean };

/** A compact, high-contrast overlay, outside the media button's accessible name.
 * During inline playback it moves above the native controls. */
export function MediaTimestamp({ message, showFlags = true, playing = false }: MediaMetadata & { playing?: boolean }) {
  return (
    <div data-media-timestamp className={`pointer-events-none absolute z-10 flex flex-wrap items-center gap-x-1 gap-y-0.5 rounded-md bg-black/80 px-1.5 py-0.5 text-xs font-medium leading-4 text-white tabular-nums ${playing ? "left-1.5 top-1.5 max-w-[calc(100%-3rem)]" : "bottom-1.5 right-1.5 max-w-[calc(100%-0.75rem)] justify-end"}`}>
      {showFlags && message.restored && <span>restored ·</span>}
      {showFlags && message.edited && <span>edited ·</span>}
      <span className="whitespace-nowrap">{message.timestamp}</span>
      {showFlags && message.pinned && <Pin className="h-3 w-3 shrink-0" role="img" aria-label="Pinned" />}
      {showFlags && message.bookmarked && <Star className="h-3 w-3 shrink-0 fill-current" role="img" aria-label="Starred" />}
      <MessageStatus message={message} />
    </div>
  );
}
