import type { Message } from "@/pages/Index";
import { MessageMetadata } from "../MessageMetadata";

/** The "1" badge used for view-once media. */
export function OnceIcon({ className = "" }: { className?: string }) {
  return (
    <span aria-hidden="true" className={`grid h-5 w-5 shrink-0 place-items-center rounded-full border-2 border-current text-[10px] font-bold leading-none [border-style:dashed] ${className}`}>1</span>
  );
}

/**
 * A view-once photo or video. The web can send one but never shows one: they open only in the Android app, and the
 * server refuses a browser that asks for the file.
 */
export function ViewOnceBubble({ message }: { message: Message }) {
  const a = message.attachment!;
  const what = (a.mime || "").startsWith("video/") ? "Video" : "Photo";
  const spent = message.isOwn ? !!a.openedCount : !!a.opened;
  const label = message.isOwn && a.openedCount && a.openedCount > 1 ? `Opened by ${a.openedCount}` : spent ? "Opened" : what;
  const hint = message.isOwn ? `View once ${what.toLowerCase()}` : spent ? "View once" : "Only available in the Android app";
  return (
    <div data-message-body className={`relative flex w-64 max-w-full min-w-0 items-center gap-2.5 rounded-xl p-2.5 ${message.isOwn ? "bliss-own-inset" : "bg-muted/70"}`}>
      <span className={`grid h-10 w-10 shrink-0 place-items-center rounded-full ${message.isOwn && spent ? "bliss-own-inset" : message.isOwn ? "bg-emerald-600 text-white" : "bg-muted text-muted-foreground"}`}>
        <OnceIcon />
      </span>
      <span className="min-w-0 flex-1">
        <span className="flex flex-wrap items-baseline justify-between gap-x-1.5">
          <span data-message-content className={`max-w-full break-words text-sm font-medium ${spent && !message.isOwn ? "text-muted-foreground" : ""}`}>{label}</span>
          <MessageMetadata message={message} className="ml-auto" />
        </span>
        <span className={`block text-xs ${message.isOwn ? "bliss-own-muted" : "text-muted-foreground"}`}>{hint}</span>
      </span>
    </div>
  );
}
