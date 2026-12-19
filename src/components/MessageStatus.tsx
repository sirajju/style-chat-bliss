import type { Message } from "@/pages/Index";

/** Sent / delivered / read ticks for the sender's own messages. */
export function MessageStatus({ message }: { message: Message }) {
  if (!message.isOwn) return null;
  if (message.status === 'pending') return (
    <span className="inline-flex flex-shrink-0" role="img" aria-label="sending" title="Sending">
      <svg className="w-3 h-3 bliss-receipt" fill="none" stroke="currentColor" strokeWidth="2.2" strokeLinecap="round" aria-hidden="true" viewBox="0 0 24 24">
        <circle cx="12" cy="12" r="9" /><path d="M12 7v5l3 2" />
      </svg>
    </span>
  );
  if (message.status === 'failed') return (
    <span className="inline-flex flex-shrink-0 text-red-600 dark:text-red-400" role="img" aria-label="not sent" title="Not sent">
      <svg className="w-3.5 h-3.5" fill="currentColor" aria-hidden="true" viewBox="0 0 24 24">
        <path d="M12 2a10 10 0 100 20 10 10 0 000-20zm1 15h-2v-2h2v2zm0-4h-2V7h2v6z" />
      </svg>
    </span>
  );
  if (!["sent", "delivered", "read"].includes(message.status)) return null;
  return (
    <span className="inline-flex flex-shrink-0" role="img" aria-label={message.status}>
      {message.status === 'sent' && (
        <svg className="w-3 h-3 bliss-receipt" fill="currentColor" aria-hidden="true" viewBox="0 0 24 24">
          <path d="M9 16.17L4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z"/>
        </svg>
      )}
      {message.status === 'delivered' && (
        <svg className="w-3 h-3 bliss-receipt" fill="currentColor" aria-hidden="true" viewBox="0 0 24 24">
          <path d="M18 7l-1.41-1.41-6.34 6.34 1.41 1.41L18 7zm4.24-1.41L11.66 16.17 7.48 12l-1.41 1.41L11.66 19l12-12-1.42-1.41zM.41 13.41L6 19l1.41-1.41L1.83 12 .41 13.41z"/>
        </svg>
      )}
      {message.status === 'read' && (
        <svg className="w-3 h-3 bliss-receipt-read" fill="currentColor" aria-hidden="true" viewBox="0 0 24 24">
          <path d="M18 7l-1.41-1.41-6.34 6.34 1.41 1.41L18 7zm4.24-1.41L11.66 16.17 7.48 12l-1.41 1.41L11.66 19l12-12-1.42-1.41zM.41 13.41L6 19l1.41-1.41L1.83 12 .41 13.41z"/>
        </svg>
      )}
    </span>
  );
}
