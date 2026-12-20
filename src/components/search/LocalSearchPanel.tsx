import { useEffect, useState } from "react";
import { Lock, Search, Trash2 } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { OPEN_CHAT } from "@/lib/cards";
import { jumpToMessage } from "@/components/StarredMessages";
import {
  clearSearchIndex,
  getSearchIndexCount,
  runLocalEncryptedSearch,
  type SearchHit,
} from "@/lib/local-search";

const formatDay = (sec: number) => {
  if (!sec) return "";
  try {
    return new Date(sec * 1000).toLocaleDateString(undefined, { year: "numeric", month: "short", day: "numeric" });
  } catch {
    return "";
  }
};

/** P3.2 — On-device encrypted message search panel inside Settings → Chats → Local search. */
export function LocalSearchPanel({ ownerId, onNavigate }: { ownerId: string; onNavigate?: () => void }) {
  const [query, setQuery] = useState("");
  const [hits, setHits] = useState<SearchHit[]>([]);
  const [indexedCount, setIndexedCount] = useState<number | null>(null);
  const [searching, setSearching] = useState(false);
  const [confirmClear, setConfirmClear] = useState(false);

  useEffect(() => {
    void getSearchIndexCount(ownerId).then(setIndexedCount);
  }, [ownerId]);

  useEffect(() => {
    const q = query.trim();
    if (!q) {
      setHits([]);
      setSearching(false);
      return;
    }
    let cancelled = false;
    setSearching(true);
    const t = window.setTimeout(() => {
      void runLocalEncryptedSearch(ownerId, q).then(result => {
        if (!cancelled) {
          setHits(result);
          setSearching(false);
        }
      });
    }, 180);
    return () => {
      cancelled = true;
      window.clearTimeout(t);
    };
  }, [ownerId, query]);

  const clear = async () => {
    await clearSearchIndex(ownerId);
    setIndexedCount(0);
    setHits([]);
    setConfirmClear(false);
  };

  const openHit = (hit: SearchHit) => {
    onNavigate?.();
    window.dispatchEvent(new CustomEvent(OPEN_CHAT, { detail: { id: hit.chatId } }));
    window.setTimeout(() => jumpToMessage(hit.messageId), 200);
  };

  return (
    <div className="space-y-4">
      <div className="flex items-start gap-3 rounded-xl border border-border bg-muted/40 p-3">
        <Lock className="mt-0.5 h-5 w-5 shrink-0 text-[var(--bliss-selected-text)]" />
        <div className="min-w-0 flex-1 text-sm">
          <p className="font-medium text-foreground">Encrypted on this device</p>
          <p className="text-xs text-muted-foreground">
            Searches messages decrypted on this browser using AES-256-GCM. Queries never leave your device. View-once and deleted messages are excluded.
          </p>
        </div>
      </div>

      <div className="relative">
        <Search className="pointer-events-none absolute left-3 top-1/2 h-4 w-4 -translate-y-1/2 text-muted-foreground" />
        <Input
          value={query}
          onChange={e => setQuery(e.target.value)}
          placeholder="Search decrypted messages…"
          aria-label="Search local encrypted index"
          className="h-11 pl-9"
        />
      </div>

      <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
        <span>{indexedCount === null ? "Checking index…" : `${indexedCount} message${indexedCount === 1 ? "" : "s"} indexed`}</span>
        {indexedCount !== null && indexedCount > 0 && !confirmClear && (
          <Button type="button" variant="ghost" size="sm" className="min-h-8 text-destructive hover:text-destructive" onClick={() => setConfirmClear(true)}>
            <Trash2 className="mr-1 h-3.5 w-3.5" /> Clear index
          </Button>
        )}
      </div>

      {confirmClear && (
        <div className="flex flex-wrap items-center justify-between gap-2 rounded-xl border border-destructive/40 bg-destructive/5 p-3">
          <p className="text-sm text-foreground">Clear the local search index on this device? Your messages are not deleted.</p>
          <div className="flex gap-2">
            <Button type="button" variant="outline" size="sm" className="min-h-9" onClick={() => setConfirmClear(false)}>Cancel</Button>
            <Button type="button" variant="destructive" size="sm" className="bliss-danger-button min-h-9" onClick={() => void clear()}>Clear index</Button>
          </div>
        </div>
      )}

      <div className="max-h-72 space-y-1 overflow-y-auto">
        {searching && <p className="p-4 text-center text-sm text-muted-foreground">Searching encrypted index…</p>}
        {!searching && query.trim() && hits.length === 0 && (
          <p className="rounded-xl border border-dashed border-border p-6 text-center text-sm text-muted-foreground">
            No matches found in the indexed history. Open older chats to index them on this device.
          </p>
        )}
        {!searching && hits.map(hit => (
          <button
            key={`${hit.chatId}:${hit.messageId}`}
            type="button"
            onClick={() => openHit(hit)}
            className="bliss-row-focus flex w-full flex-col gap-0.5 rounded-xl border border-border p-3 text-left transition-colors hover:bg-muted"
          >
            <span className="line-clamp-2 text-sm text-foreground">{hit.snippet}</span>
            <span className="text-xs text-muted-foreground">{formatDay(hit.sentAt)}</span>
          </button>
        ))}
      </div>
    </div>
  );
}
