import { useState } from "react";
import { BellOff, ChevronDown, Pin } from "lucide-react";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Badge } from "@/components/ui/badge";
import { DropdownMenu, DropdownMenuContent, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { SidebarMenuAction, SidebarMenuButton, SidebarMenuItem } from "@/components/ui/sidebar";
import { Chat, ActivePanel } from "@/pages/Index";
import { ChatPrefsItems, isMuted, type PrefsChange } from "./ChatPrefsMenu";

interface ChatItemProps {
  chat: Chat;
  isSelected: boolean;
  activePanel: ActivePanel;
  onClick: (chat: Chat) => void;
  /** Archive, mute, pin and read/unread; absent in the sample preview. */
  onPrefs?: (chat: Chat, change: PrefsChange) => unknown;
}

export const ChatItem = ({ chat, isSelected, activePanel, onClick, onPrefs }: ChatItemProps) => {
  const isActiveChat = isSelected && activePanel === 'chat';
  const [menuOpen, setMenuOpen] = useState(false);
  const muted = isMuted(chat);
  const dot = !chat.unreadCount && chat.markedUnread;
  const subtle = isActiveChat ? 'text-emerald-100' : 'text-gray-500 dark:text-muted-foreground';

  return (
    <SidebarMenuItem>
      <SidebarMenuButton
        aria-current={isActiveChat ? "true" : undefined}
        onClick={() => onClick(chat)}
        onContextMenu={onPrefs ? e => { e.preventDefault(); setMenuOpen(true); } : undefined}
        className={`w-full p-0 rounded-xl transition-all duration-300 group relative overflow-hidden border-0 h-auto ${
          isActiveChat
            ? 'bg-teal-800 hover:bg-teal-800 dark:bg-teal-900 dark:hover:bg-teal-900'
            : 'hover:bg-sidebar-accent'
        }`}
      >
        <div className="flex items-center gap-3 w-full min-w-0 p-3 relative z-10">
          <div className="relative flex-shrink-0">
            <Avatar className={`h-12 w-12 shadow-md transition-all duration-300 ${
              isActiveChat ? 'ring-2 ring-white/30' : 'ring-1 ring-gray-200 dark:ring-border'
            }`}>
              <AvatarImage src={chat.avatar} alt={chat.name} />
              <AvatarFallback>
                {chat.name.split(' ').map(n => n[0]).join('')}
              </AvatarFallback>
            </Avatar>
            {chat.isOnline && (
              <div className={`absolute -bottom-0.5 -right-0.5 w-3.5 h-3.5 rounded-full border-2 ${
                isActiveChat ? 'bg-green-400 border-white/30' : 'bg-green-500 border-sidebar'
              }`}></div>
            )}
          </div>

          <div className="flex-1 min-w-0">
            <div className="flex justify-between items-start mb-1">
              <h3 className={`font-semibold text-sm truncate ${
                isActiveChat ? 'text-white' : 'text-gray-900 dark:text-foreground'
              }`}>
                {chat.name}
              </h3>
              <span className={`text-xs font-medium ml-2 flex-shrink-0 ${
                isActiveChat ? 'text-emerald-100' : (chat.unreadCount || dot) && !muted ? 'text-teal-700 dark:text-teal-400' : 'text-gray-500 dark:text-muted-foreground'
              }`}>
                {chat.timestamp}
              </span>
            </div>

            <div className={`flex justify-between items-center gap-1.5 ${onPrefs ? 'pr-7 md:pr-0 md:group-hover/menu-item:pr-7 md:group-focus-within/menu-item:pr-7' : ''} ${menuOpen ? 'md:pr-7' : ''}`}>
              <p className={`text-sm truncate flex-1 ${
                isActiveChat ? 'text-emerald-50' : 'text-gray-600 dark:text-muted-foreground'
              }`}>
                {chat.draftPreview ? (
                  <><span className="font-semibold">Draft · </span>{chat.draftPreview}</>
                ) : chat.lastMessage}
              </p>
              {muted && <BellOff className={`h-3.5 w-3.5 shrink-0 ${subtle}`} aria-label="Muted" />}
              {chat.pinned && <Pin className={`h-3.5 w-3.5 shrink-0 rotate-45 ${subtle}`} aria-label="Pinned" />}
              {chat.unreadCount > 0 && (
                <Badge aria-label={`${chat.unreadCount} unread`} className={`ml-1.5 px-2 py-1 text-xs font-bold min-w-[20px] h-5 flex items-center justify-center shadow-md transition-all duration-300 ${
                  isActiveChat
                    ? 'bg-white/90 text-emerald-600 hover:bg-white'
                    : muted ? 'bg-gray-400 text-white hover:bg-gray-400 dark:bg-zinc-600 dark:hover:bg-zinc-600' : 'bg-teal-700 text-white hover:bg-teal-700'
                }`}>
                  {chat.unreadCount > 99 ? '99+' : chat.unreadCount}
                </Badge>
              )}
              {dot && <span aria-label="Marked unread" className={`ml-1.5 h-3 w-3 shrink-0 rounded-full ${isActiveChat ? 'bg-white/90' : muted ? 'bg-gray-400 dark:bg-zinc-600' : 'bg-teal-700'}`} />}
            </div>
          </div>
        </div>

        {/* Hover effect overlay */}
        {!isActiveChat && (
          <div className="absolute inset-0 bg-gradient-to-r from-emerald-50/0 via-emerald-50/50 to-teal-50/30 dark:via-emerald-950/20 dark:to-teal-950/20 opacity-0 group-hover:opacity-100 transition-all duration-300 rounded-xl"></div>
        )}
      </SidebarMenuButton>
      {onPrefs && (
        <DropdownMenu open={menuOpen} onOpenChange={setMenuOpen}>
          <DropdownMenuTrigger asChild>
            <SidebarMenuAction showOnHover aria-label={`Options for ${chat.name}`}
              className={`!top-auto bottom-3 right-2 z-20 h-6 w-6 rounded-full ${isActiveChat ? 'text-white hover:bg-white/15 hover:text-white' : 'bg-sidebar/80'}`}>
              <ChevronDown />
            </SidebarMenuAction>
          </DropdownMenuTrigger>
          <DropdownMenuContent align="end" className="w-56">
            <ChatPrefsItems chat={chat} update={onPrefs} list />
          </DropdownMenuContent>
        </DropdownMenu>
      )}
    </SidebarMenuItem>
  );
};
