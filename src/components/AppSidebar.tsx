
import {
  Sidebar,
  SidebarContent,
  SidebarHeader,
  useSidebar,
} from "@/components/ui/sidebar";
import { Chat, ActivePanel } from "@/pages/Index";
import { StatusUpdates } from "./StatusUpdates";
import { useState } from "react";
import { useAndroidBack } from "@/hooks/use-android-back";
import { SidebarHeader as CustomSidebarHeader } from "./SidebarHeader";
import { ChatList } from "./ChatList";
import { ArrowLeft, Archive, Plus, Bell } from "lucide-react";
import type { PrefsChange } from "./ChatPrefsMenu";
import { StarredMessages } from "./StarredMessages";
import { ReminderListButton } from "./MessageReminders";
import { canShowEmpty, readyLoad, type LoadState } from "@/lib/chat-load-state";
import { CHAT_FILTERS, isUnreadChat, matchesChatFilter, type ChatFilter } from "@/lib/chat-filters";
import { RecoveryReminder } from "./RecoveryReminder";

interface AppSidebarProps {
  selectedChat: Chat | null;
  chats?: Chat[];
  chatLoad?: LoadState;
  onRetryChats?: () => void;
  onChatSelect: (chat: Chat) => void;
  onQuickSwitch?: (origin: HTMLElement) => void;
  activePanel: ActivePanel;
  onPanelChange: (panel: ActivePanel) => void;
  onChatPrefs?: (chat: Chat, change: PrefsChange) => unknown;
  onOpenStarred?: (chatId: string, messageId: string) => void;
  onOpenReminders?: (origin: HTMLElement) => void;
  remindersDue?: number;
}

export const mockChats: Chat[] = [
  {
    id: '1',
    name: 'Sarah Johnson',
    avatar: '/placeholder.svg',
    lastMessage: 'That\'s awesome! What kind of workout did you do?',
    timestamp: '10:33 AM',
    unreadCount: 2,
    isOnline: true
  },
  {
    id: '2',
    name: 'Mike Chen',
    avatar: '/placeholder.svg',
    lastMessage: 'See you at the meeting tomorrow 👍',
    timestamp: 'Yesterday',
    unreadCount: 0,
    isOnline: false
  },
  {
    id: '3',
    name: 'Team Project',
    avatar: '/placeholder.svg',
    lastMessage: 'Alex: The new designs look amazing!',
    timestamp: 'Yesterday',
    unreadCount: 5,
    isOnline: true
  },
  {
    id: '4',
    name: 'Emily Rodriguez',
    avatar: '/placeholder.svg',
    lastMessage: 'Thanks for your help today!',
    timestamp: 'Monday',
    unreadCount: 0,
    isOnline: true
  },
  {
    id: '5',
    name: 'David Park',
    avatar: '/placeholder.svg',
    lastMessage: 'Let\'s catch up soon ☕',
    timestamp: 'Sunday',
    unreadCount: 1,
    isOnline: false
  },
  {
    id: '6',
    name: 'Marketing Team',
    avatar: '/placeholder.svg',
    lastMessage: 'Campaign results are looking great!',
    timestamp: 'Friday',
    unreadCount: 3,
    isOnline: true
  },
  {
    id: '7',
    name: 'John Smith',
    avatar: '/placeholder.svg',
    lastMessage: 'Can we reschedule our call?',
    timestamp: 'Thursday',
    unreadCount: 0,
    isOnline: false
  },
  {
    id: '8',
    name: 'Anna Wilson',
    avatar: '/placeholder.svg',
    lastMessage: 'Perfect! Thanks for the update',
    timestamp: 'Wednesday',
    unreadCount: 1,
    isOnline: true
  }
];

export function AppSidebar({ selectedChat, onChatSelect, activePanel, onPanelChange, chats = mockChats, chatLoad = readyLoad, onRetryChats = () => {}, onChatPrefs, onOpenStarred, onQuickSwitch, onOpenReminders, remindersDue = 0 }: AppSidebarProps) {
  const [showArchived, setShowArchived] = useState(false);
  const [filter, setFilter] = useState<ChatFilter>("all");
  const [searchQuery, setSearchQuery] = useState('');
  const { isMobile, setOpenMobile } = useSidebar();
  const select = (chat: Chat) => { onChatSelect(chat); setOpenMobile(false); };
  const change = (panel: ActivePanel) => { onPanelChange(panel); setOpenMobile(false); };

  const query = searchQuery.trim().toLowerCase();
  const archived = chats.filter(chat => chat.archived);
  const archivedUnread = archived.filter(chat => chat.unreadCount > 0 || chat.markedUnread).length;
  const archiveView = showArchived && archived.length > 0;
  const unreadChats = chats.filter(chat => !chat.archived && isUnreadChat(chat)).length;
  // A search covers every chat; otherwise the archive is its own list, and the chips narrow the main one.
  const filteredChats = chats.filter(chat =>
    (query ? true : !!chat.archived === archiveView && (archiveView || matchesChatFilter(chat, filter))) &&
    (chat.name.toLowerCase().includes(query) || (chat.self && "message yourself you".includes(query)) || chat.lastMessage?.toLowerCase().includes(query))
  );
  const showList = activePanel === 'chat' && !selectedChat;
  useAndroidBack(40, () => {
    if (!showList) return false;
    if (searchQuery) { setSearchQuery(''); return true; }
    if (archiveView) { setShowArchived(false); return true; }
    if (filter !== "all") { setFilter("all"); return true; }
    return false;
  });

  return (
    <Sidebar
      collapsible={isMobile ? "none" : "offcanvas"}
      className={isMobile ? (showList ? "w-full" : "hidden") : "border-r border-border"}
    >
      <SidebarHeader className="border-0 p-0">
        <CustomSidebarHeader
          searchQuery={searchQuery}
          onSearchChange={setSearchQuery}
          onQuickSwitch={activePanel === "chat" ? onQuickSwitch : undefined}
          chatCount={canShowEmpty(chatLoad) || (chatLoad.hasSnapshot && (query ? filteredChats.length : chats.length) > 0) ? (query ? filteredChats.length : chats.length) : null}
          searching={!!query}
          chatLoad={chatLoad}
          activePanel={activePanel}
          onPanelChange={change}
          secondaryAction={onOpenReminders && (remindersDue === 0 || !!query || archiveView) ? (
            <button type="button" data-reminder-trigger aria-label={remindersDue ? `Reminders, ${remindersDue} due` : "Message reminders"} title="Message reminders" onClick={event=>onOpenReminders(event.currentTarget)}
              className="relative grid h-10 w-10 shrink-0 place-items-center rounded-xl text-muted-foreground hover:bg-sidebar-accent hover:text-foreground focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring">
              <Bell className="h-5 w-5" aria-hidden="true"/>
              {remindersDue > 0 && <span className="absolute right-1 top-1 h-2 w-2 rounded-full bg-[var(--bliss-focus)]" aria-hidden="true"/>}
            </button>) : undefined}
          actions={onOpenStarred && <StarredMessages onOpen={(chatId, id) => { onOpenStarred(chatId, id); setOpenMobile(false); }} />}
        />
      </SidebarHeader>
      
      <div className="relative flex min-h-0 flex-1 flex-col">
      <SidebarContent className={`p-2 overscroll-contain ${activePanel === "chat" ? "pb-24" : ""}`}>
        {onOpenStarred && !archiveView && !query && <RecoveryReminder active={activePanel === "chat"} onPanelChange={change} />}
        {onOpenStarred && chatLoad.hasSnapshot && !archiveView && !query && <StatusUpdates chats={chats}/>}
        {chatLoad.hasSnapshot && chats.length > 0 && !archiveView && !query && (
          <div role="group" aria-label="Filter chats" className="mb-1 flex gap-2 overflow-x-auto px-1 py-1">
            {CHAT_FILTERS.map(f => (
              <button key={f.id} type="button" aria-pressed={filter === f.id} data-chat-filter={f.id} onClick={() => setFilter(f.id)}
                className={`shrink-0 rounded-full px-3.5 py-1.5 text-sm font-medium transition-colors focus-visible:outline focus-visible:outline-2 focus-visible:outline-ring ${filter === f.id ? "bg-[var(--bliss-selected)] text-[var(--bliss-selected-text)]" : "bg-sidebar-accent text-muted-foreground hover:text-foreground"}`}>
                {f.id === "unread" && unreadChats > 0 ? `Unread ${unreadChats}` : f.label}
              </button>
            ))}
          </div>
        )}
        {onOpenReminders && remindersDue > 0 && !query && !archiveView && <ReminderListButton dueCount={remindersDue} onClick={onOpenReminders}/>}
        {archiveView && !query && (
          <div className="mb-1 flex items-center gap-2 px-1">
            <button type="button" onClick={() => setShowArchived(false)} aria-label="Back to chats"
              className="grid h-9 w-9 place-items-center rounded-full hover:bg-sidebar-accent focus-visible:outline focus-visible:outline-2">
              <ArrowLeft className="h-4 w-4" />
            </button>
            <div className="min-w-0">
              <h2 className="text-sm font-semibold">Archived</h2>
              <p className="text-xs text-muted-foreground">Archived chats stay here when new messages arrive and don't notify you.</p>
            </div>
          </div>
        )}
        {!archiveView && !query && archived.length > 0 && (
          <button type="button" onClick={() => setShowArchived(true)}
            className="mb-1 flex w-full items-center gap-3 rounded-xl px-3 py-2.5 text-left hover:bg-sidebar-accent focus-visible:outline focus-visible:outline-2">
            <span className="grid h-12 w-12 shrink-0 place-items-center text-teal-700 dark:text-teal-400"><Archive className="h-5 w-5" /></span>
            <span className="flex-1 text-sm font-semibold">Archived</span>
            <span className={`text-xs font-semibold ${archivedUnread ? 'text-teal-700 dark:text-teal-400' : 'text-muted-foreground'}`}>{archivedUnread || archived.length}</span>
          </button>
        )}
        <ChatList
          onChatPrefs={onChatPrefs}
          chats={filteredChats}
          loadState={chatLoad}
          onRetry={onRetryChats}
          selectedChat={selectedChat}
          activePanel={activePanel}
          onChatSelect={select}
          query={searchQuery.trim()}
          onClearSearch={() => setSearchQuery('')}
          hasArchived={!archiveView && archived.length > 0}
          filterEmpty={archiveView || query || filter === "all" ? undefined : filter === "unread" ? "No unread chats" : "No group chats yet"}
          onStartChat={() => change('new-chat')}
        />
      </SidebarContent>

      {activePanel === "chat" && <button type="button" aria-label="New conversation" title="New conversation or group"
        data-new-conversation-fab
        className="absolute bottom-[max(1rem,env(safe-area-inset-bottom))] right-4 z-10 grid h-14 w-14 place-items-center rounded-2xl bg-teal-700 text-white shadow-lg transition-colors hover:bg-teal-800 dark:bg-teal-300 dark:text-slate-950 dark:hover:bg-teal-200 focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-teal-600 dark:focus-visible:outline-teal-300"
        onClick={() => change("new-chat")}>
        <Plus className="h-6 w-6" aria-hidden="true" />
      </button>}
      </div>
    </Sidebar>
  );
}
