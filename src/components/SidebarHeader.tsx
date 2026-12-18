
import { ThemeToggle } from "@/components/ThemeToggle";
import { Search, MessageCircle, Plus, X } from "lucide-react";
import { Input } from "@/components/ui/input";
import { Button } from "@/components/ui/button";
import { ActivePanel } from "@/pages/Index";
import type { ReactNode } from "react";

interface SidebarHeaderProps {
  searchQuery: string;
  onSearchChange: (query: string) => void;
  chatCount: number;
  activePanel: ActivePanel;
  onPanelChange: (panel: ActivePanel) => void;
  /** Extra header buttons (starred messages). */
  actions?: ReactNode;
}

export const SidebarHeader = ({ 
  searchQuery, 
  onSearchChange, 
  chatCount, 
  activePanel, 
  onPanelChange,
  actions
}: SidebarHeaderProps) => {
  return (
    <div className="p-4 pb-4 bg-gradient-to-br from-emerald-50 via-teal-50 to-cyan-50 dark:from-emerald-950/40 dark:via-teal-950/40 dark:to-cyan-950/40 border-b border-emerald-100/50 dark:border-emerald-900/50">
      <div className="flex items-center justify-between mb-4">
        <div className="flex items-center gap-3">
          <div className="relative">
            <div className="w-10 h-10 bg-gradient-to-br from-emerald-500 to-teal-600 rounded-xl flex items-center justify-center shadow-lg shadow-emerald-500/25">
              <MessageCircle className="h-5 w-5 text-white" />
            </div>
          </div>
          <div>
            <h1 className="font-bold text-xl text-gray-900 dark:text-foreground tracking-tight">Whatsapp</h1>
            <p className="text-xs text-gray-600 dark:text-muted-foreground font-medium">{chatCount} {chatCount === 1 ? 'chat' : 'chats'}</p>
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
      <div className="relative">
        <Search className="absolute left-3 top-1/2 transform -translate-y-1/2 h-4 w-4 text-gray-400" />
        <Input
          aria-label="Search conversations"
          placeholder="Search names or latest messages"
          onKeyDown={event => {
            if (event.key === "Escape") onSearchChange("");
          }}
          value={searchQuery}
          onChange={(e) => onSearchChange(e.target.value)}
          className="pl-10 pr-10 py-3 bg-white/90 dark:bg-background/90 border-0 focus:bg-white dark:focus:bg-background focus:ring-2 focus:ring-emerald-200 transition-all duration-200 rounded-xl shadow-sm text-sm placeholder:text-muted-foreground"
        />
        {searchQuery && (
          <Button aria-label="Clear search" variant="ghost" size="icon"
            className="absolute right-0 top-0 rounded-xl text-muted-foreground"
            onClick={() => onSearchChange("")}>
            <X className="h-4 w-4" />
          </Button>
        )}
      </div>
    </div>
  );
};
