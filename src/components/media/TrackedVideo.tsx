import { useState } from "react";
import { MediaLoadingFeedback, MediaLoadingSurface, MediaPreviewLayers } from "./LoadingMediaImage";
import { MediaTransferIndicator } from "./MediaTransferIndicator";
import { mediaLoadPhase, type DecodeState } from "@/lib/media-presentation";
import type { TransferProgress } from "@/lib/media-transfer";

/** Native playback/streaming remains unchanged once a frame is available.
 * A decoded poster (or neutral surface) covers the initial undecoded video. */
export function TrackedVideo({ src, poster, preview, name, progress, onFailed, surface = "viewer" }: {
  src: string | null; poster?: string; preview?: string; name: string; progress?: TransferProgress | null;
  onFailed?: () => void; surface?: "theme" | "viewer";
}) {
  const [state, setState] = useState<DecodeState>({ source: src, phase: "loading" });
  const [buffering, setBuffering] = useState(true);
  if (state.source !== src) {
    setState({ source: src, phase: "loading" });
    setBuffering(true);
  }
  const phase = mediaLoadPhase(src, state);
  const ready = phase === "ready";
  const decoded = () => { setState({ source: src, phase: "ready" }); setBuffering(false); };
  return <>
    {!ready && <>
      <MediaLoadingSurface surface={surface} />
      <MediaPreviewLayers preview={preview} poster={poster} />
    </>}
    {src && phase !== "error" && <video key={src} src={src} controls autoPlay playsInline preload="auto"
      aria-label={name} aria-hidden={!ready || undefined} tabIndex={ready ? 0 : -1}
      className={`absolute inset-0 h-full w-full object-contain ${ready ? "opacity-100" : "pointer-events-none opacity-0"}`}
      onLoadedData={decoded} onCanPlay={decoded} onPlaying={decoded}
      onWaiting={() => setBuffering(true)} onSeeking={() => setBuffering(true)}
      onSeeked={() => setBuffering(false)}
      onError={() => { setState({ source: src, phase: "error" }); onFailed?.(); }} />}
    {!ready ? <MediaLoadingFeedback phase={phase} video surface={surface} progress={progress} /> :
      buffering && <MediaTransferIndicator progress={progress} fallback="Buffering video…" surface={surface} />}
  </>;
}
