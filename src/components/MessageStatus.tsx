import type { Message } from "@/pages/Index";

const labels: Record<string, string> = { sent: "Sent", delivered: "Delivered", read: "Read" };

/** Ticks for the sender's own messages, like WhatsApp: one grey (sent), two grey (delivered), two blue (read). */
export function MessageStatus({ message }: { message: Message }) {
  if (!message.isOwn || !["sent", "delivered", "read"].includes(message.status)) return null;
  return (
    <span className="inline-flex flex-shrink-0" role="img" aria-label={labels[message.status]} title={labels[message.status]} data-receipt={message.status}>
      {message.status === 'sent' && (
        <svg className="h-3.5 w-3.5 bliss-receipt" fill="currentColor" aria-hidden="true" viewBox="0 0 24 24">
          <path d="M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z"/>
        </svg>
      )}
      {message.status === 'delivered' && (
        <svg className="h-3.5 w-3.5 bliss-receipt" fill="currentColor" aria-hidden="true" viewBox="0 0 24 24">
          <path d="M18 7l-1.41-1.41-6.34 6.34 1.41 1.41L18 7zm4.24-1.41L11.66 16.17 7.48 12l-1.41 1.41L11.66 19l12-12-1.42-1.41zM.41 13.41L6 19l1.41-1.41L1.83 12 .41 13.41z"/>
        </svg>
      )}
      {message.status === 'read' && (
        <svg className="h-3.5 w-3.5 bliss-receipt-read" fill="currentColor" aria-hidden="true" viewBox="0 0 24 24">
          <path d="M18 7l-1.41-1.41-6.34 6.34 1.41 1.41L18 7zm4.24-1.41L11.66 16.17 7.48 12l-1.41 1.41L11.66 19l12-12-1.42-1.41zM.41 13.41L6 19l1.41-1.41L1.83 12 .41 13.41z"/>
        </svg>
      )}
    </span>
  );
}
