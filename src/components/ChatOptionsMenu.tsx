import { useEffect, useRef, useState } from "react";
import { ArrowLeftRight, CalendarClock, CheckSquare, Trash2, Ban, FileArchive, Lock, LockOpen, MoreVertical, Timer, Wallpaper } from "lucide-react";
import { ScheduledMessages } from "./ScheduledMessages";
import { ExportChatDialog } from "./ExportChat";
import { EncryptionDialog } from "./EncryptionDialog";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { DropdownMenu, DropdownMenuContent, DropdownMenuGroup, DropdownMenuItem, DropdownMenuLabel, DropdownMenuSeparator, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import type { Chat } from "@/pages/Index";
import { TIMER_OPTIONS, timerLabel } from "@/lib/disappearing";
import { ChatPrefsItems, useChatPrefs } from "./ChatPrefsMenu";

/** Chat header menu: wallpaper, disappearing messages and (direct chats) blocking. */
export function ChatOptionsMenu({ chat, preview, onWallpaper, onSelectMessages, onClear, onQuickSwitch, historyAvailable = true }: { onQuickSwitch?: (origin: HTMLElement) => void; historyAvailable?: boolean; onSelectMessages: () => void; onClear: () => void; chat: Chat; preview: boolean; onWallpaper: () => void }) {
  const { fetch, loading } = useAxios();
  const trigger = useRef<HTMLButtonElement>(null);
  const switchAfterClose = useRef(false);
  const { toast } = useToast();
  const [timerOpen, setTimerOpen] = useState(false);
  const [lockOpen, setLockOpen] = useState(false);
  const [exportOpen, setExportOpen] = useState(false);
  const [scheduledEnabled, setScheduledEnabled] = useState(false);
  const [scheduledOpen, setScheduledOpen] = useState(false);
  useEffect(() => {
    if (preview || chat.group || chat.self) return;
    let live = true;
    void fetch("/scheduled/capability").then(r => {
      if (live) setScheduledEnabled(r.status === 200 && r.data?.enabled === true);
    });
    return () => { live = false; };
  }, [preview, chat.group, chat.self, fetch]);
  const path = "/chats/" + encodeURIComponent(chat.id);
  const current = chat.disappearing || 0;
  const updatePrefs = useChatPrefs(preview);

  const setTimer = async (seconds: number) => {
    if (preview) { toast({ title: "Sign in to use disappearing messages" }); return; }
    const r = await fetch(path + "/disappearing", { method: "PUT", data: { seconds } });
    if (r.status === 200) { setTimerOpen(false); return; }
    toast({ title: "Timer not changed", description: r.status === 403 ? (chat.group ? "Only group admins can change this." : "You can't change this while the chat is blocked.") : "Please try again.", variant: "destructive" });
  };
  const toggleBlock = async () => {
    if (preview) { toast({ title: "Sign in to block people" }); return; }
    if (!chat.blocked && !window.confirm(`Block ${chat.name}? Blocked people can't message or call you, or see your photo or when you're online.`)) return;
    const r = await fetch(path + "/block", { method: chat.blocked ? "DELETE" : "POST" });
    if (r.status === 200) toast({ title: chat.blocked ? `${chat.name} unblocked` : `${chat.name} blocked` });
    else toast({ title: "Please try again", variant: "destructive" });
  };

  return (
    <>
      {/* This menu opens modal dialogs; let the dialog alone own the outside-pointer lock. */}
      <DropdownMenu modal={false}>
        <DropdownMenuTrigger asChild>
          <Button ref={trigger} variant="ghost" size="icon" className="h-10 w-10 rounded-lg hover:bg-accent" aria-label="Chat options" data-chat-options-trigger><MoreVertical className="h-4 w-4" /></Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent onCloseAutoFocus={event => {
          if (!switchAfterClose.current) return;
          switchAfterClose.current = false;
          if (trigger.current && onQuickSwitch) { event.preventDefault(); onQuickSwitch(trigger.current); }
        }} align="end" collisionPadding={8} className="bliss-menu bliss-chat-menu w-80 rounded-xl p-1.5 shadow-lg">
          <DropdownMenuGroup aria-label="Conversation">
            <DropdownMenuLabel className="text-xs text-muted-foreground">Conversation</DropdownMenuLabel>
            {onQuickSwitch && <DropdownMenuItem onSelect={() => { switchAfterClose.current = true; }} className="bliss-menu-row">
              <ArrowLeftRight size={16} aria-hidden="true" />Switch conversation
            </DropdownMenuItem>}
            <DropdownMenuItem disabled={!historyAvailable} onSelect={onSelectMessages} className="bliss-menu-row">
              <CheckSquare size={16} aria-hidden="true"/>Select messages
            </DropdownMenuItem>
            {!chat.group && !chat.self && scheduledEnabled && <DropdownMenuItem onSelect={() => setScheduledOpen(true)} className="bliss-menu-row">
              <CalendarClock className="h-4 w-4" aria-hidden="true" />Scheduled messages
            </DropdownMenuItem>}
            <DropdownMenuItem onSelect={() => preview ? toast({ title: "Sign in to export chats" }) : setExportOpen(true)} className="bliss-menu-row">
              <FileArchive className="h-4 w-4" aria-hidden="true" />Export chat
            </DropdownMenuItem>
          </DropdownMenuGroup>
          <DropdownMenuSeparator />
          <DropdownMenuGroup aria-label="Chat preferences">
            <DropdownMenuLabel className="text-xs text-muted-foreground">Chat preferences</DropdownMenuLabel>
            <DropdownMenuItem onSelect={() => preview ? toast({ title: "Sign in to use encryption" }) : setLockOpen(true)} className="bliss-menu-row">
              {chat.encrypted ? <Lock className="h-4 w-4 text-emerald-700 dark:text-emerald-300" aria-hidden="true" /> : <LockOpen className="h-4 w-4" aria-hidden="true" />}
              <span className="min-w-0 flex-1">Encryption</span>
              <span className="shrink-0 text-xs text-muted-foreground">{chat.encrypted ? "On" : "Pending"}</span>
            </DropdownMenuItem>
            <DropdownMenuItem onSelect={onWallpaper} className="bliss-menu-row">
              <Wallpaper className="h-4 w-4" aria-hidden="true" />Wallpaper
            </DropdownMenuItem>
            <DropdownMenuItem onSelect={() => setTimerOpen(true)} className="bliss-menu-row">
              <Timer className="h-4 w-4" aria-hidden="true" />
              <span className="min-w-0 flex-1">Disappearing messages</span>
              <span className="shrink-0 text-xs text-muted-foreground">{timerLabel(current) || "Off"}</span>
            </DropdownMenuItem>
            <ChatPrefsItems chat={chat} update={updatePrefs} />
          </DropdownMenuGroup>
          <DropdownMenuSeparator />
          <DropdownMenuGroup aria-label="Chat management">
            <DropdownMenuLabel className="text-xs text-muted-foreground">Chat management</DropdownMenuLabel>
            <DropdownMenuItem disabled={!historyAvailable} onSelect={onClear} className="bliss-menu-row bliss-danger-row">
              <Trash2 size={16} aria-hidden="true"/>Clear chat
            </DropdownMenuItem>
            {!chat.group && !chat.self && (
              <DropdownMenuItem onSelect={() => void toggleBlock()} disabled={loading}
                className={`bliss-menu-row ${chat.blocked ? "" : "bliss-danger-row"}`}>
                <Ban className="h-4 w-4" aria-hidden="true" /><span className="min-w-0 break-words">{chat.blocked ? `Unblock ${chat.name}` : `Block ${chat.name}`}</span>
              </DropdownMenuItem>
            )}
          </DropdownMenuGroup>
        </DropdownMenuContent>
      </DropdownMenu>
      {!preview && !chat.group && !chat.self && scheduledEnabled && <ScheduledMessages key={chat.id} chat={chat} open={scheduledOpen} onOpenChange={setScheduledOpen} />}
      {!preview && <EncryptionDialog chat={chat} open={lockOpen} onOpenChange={setLockOpen} />}
      {!preview && <ExportChatDialog chat={chat} open={exportOpen} onOpenChange={setExportOpen} />}
      <Dialog open={timerOpen} onOpenChange={setTimerOpen}>
        <DialogContent className="max-w-sm">
          <DialogHeader className="text-left">
            <span className="mb-1 grid h-11 w-11 place-items-center rounded-full bg-emerald-100 text-emerald-700 dark:bg-emerald-900/50 dark:text-emerald-300"><Timer className="h-5 w-5" /></span>
            <DialogTitle>Disappearing messages</DialogTitle>
            <DialogDescription>New messages in this chat disappear after the time you choose. Messages already sent stay. Anyone can still copy or screenshot what they see.</DialogDescription>
          </DialogHeader>
          <fieldset className="space-y-2" disabled={loading}>
            <legend className="sr-only">Disappearing messages timer</legend>
            {TIMER_OPTIONS.map(o => (
              <label key={o.seconds} className="flex cursor-pointer items-center gap-3 rounded-lg border border-border p-3 text-sm font-medium hover:bg-muted/50 has-[:checked]:border-emerald-600 has-[:focus-visible]:ring-2 has-[:focus-visible]:ring-ring">
                <input type="radio" name="disappearing" className="accent-emerald-600 focus:outline-none" checked={current === o.seconds} onChange={() => void setTimer(o.seconds)} />
                {o.label}
              </label>
            ))}
          </fieldset>
        </DialogContent>
      </Dialog>
    </>
  );
}
