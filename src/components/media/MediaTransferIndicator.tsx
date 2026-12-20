import { Download, Loader2 } from "lucide-react";
import { transferLabel, transferPercent, type TransferProgress } from "@/lib/media-transfer";

/** Compact on-media overlay: progress is a measured byte percentage only when
 * a valid total exists. Otherwise an indeterminate status; no fake countdown. */
export function MediaTransferIndicator({ progress, fallback, compact = false, surface = "viewer" }: {
  progress?: TransferProgress | null; fallback?: string; compact?: boolean; surface?: "theme" | "viewer";
}) {
  const percent = progress ? transferPercent(progress) : undefined;
  return <div data-media-transfer={progress?.phase ?? "loading"} className="pointer-events-none absolute inset-0 z-10 grid place-items-center">
    <div className={`flex max-w-[90%] flex-col items-center gap-1 rounded-xl text-center ${surface === "viewer" ? "bg-zinc-800 text-white" : "border border-border bg-card/95 text-foreground"} ${compact ? "px-2 py-1.5 text-xs" : "px-4 py-2 text-sm"}`}>
      <div className="flex items-center gap-1.5">
        {percent === undefined ? <Loader2 className="h-4 w-4 shrink-0 motion-safe:animate-spin" aria-hidden="true"/> : <Download className="h-4 w-4 shrink-0" aria-hidden="true"/>}
        <span>{transferLabel(progress, fallback)}</span>
      </div>
      {percent !== undefined && <progress aria-label="Media download progress" value={percent} max={100} className="h-1.5 w-full min-w-14 accent-teal-500" />}
      {percent === undefined && <span className="sr-only" role="status">{transferLabel(progress, fallback)}</span>}
    </div>
  </div>;
}

export type ActiveDownload = { id: string; name: string; progress: TransferProgress };
export function DownloadProgressRow({ download, onCancel, darkSurface = false }: { download: ActiveDownload; onCancel: () => void; darkSurface?: boolean }) {
  const percent = transferPercent(download.progress);
  return <div data-active-download={download.id} className={`relative flex shrink-0 items-center gap-3 border-b px-3 py-2 ${darkSurface ? "border-white/15 bg-zinc-900 text-white" : "border-border bg-card text-foreground"}`}>
    <Download aria-hidden="true" className="h-4 w-4 shrink-0" />
    <div className="min-w-0 flex-1">
      <div className="flex flex-wrap items-baseline gap-x-2 text-xs">
        <span className="min-w-0 max-w-full truncate font-semibold" title={download.name}>{download.name}</span>
        <span className={darkSurface ? "text-white/80" : "text-muted-foreground"}>{transferLabel(download.progress)}</span>
      </div>
      {(download.progress.phase === "downloading" || download.progress.phase === "saving") && <progress max={100} value={percent} aria-label={`${download.progress.phase === "saving" ? "Saving" : "Downloading"} ${download.name}`} className="block h-1.5 w-full accent-teal-500" />}
      {download.progress.phase !== "downloading" && download.progress.phase !== "saving" && <span role="status" className="sr-only">{transferLabel(download.progress)}</span>}
    </div>
    <button type="button" onClick={onCancel} className={`min-h-11 shrink-0 rounded-lg px-3 text-sm font-medium focus-visible:outline focus-visible:outline-2 ${darkSurface ? "hover:bg-white/10" : "hover:bg-muted"}`}>Cancel</button>
  </div>;
}
