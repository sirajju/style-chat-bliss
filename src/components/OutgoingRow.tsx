import { AlertCircle, Check, Clock, X } from "lucide-react";
import { FormattedText } from "./FormattedText";
import type { OutgoingMessage } from "@/lib/outgoing";

/** Local-only send placeholder. Deliberately has no server message actions. */
export function OutgoingRow({ message, onDismiss }: { message: OutgoingMessage; onDismiss?: (id: string) => void }) {
  const failed = message.state === "failed" || message.state === "uncertain";
  const label = message.state === "sending" ? "Sending" : message.state === "sent" ? "Sent" : message.state === "failed" ? "Not sent" : "Delivery not confirmed";
  const Icon = failed ? AlertCircle : message.state === "sent" ? Check : Clock;
  return <div className="my-1.5 flex justify-end" data-outgoing={message.state}>
    <div className="bliss-own-bubble max-w-[85%] min-w-0 rounded-2xl px-3.5 py-2 text-sm leading-relaxed">
      <div className="relative whitespace-pre-wrap [overflow-wrap:anywhere]">
        <FormattedText text={message.text} tail={<span aria-hidden="true" className="invisible ml-2 inline-flex whitespace-nowrap text-xs">{message.timestamp}<Clock className="ml-1 h-3.5 w-3.5" /></span>} />
        <span className="absolute bottom-0 right-0 inline-flex items-center gap-1 whitespace-nowrap text-xs bliss-own-muted" title={label}>
          {message.timestamp}<Icon className="h-3.5 w-3.5" role="img" aria-label={label} />
        </span>
      </div>
      {failed && <div className="mt-1 flex items-center justify-between gap-2 text-xs" role="status">
        <span>{label}{message.state === "uncertain" ? " — check chat before resending" : ""}</span>
        <button type="button" aria-label="Dismiss send notice" className="rounded p-1 focus-visible:outline focus-visible:outline-2" onClick={() => onDismiss?.(message.id)}><X className="h-4 w-4" /></button>
      </div>}
    </div>
  </div>;
}
