import { useEffect, useMemo, useState } from "react";
import { ChevronLeft, ChevronRight, FileText, Film, Image as ImageIcon, Mic, Search, X } from "lucide-react";
import { Dialog, DialogContent, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import {
  buildGalleryItems,
  filterGalleryItems,
  paginateGallery,
  type GalleryItem,
  type GalleryMediaType,
  type GallerySourceMessage,
} from "@/lib/media-gallery";
import { formatDuration, formatSize } from "@/lib/media";

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  messages: GallerySourceMessage[];
  onSelectMessage?: (messageId: string) => void;
  title?: string;
}

const TABS: { id: GalleryMediaType; label: string }[] = [
  { id: "all", label: "All" },
  { id: "image", label: "Photos" },
  { id: "video", label: "Videos" },
  { id: "audio", label: "Audio" },
  { id: "document", label: "Files" },
];

const iconFor = (type: GalleryItem["type"]) => {
  if (type === "image") return ImageIcon;
  if (type === "video") return Film;
  if (type === "audio") return Mic;
  return FileText;
};

const formatDay = (sec: number) => {
  if (!sec) return "";
  try {
    return new Date(sec * 1000).toLocaleDateString(undefined, { year: "numeric", month: "short", day: "numeric" });
  } catch {
    return "";
  }
};

/** P2.5 — Searchable, filterable, paginated media gallery (excludes view-once & deleted). */
export function MediaGalleryDialog({ open, onOpenChange, messages, onSelectMessage, title = "Media gallery" }: Props) {
  const [type, setType] = useState<GalleryMediaType>("all");
  const [query, setQuery] = useState("");
  const [fromDate, setFromDate] = useState("");
  const [toDate, setToDate] = useState("");
  const [page, setPage] = useState(1);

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

  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent className="flex max-h-[85vh] w-[min(42rem,calc(100vw-1.5rem))] flex-col gap-3 overflow-hidden p-4">
        <DialogHeader className="space-y-0">
          <DialogTitle className="text-base">{title}</DialogTitle>
        </DialogHeader>
        <div className="flex flex-wrap items-center gap-1.5" role="tablist" aria-label="Media type">
          {TABS.map(t => (
            <button
              key={t.id}
              type="button"
              role="tab"
              aria-selected={type === t.id}
              onClick={() => setType(t.id)}
              className={`rounded-full px-3 py-1 text-xs font-medium ${type === t.id ? "bg-emerald-600 text-white" : "bg-muted text-muted-foreground hover:text-foreground"}`}
            >
              {t.label}
            </button>
          ))}
        </div>
        <div className="grid gap-2 sm:grid-cols-[minmax(0,1fr)_auto_auto]">
          <div className="relative">
            <Search className="pointer-events-none absolute left-2.5 top-1/2 h-3.5 w-3.5 -translate-y-1/2 text-muted-foreground" />
            <Input
              value={query}
              onChange={e => setQuery(e.target.value)}
              placeholder="Search file name or caption"
              aria-label="Search media"
              className="h-8 pl-8 text-xs"
            />
          </div>
          <Input
            type="date"
            value={fromDate}
            onChange={e => setFromDate(e.target.value)}
            aria-label="From date"
            className="h-8 text-xs"
          />
          <Input
            type="date"
            value={toDate}
            onChange={e => setToDate(e.target.value)}
            aria-label="To date"
            className="h-8 text-xs"
          />
        </div>
        <div className="flex items-center justify-between text-xs text-muted-foreground">
          <span>{filtered.length} item{filtered.length === 1 ? "" : "s"} (view-once excluded)</span>
          {hasFilters && (
            <button type="button" onClick={clearFilters} className="inline-flex items-center gap-1 text-emerald-700 hover:underline dark:text-emerald-300">
              <X className="h-3 w-3" /> Clear filters
            </button>
          )}
        </div>
        <div className="min-h-0 flex-1 overflow-y-auto pr-1">
          {paged.items.length === 0 ? (
            <div className="grid place-items-center rounded-lg border border-dashed border-border p-8 text-center text-sm text-muted-foreground">
              {hasFilters ? "No media matches these filters." : "No shared media in the loaded history."}
            </div>
          ) : (
            <div className="divide-y divide-border rounded-lg border border-border">
              {paged.items.map(item => {
                const Icon = iconFor(item.type);
                const meta = [
                  item.size ? formatSize(item.size) : "",
                  item.duration ? formatDuration(item.duration) : "",
                  formatDay(item.sentAt),
                ].filter(Boolean).join(" · ");
                return (
                  <button
                    key={item.messageId}
                    type="button"
                    onClick={() => {
                      onSelectMessage?.(item.messageId);
                      onOpenChange(false);
                    }}
                    className="flex w-full items-center gap-3 px-3 py-2.5 text-left hover:bg-muted focus-visible:outline focus-visible:outline-2"
                  >
                    <span className="grid h-9 w-9 shrink-0 place-items-center rounded-lg bg-muted text-muted-foreground">
                      <Icon className="h-4 w-4" />
                    </span>
                    <span className="min-w-0 flex-1">
                      <span className="block truncate text-sm font-medium">{item.name}</span>
                      {item.caption && <span className="block truncate text-xs text-muted-foreground">{item.caption}</span>}
                      {meta && <span className="block truncate text-[11px] text-muted-foreground">{meta}</span>}
                    </span>
                  </button>
                );
              })}
            </div>
          )}
        </div>
        {paged.totalPages > 1 && (
          <div className="flex items-center justify-between border-t border-border pt-2">
            <Button type="button" variant="ghost" size="sm" disabled={paged.page <= 1} onClick={() => setPage(p => Math.max(1, p - 1))}>
              <ChevronLeft className="mr-1 h-4 w-4" /> Previous
            </Button>
            <span className="text-xs tabular-nums text-muted-foreground">Page {paged.page} of {paged.totalPages}</span>
            <Button type="button" variant="ghost" size="sm" disabled={paged.page >= paged.totalPages} onClick={() => setPage(p => Math.min(paged.totalPages, p + 1))}>
              Next <ChevronRight className="ml-1 h-4 w-4" />
            </Button>
          </div>
        )}
      </DialogContent>
    </Dialog>
  );
}
