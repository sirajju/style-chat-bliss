import { MessageCircle, Phone, Plus, CircleDashed, UserRound } from "lucide-react";
import { useLocation } from "react-router-dom";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { API_BASE } from "@/lib/api-base";
import { withAccount } from "@/lib/accounts";
import { isUnreadChat } from "@/lib/chat-filters";
import { useOwnProfile } from "@/hooks/use-own-profile";
import type { ActivePanel, Chat } from "@/pages/Index";
import { StatusUpdates } from "./StatusUpdates";

interface AppNavProps {
  activePanel: ActivePanel;
  onPanelChange: (panel: ActivePanel) => void;
  chats: Chat[];
  /** A phone shows one page at a time: an open conversation takes the whole screen, as in the app. */
  covered: boolean;
}

/** The app's floating tab bar: along the bottom on a phone, down the side on a wide screen. */
export function AppNav({ activePanel, onPanelChange, chats, covered }: AppNavProps) {
  const preview = useLocation().pathname === "/preview";
  const { profile } = useOwnProfile(preview, true, activePanel === "chat");
  const avatar = profile?.avatar.startsWith("/profile/photos/") ? withAccount(API_BASE + profile.avatar) : profile?.avatar;
  const unread = chats.filter(chat => !chat.archived && isUnreadChat(chat)).length;
  const you = activePanel === "settings" || activePanel === "profile";
  return (
    <nav aria-label="Main" data-bliss-nav className={`${covered ? "hidden md:flex" : "flex"} bliss-island fixed inset-x-3 bottom-[max(.75rem,env(safe-area-inset-bottom))] z-20 mx-auto max-w-md items-center justify-around rounded-[28px] px-2 py-1
      md:static md:my-3 md:ml-3 md:w-[72px] md:shrink-0 md:flex-col md:justify-start md:gap-1.5 md:px-1.5 md:py-3`}>
      <img src="/bliss-mark.svg" alt="" width={40} height={40} className="mb-2 hidden md:block" />
      <button type="button" className="bliss-tab" aria-current={activePanel === "chat" ? "page" : undefined}
        aria-label={unread ? `Chats, ${unread} unread` : "Chats"} onClick={() => onPanelChange("chat")}>
        <MessageCircle className="h-[22px] w-[22px]" aria-hidden="true" />Chats
        {unread > 0 && <span aria-hidden="true" className="absolute right-1.5 top-1 min-w-[18px] rounded-full bg-teal-600 px-1 text-center text-[11px] font-bold leading-[18px] text-white">{unread > 99 ? "99+" : unread}</span>}
      </button>
      {preview
        ? <button type="button" className="bliss-tab" disabled title="Sign in to see updates"><CircleDashed className="h-[22px] w-[22px]" aria-hidden="true" />Updates</button>
        : <StatusUpdates chats={chats} />}
      <button type="button" data-new-conversation-fab aria-label="New conversation" title="New conversation or group" onClick={() => onPanelChange("new-chat")}
        className="bliss-main-button -my-5 grid h-[60px] -translate-y-3 w-[60px] shrink-0 place-items-center rounded-full focus-visible:outline focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-[var(--bliss-focus)] md:my-2 md:h-[52px] md:translate-y-0 md:w-[52px]">
        <Plus className="h-6 w-6" aria-hidden="true" />
      </button>
      <button type="button" className="bliss-tab" aria-current={activePanel === "calls" ? "page" : undefined} onClick={() => onPanelChange("calls")}>
        <Phone className="h-[22px] w-[22px]" aria-hidden="true" />Calls
      </button>
      <button type="button" className="bliss-tab md:mt-auto" aria-current={you ? "page" : undefined} aria-label="Settings" title="Your profile and settings" onClick={() => onPanelChange("settings")}>
        {avatar ? <Avatar className="h-6 w-6"><AvatarImage src={avatar} alt="" /><AvatarFallback name={profile?.name} className="text-[10px]">{profile?.name}</AvatarFallback></Avatar>
          : <UserRound className="h-[22px] w-[22px]" aria-hidden="true" />}You
      </button>
    </nav>
  );
}
