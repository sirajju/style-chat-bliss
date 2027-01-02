
import { Search, X, ArrowLeftRight } from "lucide-react";
import { Input } from "@/components/ui/input";
import { Button } from "@/components/ui/button";
import type { ReactNode } from "react";
import { readyLoad, type LoadState } from "@/lib/chat-load-state";

interface SidebarHeaderProps {
  searchQuery: string;
  onSearchChange: (query: string) => void;
  chatCount: number | null;
  chatLoad?: LoadState;
  /** chatCount counts search matches rather than all chats. */
  searching?: boolean;
  /** Extra header buttons (starred messages). */
  actions?: ReactNode;
  secondaryAction?: ReactNode;
  onQuickSwitch?: (origin: HTMLElement) => void;
}

export const SidebarHeader = ({ 
  searchQuery, 
  onSearchChange, 
  chatCount,
  chatLoad = readyLoad,
  searching,
  actions,
  secondaryAction,
  onQuickSwitch
}: SidebarHeaderProps) => {
  return (
    <div className="px-4 pb-3 pt-4">
      <div className="flex items-center justify-between gap-2 mb-3">
        <div className="min-w-0">
            <h1 className="text-2xl font-bold tracking-tight text-foreground">Bliss</h1>
            <p className="truncate text-xs text-muted-foreground font-medium">{chatCount === null ? (chatLoad.pending && !chatLoad.failed ? 'Loading chats…' : 'Chats unavailable') : searching ? `${chatCount} ${chatCount === 1 ? 'match' : 'matches'}` : chatCount ? `${chatCount} ${chatCount === 1 ? 'chat' : 'chats'}` : 'Welcome'}{chatLoad.failed && chatCount !== null && <span className="block text-xs">Couldn’t refresh</span>}</p>
        </div>
        <div className="flex shrink-0 items-center gap-0.5">
          {actions}
          {secondaryAction}
        </div>
      </div>
      
      {/* Search Bar */}
      <div className="flex items-center gap-2"><div className="relative min-w-0 flex-1">
        <Search className="absolute left-3 top-1/2 transform -translate-y-1/2 h-4 w-4 text-muted-foreground" />
        <Input
          aria-label="Search conversations"
          placeholder="Search conversations"
          onKeyDown={event => {
            if (event.key === "Escape") onSearchChange("");
          }}
          value={searchQuery}
          onChange={(e) => onSearchChange(e.target.value)}
          className="h-11 rounded-full border-transparent bg-muted pl-10 pr-10 text-sm transition-colors focus-visible:ring-2 focus-visible:ring-ring focus-visible:ring-offset-0 placeholder:text-muted-foreground"
        />
        {searchQuery && (
          <Button aria-label="Clear search" variant="ghost" size="icon"
            className="absolute right-0.5 top-0.5 rounded-full text-muted-foreground"
            onClick={() => onSearchChange("")}>
            <X className="h-4 w-4" />
          </Button>
        )}
      </div>
        {onQuickSwitch && <Button type="button" variant="outline" size="icon" className="h-11 w-11 shrink-0 rounded-full bg-card"
          data-quick-chat-trigger aria-label="Switch conversation" aria-keyshortcuts="Control+K Meta+K" title="Switch conversation (Ctrl/⌘+K)"
          onClick={event => onQuickSwitch(event.currentTarget)}><ArrowLeftRight className="h-5 w-5" aria-hidden="true" /></Button>}
      </div>
    </div>
  );
};
