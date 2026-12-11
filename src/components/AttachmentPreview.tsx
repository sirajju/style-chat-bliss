import { useEffect, useState } from "react";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Button } from "@/components/ui/button";
import { useAxios } from "@/hooks/use-axios";
import { inspectRaster, inspectMedia } from "@/lib/attachment-preview.mjs";

interface Props {
  chatId: string;
  messageId: string;
  attachment: { name: string; size: number };
  onClose: () => void;
  onDownload: () => void;
  returnFocus: HTMLElement | null;
}

export function AttachmentPreview({ chatId, messageId, attachment, onClose, onDownload, returnFocus }: Props) {
  const { fetch } = useAxios();
  const [url, setUrl] = useState("");
  const [mediaType, setMediaType] = useState("");
  const audio = /\.(webm|ogg|opus|m4a|mp4)$/i.test(attachment.name);
  const [error, setError] = useState("");
  useEffect(() => {
    const controller = new AbortController();
    let objectUrl = "";
    setUrl(""); setMediaType(""); setError("");
    const load = async () => {
      try {
        if (attachment.size <= 0 || attachment.size > 2 * 1024 * 1024) throw new Error("File exceeds the preview limit.");
        const result = await fetch("/chats/" + encodeURIComponent(chatId) + "/messages/" + encodeURIComponent(messageId) + "/attachment", {responseType: "blob", signal: controller.signal});
        if (controller.signal.aborted) return;
        if (result.status !== 200 || !(result.data instanceof Blob) || result.data.size !== attachment.size) throw new Error("Could not retrieve the complete attachment.");
        const bytes = new Uint8Array(await result.data.arrayBuffer());
        const mime = audio ? inspectMedia(bytes) : inspectRaster(bytes);
        if (controller.signal.aborted) return;
        if (!mime) throw new Error(audio ? "Unsupported media container or missing playable track. Download the original to try another player." : "This file is not a supported static image, or exceeds the preview dimensions.");
        objectUrl = URL.createObjectURL(result.data.slice(0, result.data.size, mime));
        setMediaType(mime); setUrl(objectUrl);
      } catch (e) {
        if (!controller.signal.aborted) setError(e instanceof Error ? e.message : "Preview unavailable.");
      }
    };
    void load();
    return () => { controller.abort(); if (objectUrl) URL.revokeObjectURL(objectUrl); };
  }, [chatId, messageId, attachment.size, audio, fetch]);

  return <Dialog open onOpenChange={open => {if (!open) onClose();}}>
    <DialogContent className="w-[calc(100%_-_2rem)] max-w-xl max-h-[90dvh] overflow-y-auto rounded-2xl" onCloseAutoFocus={event => {if (returnFocus?.isConnected) {event.preventDefault();returnFocus.focus();}}}>
      <DialogHeader><DialogTitle className="break-all pr-6">{attachment.name}</DialogTitle><DialogDescription>{audio ? "Media preview" : "Image preview"} · {Math.ceil(attachment.size/1024)} KiB</DialogDescription></DialogHeader>
      {error ? <p role="alert" className="text-sm text-muted-foreground">{error}</p> : url ? mediaType.startsWith("video/") ? <video controls playsInline preload="metadata" src={url} aria-label={attachment.name} onLoadedMetadata={event=>{const v=event.currentTarget;if(v.videoWidth>4096 || v.videoHeight>4096 || v.videoWidth*v.videoHeight>8_000_000){v.pause();setError("Video dimensions exceed the preview limit.");}}} onError={()=>setError("The browser could not play this video format.")} className="mx-auto max-h-[60dvh] w-full rounded-xl bg-black object-contain"/> : mediaType.startsWith("audio/") ? <audio controls preload="metadata" src={url} aria-label={attachment.name} onError={()=>setError("The browser could not play this audio format.")} className="w-full"/> : <img src={url} alt={attachment.name} onError={()=>setError("The browser could not decode this image.")} className="mx-auto max-h-[60dvh] max-w-full rounded-xl object-contain"/> : <p role="status" className="text-sm text-muted-foreground">Loading preview…</p>}
      <Button variant="outline" onClick={onDownload}>Download original</Button>
    </DialogContent>
  </Dialog>;
}
