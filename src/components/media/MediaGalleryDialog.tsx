import { useEffect, useMemo, useState } from "react";
import { FileText, Mic, Search, X, ChevronLeft, ChevronRight } from "lucide-react";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import {
  buildGalleryItems,
  filterGalleryItems,
  paginateGallery,
  type GalleryItem,
  type GalleryMediaType,
} from "@/lib/media-gallery";
import { formatDuration, formatSize } from "@/lib/media";
import { galleryPreviewPlan } from "@/lib/media-presentation";
import { useMediaSrc } from "@/lib/e2ee-files";
import { LoadingMediaImage } from "./LoadingMediaImage";
import { jumpToMessage } from "@/components/StarredMessages";
import type { Message } from "@/pages/Index";

interface Props {
  chatId: string;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  messages: Message[];
  /** Called only for visual items (photo/video) that MediaViewer supports. */
  onOpenVisual?: (messageId: string) => void;
  title?: string;
}

const TABS: { id: GalleryMediaType; label: string }[] = [
  { id: "all", label: "All" },
  { id: "image", label: "Photos" },
  { id: "video", label: "Videos" },
  { id: "audio", label: "Audio" },
  { id: "document", label: "Files" },
];

const formatDay = (sec: number) => {
  if (!sec) return "";
  try {
    return new Date(sec * 1000).toLocaleDateString(undefined, { year: "numeric", month: "short", day: "numeric" });
  } catch {
    return "";
  }
};

function VisualThumb({ chatId, messageId, att }: { chatId: string; messageId: string; att: NonNullable<Message["attachment"]> }) {
  const plan = galleryPreviewPlan(att, true);
  const src = useMediaSrc(chatId, messageId, att, plan.thumb, plan.enabled);
  return (
    <span className="relative block h-11 w-11 shrink-0 overflow-hidden rounded-lg bg-muted">
      <LoadingMediaImage
        src={src}
        preview={att.placeholder}
        alt=""
        thumbnailOnly
        expected={plan.enabled}
        video={plan.video}
        fit="cover"
        lazy
        compact
      />
    </span>
  );
}

function GalleryThumb({ chatId, message, type }: { chatId: string; message?: Message; type: GalleryItem["type"] }) {
  const att = message?.attachment;
  if ((type === "image" || type === "video") && message && att) {
    return <VisualThumb chatId={chatId} messageId={message.id} att={att} />;
  }
  const Icon = type === "audio" ? Mic : FileText;
  return (
    <span className="grid h-11 w-11 shrink-0 place-items-center rounded-lg bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]">
      <Icon className="h-5 w-5" />
    </span>
  );
}

/** P2.5 — Searchable, filterable, paginated media gallery matching Bliss dialog standards. */
export function MediaGalleryDialog({ chatId, open, onOpenChange, messages, onOpenVisual, title = "Media gallery" }: Props) {
  const [type, setType] = useState<GalleryMediaType>("all");
  const [query, setQuery] = useState("");
  const [fromDate, setFromDate] = useState("");
  const [toDate, setToDate] = useState("");
  const [page, setPage] = useState(1);

  const byId = useMemo(() => new Map(messages.map(m => [m.id, m])), [messages]);
  const allItems = useMemo(() => buildGalleryItems(messages), [messages]);
  const filtered = useMemo(
    () => filterGalleryItems(allItems, { type, query, fromDate, toDate }),
    [allItems, type, query, fromDate, toDate],
  );
  const paged = useMemo(() => paginateGallery(filtered, page, 24), [filtered, page]);

  useEffect(() => {
    setPage(1);
  }, [type, query, fromDate, toDate, open]);

  const hasFilters = type !== "all" || !!query.trim() || !!fromDate || !!toDate;
  const clearFilters = () => {
    setType("all");
    setQuery("");
    setFromDate("");
    setToDate("");
    setPage(1);
  };

  const handleSelect = (item: GalleryItem) => {
    onOpenChange(false);
    if ((item.type === "image" || item.type === "video") && onOpenVisual) {
      onOpenVisual(item.messageId);
    } else {
      jumpToMessage(item.messageId);
    }
  };

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[90dvh] w-[min(42rem,calc(100vw-1.5rem))] flex-col gap-0 overflow-hidden rounded-[28px] p-0">
        <DialogHeader className="shrink-0 border-b border-border px-5 py-4 pr-12 text-left">
          <DialogTitle>{title}</DialogTitle>
          <DialogDescription>Browse shared photos, videos, audio and files from loaded history.</DialogDescription>
        </DialogHeader>
        <div className="shrink-0 space-y-3 border-b border-border px-5 py-3">
          <div className="flex flex-wrap items-center gap-1.5" role="tablist" aria-label="Media type">
            {TABS.map(t => (
              <button
                key={t.id}
                type="button"
                role="tab"
                aria-selected={type === t.id}
                onClick={() => setType(t.id)}
                className={`bliss-row-focus min-h-9 rounded-full px-3.5 text-sm font-medium transition-colors ${type === t.id ? "bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]" : "bg-muted text-muted-foreground hover:text-foreground"}`}
              >
                {t.label}
              </button>
            ))}
          </div>
          <div className="grid gap-2 sm:grid-cols-[minmax(0,1fr)_auto_auto]">
            <div className="relative">
              <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground" />
              <Input
                value={query}
                onChange={e => setQuery(e.target.value)}
                placeholder="Search file name or caption"
                aria-label="Search media"
                className="h-10 pl-9 text-sm"
              />
            </div>
            <Input
              type="date"
              value={fromDate}
              onChange={e => setFromDate(e.target.value)}
              aria-label="From date"
              className="h-10 text-sm"
            />
            <Input
              type="date"
              value={toDate}
              onChange={e => setToDate(e.target.value)}
              aria-label="To date"
              className="h-10 text-sm"
            />
          </div>
          <div className="flex items-center justify-between text-xs text-muted-foreground">
            <span>{filtered.length} item{filtered.length === 1 ? "" : "s"} · View-once excluded</span>
            {hasFilters && (
              <button type="button" onClick={clearFilters} className="inline-flex min-h-8 items-center gap-1 font-medium text-foreground underline underline-offset-2">
                <X className="h-3.5 w-3.5" /> Clear filters
              </button>
            )}
          </div>
        </div>
        <div className="min-h-0 flex-1 overflow-y-auto px-5 py-3">
          {paged.items.length === 0 ? (
            <div className="grid place-items-center rounded-xl border border-dashed border-border p-10 text-center text-sm text-muted-foreground">
              {hasFilters ? "No media matches these filters." : "No shared media in the loaded history."}
            </div>
          ) : (
            <div className="divide-y divide-border rounded-xl border border-border">
              {paged.items.map(item => {
                const meta = [
                  item.size ? formatSize(item.size) : "",
                  item.duration ? formatDuration(item.duration) : "",
                  formatDay(item.sentAt),
                  item.type === "audio" || item.type === "document" ? "Jump to message" : "Preview",
                ].filter(Boolean).join(" · ");
                return (
                  <button
                    key={item.messageId}
                    type="button"
                    onClick={() => handleSelect(item)}
                    className="bliss-row-focus flex w-full items-center gap-3 px-3 py-2.5 text-left transition-colors hover:bg-muted"
                  >
                    <GalleryThumb chatId={chatId} message={byId.get(item.messageId)} type={item.type} />
                    <span className="min-w-0 flex-1">
                      <span className="block truncate text-sm font-medium text-foreground">{item.name}</span>
                      {item.caption && <span className="block truncate text-xs text-muted-foreground">{item.caption}</span>}
                      {meta && <span className="block truncate text-xs text-muted-foreground">{meta}</span>}
                    </span>
                  </button>
                );
              })}
            </div>
          )}
        </div>
        {paged.totalPages > 1 && (
          <div className="flex shrink-0 items-center justify-between border-t border-border px-5 py-3">
            <Button type="button" variant="outline" size="sm" className="min-h-10" disabled={paged.page <= 1} onClick={() => setPage(p => Math.max(1, p - 1))}>
              <ChevronLeft className="mr-1 h-4 w-4" /> Previous
            </Button>
            <span className="text-xs tabular-nums text-muted-foreground">Page {paged.page} of {paged.totalPages}</span>
            <Button type="button" variant="outline" size="sm" className="min-h-10" disabled={paged.page >= paged.totalPages} onClick={() => setPage(p => Math.min(paged.totalPages, p + 1))}>
              Next <ChevronRight className="ml-1 h-4 w-4" />
            </Button>
          </div>
        )}
      </DialogContent>
    </Dialog>
  );
}
