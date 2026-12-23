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
}
export type SendResult = { status: number; data?: { id?: unknown; code?: string } };
export type BeginOutgoing = (chatId: string, text: string) => (result: SendResult) => void;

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
