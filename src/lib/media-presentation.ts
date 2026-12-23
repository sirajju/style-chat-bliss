import { mediaKind, type Attachment } from "./media.ts";

export type MediaLoadPhase = "loading" | "ready" | "error" | "no-preview";
export type DecodeState = { source: string | null; phase: "loading" | "ready" | "error" };

/** Empty string is still preparing; null means the source request failed.
 * A deliberately absent thumbnail is not a failed request. */
export function mediaLoadPhase(source: string | null, decoded: DecodeState, expected = true): MediaLoadPhase {
  if (!expected) return "no-preview";
  if (source === null) return "error";
  if (!source || decoded.source !== source) return "loading";
  return decoded.phase;
}

/** Contact media may load an original photo when no thumbnail exists, as
 * before. The viewer strip must never download many full originals. */
export function galleryPreviewPlan(attachment: Attachment | undefined, allowOriginalPhoto: boolean) {
  if (!attachment || attachment.viewOnce || attachment.kind || !attachment.inline)
    return { enabled: false, thumb: false, video: false };
  const kind = mediaKind(attachment);
  const video = kind === "video";
  if (kind !== "image" && !video) return { enabled: false, thumb: false, video: false };
  return { enabled: !!attachment.thumb || (!video && allowOriginalPhoto), thumb: !!attachment.thumb, video };
}
