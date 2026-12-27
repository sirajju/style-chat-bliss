/** The chat list chips, like the Android app: All, Unread, Groups. Archived chats have their own list. */
export type ChatFilter = "all" | "unread" | "groups";

export const CHAT_FILTERS: { id: ChatFilter; label: string }[] = [
  { id: "all", label: "All" },
  { id: "unread", label: "Unread" },
  { id: "groups", label: "Groups" },
];

type Filterable = { unreadCount?: number; markedUnread?: boolean; group?: boolean };

export const isUnreadChat = (chat: Filterable) => (chat.unreadCount ?? 0) > 0 || !!chat.markedUnread;

export function matchesChatFilter(chat: Filterable, filter: ChatFilter): boolean {
  if (filter === "unread") return isUnreadChat(chat);
  if (filter === "groups") return !!chat.group;
  return true;
}
