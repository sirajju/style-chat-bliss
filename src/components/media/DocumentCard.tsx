import { Download, FileArchive, FileAudio, FileCode, FileImage, FileSpreadsheet, FileText, FileVideo, File } from "lucide-react";
import { Attachment, formatSize } from "@/lib/media";
import type { Message } from "@/pages/Index";
import { MessageMetadata } from "../MessageMetadata";

const ICONS: [RegExp, typeof File, string][] = [
  [/\.(pdf)$/i, FileText, "bg-red-500"],
  [/\.(docx?|odt|rtf|txt|md)$/i, FileText, "bg-blue-500"],
  [/\.(xlsx?|ods|csv)$/i, FileSpreadsheet, "bg-green-600"],
  [/\.(pptx?|odp|key)$/i, FileText, "bg-orange-500"],
  [/\.(zip|rar|7z|tar|gz|bz2|xz)$/i, FileArchive, "bg-amber-600"],
  [/\.(mp3|wav|flac|m4a|aac|ogg|opus)$/i, FileAudio, "bg-pink-500"],
  [/\.(mp4|mov|mkv|webm|avi)$/i, FileVideo, "bg-purple-500"],
  [/\.(png|jpe?g|gif|webp|heic|svg|bmp)$/i, FileImage, "bg-teal-500"],
  [/\.(js|ts|tsx|go|py|json|html|css|sh|java|c|cpp|rs)$/i, FileCode, "bg-slate-600"],
];

/** File that is not shown inline: type icon, name, size, download. */
export function DocumentCard({ attachment, isOwn, message, onDownload }: { attachment: Attachment; isOwn: boolean; message: Message; onDownload: () => void }) {
  const [, Icon, color] = ICONS.find(([re]) => re.test(attachment.name)) ?? [/./, File, "bg-gray-500"];
  const ext = attachment.name.includes(".") ? attachment.name.split(".").pop()!.toUpperCase().slice(0, 6) : "FILE";
  return (
    <div data-message-body className={`relative grid w-72 max-w-full min-w-0 grid-cols-[auto_minmax(0,1fr)_auto] items-center gap-x-1.5 rounded-xl p-2 ${isOwn ? "bliss-own-inset" : "bg-muted/70"}`}>
      <button type="button" data-reply-swipe-tap onClick={onDownload} aria-label={`Download ${attachment.name}`}
        className={`absolute inset-0 rounded-xl ${isOwn ? "bliss-own-hover" : "hover:bg-foreground/5"} focus-visible:outline focus-visible:outline-2`} />
      <span className={`pointer-events-none relative row-span-2 grid h-10 w-8 sm:h-11 sm:w-10 shrink-0 place-items-center self-center rounded-lg text-white ${color}`}><Icon className="h-5 w-5" /></span>
      <span data-message-content className="pointer-events-none relative min-w-0 truncate text-sm font-medium" title={attachment.name}>{attachment.name}</span>
      <Download className="pointer-events-none relative h-4 w-4 shrink-0" aria-hidden="true" />
      <span className={`pointer-events-none relative col-span-2 flex min-w-0 flex-wrap items-center justify-between gap-x-1.5 text-xs ${isOwn ? "bliss-own-muted" : "text-muted-foreground"}`}>
        <span data-message-detail>{ext} · {formatSize(attachment.size)}</span>
        <MessageMetadata message={message} className="ml-auto" />
      </span>
    </div>
  );
}
