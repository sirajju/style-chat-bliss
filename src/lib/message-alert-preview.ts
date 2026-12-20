export interface MessageAlertChat {
  name: string;
  group?: boolean;
  lastSenderName?: string;
  lastMessage?: string;
}

const MAX_PREVIEW_CHARS = 140;

function compactWhitespace(value: string): string {
  return value.replace(/\s+/g, " ").trim();
}

function truncateCodePoints(value: string, max: number): string {
  const chars = Array.from(value);
  if (chars.length <= max) return value;
  return chars.slice(0, max - 1).join("").trimEnd() + "…";
}

/** Formats the sender title and message preview shown in an in-app alert toast. */
export function formatInAppAlert(chat: MessageAlertChat): { title: string; body: string } {
  const chatName = compactWhitespace(chat.name || "");
  const sender = compactWhitespace(chat.lastSenderName || "");
  const title = chat.group && sender && chatName && sender !== chatName
    ? `${sender} · ${chatName}`
    : chat.group
      ? chatName || sender || "New message"
      : sender || chatName || "New message";

  const preview = compactWhitespace(chat.lastMessage || "");
  const body = preview ? truncateCodePoints(preview, MAX_PREVIEW_CHARS) : "Sent a message";
  return { title, body };
}
