/** Transient, account-scoped send UI; never use these IDs in server operations. */
export type OutgoingState = "sending" | "sent" | "failed" | "uncertain" | "queued" | "review" | "cancelling";
export interface OutgoingMessage {
  id: string;
  chatId: string;
  text: string;
  timestamp: string;
  state: OutgoingState;
  serverId?: string;
  durable?: boolean;
  notice?: string;
  canRetry?: boolean;
  /** Local preview of a sticker or GIF while it is being sent. */
  media?: OutgoingMedia;
  /** The send can still be aborted from the row (removes it, sends nothing). */
  abortable?: boolean;
}
export type OutgoingMedia = { url: string; kind: "sticker" | "gif"; width?: number; height?: number };
export type SendResult = { status: number; data?: { id?: unknown; code?: string } };
export type BeginOutgoingOptions = { media?: OutgoingMedia; abort?: AbortController };
export type BeginOutgoing = (chatId: string, text: string, options?: BeginOutgoingOptions) => (result: SendResult) => void;

/** Cancel from the row: only a still-sending, abortable row disappears. */
export function abortOutgoing(messages: OutgoingMessage[], id: string): OutgoingMessage[] {
  const index = messages.findIndex(m => m.id === id && m.abortable && m.state === "sending");
  return index < 0 ? messages : [...messages.slice(0, index), ...messages.slice(index + 1)];
}

export function settleOutgoing(message: OutgoingMessage, result: SendResult): OutgoingMessage {
  const id = result.data?.id;
  if (result.status === 201 && typeof id === "string" && /^[1-9]\d*$/.test(id))
    return { ...message, state: "sent", serverId: id };
  const knownBeforeSend = ["ABORTED_BEFORE_SEND", "E2EE_PREPARATION_FAILED", "E2EE_UNAVAILABLE", "FILE_UNAVAILABLE"].includes(result.data?.code ?? "");
  // No retry based on matching text or on an ambiguous transport response.
  return { ...message, state: !knownBeforeSend && (result.status === 0 || result.status >= 500 || result.status === 408 || result.status === 499 || result.status === 201) ? "uncertain" : "failed" };
}

export function visibleOutgoing(messages: OutgoingMessage[], chatId: string, confirmed: ReadonlySet<string>) {
  return messages.filter(m => m.chatId === chatId && (!m.serverId || !confirmed.has(m.serverId)));
}
