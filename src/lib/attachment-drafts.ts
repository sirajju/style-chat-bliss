export const MAX_ATTACHMENT_BYTES = 25 * 1024 * 1024;
export const MAX_ATTACHMENT_BATCH = 30;
export const MAX_CAPTION_BYTES = 2048;

export type AttachmentOutcome = "sent" | "failed" | "uncertain";
export type AttachmentOptions = { viewOnce?: boolean; caption?: string; /** Photo upload quality for this send (N58). */ hd?: boolean };

export const isVisualFile = (file: Pick<File, "type">) => /^(image|video)\//i.test(file.type);
export const validAttachment = (file: Pick<File, "size">) => file.size > 0 && file.size <= MAX_ATTACHMENT_BYTES;
export const captionBytes = (text: string) => new TextEncoder().encode(text.trim()).byteLength;
export const validCaption = (text: string) => captionBytes(text) <= MAX_CAPTION_BYTES && !text.includes("\0");

/** Only for the already-unencrypted upload route; never put captions in URLs. */
export function plainCaptionHeaders(text?: string): Record<string, string> {
  const caption = text?.trim() ?? "";
  if (!caption) return {};
  if (!validCaption(caption)) throw new Error("Invalid caption");
  const bytes = new TextEncoder().encode(caption);
  return { "X-Bliss-Caption": btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "") };
}

/** A missing acknowledgement is not proof that a message did not commit. */
export function attachmentOutcome(status: number, code?: string): AttachmentOutcome {
  if (status === 201) return "sent";
  if (status === 0 && (code === "ABORTED_BEFORE_SEND" || code === "FILE_UNAVAILABLE" || code === "E2EE_PREPARATION_FAILED")) return "failed";
  return status >= 400 && status < 500 && status !== 408 && status !== 499 ? "failed" : "uncertain";
}

export interface AttachmentDraft {
  id: number;
  file: File;
  caption: string;
  outcome?: Exclude<AttachmentOutcome, "sent">;
}

export function moveAttachment<T>(items: readonly T[], from: number, to: number): T[] {
  const next = [...items];
  if (from < 0 || from >= next.length || to < 0 || to >= next.length) return next;
  next.splice(to, 0, next.splice(from, 1)[0]);
  return next;
}

export function settleAttachment(items: readonly AttachmentDraft[], id: number, outcome: AttachmentOutcome): AttachmentDraft[] {
  return outcome === "sent" ? items.filter(item => item.id !== id)
    : items.map(item => item.id === id ? { ...item, outcome } : item);
}
