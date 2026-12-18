import { useState } from "react";
import { Ban, Check, MoreVertical, Timer } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { DropdownMenu, DropdownMenuContent, DropdownMenuItem, DropdownMenuTrigger } from "@/components/ui/dropdown-menu";
import { useAxios } from "@/hooks/use-axios";
import { useToast } from "@/hooks/use-toast";
import type { Chat } from "@/pages/Index";
import { TIMER_OPTIONS, timerLabel } from "@/lib/disappearing";

/** Chat header menu: disappearing messages and (direct chats) blocking. */
export function ChatOptionsMenu({ chat, preview }: { chat: Chat; preview: boolean }) {
  const { fetch, loading } = useAxios();
  const { toast } = useToast();
  const [timerOpen, setTimerOpen] = useState(false);
  const path = "/chats/" + encodeURIComponent(chat.id);
  const current = chat.disappearing || 0;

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
        <DropdownMenuContent align="end" className="w-60">
          <DropdownMenuItem onSelect={() => setTimerOpen(true)} className="cursor-pointer">
            <Timer className="mr-2 h-4 w-4" />Disappearing messages
            <span className="ml-auto text-xs text-muted-foreground">{timerLabel(current) || "Off"}</span>
          </DropdownMenuItem>
          {!chat.group && (
            <DropdownMenuItem onSelect={() => void toggleBlock()} disabled={loading} className={`cursor-pointer ${chat.blocked ? "" : "text-destructive focus:text-destructive"}`}>
              <Ban className="mr-2 h-4 w-4" />{chat.blocked ? `Unblock ${chat.name}` : `Block ${chat.name}`}
            </DropdownMenuItem>
          )}
        </DropdownMenuContent>
      </DropdownMenu>
      <Dialog open={timerOpen} onOpenChange={setTimerOpen}>
        <DialogContent className="max-w-sm">
          <DialogHeader>
            <DialogTitle>Disappearing messages</DialogTitle>
            <DialogDescription>New messages in this chat disappear after the time you choose. Messages already sent stay. Anyone can still copy or screenshot what they see.</DialogDescription>
          </DialogHeader>
          <div className="space-y-1" role="radiogroup" aria-label="Disappearing messages timer">
            {TIMER_OPTIONS.map(o => (
              <button key={o.seconds} type="button" role="radio" aria-checked={current === o.seconds} disabled={loading}
                onClick={() => void setTimer(o.seconds)}
                className={`flex w-full items-center justify-between rounded-lg border px-3 py-2.5 text-sm ${current === o.seconds ? "border-emerald-600 bg-emerald-50 dark:bg-emerald-950/40" : "border-border hover:bg-muted"} focus-visible:outline focus-visible:outline-2`}>
                {o.label}{current === o.seconds && <Check className="h-4 w-4 text-emerald-600" />}
              </button>
            ))}
          </div>
        </DialogContent>
      </Dialog>
    </>
  );
}
