import { useEffect, useState } from "react";
import { isAndroidDialogEscape } from "@/lib/android-back";
import { Loader2, X } from "lucide-react";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import type { Message } from "@/pages/Index";
import { MessageMetadata } from "../MessageMetadata";
import { decryptBytes, INLINE_TYPES } from "@/lib/e2ee-files";
import { initialTransfer, transferLabel, type TransferProgress } from "@/lib/media-transfer";

/** The "1" badge used for view-once media. */
export function OnceIcon({ className = "" }: { className?: string }) {
  return (
    <span aria-hidden="true" className={`grid h-5 w-5 shrink-0 place-items-center rounded-full border-2 border-current text-[10px] font-bold leading-none [border-style:dashed] ${className}`}>1</span>
  );
}

/** A view-once photo or video: opens one time, full screen, then it's gone. */
export function ViewOnceBubble({ message, chatId }: { message: Message; chatId?: string }) {
  const a = message.attachment!;
  const video = (a.mime || "").startsWith("video/");
  const what = video ? "Video" : "Photo";
  const { fetch } = useAxios();
  const { toast } = useToast();
  const [busy, setBusy] = useState(false);
  const [progress, setProgress] = useState<TransferProgress>(initialTransfer);
  const [shown, setShown] = useState<string | null>(null);
  const [openedHere, setOpenedHere] = useState(false);
  const opened = a.opened || openedHere;

  useEffect(() => () => { if (shown) URL.revokeObjectURL(shown); }, [shown]);
  useEffect(() => {
    if (!shown) return;
    const key = (e: KeyboardEvent) => { if (e.key === "Escape" && !e.defaultPrevented && !isAndroidDialogEscape(e)) { e.preventDefault(); close(); } };
    window.addEventListener("keydown", key);
    return () => window.removeEventListener("keydown", key);
  });

  const open = async () => {
    if (!chatId || busy) return;
    setProgress(initialTransfer);
    setBusy(true);
    try {
      const r = await fetch(`/chats/${encodeURIComponent(chatId)}/messages/${encodeURIComponent(message.id)}/view`, { method: "POST", responseType: "blob", timeout: 180000,
        onDownloadProgress: e => setProgress({ phase: "downloading", loaded: e.loaded, total: e.total }) });
      setOpenedHere(true);
      let blob = r.status === 200 && r.data instanceof Blob ? r.data : null;
      if (blob && a.encrypted) {
        setProgress({ phase: "decrypting", loaded: blob.size });
        try {
          blob = new Blob([await decryptBytes(await blob.arrayBuffer(), a.e2ee!.file)], { type: a.mime && INLINE_TYPES.has(a.mime) ? a.mime : "application/octet-stream" });
        } catch {
          toast({ title: `${what} couldn't be decrypted`, variant: "destructive" });
          return;
        }
      }
      if (blob) setShown(URL.createObjectURL(blob));
      else toast({ title: r.status === 410 ? "Already opened" : `${what} unavailable`, description: r.status === 410 ? "View once media can only be opened one time." : undefined });
    } finally {
      setBusy(false);
    }
  };
  const close = () => { if (shown) URL.revokeObjectURL(shown); setShown(null); };

  const label = message.isOwn
    ? (a.openedCount ? (a.openedCount > 1 ? `Opened by ${a.openedCount}` : "Opened") : what)
    : opened ? "Opened" : what;
  const spent = message.isOwn ? !!a.openedCount : opened;
  const hint = message.isOwn ? `View once ${what.toLowerCase()}` : opened ? "View once" : "Tap to view · View once";
  return (
    <>
      <div data-message-body data-bliss-switch-blocked={busy ? true : undefined} className={`relative flex w-64 max-w-full min-w-0 items-center gap-2.5 rounded-xl p-2.5 ${message.isOwn ? "bliss-own-inset" : "bg-muted/70"}`}>
        <button type="button" onClick={() => void open()} disabled={message.isOwn || opened || busy || !chatId}
          aria-label={message.isOwn ? `View once ${what.toLowerCase()} you sent${a.openedCount ? ", opened" : ""}` : opened ? `View once ${what.toLowerCase()}, opened` : `Open view once ${what.toLowerCase()}`}
          className="absolute inset-0 rounded-xl enabled:hover:bg-foreground/5 disabled:cursor-default focus-visible:outline focus-visible:outline-2" />
        <span className={`pointer-events-none relative grid h-10 w-10 shrink-0 place-items-center rounded-full ${spent ? (message.isOwn ? "bliss-own-inset" : "bg-muted text-muted-foreground") : "bg-emerald-600 text-white"}`}>
          {busy ? <Loader2 className="h-5 w-5 motion-safe:animate-spin" /> : <OnceIcon />}
        </span>
        <span className="pointer-events-none relative min-w-0 flex-1">
          <span className="flex flex-wrap items-baseline justify-between gap-x-1.5">
            <span data-message-content className={`max-w-full break-words text-sm font-medium ${spent && !message.isOwn ? "text-muted-foreground" : ""}`}>{label}</span>
            <MessageMetadata message={message} className="ml-auto" />
          </span>
          <span role={busy ? "status" : undefined} className={`block text-xs ${message.isOwn ? "bliss-own-muted" : "text-muted-foreground"}`}>{busy ? transferLabel(progress) : hint}</span>
        </span>
      </div>
      {shown && (
        <div role="dialog" aria-modal="true" data-bliss-escape-layer="true" aria-label={`View once ${what.toLowerCase()}`} className="fixed inset-0 z-50 flex flex-col bg-black/95"
          onContextMenu={e => e.preventDefault()}>
          <div className="flex items-center justify-between p-3 text-white">
            <span className="flex items-center gap-2 text-sm"><OnceIcon />{message.isOwn ? "You" : message.author || "View once"}</span>
            <button type="button" autoFocus onClick={close} aria-label="Close" className="rounded-full p-2 hover:bg-white/10 focus:outline-none focus-visible:ring-2 focus-visible:ring-white/70"><X className="h-5 w-5" /></button>
          </div>
          <div className="flex min-h-0 flex-1 items-center justify-center p-4">
            {video
              ? <video src={shown} autoPlay controls controlsList="nodownload noplaybackrate" disablePictureInPicture playsInline className="max-h-full max-w-full" />
              : <img src={shown} alt="View once" draggable={false} className="max-h-full max-w-full select-none object-contain" />}
          </div>
          <p className="pb-4 text-center text-xs text-white/60">This {what.toLowerCase()} disappears when you close it.</p>
        </div>
      )}
    </>
  );
}
