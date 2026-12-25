export interface Reaction {
  emoji: string;
  count: number;
  mine?: boolean;
  /** Who reacted; "You" first when it includes the viewer. */
  users: string[];
}

export const QUICK_REACTIONS = ["👍", "❤️", "😂", "😮", "😢", "🙏"];

export const MORE_REACTIONS = [
  "😀", "😁", "🤣", "😊", "😍", "🥰", "😘", "😎", "🤩", "🥳", "🤔", "🤨", "😐", "🙄", "😴", "🤯",
  "😱", "😭", "😡", "🤬", "🥺", "😇", "🤗", "🤫", "👏", "🙌", "👌", "✌️", "🤞", "💪", "👎", "🫶",
  "🔥", "✨", "🎉", "💯", "✅", "❌", "⭐", "💔", "💙", "💚", "💛", "💜", "🖤", "🤍", "👀", "🙈",
];

/** The reactions after the viewer chooses emoji ("" removes their reaction). */
export function applyReaction(current: Reaction[] | undefined, emoji: string): Reaction[] {
  const next: Reaction[] = [];
  for (const r of current || []) {
    if (!r.mine) { next.push(r); continue; }
    const users = r.users.filter(u => u !== "You");
    if (r.count > 1) next.push({ ...r, count: r.count - 1, mine: false, users });
  }
  if (!emoji) return next;
  const i = next.findIndex(r => r.emoji === emoji);
  if (i >= 0) next[i] = { ...next[i], count: next[i].count + 1, mine: true, users: ["You", ...next[i].users] };
  else next.push({ emoji, count: 1, mine: true, users: ["You"] });
  return next;
}

export const myReaction = (reactions?: Reaction[]) => reactions?.find(r => r.mine)?.emoji || "";

/** Sticker reactions are stored as "sticker:<key>"; sending one uses "sticker:<your sticker id>". */
export const STICKER_REACTION = "sticker:";
export const isStickerReaction = (emoji: string) => emoji.startsWith(STICKER_REACTION);
import { API_BASE } from "./api-base.ts";
import { withAccount } from "./accounts.ts";
export const reactionStickerUrl = (emoji: string) => withAccount(`${API_BASE}/reaction-stickers/${encodeURIComponent(emoji.slice(STICKER_REACTION.length))}`);
