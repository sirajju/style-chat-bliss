import { useState, type CSSProperties } from "react";
import { ImageOff } from "lucide-react";
import { MediaTransferIndicator } from "./MediaTransferIndicator";
import type { TransferProgress } from "@/lib/media-transfer";

/** Never paint a broken-image glyph or the previous image while loading.
 * Each source gets its own decode state through the keyed component. */
function DecodedImage({ src, alt, className, style, onReady, onFailed }: {
  src: string; alt: string; className: string; style?: CSSProperties;
  onReady?: () => void; onFailed?: () => void;
}) {
  const [decoded, setDecoded] = useState(false);
  const [failed, setFailed] = useState(false);
  return failed ? null : <img src={src} alt={alt} draggable={false}
    aria-hidden={!decoded || undefined}
    onLoad={event => {
      const image = event.currentTarget;
      // A successful load may precede decoding; decode() is supported on modern browsers.
      void (image.decode ? image.decode() : Promise.resolve()).then(() => {
        setDecoded(true); onReady?.();
      }, () => { setFailed(true); onFailed?.(); });
    }}
    onError={() => { setFailed(true); onFailed?.(); }}
    className={className + (decoded ? " opacity-100" : " opacity-0")}
    style={style} />;
}

export function LoadingMediaImage({ src, preview, alt, style, thumbnailOnly = false, progress }: {
  src: string | null; preview?: string | null; alt: string; style?: CSSProperties; thumbnailOnly?: boolean; progress?: TransferProgress | null;
}) {
  // Keying by src also clears decode/error status before a new request can render.
  return <ImageState key={src ?? "unavailable"} src={src} preview={preview} alt={alt} style={style} thumbnailOnly={thumbnailOnly} progress={progress} />;
}

function ImageState({ src, preview, alt, style, thumbnailOnly, progress }: {
  src: string | null; preview?: string | null; alt: string; style?: CSSProperties; thumbnailOnly: boolean; progress?: TransferProgress | null;
}) {
  const [ready, setReady] = useState(false);
  const [failed, setFailed] = useState(false);
  const unavailable = src === null || failed;
  const frame = thumbnailOnly ? "absolute inset-0 h-full w-full object-cover" : "absolute inset-0 h-full w-full object-contain";
  return (
    <>
      {!ready && preview && preview !== src && <DecodedImage key={"preview:" + preview} src={preview} alt="" className={frame + " blur-sm"} />}
      {src && <DecodedImage key={"full:" + src} src={src} alt={alt} className={frame}
        style={style} onReady={() => setReady(true)} onFailed={() => setFailed(true)} />}
      {!ready && !thumbnailOnly && <div data-media-load-state={unavailable ? "error" : "loading"} role={unavailable ? "status" : undefined}
        className="pointer-events-none absolute inset-0 grid place-items-center">
        {unavailable ? <span className="flex max-w-[85%] items-center gap-2 rounded-full bg-black/75 px-4 py-2 text-sm text-white">
          <ImageOff className="h-5 w-5 shrink-0" aria-hidden="true" /> Couldn’t load image
        </span> : <MediaTransferIndicator progress={progress} fallback={src ? "Preparing image…" : "Loading image…"} />}
      </div>}
    </>
  );
}
