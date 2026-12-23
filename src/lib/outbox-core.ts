import type { MessageFx } from "./message-fx";

export type QueueState = "queued" | "review" | "failed" | "cancelling";
export interface OutboxPayload {
  text: string;
  replyId?: string;
  fx?: MessageFx;
  /** Exact recipients known at the time of the user's send intent. */
  recipients: string | null;
  device: string;
}
export interface OutboxMeta {
  owner: string;
  id: string;
  chatId: string;
  created: number;
  state: QueueState;
  attempted: boolean;
  attempts: number;
  nextTry: number;
  notice?: string;
}
export interface StoredOutbox extends OutboxMeta {
  iv: ArrayBuffer;
  cipher: ArrayBuffer;
}

export class OutboxReviewRequired extends Error {}
export class OutboxTemporaryError extends Error {}
export const MAX_OUTBOX = 100;
const te = new TextEncoder();
const td = new TextDecoder();

export function validOutboxText(text: string) {
  return !!text.trim() && te.encode(text).byteLength <= 16000;
}

function aad(job: OutboxMeta) {
  return te.encode(JSON.stringify(["bliss-outbox-v1", job.owner, job.id, job.chatId, job.created]));
}

export async function newOutboxKey() {
  return crypto.subtle.generateKey({ name: "AES-GCM", length: 256 }, false, ["encrypt", "decrypt"]);
}
export async function sealOutbox(meta: OutboxMeta, payload: OutboxPayload, key: CryptoKey): Promise<StoredOutbox> {
  if (!validOutboxText(payload.text) || !payload.device || (payload.replyId && !/^[1-9]\d*$/.test(payload.replyId))) throw Error("Invalid outbox payload");
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const cipher = await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: aad(meta) }, key, te.encode(JSON.stringify(payload)));
  return { ...meta, iv: iv.buffer, cipher };
}

export async function openOutbox(job: StoredOutbox, key: CryptoKey): Promise<OutboxPayload> {
  const payload = JSON.parse(td.decode(await crypto.subtle.decrypt({ name: "AES-GCM", iv: job.iv, additionalData: aad(job) }, key, job.cipher))) as OutboxPayload;
  if (typeof payload.text !== "string" || !validOutboxText(payload.text) || typeof payload.device !== "string" || !payload.device ||
      (payload.recipients !== null && typeof payload.recipients !== "string") ||
      (payload.replyId !== undefined && !/^[1-9]\d*$/.test(payload.replyId))) throw Error("Invalid outbox payload");
  return payload;
}

export type OutboxOutcome = { state: "sent"; id: string; timestamp: number } | { state: "cancelled" };
export function confirmedOutcome(status: number, data: unknown): OutboxOutcome | null {
  if ((status !== 200 && status !== 201) || !data || typeof data !== "object") return null;
  const x = data as { state?: unknown; id?: unknown; timestamp?: unknown };
  if (x.state === "sent" && typeof x.id === "string" && /^[1-9]\d*$/.test(x.id) && typeof x.timestamp === "number" && Number.isSafeInteger(x.timestamp) && x.timestamp>0 && x.timestamp<=8640000000000) return { state: "sent", id: x.id, timestamp:x.timestamp };
  if (x.state === "cancelled" && status === 200) return { state: "cancelled" };
  return null;
}
export function transientOutboxStatus(status: number) {
  return status === 0 || status === 408 || status === 429 || status === 499 || status >= 500;
}
export function rescheduleOutbox(job: StoredOutbox, now: number, notice = "Waiting for connection or server") {
  const attempts = Math.min(job.attempts + 1, 30);
  return { ...job, attempts, nextTry: now + Math.min(60000, 1000 * 2 ** Math.min(attempts, 6)), notice };
}
export function oldestPerChat<T extends OutboxMeta>(jobs: readonly T[], now: number): T | undefined {
  const seen = new Set<string>();
  // Cancel requests must not be blocked behind a different failed message.
  const ordered = [...jobs].sort((a,b) => a.created - b.created || a.id.localeCompare(b.id));
  const cancel = ordered.find(job => job.state === "cancelling" && job.nextTry <= now);
  if (cancel) return cancel;
  return ordered.find(job => {
    if (seen.has(job.chatId)) return false;
    seen.add(job.chatId);
    return job.state === "queued" && job.nextTry <= now;
  });
}
export function outboxPath(job: Pick<OutboxMeta, "owner" | "chatId" | "id">) {
  return "/outbox/" + [job.owner, job.chatId, job.id].map(encodeURIComponent).join("/");
}
