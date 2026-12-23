/** Retry or discard a message that failed to send: window event handled by the chat page. */
export const OUTBOX_EVENT = "bliss:outbox";
export type OutboxAction = { chat?: string; clientId: string; action: "retry" | "discard" };
export const outboxAction = (detail: OutboxAction) => window.dispatchEvent(new CustomEvent<OutboxAction>(OUTBOX_EVENT, { detail }));
export const isLocalMessage = (id: string) => id.startsWith("local-");
