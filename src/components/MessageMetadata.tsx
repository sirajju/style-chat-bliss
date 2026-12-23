import { Pin, Star } from "lucide-react";
import type { Message } from "@/pages/Index";
import { MessageStatus } from "./MessageStatus";

export type MetadataProps = { message: Message; showFlags?: boolean; showStatus?: boolean };

/** Shared send-time, flags and receipt content for inline rows and media overlays. */
export function MetadataItems({ message, showFlags = true, showStatus = true }: MetadataProps) {
  return <>
    {showFlags && message.restored && <span>restored ·</span>}
    {showFlags && message.edited && <span>edited ·</span>}
    <span className="inline-flex shrink-0 items-center gap-1 whitespace-nowrap">
      <span>{message.timestamp}</span>
      {showFlags && message.pinned && <Pin className="h-3 w-3 shrink-0" role="img" aria-label="Pinned" />}
      {showFlags && message.bookmarked && <Star className="h-3 w-3 shrink-0 fill-current" role="img" aria-label="Starred" />}
      {showStatus && <MessageStatus message={message} />}
    </span>
  </>;
}

/** Fits beside the existing content; wraps only when there is truly no room.
 * With spacer, it renders an invisible copy that only reserves the room. */
export function MessageMetadata({ message, showFlags = true, showStatus = true, muted = false, spacer = false, className = "" }: MetadataProps & { muted?: boolean; spacer?: boolean; className?: string }) {
  if (spacer) return (
    <span aria-hidden="true" dir="ltr" className={`invisible pointer-events-none inline-flex select-none items-center gap-x-1 whitespace-nowrap align-baseline text-xs font-medium leading-4 tabular-nums ${className}`}>
      <MetadataItems message={message} showFlags={showFlags} showStatus={showStatus} />
    </span>
  );
  return (
    <span data-message-time dir="ltr" className={`inline-flex max-w-full flex-wrap items-center justify-end gap-x-1 gap-y-0.5 align-baseline text-xs font-medium leading-4 tabular-nums ${muted || !message.isOwn ? "text-slate-600 dark:text-slate-300" : "bliss-own-muted"} ${className}`}>
      <MetadataItems message={message} showFlags={showFlags} showStatus={showStatus} />
    </span>
  );
}
