import { useCallback } from "react";
import { Archive, ArchiveRestore, Bell, BellOff, MailCheck, MailOpen, Pin, PinOff } from "lucide-react";
import { DropdownMenuItem, DropdownMenuPortal, DropdownMenuSub, DropdownMenuSubContent, DropdownMenuSubTrigger } from "@/components/ui/dropdown-menu";
import { ToastAction } from "@/components/ui/toast";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import type { Chat } from "@/pages/Index";

export type PrefsChange = { pinned?: boolean; archived?: boolean; mute?: number; unread?: boolean };

/** Fired after a chat's pin, archive, mute or unread state changes; the chat list reloads. */
export const CHATS_CHANGED = "bliss:chats-changed";

export const isMuted = (chat: Pick<Chat, "mutedUntil">) =>
  chat.mutedUntil === -1 || (!!chat.mutedUntil && chat.mutedUntil * 1000 > Date.now());

export const MUTE_OPTIONS = [
  { label: "8 hours", seconds: 8 * 3600 },
  { label: "1 week", seconds: 7 * 24 * 3600 },
  { label: "Always", seconds: -1 },
];

export function muteLabel(chat: Pick<Chat, "mutedUntil">) {
  if (!isMuted(chat)) return "";
  if (chat.mutedUntil === -1) return "Muted";
  return "Muted until " + new Date(chat.mutedUntil! * 1000).toLocaleString([], { weekday: "short", hour: "numeric", minute: "2-digit" });
}

/** Changes a chat's pin, archive, mute or unread state, with toasts (Undo for archive). */
export function useChatPrefs(preview = false) {
  const { fetch } = useAxios();
  const { toast } = useToast();
  const update = useCallback(async (chat: Chat, change: PrefsChange, quiet = false): Promise<boolean> => {
    if (preview) { toast({ title: "Sign in to organise chats" }); return false; }
    const path = "/chats/" + encodeURIComponent(chat.id);
    // "Mark as read" on real unread messages sends a read receipt for the latest one.
    if (change.unread === false && chat.unreadCount > 0 && chat.lastIncomingId && chat.lastIncomingId !== "0")
      await fetch(path + "/receipt", { method: "PUT", data: { messageId: chat.lastIncomingId, read: true } });
    const r = await fetch(path + "/prefs", { method: "PUT", data: change });
    window.dispatchEvent(new CustomEvent(CHATS_CHANGED));
    if (r.status !== 200) {
      const limit = r.status === 409;
      toast({ title: limit ? "You can pin up to 3 chats" : "Couldn't update the chat", description: limit ? "Unpin a chat to pin this one." : "Please try again.", variant: limit ? undefined : "destructive" });
      return false;
    }
    if (quiet) return true;
    if (change.archived !== undefined) {
      const undo = { ...change, archived: !change.archived };
      toast({
        title: change.archived ? "Chat archived" : "Chat unarchived",
        description: <span className="break-all">{chat.name}</span>,
        action: <ToastAction altText="Undo" onClick={() => void update(chat, undo, true)}>Undo</ToastAction>,
      });
    } else if (change.mute !== undefined) {
      toast({ title: change.mute === 0 ? "Notifications on" : "Chat muted", description: change.mute === 0 ? chat.name : `${chat.name} · ${MUTE_OPTIONS.find(o => o.seconds === change.mute)?.label.toLowerCase() ?? ""}` });
    }
    return true;
  }, [fetch, toast, preview]);
  return update;
}

const item = "bliss-menu-row";
const icon = "h-4 w-4";

/** Archive, mute, pin and read/unread items for a chat's dropdown menu. */
export function ChatPrefsItems({ chat, update, list = false }: { chat: Chat; update: (chat: Chat, change: PrefsChange) => unknown; list?: boolean }) {
  const muted = isMuted(chat);
  const unread = chat.unreadCount > 0 || !!chat.markedUnread;
  return (
    <>
      {!chat.self && (muted ? (
        <DropdownMenuItem className={item} onSelect={() => void update(chat, { mute: 0 })}><Bell className={icon} />Unmute notifications</DropdownMenuItem>
      ) : (
        <DropdownMenuSub>
          <DropdownMenuSubTrigger className={item}><BellOff className={icon} />Mute notifications</DropdownMenuSubTrigger>
          <DropdownMenuPortal><DropdownMenuSubContent collisionPadding={8} className="bliss-menu rounded-xl p-1.5">
            {MUTE_OPTIONS.map(o => <DropdownMenuItem key={o.seconds} className="bliss-menu-row" onSelect={() => void update(chat, { mute: o.seconds })}>{o.label}</DropdownMenuItem>)}
          </DropdownMenuSubContent></DropdownMenuPortal>
        </DropdownMenuSub>
      ))}
      <DropdownMenuItem className={item} onSelect={() => void update(chat, { archived: !chat.archived })}>
        {chat.archived ? <ArchiveRestore className={icon} /> : <Archive className={icon} />}{chat.archived ? "Unarchive chat" : "Archive chat"}
      </DropdownMenuItem>
      {list && (
        <>
          <DropdownMenuItem className={item} onSelect={() => void update(chat, { pinned: !chat.pinned })}>
            {chat.pinned ? <PinOff className={icon} /> : <Pin className={icon} />}{chat.pinned ? "Unpin chat" : "Pin chat"}
          </DropdownMenuItem>
          <DropdownMenuItem className={item} onSelect={() => void update(chat, { unread: !unread })}>
            {unread ? <MailOpen className={icon} /> : <MailCheck className={icon} />}{unread ? "Mark as read" : "Mark as unread"}
          </DropdownMenuItem>
        </>
      )}
    </>
  );
}
