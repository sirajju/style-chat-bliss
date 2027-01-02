import { useEffect, useRef, useState } from "react";
import { ArrowLeft, Search } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogHeader, DialogTitle, DialogTrigger } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { useAxios } from "@/hooks/use-axios";
import type { Chat, Message } from "@/pages/Index";

interface SearchProps {
  chat: Chat;
  previewMessages?: Message[];
}

interface Hit {
  id: string;
  text: string;
  filename?: string;
  timestamp: number | string;
  isOwn: boolean;
}

function Highlight({ text, term }: { text: string; term: string }) {
  const start = text.toLowerCase().indexOf(term.toLowerCase());
  if (start < 0 || !term) return <>{text}</>;
  const end = start + term.length;
  return (
    <>
      {text.slice(0, start)}
      <mark className="rounded-sm bg-amber-200 text-slate-950">{text.slice(start, end)}</mark>
      {text.slice(end)}
    </>
  );
}

function SearchPanel({ chat, previewMessages }: SearchProps) {
  const { fetch } = useAxios();
  const [query, setQuery] = useState("");
  const [hits, setHits] = useState<Hit[]>([]);
  const [more, setMore] = useState(false);
  const [context, setContext] = useState<{ target: string; rows: Hit[] } | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const pending = useRef<AbortController | null>(null);
  const results = useRef<HTMLDivElement>(null);
  const position = useRef(0);
  const term = query.trim();

  useEffect(() => {
    if (context) {
      results.current?.querySelector("[aria-current=true]")?.scrollIntoView({ block: "center" });
    } else if (results.current) {
      results.current.scrollTop = position.current;
    }
  }, [context]);

  const search = async (before?: string, around?: string) => {
    pending.current?.abort();
    const controller = new AbortController();
    pending.current = controller;
    setBusy(true);
    setError("");
    let rows: Hit[];
    let hasMore = false;
    if (previewMessages) {
      const all = previewMessages.map(m => ({ ...m, filename: m.attachment?.name }));
      const index = all.findIndex(m => m.id === around);
      const matches = (value: string) => value.toLowerCase().includes(term.toLowerCase());
      rows = around ? all.slice(Math.max(0, index - 5), index + 6)
        : all.filter(m => matches(m.text) || matches(m.filename ?? "")).reverse();
    } else {
      const response = await fetch("/chats/" + encodeURIComponent(chat.id) + "/search", {
        method: "POST",
        signal: controller.signal,
        data: around ? { around } : { query: term, before },
      });
      if (controller.signal.aborted) return;
      if (response.status !== 200 || !Array.isArray(response.data?.hits)) {
        setBusy(false);
        setError(response.status === 404 ? "Message unavailable." : "Search failed. Please try again.");
        return;
      }
      rows = response.data.hits;
      hasMore = response.data.more;
    }
    if (around) {
      position.current = results.current?.scrollTop ?? 0;
      setContext({ target: around, rows });
    } else {
      setHits(previous => before ? [...previous, ...rows] : rows);
      setMore(hasMore);
    }
    setBusy(false);
  };

  useEffect(() => {
    setError("");
    setHits([]);
    setMore(false);
    setBusy(!!term);
    const timer = term ? window.setTimeout(() => search(), 300) : undefined;
    return () => {
      window.clearTimeout(timer);
      pending.current?.abort();
    };
  }, [term, chat.id]);

  const rows = context?.rows ?? hits;
  return (
    <>
      <DialogHeader>
        <DialogTitle className="truncate pr-7 text-left">Search in {chat.name}</DialogTitle>
      </DialogHeader>
      {context ? (
        <Button variant="ghost" className="justify-self-start" onClick={() => setContext(null)}>
          <ArrowLeft /> Back to results
        </Button>
      ) : (
        <Input type="search" autoFocus aria-label="Search messages" placeholder="Search messages and filenames"
          maxLength={256} value={query} onChange={event => setQuery(event.target.value)} />
      )}
      <div ref={results} className="min-h-0 space-y-1 overflow-y-auto overscroll-contain">
        {rows.map(hit => {
          const stamp = typeof hit.timestamp === "number" ? new Date(hit.timestamp * 1000).toLocaleString() : hit.timestamp;
          const content = (
            <>
              <span className="flex justify-between gap-2 text-xs text-muted-foreground">
                <span className="truncate font-semibold">{hit.isOwn ? "You" : chat.name}</span>
                <span className="shrink-0">{stamp}</span>
              </span>
              <span className="mt-1 block whitespace-pre-wrap text-sm [overflow-wrap:anywhere]"><Highlight text={hit.filename || hit.text} term={term} /></span>
            </>
          );
          return context ? (
            <div key={hit.id} aria-current={hit.id === context.target}
              className="rounded-xl p-3 aria-current:bg-teal-100 dark:aria-current:bg-teal-900">{content}</div>
          ) : (
            <button key={hit.id} disabled={busy} onClick={() => search(undefined, hit.id)}
              className="block w-full rounded-xl p-3 text-left hover:bg-accent focus-visible:bg-accent">{content}</button>
          );
        })}
        {more && !context && <Button variant="outline" className="w-full" disabled={busy}
          onClick={() => search(hits.at(-1)?.id)}>Older matches</Button>}
      </div>
      {!context && <div role="status" className="text-sm text-muted-foreground">
        {error || (busy ? "Searching…" : !term ? "" : !hits.length ? "No matching messages" : "Select a message to see it in context.")}
        {error && <Button variant="link" onClick={() => search()}>Retry</Button>}
      </div>}
    </>
  );
}

export function ConversationSearch(props: SearchProps) {
  return (
    <Dialog>
      <DialogTrigger asChild>
        <Button aria-label="Search in conversation" variant="ghost" size="icon" className="h-9 w-9">
          <Search />
        </Button>
      </DialogTrigger>
      <DialogContent aria-describedby={undefined} className="w-[94vw] max-h-[85dvh] grid-cols-1 grid-rows-[auto_auto_minmax(0,1fr)_auto] rounded-[28px] p-4">
        <SearchPanel {...props} />
      </DialogContent>
    </Dialog>
  );
}
