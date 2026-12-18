import { useState } from "react";
import { CheckSquare, Trash2, Ban, FileArchive, Lock, LockOpen, MoreVertical, Timer, Wallpaper } from "lucide-react";
import { ExportChatDialog } from "./ExportChat";
import { EncryptionDialog } from "./EncryptionDialog";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuSeparator, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import type { Chat } from "@/pages/Index";
import { TIMER_OPTIONS, timerLabel } from "@/lib/disappearing";
import { ChatPrefsItems, useChatPrefs } from "./ChatPrefsMenu";

/** Chat header menu: wallpaper, disappearing messages and (direct chats) blocking. */
export function ChatOptionsMenu({ chat, preview, onWallpaper, onSelectMessages, onClear }: { onSelectMessages: () => void; onClear: () => void; chat: Chat; preview: boolean; onWallpaper: () => void }) {
  const { fetch, loading } = useAxios();
  const { toast } = useToast();
  const [timerOpen, setTimerOpen] = useState(false);
  const [lockOpen, setLockOpen] = useState(false);
  const [exportOpen, setExportOpen] = useState(false);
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
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button variant="ghost" size="icon" className="h-9 w-9 hover:bg-accent" aria-label="Chat options"><MoreVertical className="h-4 w-4" /></Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end" className="w-64 max-h-[70dvh] overflow-y-auto">
          <DropdownMenuItem onSelect={onSelectMessages} className="cursor-pointer gap-3 py-2.5">
            <CheckSquare size={16}/>Select messages
          </DropdownMenuItem>
          <DropdownMenuItem onSelect={() => preview ? toast({ title: "Sign in to use encryption" }) : setLockOpen(true)} className="cursor-pointer gap-3 py-2.5">
            {chat.encrypted ? <Lock className="h-4 w-4 text-emerald-600 dark:text-emerald-400" /> : <LockOpen className="h-4 w-4 text-muted-foreground" />}
            <span className="flex-1">Encryption</span>
            <span className="text-xs text-muted-foreground">{chat.encrypted ? "On" : "Pending"}</span>
          </DropdownMenuItem>
          <DropdownMenuItem onSelect={onWallpaper} className="cursor-pointer gap-3 py-2.5">
            <Wallpaper className="h-4 w-4 text-muted-foreground" />Wallpaper
          </DropdownMenuItem>
          <DropdownMenuItem onSelect={() => setTimerOpen(true)} className="cursor-pointer gap-3 py-2.5">
            <Timer className="h-4 w-4 text-muted-foreground" />
            <span className="flex-1">Disappearing messages</span>
            <span className="text-xs text-muted-foreground">{timerLabel(current) || "Off"}</span>
          </DropdownMenuItem>
          <ChatPrefsItems chat={chat} update={updatePrefs} />
          <DropdownMenuItem onSelect={() => preview ? toast({ title: "Sign in to export chats" }) : setExportOpen(true)} className="cursor-pointer gap-3 py-2.5">
            <FileArchive className="h-4 w-4 text-muted-foreground" />Export chat
          </DropdownMenuItem>
          <DropdownMenuItem onSelect={onClear} className="cursor-pointer gap-3 py-2.5 text-destructive">
            <Trash2 size={16}/>Clear chat
          </DropdownMenuItem>
          {!chat.group && <>
            <DropdownMenuSeparator />
            <DropdownMenuItem onSelect={() => void toggleBlock()} disabled={loading}
              className={`cursor-pointer gap-3 py-2.5 ${chat.blocked ? "" : "text-red-600 focus:bg-red-50 focus:text-red-700 dark:text-red-400 dark:focus:bg-red-950/40 dark:focus:text-red-300"}`}>
              <Ban className="h-4 w-4" />{chat.blocked ? `Unblock ${chat.name}` : `Block ${chat.name}`}
            </DropdownMenuItem>
          </>}
        </DropdownMenuContent>
      </DropdownMenu>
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
