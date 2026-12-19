
import { ThemeToggle } from "@/components/ThemeToggle";
import { Search, Plus, X, ArrowLeftRight } from "lucide-react";
import { BlissMark } from "./BlissLogo";
import { Input } from "@/components/ui/input";
import { Button } from "@/components/ui/button";
import { ActivePanel } from "@/pages/Index";
import type { ReactNode } from "react";
import { readyLoad, type LoadState } from "@/lib/chat-load-state";

interface SidebarHeaderProps {
  searchQuery: string;
  onSearchChange: (query: string) => void;
  chatCount: number | null;
  chatLoad?: LoadState;
  /** chatCount counts search matches rather than all chats. */
  searching?: boolean;
  activePanel: ActivePanel;
  onPanelChange: (panel: ActivePanel) => void;
  /** Extra header buttons (starred messages). */
  actions?: ReactNode;
  onQuickSwitch?: (origin: HTMLElement) => void;
}

export const SidebarHeader = ({ 
  searchQuery, 
  onSearchChange, 
  chatCount,
  chatLoad = readyLoad,
  searching,
  activePanel, 
  onPanelChange,
  actions,
  onQuickSwitch
}: SidebarHeaderProps) => {
  return (
    <div className="p-3 sm:p-4 border-b border-border bg-sidebar">
      <div className="flex items-center justify-between mb-4">
        <div className="flex items-center gap-3">
          <BlissMark className="h-10 w-10 shrink-0" />
          <div>
            <h1 className="font-semibold text-xl text-foreground tracking-tight">Bliss</h1>
            <p className="text-sm text-muted-foreground font-medium">{chatCount === null ? (chatLoad.pending && !chatLoad.failed ? 'Loading chats…' : 'Chats unavailable') : searching ? `${chatCount} ${chatCount === 1 ? 'match' : 'matches'}` : chatCount ? `${chatCount} ${chatCount === 1 ? 'chat' : 'chats'}` : 'Welcome'}{chatLoad.failed && chatCount !== null && <span className="block text-xs">Couldn’t refresh</span>}</p>
          </div>
        </div>
        <div className="flex items-center gap-1">
          <Button 
            size="icon" aria-label="New conversation" 
            variant="ghost" 
            className={`h-10 w-10 rounded-lg transition-all duration-200 ${
              activePanel === 'new-chat' 
                ? 'bg-emerald-200/80 text-emerald-700' 
                : 'hover:bg-accent text-muted-foreground'
            }`}
            onClick={() => onPanelChange('new-chat')}
          >
            <Plus className="h-4 w-4" />
          </Button>
          {actions}
          <ThemeToggle />
        </div>
      </div>
      
      {/* Search Bar */}
      <div className="flex items-center gap-2"><div className="relative min-w-0 flex-1">
        <Search className="absolute left-3 top-1/2 transform -translate-y-1/2 h-4 w-4 text-gray-400" />
        <Input
          aria-label="Search conversations"
          placeholder="Search names or latest messages"
          onKeyDown={event => {
            if (event.key === "Escape") onSearchChange("");
          }}
          value={searchQuery}
          onChange={(e) => onSearchChange(e.target.value)}
          className="pl-10 pr-10 py-3 bg-background border border-border focus-visible:ring-2 focus-visible:ring-ring transition-colors rounded-xl text-sm placeholder:text-muted-foreground"
        />
        {searchQuery && (
          <Button aria-label="Clear search" variant="ghost" size="icon"
            className="absolute right-0 top-0 rounded-xl text-muted-foreground"
            onClick={() => onSearchChange("")}>
            <X className="h-4 w-4" />
          </Button>
        )}
      </div>
        {onQuickSwitch && <Button type="button" variant="outline" size="icon" className="h-11 w-11 shrink-0 rounded-xl"
          data-quick-chat-trigger aria-label="Switch conversation" aria-keyshortcuts="Control+K Meta+K" title="Switch conversation (Ctrl/⌘+K)"
          onClick={event => onQuickSwitch(event.currentTarget)}><ArrowLeftRight className="h-5 w-5" aria-hidden="true" /></Button>}
      </div>
    </div>
  );
};
