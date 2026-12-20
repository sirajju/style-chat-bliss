// Search only existing conversation identity, never message text or remote contacts.
type Conversation = { id: string; name: string; archived?: boolean; self?: boolean };

export function normalizeChatName(value: string) {
  return value.normalize("NFKD").replace(/\p{M}/gu, "").toLowerCase().trim().replace(/\s+/g, " ");
}

export function findQuickChats<T extends Conversation>(chats: readonly T[], query: string): T[] {
  const needle = normalizeChatName(query);
  const words = needle.split(" ").filter(Boolean);
  return chats.flatMap((chat, index) => {
    const name = normalizeChatName(chat.name + (chat.self ? " message yourself you" : ""));
    if (!words.every(word => name.includes(word))) return [];
    const rank = !needle || name === needle ? 0 : name.startsWith(needle) ? 1 : name.includes(needle) ? 2 : 3;
    return [{ chat, index, rank }];
  }).sort((a, b) => a.rank - b.rank || Number(!!a.chat.archived) - Number(!!b.chat.archived) || a.index - b.index)
    .map(result => result.chat);
}

export function resolveQuickChatIndex<T extends Conversation>(results: readonly T[], activeId: string | null) {
  if (!results.length) return -1;
  const index = results.findIndex(chat => chat.id === activeId);
  return index < 0 ? 0 : index;
}

export function moveQuickChatIndex(index: number, count: number, direction: 1 | -1) {
  if (!count) return -1;
  return Math.max(0, Math.min(count - 1, index + direction));
}

export function isQuickChatShortcut(event: Pick<KeyboardEvent, "key" | "ctrlKey" | "metaKey" | "altKey" | "shiftKey" | "repeat" | "isComposing" | "defaultPrevented">) {
  return event.key.toLowerCase() === "k" && (event.ctrlKey || event.metaKey) &&
    !event.altKey && !event.shiftKey && !event.repeat && !event.isComposing && !event.defaultPrevented;
}
