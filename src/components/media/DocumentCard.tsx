import { Download, FileArchive, FileAudio, FileCode, FileImage, FileSpreadsheet, FileText, FileVideo, File } from "lucide-react";
import { Attachment, formatSize } from "@/lib/media";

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
export function DocumentCard({ attachment, isOwn, onDownload }: { attachment: Attachment; isOwn: boolean; onDownload: () => void }) {
  const [, Icon, color] = ICONS.find(([re]) => re.test(attachment.name)) ?? [/./, File, "bg-gray-500"];
  const ext = attachment.name.includes(".") ? attachment.name.split(".").pop()!.toUpperCase().slice(0, 6) : "FILE";
  return (
    <button type="button" onClick={onDownload} aria-label={`Download ${attachment.name}`}
      className={`flex w-64 max-w-full min-w-0 items-center gap-3 rounded-xl p-2.5 text-left ${isOwn ? "bg-white/15 hover:bg-white/20" : "bg-muted/70 hover:bg-muted"} focus-visible:outline focus-visible:outline-2`}>
      <span className={`grid h-11 w-10 shrink-0 place-items-center rounded-lg text-white ${color}`}><Icon className="h-5 w-5" /></span>
      <span className="min-w-0 flex-1">
        <span className="block truncate text-sm font-medium">{attachment.name}</span>
        <span className={`block text-xs ${isOwn ? "text-emerald-100" : "text-muted-foreground"}`}>{ext} · {formatSize(attachment.size)}</span>
      </span>
      <Download className="h-4 w-4 shrink-0" aria-hidden="true" />
    </button>
  );
}
