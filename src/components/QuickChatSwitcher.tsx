import { SelfChatBadge } from "./SelfChatBadge";
import { useEffect, useId, useMemo, useRef, useState } from "react";
import { Archive, Check, Pin, Search } from "lucide-react";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Input } from "@/components/ui/input";
import { findQuickChats, moveQuickChatIndex, resolveQuickChatIndex } from "@/lib/quick-chat-switcher";
import { canShowEmpty, type LoadState } from "@/lib/chat-load-state";
import type { Chat } from "@/pages/Index";

interface Props {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  chats: readonly Chat[];
  load: LoadState;
  selectedId?: string;
  onSelect: (id: string) => void;
  restoreFocus: () => void;
}

export function QuickChatSwitcher({ open, onOpenChange, chats, load, selectedId, onSelect, restoreFocus }: Props) {
  const search = useRef<HTMLInputElement>(null);
  return (
    <Dialog open={open} onOpenChange={onOpenChange}>
      <DialogContent data-bliss-dialog-purpose="quick-chat-switcher"
        className="flex max-h-[calc(100dvh-1.5rem)] w-[calc(100%-1.5rem)] max-w-md flex-col gap-3 overflow-hidden rounded-[28px] p-4 sm:p-5"
        closeClassName="right-2 top-2 grid h-11 w-11 place-items-center rounded-full hover:bg-accent"
        onOpenAutoFocus={event => { event.preventDefault(); search.current?.focus({ preventScroll: true }); }}
        onCloseAutoFocus={event => { event.preventDefault(); restoreFocus(); }}
        onEscapeKeyDown={event => { event.preventDefault(); event.stopPropagation(); onOpenChange(false); }}>
        <DialogHeader className="shrink-0 pr-9 text-left">
          <DialogTitle className="text-xl">Switch conversation</DialogTitle>
          <DialogDescription>Find a chat by name. Your drafts stay in their conversations.</DialogDescription>
        </DialogHeader>
        <QuickChatResults search={search} chats={chats} load={load} selectedId={selectedId} onSelect={onSelect} />
      </DialogContent>
    </Dialog>
  );
}

function QuickChatResults({ search, chats, load, selectedId, onSelect }: Pick<Props, "chats" | "load" | "selectedId" | "onSelect"> & { search: React.RefObject<HTMLInputElement> }) {
  const [query, setQuery] = useState("");
  const [activeId, setActiveId] = useState<string | null>(null);
  const results = useMemo(() => findQuickChats(chats, query), [chats, query]);
  const index = resolveQuickChatIndex(results, activeId);
  const active = results[index];
  const listId = useId();
  const optionId = (i: number) => listId + "-option-" + i;
  const list = useRef<HTMLDivElement>(null);
  useEffect(() => {
    // Keep the highlighted option in the list viewport, without scrolling the page.
    const row = list.current?.querySelector<HTMLElement>('[data-active="true"]');
    if (!row || !list.current) return;
    if (row.offsetTop < list.current.scrollTop) list.current.scrollTop = row.offsetTop;
    else if (row.offsetTop + row.offsetHeight > list.current.scrollTop + list.current.clientHeight)
      list.current.scrollTop = row.offsetTop + row.offsetHeight - list.current.clientHeight;
  }, [index, query, results]);
  const message = results.length
    ? `${results.length} ${results.length === 1 ? "conversation" : "conversations"}${load.failed ? " · Last loaded list" : ""}`
    : !canShowEmpty(load) ? load.failed ? "Chats unavailable. Retry from the chat list." : "Loading conversations…"
      : query.trim() ? "No matching conversations" : "No conversations yet";
  return (
    <>
      <div className="relative shrink-0">
        <Search aria-hidden="true" className="pointer-events-none absolute left-3 top-1/2 h-5 w-5 -translate-y-1/2 text-muted-foreground" />
        <Input ref={search} value={query} role="combobox" aria-label="Find a conversation" aria-controls={listId}
          aria-expanded="true" aria-autocomplete="list" aria-activedescendant={active ? optionId(index) : undefined}
          placeholder="Search conversation names" className="h-11 rounded-xl pl-10 text-base"
          onChange={event => { setQuery(event.target.value); setActiveId(null); }}
          onKeyDown={event => {
            if (event.nativeEvent.isComposing || event.keyCode === 229) return;
            if (event.key === "ArrowDown" || event.key === "ArrowUp") {
              event.preventDefault();
              setActiveId(results[moveQuickChatIndex(index, results.length, event.key === "ArrowDown" ? 1 : -1)]?.id ?? null);
            } else if (event.key === "Enter" && active && !event.repeat) {
              event.preventDefault(); onSelect(active.id);
            }
          }} />
      </div>
      <p role="status" className="px-1 text-sm text-muted-foreground">{message}</p>
      <div ref={list} id={listId} role="listbox" aria-label="Matching conversations" className="relative min-h-0 max-h-72 overflow-y-auto overscroll-contain rounded-xl">
        {results.map((chat, i) => (
          <div key={chat.id} id={optionId(i)} role="option" aria-selected={i === index} data-active={i === index}
            className={`flex min-h-14 cursor-pointer items-center gap-3 rounded-xl px-3 py-2 text-foreground ${i === index ? "bg-accent ring-1 ring-inset ring-ring" : "hover:bg-accent/60"}`}
            onMouseDown={event => event.preventDefault()} onClick={() => onSelect(chat.id)}>
            <Avatar className="h-10 w-10 shrink-0" aria-hidden="true">
              <AvatarImage src={chat.avatar} alt="" />
              <AvatarFallback name={chat.name}>{chat.name.trim().split(/\s+/).slice(0, 2).map(word => word[0]).join("").toUpperCase()}</AvatarFallback>
            </Avatar>
            <div className="min-w-0 flex-1">
              <div className="flex min-w-0 items-center gap-1.5 text-sm font-semibold"><span className="truncate">{chat.name}</span>{chat.self && <SelfChatBadge />}</div>
              <div className="flex flex-wrap items-center gap-x-2 text-xs text-muted-foreground">
                {chat.archived && <span className="inline-flex items-center gap-1"><Archive aria-hidden="true" className="h-3 w-3" />Archived</span>}
                {chat.pinned && <span className="inline-flex items-center gap-1"><Pin aria-hidden="true" className="h-3 w-3" />Pinned</span>}
                {chat.id === selectedId && <span className="inline-flex items-center gap-1"><Check aria-hidden="true" className="h-3 w-3" />Current chat</span>}
                {chat.blocked && <span>Blocked</span>}
              </div>
            </div>
            {!!(chat.unreadCount || chat.markedUnread) && <span className="shrink-0 rounded-full bg-primary px-2 py-1 text-xs font-medium text-primary-foreground">{chat.unreadCount ? `${chat.unreadCount} unread` : "Unread"}</span>}
          </div>
        ))}
      </div>
      <p className="hidden shrink-0 border-t border-border pt-2 text-xs text-muted-foreground sm:block">↑ ↓ Navigate · Enter Open · Esc Close</p>
    </>
  );
}
