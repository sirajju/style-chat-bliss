import { useEffect, useRef, useState } from "react";
import { ArrowLeft, ArrowRight, File, ImageOff, Plus, Send, Trash2, Video } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Textarea } from "@/components/ui/textarea";
import { formatSize } from "@/lib/media";
import { readPhotoQuality, recompressibleType } from "@/lib/photo-quality";
import { attachmentOutcome, captionBytes, isVisualFile, MAX_ATTACHMENT_BATCH, MAX_CAPTION_BYTES, moveAttachment, settleAttachment, validAttachment, validCaption, type AttachmentDraft, type AttachmentOptions, type AttachmentOutcome } from "@/lib/attachment-drafts";

export type AttachmentSender = (file: File, signal: AbortSignal, progress: (value: number) => void, options?: AttachmentOptions) => Promise<AttachmentOutcome>;

function LocalPreview({ file }: { file: File }) {
  const [url, setUrl] = useState("");
  const [failed, setFailed] = useState(false);
  const visual = isVisualFile(file);
  useEffect(() => {
    if (!visual) return;
    const local = URL.createObjectURL(file);
    setUrl(local);
    return () => URL.revokeObjectURL(local);
  }, [file, visual]);
  return <div className="relative grid h-[clamp(100px,34dvh,280px)] min-w-0 place-items-center overflow-hidden rounded-xl bg-muted/70" aria-label="Local attachment preview">
    {visual && !failed && url ? file.type.startsWith("video/")
      ? <video src={url} controls playsInline preload="metadata" aria-label={file.name} onError={() => setFailed(true)} className="h-full w-full object-contain" />
      : <img src={url} alt={file.name} onError={() => setFailed(true)} className="h-full w-full object-contain" />
      : <div className="flex max-w-full flex-col items-center gap-2 p-3 text-center text-muted-foreground">
        {visual ? <ImageOff aria-hidden="true" className="h-8 w-8" /> : <File aria-hidden="true" className="h-8 w-8" />}
        <span className="text-sm">{visual ? (failed ? "Preview unavailable on this browser" : "Preparing preview…") : "File attachment"}</span>
      </div>}
  </div>;
}

/** Local-only drafts until explicit Send. One request at a time; acknowledged
 * files leave the queue, and unknown commit outcomes cannot be retried here. */
export function AttachmentPreviewDialog({ files, viewOnce, keepOriginal, recipientName, disabled, onSend, onClose, onRestoreFocus }: {
  files: File[]; viewOnce: boolean; recipientName?: string; disabled?: boolean;
  /** Sent as documents: never recompressed (N58). */
  keepOriginal?: boolean;
  onSend: AttachmentSender; onClose: () => void; onRestoreFocus: () => void;
}) {
  const [items, setItems] = useState<AttachmentDraft[]>(() => files.map((file, id) => ({ file, id, caption: "" })));
  const [selected, setSelected] = useState(0);
  const [active, setActive] = useState<{ id: number; progress: number } | null>(null);
  const [notice, setNotice] = useState("");
  const [sentCount, setSentCount] = useState(0);
  // Photo quality for this send starts from Settings › Storage and data.
  const [hd, setHd] = useState(() => readPhotoQuality() === "hd");
  const input = useRef<HTMLInputElement>(null);
  const nextId = useRef(files.length);
  const running = useRef<AbortController | null>(null);
  const live = useRef(true);
  useEffect(() => {
    live.current = true;
    return () => { live.current = false; running.current?.abort(); };
  }, []);
  const index = Math.max(0, items.findIndex(item => item.id === selected));
  const current = items[index];
  const busy = active !== null;
  const uncertain = items.some(item => item.outcome === "uncertain");
  const invalid = items.some(item => !validCaption(item.caption));
  const add = (list: File[]) => {
    if (running.current) return;
    const accepted = list.filter(file => validAttachment(file) && isVisualFile(file));
    const room = MAX_ATTACHMENT_BATCH - items.length;
    const more = accepted.slice(0, room).map(file => ({ file, id: nextId.current++, caption: "" }));
    if (more.length) { setItems(prev => [...prev, ...more]); setSelected(more[0].id); }
    setNotice(more.length < list.length ? "Only nonempty photos and videos up to 25 MiB; 30 attachments maximum." : "");
  };
  const remove = (id: number) => {
    if (running.current) return;
    const remaining = items.filter(item => item.id !== id);
    if (!remaining.length) { onClose(); return; }
    setItems(remaining);
    if (current.id === id) setSelected(remaining[Math.min(index, remaining.length - 1)].id);
  };
  const send = async () => {
    if (running.current || disabled || !items.length || uncertain || invalid) return;
    const controller = new AbortController();
    running.current = controller;
    setNotice("");
    let remaining = [...items];
    try {
      for (const item of items) {
        if (controller.signal.aborted || !live.current) break;
        setSelected(item.id);
        setActive({ id: item.id, progress: 0 });
        let outcome: AttachmentOutcome;
        try {
          outcome = await onSend(item.file, controller.signal, value => {
            if (live.current && !controller.signal.aborted) setActive({ id: item.id, progress: Math.max(0, Math.min(100, Math.round(value))) });
          }, { viewOnce, caption: viewOnce ? undefined : item.caption.trim(), ...(keepOriginal ? {} : { hd }) });
        } catch {
          outcome = attachmentOutcome(0);
        }
        if (!live.current) return;
        remaining = settleAttachment(remaining, item.id, outcome);
        setItems(remaining);
        if (outcome === "sent") {
          setSentCount(n => n + 1);
          if (!remaining.length) { onClose(); return; }
          setSelected(remaining[0].id);
        } else {
          setNotice(outcome === "uncertain" ? "Delivery could not be confirmed. Check the chat before sending this file again; remove it here to continue."
            : controller.signal.aborted ? "Sending stopped. Unsent files are still here." : "This file was not sent. Retry when ready, or remove it.");
          break;
        }
      }
    } finally {
      running.current = null;
      if (live.current) setActive(null);
    }
  };
  if (!current) return null;
  return <Dialog open onOpenChange={open => { if (!open && !running.current) onClose(); }}>
    <DialogContent className="flex w-[calc(100%_-_1.5rem)] max-w-xl max-h-[calc(100dvh_-_1.5rem)] flex-col gap-3 overflow-y-auto rounded-2xl p-4 sm:p-5"
      closeClassName={busy ? "hidden" : "grid h-9 w-9 place-items-center right-2 top-2"}
      onEscapeKeyDown={event => { if (running.current) event.preventDefault(); }}
      onInteractOutside={event => event.preventDefault()}
      onCloseAutoFocus={event => { event.preventDefault(); onRestoreFocus(); }}>
      <DialogHeader className="pr-10 text-left">
        <DialogTitle>{viewOnce ? "Preview view once media" : "Preview attachments"}</DialogTitle>
        <DialogDescription className="[overflow-wrap:anywhere]">{recipientName && <span className="block font-medium text-foreground">To: {recipientName}</span>}{viewOnce ? "Recipients can open this media once, in the Android app. No caption or thumbnail is sent." : "Review files and add captions before sending. Nothing uploads until you confirm."}</DialogDescription>
      </DialogHeader>
      <LocalPreview key={current.id} file={current.file} />
      <div className="flex min-w-0 items-center gap-2">
        <div className="min-w-0 flex-1">
          <p className="truncate text-sm font-semibold" title={current.file.name}>{current.file.name}</p>
          <p className="text-xs text-muted-foreground">{index + 1} of {items.length} · {formatSize(current.file.size)}{current.outcome === "failed" ? " · Not sent" : current.outcome === "uncertain" ? " · Delivery unknown" : ""}</p>
        </div>
        {!viewOnce && <><Button type="button" variant="ghost" size="icon" aria-label="Move attachment earlier" disabled={busy || index === 0} onClick={() => setItems(prev => moveAttachment(prev, index, index - 1))}><ArrowLeft className="h-4 w-4" /></Button>
          <Button type="button" variant="ghost" size="icon" aria-label="Move attachment later" disabled={busy || index === items.length - 1} onClick={() => setItems(prev => moveAttachment(prev, index, index + 1))}><ArrowRight className="h-4 w-4" /></Button></>}
        <Button type="button" variant="ghost" size="icon" aria-label="Remove attachment" disabled={busy} onClick={() => remove(current.id)}><Trash2 className="h-4 w-4" /></Button>
      </div>
      {!viewOnce && <div className="flex min-w-0 gap-1.5 overflow-x-auto pb-1" role="group" aria-label="Attachments in send order">
        {items.map((item, i) => <button key={item.id} type="button" aria-label={`Select attachment ${i+1}: ${item.file.name}`} aria-pressed={current.id === item.id} disabled={busy} onClick={() => setSelected(item.id)}
          className={`flex h-12 w-24 shrink-0 items-center gap-1.5 rounded-lg border px-2 text-left text-xs focus-visible:outline focus-visible:outline-2 disabled:opacity-60 ${current.id === item.id ? "border-primary bg-muted ring-1 ring-primary" : "border-border hover:bg-muted"}`}>
          {item.file.type.startsWith("video/") ? <Video className="h-4 w-4 shrink-0" aria-hidden="true" /> : <File className="h-4 w-4 shrink-0" aria-hidden="true" />}
          <span className="truncate">{item.file.name}</span>
        </button>)}
        <Button type="button" variant="outline" size="icon" className="h-12 w-12 shrink-0" aria-label="Add photos or videos" disabled={busy || items.length >= MAX_ATTACHMENT_BATCH} onClick={() => input.current?.click()}><Plus className="h-5 w-5" /></Button>
        <input ref={input} hidden type="file" accept="image/*,video/*" multiple onChange={e => { add(Array.from(e.target.files || [])); e.target.value = ""; }} />
      </div>}
      {!viewOnce && <div className="space-y-1">
        <label htmlFor="attachment-caption" className="text-sm font-medium">Caption <span className="font-normal text-muted-foreground">(optional)</span></label>
        <Textarea id="attachment-caption" aria-invalid={!validCaption(current.caption)} aria-describedby="attachment-caption-limit" value={current.caption} rows={2} maxLength={MAX_CAPTION_BYTES}
          className="min-h-[3.5rem] resize-y text-base" placeholder="Add a caption…" disabled={busy || current.outcome === "uncertain"}
          onChange={e => setItems(prev => prev.map(item => item.id === current.id ? { ...item, caption: e.target.value } : item))} />
        <p id="attachment-caption-limit" className={`text-xs ${validCaption(current.caption) ? "text-muted-foreground" : "text-destructive"}`}>{captionBytes(current.caption)} / {MAX_CAPTION_BYTES} bytes{!validCaption(current.caption) ? " · Caption is too long or invalid" : ""}</p>
      </div>}
      {!keepOriginal && items.some(item => recompressibleType(item.file.type)) && <div className="flex items-center justify-between gap-3 rounded-xl border border-border px-3 py-2">
        <div className="min-w-0">
          <p className="text-sm font-medium">Photo quality</p>
          <p className="text-xs text-muted-foreground">{hd ? "HD: sharper photos, larger files." : "Standard: smaller, faster uploads."}</p>
        </div>
        <button type="button" role="switch" aria-checked={hd} aria-label="Send photos in HD" disabled={busy} onClick={() => setHd(v => !v)}
          className={`inline-flex h-8 min-w-[3.25rem] items-center justify-center rounded-lg border px-2 text-xs font-bold tracking-wide transition-colors focus-visible:outline focus-visible:outline-2 disabled:opacity-60 ${hd ? "border-teal-700 bg-teal-700 text-white" : "border-border text-muted-foreground hover:bg-muted"}`}>HD</button>
      </div>}
      {active && <div className="space-y-1" role="status">
        <p className="text-sm">{active.progress === 100 ? "Waiting for confirmation…" : `Sending · ${active.progress}%`}</p>
        <progress aria-label="Attachment upload progress" value={active.progress} max={100} className="h-2 w-full accent-primary" />
      </div>}
      {notice && <p role="alert" className="text-sm text-muted-foreground">{notice}</p>}
      {sentCount > 0 && <p role="status" className="text-xs text-muted-foreground">{sentCount} sent · {items.length} remaining</p>}
      <div className="sticky bottom-0 z-10 flex shrink-0 flex-wrap justify-end gap-2 border-t border-border bg-background pt-2">
        <Button type="button" variant="outline" onClick={() => busy ? running.current?.abort() : onClose()}>{busy ? "Stop sending" : "Cancel"}</Button>
        <Button type="button" className="gap-2 bg-teal-700 text-white hover:bg-teal-800" disabled={busy || disabled || uncertain || invalid} onClick={() => void send()}>
          <Send className="h-4 w-4" aria-hidden="true" />{viewOnce ? "Send view once" : items.some(i => i.outcome === "failed") ? "Retry remaining" : `Send ${items.length === 1 ? "attachment" : items.length + " attachments"}`}
        </Button>
      </div>
    </DialogContent>
  </Dialog>;
}
