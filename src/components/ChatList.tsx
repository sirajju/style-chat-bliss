
import { SidebarMenu } from "@/components/ui/sidebar";
import { Chat, ActivePanel } from "@/pages/Index";
import { ChatItem } from "./ChatItem";
import { EmptyState } from "./EmptyState";
import type { PrefsChange } from "./ChatPrefsMenu";

interface ChatListProps {
  chats: Chat[];
  selectedChat: Chat | null;
  activePanel: ActivePanel;
  onChatSelect: (chat: Chat) => void;
  onChatPrefs?: (chat: Chat, change: PrefsChange) => unknown;
  /** Why the list may be empty, for its empty state. */
  query?: string;
  onClearSearch?: () => void;
  hasArchived?: boolean;
  onStartChat?: () => void;
}

export const ChatList = ({ chats, selectedChat, activePanel, onChatSelect, onChatPrefs, query, onClearSearch, hasArchived, onStartChat }: ChatListProps) => {
  if (chats.length === 0) {
    if (query) return <EmptyState kind="search" query={query} onClear={onClearSearch} />;
    if (hasArchived) return <EmptyState kind="archived" />;
    return <EmptyState kind="welcome" onStartChat={onStartChat} />;
  }

  return (
    <SidebarMenu className="space-y-1">
      {chats.map((chat) => (
        <ChatItem
          key={chat.id}
          chat={chat}
          isSelected={selectedChat?.id === chat.id}
          activePanel={activePanel}
          onClick={onChatSelect}
          onPrefs={onChatPrefs}
        />
      ))}
    </SidebarMenu>
  );
};
