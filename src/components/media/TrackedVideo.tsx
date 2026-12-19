import { useState } from "react";
import { AlertCircle } from "lucide-react";
import { MediaTransferIndicator } from "./MediaTransferIndicator";
import type { TransferProgress } from "@/lib/media-transfer";

/** Native plaintext streaming is retained: buffering is not a byte download,
 * so it gets an indeterminate status rather than an invented percentage. */
export function TrackedVideo({ src, poster, name, progress, onFailed }: {
  src: string | null; poster?: string; name: string; progress?: TransferProgress | null; onFailed?: () => void;
}) {
  const [buffering, setBuffering] = useState(true);
  const [failed, setFailed] = useState(false);
  const unavailable = src === null || failed;
  return <>
    {!src && poster && <img src={poster} alt="" aria-hidden="true" className="h-full w-full object-contain" />}
    {src && !failed && <video src={src} poster={poster} controls autoPlay playsInline preload="metadata"
      aria-label={name} className="h-full w-full object-contain"
      onWaiting={() => setBuffering(true)} onSeeking={() => setBuffering(true)}
      onCanPlay={() => setBuffering(false)} onPlaying={() => setBuffering(false)} onSeeked={() => setBuffering(false)}
      onError={() => { setFailed(true); onFailed?.(); }} />}
    {unavailable ? <div role="status" className="pointer-events-none absolute inset-0 grid place-items-center"><span className="flex items-center gap-2 rounded-xl bg-black/80 px-3 py-2 text-sm text-white"><AlertCircle className="h-4 w-4" aria-hidden="true"/>Couldn't load video</span></div>
      : (!src || buffering) && <MediaTransferIndicator progress={progress} fallback="Buffering video…" />}
  </>;
}
