import { useState, type CSSProperties } from "react";
import { Image, ImageOff, Loader2, Video } from "lucide-react";
import { MediaTransferIndicator } from "./MediaTransferIndicator";
import { mediaLoadPhase, type DecodeState, type MediaLoadPhase } from "@/lib/media-presentation";
import type { TransferProgress } from "@/lib/media-transfer";

type Surface = "theme" | "viewer";

/** Never paint a broken-image glyph or a not-yet-decoded image. */
function DecodedImage({ src, alt, className, style, lazy, onReady, onFailed }: {
  src: string; alt: string; className: string; style?: CSSProperties; lazy?: boolean;
  onReady?: () => void; onFailed?: () => void;
}) {
  const [decoded, setDecoded] = useState(false);
  const [failed, setFailed] = useState(false);
  return failed ? null : <img src={src} alt={alt} draggable={false}
    loading={lazy ? "lazy" : undefined} decoding="async" aria-hidden={!decoded || undefined}
    onLoad={event => {
      const image = event.currentTarget;
      void (image.decode ? image.decode() : Promise.resolve()).then(() => {
        // A stale decode must not publish readiness after switching media.
        if (!image.isConnected) return;
        setDecoded(true); onReady?.();
      }, () => {
        if (!image.isConnected) return;
        setFailed(true); onFailed?.();
      });
    }}
    onError={event => { if (event.currentTarget.isConnected) { setFailed(true); onFailed?.(); } }}
    className={className + (decoded ? " opacity-100" : " opacity-0")}
    style={style} />;
}

/** Each decoded preview layer stays mounted while the higher-quality source
 * downloads/decodes. A late poster does not replace the low-res preview until ready. */
export function MediaPreviewLayers({ preview, poster, fit = "contain", lazy = false }: {
  preview?: string | null; poster?: string | null; fit?: "cover" | "contain"; lazy?: boolean;
}) {
  const frame = "pointer-events-none absolute inset-0 h-full w-full " + (fit === "cover" ? "object-cover" : "object-contain");
  return <>
    {preview && preview !== poster && <DecodedImage key={"preview:" + preview} src={preview} alt="" className={frame + " blur-sm"} lazy={lazy} />}
    {poster && <DecodedImage key={"poster:" + poster} src={poster} alt="" className={frame} lazy={lazy} />}
  </>;
}

/** Reserved, non-black loading/error surface. Viewer chrome stays cinematic;
 * chat and contact surfaces follow the selected light/dark theme. */
export function MediaLoadingSurface({ surface = "theme" }: { surface?: Surface }) {
  return <span aria-hidden="true" data-media-loading-surface
    className={"pointer-events-none absolute inset-0 " + (surface === "viewer" ? "bg-zinc-900" : "bg-muted")} />;
}

export function MediaLoadingFeedback({ phase, video = false, thumbnail = false, surface = "theme", progress, corner = false }: {
  phase: MediaLoadPhase; video?: boolean; thumbnail?: boolean; surface?: Surface; progress?: TransferProgress | null; corner?: boolean;
}) {
  if (phase === "ready") return null;
  const icon = phase === "loading" ? Loader2 : phase === "error" ? ImageOff : video ? Video : Image;
  const Icon = icon;
  const kind = video ? "video" : "image";
  const label = phase === "error" ? `Couldn’t load ${kind}` : phase === "no-preview" ? "No preview available" : `Loading ${kind}…`;
  const tone = surface === "viewer" ? "bg-zinc-800 text-white" : "border border-border bg-card/95 text-foreground";
  if (thumbnail) return (
    <span data-media-thumbnail-state={phase} className={`pointer-events-none absolute ${corner ? "bottom-1 left-1" : "inset-0 grid place-items-center"}`}>
      <span className={`grid h-8 w-8 max-h-full max-w-full place-items-center rounded-lg ${tone}`}>
        <Icon aria-hidden="true" className={"h-4 w-4 " + (phase === "loading" ? "motion-safe:animate-spin" : "")} />
        <span className="sr-only">{label}</span>
      </span>
    </span>
  );
  return <div data-media-load-state={phase} className="pointer-events-none absolute inset-0 grid place-items-center">
    {phase === "loading" ? <MediaTransferIndicator progress={progress} fallback={label} surface={surface} /> :
      <span role="status" className={`flex max-w-[90%] items-center gap-2 rounded-xl px-3 py-2 text-sm ${tone}`}>
        <Icon className="h-5 w-5 shrink-0" aria-hidden="true" /> {label}
      </span>}
  </div>;
}

export function LoadingMediaImage({ src, preview, poster, alt, style, thumbnailOnly = false, progress, expected = true,
  video = false, surface = "theme", fit, corner = false, lazy = false, compact = false }: {
  src: string | null; preview?: string | null; poster?: string | null; alt: string; style?: CSSProperties;
  thumbnailOnly?: boolean; progress?: TransferProgress | null; expected?: boolean; video?: boolean;
  surface?: Surface; fit?: "cover" | "contain"; corner?: boolean; lazy?: boolean; compact?: boolean;
}) {
  const [decoded, setDecoded] = useState<DecodeState>({ source: src, phase: "loading" });
  // Reset synchronously when a URL changes; keep the independent preview
  // mounted so "" -> authenticated blob URL does not flash an empty frame.
  if (decoded.source !== src) setDecoded({ source: src, phase: "loading" });
  const phase = mediaLoadPhase(src, decoded, expected);
  const objectFit = fit ?? (thumbnailOnly ? "cover" : "contain");
  const frame = "absolute inset-0 h-full w-full " + (objectFit === "cover" ? "object-cover" : "object-contain");
  return <>
    {phase !== "ready" && <>
      <MediaLoadingSurface surface={surface} />
      <MediaPreviewLayers preview={preview === src ? undefined : preview} poster={poster === src ? undefined : poster} fit={objectFit} lazy={lazy}/>
    </>}
    {expected && src && <DecodedImage key={"full:" + src} src={src} alt={alt} className={frame} style={style} lazy={lazy}
      onReady={() => setDecoded({ source: src, phase: "ready" })} onFailed={() => setDecoded({ source: src, phase: "error" })} />}
    {compact && phase === "loading" ? <div data-media-load-state="loading"><MediaTransferIndicator progress={progress} fallback="Loading photo…" compact surface={surface} /></div> :
      <MediaLoadingFeedback phase={phase} video={video} thumbnail={thumbnailOnly} surface={surface} progress={progress} corner={corner} />}
  </>;
}
