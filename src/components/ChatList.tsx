
import { SidebarMenu } from "@/components/ui/sidebar";
import { Chat, ActivePanel } from "@/pages/Index";
import { ChatItem } from "./ChatItem";
import { EmptyState } from "./EmptyState";
import { ChatLoadFeedback } from "./ChatLoadFeedback";
import { canShowEmpty, readyLoad, type LoadState } from "@/lib/chat-load-state";
import type { PrefsChange } from "./ChatPrefsMenu";

interface ChatListProps {
  chats: Chat[];
  loadState?: LoadState;
  onRetry?: () => void;
  selectedChat: Chat | null;
  activePanel: ActivePanel;
  onChatSelect: (chat: Chat) => void;
  onChatPrefs?: (chat: Chat, change: PrefsChange) => unknown;
  /** Why the list may be empty, for its empty state. */
  query?: string;
  onClearSearch?: () => void;
  hasArchived?: boolean;
  onStartChat?: () => void;
  /** Shown instead of the welcome when a chip (Unread, Groups) leaves nothing to list. */
  filterEmpty?: string;
}

export const ChatList = ({ chats, selectedChat, activePanel, onChatSelect, onChatPrefs, loadState = readyLoad, onRetry = () => {}, query, onClearSearch, hasArchived, onStartChat, filterEmpty }: ChatListProps) => {
  const feedback = <ChatLoadFeedback state={loadState} kind="chats" onRetry={onRetry} compact />;
  if (!loadState.hasSnapshot) return feedback;
  if (chats.length === 0) {
    if (!canShowEmpty(loadState)) return feedback;
    if (query) return <EmptyState kind="search" query={query} onClear={onClearSearch} />;
    if (filterEmpty) return <p className="px-4 py-10 text-center text-sm text-muted-foreground">{filterEmpty}</p>;
    if (hasArchived) return <EmptyState kind="archived" />;
    return <EmptyState kind="welcome" onStartChat={onStartChat} />;
  }

  return (
    <>
      {feedback}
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
    </>
  );
};
