import { AlertCircle, Check, Clock, RotateCw, X } from "lucide-react";
import { FormattedText } from "./FormattedText";
import type { OutgoingMessage } from "@/lib/outgoing";

/** Local-only send placeholder. Deliberately has no server message actions. */
export function OutgoingRow({ message, onDismiss, onRetry, onCancel }: { message: OutgoingMessage; onDismiss?: (id: string) => void; onRetry?: (id: string) => void; onCancel?: (id: string) => void }) {
  const failed = message.state === "failed" || message.state === "uncertain" || message.state === "review";
  const label = message.state === "sending" ? "Sending" : message.state === "sent" ? "Sent" :
    message.state === "queued" ? "Queued" : message.state === "review" ? "Device review required" :
    message.state === "cancelling" ? "Cancellation pending" : message.state === "failed" ? "Not sent" : "Delivery not confirmed";
  const Icon = failed ? AlertCircle : message.state === "sent" ? Check : Clock;
  const media = message.media;
  if (media) {
    const sending = message.state === "sending";
    const gif = media.kind === "gif";
    return <div className="my-1.5 flex justify-end" data-outgoing={message.state} data-outgoing-media={media.kind}>
      <div className="flex min-w-0 max-w-[85%] flex-col items-end">
        <div className="relative">
          <img src={media.url} alt={message.text} draggable={false}
            className={gif ? "block max-h-56 w-56 max-w-full rounded-2xl bg-muted object-cover" : "block h-32 w-32 object-contain"}
            style={gif && media.width && media.height ? { aspectRatio: `${media.width} / ${media.height}` } : undefined} />
          {sending && <span className={`pointer-events-none absolute inset-0 ${gif ? "rounded-2xl bg-black/15" : ""}`} aria-hidden="true" />}
          {sending && message.abortable && <button type="button" aria-label={`Cancel sending ${gif ? "GIF" : "sticker"}`} title="Cancel"
            onClick={() => onCancel?.(message.id)}
            className="absolute right-1 top-1 grid h-9 w-9 place-items-center rounded-full bg-black/60 text-white shadow hover:bg-black/75 focus-visible:outline focus-visible:outline-2">
            <X className="h-4 w-4" aria-hidden="true" />
          </button>}
        </div>
        <span className="mt-0.5 inline-flex items-center gap-1 whitespace-nowrap text-xs text-muted-foreground" role={sending ? "status" : undefined} title={label}>
          {sending && <span>Sending</span>}{message.timestamp}<Icon className="h-3.5 w-3.5" role="img" aria-label={label} />
        </span>
        {failed && !message.durable && <div className="mt-1 flex items-center gap-2 text-xs" role="status">
          <span>{label}{message.state === "uncertain" ? " — check chat before resending" : ""}</span>
          <button type="button" aria-label="Dismiss send notice" className="rounded p-1 focus-visible:outline focus-visible:outline-2" onClick={() => onDismiss?.(message.id)}><X className="h-4 w-4" /></button>
        </div>}
      </div>
    </div>;
  }
  return<div className="my-1.5 flex justify-end" data-outgoing={message.state}>
    <div className="bliss-own-bubble max-w-[85%] min-w-0 rounded-2xl px-3.5 py-2 text-sm leading-relaxed">
      <div className="relative whitespace-pre-wrap [overflow-wrap:anywhere]">
        <FormattedText text={message.text} tail={<span aria-hidden="true" className="invisible ml-2 inline-flex whitespace-nowrap text-xs">{message.timestamp}<Clock className="ml-1 h-3.5 w-3.5" /></span>} />
        <span className="absolute bottom-0 right-0 inline-flex items-center gap-1 whitespace-nowrap text-xs bliss-own-muted" title={label}>
          {message.timestamp}<Icon className="h-3.5 w-3.5" role="img" aria-label={label} />
        </span>
      </div>
      {message.durable && <div className="mt-1 space-y-1 text-xs">
        <p role="status" className="bliss-own-muted">{message.notice || (message.state==="queued" ? "Queued · sends when connected" : label)}</p>
        <div className="flex flex-wrap items-center gap-2">
          {message.canRetry && message.state!=="sending" && <button type="button" onClick={()=>onRetry?.(message.id)}
            className="inline-flex min-h-11 items-center gap-1 rounded-lg px-2 font-semibold hover:bg-black/5 dark:hover:bg-white/10 focus-visible:outline focus-visible:outline-2"><RotateCw className="h-4 w-4" aria-hidden="true"/>{message.state==="review"?"Review & retry":"Retry"}</button>}
          {message.state!=="cancelling" && <button type="button" onClick={()=>onCancel?.(message.id)}
            className="inline-flex min-h-11 items-center gap-1 rounded-lg px-2 font-semibold hover:bg-black/5 dark:hover:bg-white/10 focus-visible:outline focus-visible:outline-2"><X className="h-4 w-4" aria-hidden="true"/>Cancel send</button>}
        </div>
      </div>}
      {failed && !message.durable && <div className="mt-1 flex items-center justify-between gap-2 text-xs" role="status">
        <span>{label}{message.state === "uncertain" ? " — check chat before resending" : ""}</span>
        <button type="button" aria-label="Dismiss send notice" className="rounded p-1 focus-visible:outline focus-visible:outline-2" onClick={() => onDismiss?.(message.id)}><X className="h-4 w-4" /></button>
      </div>}
    </div>
  </div>;
}
