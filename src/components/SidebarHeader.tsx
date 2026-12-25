
import { Avatar, AvatarImage, AvatarFallback } from "@/components/ui/avatar";
import { API_BASE } from "@/lib/api-base";
import { withAccount } from "@/lib/accounts";
import { useOwnProfile } from "@/hooks/use-own-profile";
import { useLocation } from "react-router-dom";
import { Search, X, ArrowLeftRight, Settings, UserRound } from "lucide-react";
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
  secondaryAction?: ReactNode;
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
  secondaryAction,
  onQuickSwitch
}: SidebarHeaderProps) => {
  const { profile } = useOwnProfile(useLocation().pathname === "/preview", true, activePanel === "chat");
  const avatar = profile?.avatar.startsWith("/profile/photos/") ? withAccount(API_BASE + profile.avatar) : profile?.avatar;
  const initials = profile?.name.trim().split(/\s+/).slice(0, 2).map(word => word[0]).join("").toUpperCase();
  return (
    <div className="p-3 sm:p-4 border-b border-border bg-sidebar">
      <div className="flex items-center justify-between gap-2 mb-3">
        <div className="flex min-w-0 items-center gap-2">
          <BlissMark className="h-10 w-10 shrink-0" />
          <div className="min-w-0">
            <h1 className="font-semibold text-xl text-foreground tracking-tight">Bliss</h1>
            <p className="truncate text-xs text-muted-foreground font-medium">{chatCount === null ? (chatLoad.pending && !chatLoad.failed ? 'Loading chats…' : 'Chats unavailable') : searching ? `${chatCount} ${chatCount === 1 ? 'match' : 'matches'}` : chatCount ? `${chatCount} ${chatCount === 1 ? 'chat' : 'chats'}` : 'Welcome'}{chatLoad.failed && chatCount !== null && <span className="block text-xs">Couldn’t refresh</span>}</p>
          </div>
        </div>
        <div className="flex shrink-0 items-center gap-0.5">
          {actions}
          <Button type="button" size="icon" variant="ghost" aria-label="Settings" title="Settings"
            aria-pressed={activePanel === "settings"}
            className={`h-10 w-10 rounded-xl ${activePanel === "settings" ? "bg-sidebar-accent text-foreground" : "text-muted-foreground"}`}
            onClick={() => onPanelChange("settings")}><Settings className="!h-5 !w-5" /></Button>
          <Button type="button" size="icon" variant="ghost" aria-label="Profile" title="Profile"
            aria-pressed={activePanel === "profile"}
            className={`h-11 w-11 rounded-full p-1 ${activePanel === "profile" ? "bg-sidebar-accent ring-1 ring-ring" : ""}`}
            onClick={() => onPanelChange("profile")}>
            <Avatar className="h-9 w-9">
              <AvatarImage src={avatar || undefined} alt="" />
              <AvatarFallback className="bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)] text-xs font-semibold">
                {initials || <UserRound className="h-5 w-5" aria-hidden="true" />}
              </AvatarFallback>
            </Avatar>
          </Button>
        </div>
      </div>
      
      {/* Search Bar */}
      <div className="flex items-center gap-2"><div className="relative min-w-0 flex-1">
        <Search className="absolute left-3 top-1/2 transform -translate-y-1/2 h-4 w-4 text-gray-400" />
        <Input
          aria-label="Search conversations"
          placeholder="Search conversations"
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
        {secondaryAction}
        {onQuickSwitch && <Button type="button" variant="outline" size="icon" className="h-11 w-11 shrink-0 rounded-xl"
          data-quick-chat-trigger aria-label="Switch conversation" aria-keyshortcuts="Control+K Meta+K" title="Switch conversation (Ctrl/⌘+K)"
          onClick={event => onQuickSwitch(event.currentTarget)}><ArrowLeftRight className="h-5 w-5" aria-hidden="true" /></Button>}
      </div>
    </div>
  );
};
