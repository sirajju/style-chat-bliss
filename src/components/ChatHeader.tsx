
import { Button } from "@/components/ui/button";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { ArrowLeft, Phone, Video, NotebookPen } from "lucide-react";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { WallpaperPicker } from "./appearance/WallpaperPicker";
import { ChatOptionsMenu } from "./ChatOptionsMenu";
import { timerLabel } from "@/lib/disappearing";
import { ShieldAlert, ShieldCheck, Timer } from "lucide-react";
import { e2ee } from "@/lib/e2ee-client";
import { useAxios } from "@/hooks/use-axios";
import { useEffect, useRef, useState } from "react";
import { useNavigate, useLocation } from "react-router-dom";
import { useToast } from "@/hooks/use-toast";
import { ConversationSearch } from "./ConversationSearch";
import { Chat, Message } from "@/pages/Index";

import { SelfChatBadge } from "./SelfChatBadge";
import { GroupSettings } from "./GroupSettings";
interface ChatHeaderProps {
  onSelectMessages: () => void;
  onQuickSwitch?: (origin: HTMLElement) => void;
  historyAvailable?: boolean;
  onClear: () => void;
  selectedChat: Chat;
  typing?: boolean;
  typingLabel?: string;
  previewMessages?: Message[];
  onBack: () => void;
  /** Opens the Encryption screen (safety numbers). */
  onVerify?: () => void;
  /** Direct chats: opens Contact info. */
  onContactInfo?: () => void;
  /** Groups: opens a member's Contact info. */
  onViewMember?: (userId: string) => void;
}

/** Verified / changed state of an encrypted chat's safety numbers on this browser. */
function useVerification(chatId: string, encrypted: boolean) {
  const [state, setState] = useState<"verified" | "changed" | null>(null);
  useEffect(() => {
    setState(null);
    if (!encrypted) return;
    let live = true;
    const check = () => { void e2ee.verification(chatId).then(v => { if (live) setState(v); }).catch(() => {}); };
    check();
    window.addEventListener("bliss:e2ee-keys", check);
    return () => { live = false; window.removeEventListener("bliss:e2ee-keys", check); };
  }, [chatId, encrypted]);
  return state;
}

export function ChatHeader({ onSelectMessages, onClear, historyAvailable = true, previewMessages, onBack, selectedChat, typing = false, typingLabel = "Typing…", onVerify, onContactInfo, onViewMember, onQuickSwitch }: ChatHeaderProps) {
  const verification = useVerification(selectedChat.id, !!selectedChat.encrypted && !!onVerify && !selectedChat.self);
  const navigate = useNavigate();
  const { toast } = useToast();
  const {fetch,loading}=useAxios();
  const location=useLocation();
  const pending=useRef(false);
  const { fetch: fetchPresence } = useAxios();
  const preview = location.pathname === "/preview";
  const [presence, setPresence] = useState<{chatId: string; connected: boolean | null} | null>(null);
  const [showPhoto, setShowPhoto] = useState(false);
  // Groups: "Ben, Chitra, You" under the name.
  const { fetch: fetchMembers } = useAxios();
  const [memberLine, setMemberLine] = useState<{ chatId: string; text: string } | null>(null);
  useEffect(() => {
    if (preview || !selectedChat.group) return;
    const chatId = selectedChat.id;
    let live = true;
    void fetchMembers("/groups/" + encodeURIComponent(chatId)).then(r => {
      if (!live || r.status !== 200 || !Array.isArray(r.data)) return;
      const list = r.data as { name: string; self?: boolean }[];
      const others = list.filter(m => !m.self).map(m => m.name.split(" ")[0]);
      const names = [...others, ...(list.some(m => m.self) ? ["You"] : [])];
      setMemberLine({ chatId, text: names.length ? names.join(", ") : "" });
    });
    return () => { live = false; };
  }, [selectedChat.id, selectedChat.group, preview, fetchMembers]);
  const [showWallpaper, setShowWallpaper] = useState(false);
  useEffect(() => {
    if (preview || selectedChat.group || selectedChat.self) return;
    const chatId = selectedChat.id;
    let disposed = false;
    let request: AbortController | null = null;
    const clear = () => setPresence({chatId, connected: null});
    const poll = async () => {
      if (disposed || document.hidden || request) return;
      const controller = new AbortController();
      request = controller;
      try {
        const result = await fetchPresence("/chats/" + encodeURIComponent(chatId) + "/presence", {signal: controller.signal, timeout: 4000});
        if (!disposed && !controller.signal.aborted && !document.hidden) {
          setPresence({chatId, connected: result.status === 200 && typeof result.data?.connected === "boolean" ? result.data.connected : null});
        }
      } finally {
        if (request === controller) request = null;
      }
    };
    const visibility = () => {
      if (document.hidden) { request?.abort(); request = null; clear(); }
      else void poll();
    };
    clear();
    void poll();
    const timer = setInterval(poll, 5000);
    document.addEventListener("visibilitychange", visibility);
    return () => {
      disposed = true;
      request?.abort();
      clearInterval(timer);
      document.removeEventListener("visibilitychange", visibility);
    };
  }, [selectedChat.id, selectedChat.group, selectedChat.self, preview, fetchPresence]);
  const connected = selectedChat.self ? null : preview ? selectedChat.isOnline : presence?.chatId === selectedChat.id ? presence.connected : null;
  const groupLine = memberLine?.chatId === selectedChat.id && memberLine.text ? memberLine.text : "Group";
  const statusText = selectedChat.self ? "Private notes & files" : selectedChat.group ? groupLine : selectedChat.blocked ? "Blocked" : connected ? "online" : onContactInfo ? "Tap for info" : preview ? "last seen recently" : "";
  const call=async(type:string)=>{
    if(location.pathname==="/preview"){toast({title:"Calls require a signed-in account"});return;}
    if(pending.current)return;pending.current=true;
    try{const {status,data}=await fetch("/chats/"+encodeURIComponent(selectedChat.id)+"/calls",{method:"POST",data:{mode:type}});
    if(status===201)navigate("/call?"+new URLSearchParams({id:data.id,contact:selectedChat.name}));
    else toast({title:"Unable to start call",description:data?.code==="CALL_BUSY"?"A participant is busy.":"Please try again.",variant:"destructive"});}
    finally{pending.current=false;}
  };
  return (
    <div tabIndex={-1} data-bliss-chat-focus role="group" aria-label={`Conversation with ${selectedChat.name}`} className="relative z-[1] shrink-0 px-2 pb-1 pt-2 outline-none sm:px-4 sm:pt-4">
      <div className="flex items-center justify-between gap-2">
        <div className="flex min-w-0 items-center gap-2">
          <Button aria-label="Back to conversations" variant="ghost" size="icon" className="bliss-island bliss-round md:hidden" onClick={onBack}>
            <ArrowLeft className="h-5 w-5" />
          </Button>
          <div className="bliss-island flex min-w-0 items-center gap-2.5 rounded-full py-1 pl-1 pr-4 sm:pr-6">
          <button type="button" aria-label={selectedChat.self ? "Your private chat" : "Contact information"}
            className="relative shrink-0 rounded-full focus-visible:ring-2 focus-visible:ring-ring"
            onClick={() => !selectedChat.group && onContactInfo ? onContactInfo() : selectedChat.avatar ? setShowPhoto(true) : toast({title: selectedChat.name, description: preview ? statusText + " (sample data)" : statusText})}>
            <Avatar className="h-[46px] w-[46px]">
              <AvatarImage src={selectedChat.avatar} alt={selectedChat.name} />
              <AvatarFallback name={selectedChat.name}>
                {selectedChat.self ? <NotebookPen className="h-5 w-5" aria-hidden="true" /> : selectedChat.name.split(' ').map(n => n[0]).join('')}
              </AvatarFallback>
            </Avatar>
            {connected === true && (
              <span className="absolute -bottom-1 -right-1 w-3 h-3 bg-green-500 border-2 border-card rounded-full" />
            )}
          </button>
          <div className="min-w-0">
            <h3 className="flex min-w-0 items-center gap-1.5 text-[15px] font-semibold leading-5 text-foreground">
              {!selectedChat.group && onContactInfo
                ? <button type="button" onClick={onContactInfo} className="truncate rounded text-left hover:underline focus-visible:outline focus-visible:outline-2" title="Contact info">{selectedChat.name}</button>
                : <span className="truncate">{selectedChat.name}</span>}
              {selectedChat.self && <SelfChatBadge />}
              {verification === "verified" && (
                <button type="button" onClick={onVerify} title="Safety number verified" aria-label="Safety number verified. Show encryption details"
                  className="shrink-0 rounded-full text-emerald-600 focus-visible:outline focus-visible:outline-2 dark:text-emerald-400"><ShieldCheck className="h-4 w-4" /></button>
              )}
              {verification === "changed" && (
                <button type="button" onClick={onVerify} title="Safety number changed: compare it again" aria-label="Safety number changed. Compare it again"
                  className="flex shrink-0 items-center gap-1 rounded-full bg-amber-100 px-1.5 py-0.5 text-[11px] font-medium text-amber-800 focus-visible:outline focus-visible:outline-2 dark:bg-amber-950/60 dark:text-amber-300"><ShieldAlert className="h-3.5 w-3.5" />Changed</button>
              )}
            </h3>
            <div role="status" className={typing ? "flex min-w-0 items-center gap-1.5 text-[13px] leading-[18px] text-emerald-700 dark:text-emerald-400" : "flex min-w-0 items-center gap-1.5 text-[13px] leading-[18px] text-muted-foreground"}>
              {!selectedChat.group && onContactInfo ? <button type="button" onClick={onContactInfo}
                className="block max-w-full truncate rounded text-left hover:underline focus-visible:outline focus-visible:outline-2" title="Open contact details">
                {typing ? typingLabel : statusText}
              </button> : <span className="block truncate">{typing ? typingLabel : statusText}</span>}
              {!typing && timerLabel(selectedChat.disappearing) && <span className="inline-flex shrink-0 items-center gap-1 align-middle" title="Disappearing messages">{statusText && <span aria-hidden="true">·</span>}<Timer className="h-3 w-3" aria-hidden="true" />{timerLabel(selectedChat.disappearing)}</span>}
            </div>
          </div>
          </div>
        </div>
        <div className="bliss-island flex h-14 shrink-0 items-center rounded-full px-1 sm:gap-1 sm:px-1.5 [&_button]:rounded-full max-sm:[&_button]:w-9">
          <ConversationSearch chat={selectedChat} previewMessages={previewMessages} />
          {selectedChat.group ? <GroupSettings chat={selectedChat} onBack={onBack} onMember={onViewMember}/> : selectedChat.self ? null : <>
          <Button disabled={loading} aria-label="Audio call" onClick={() => call("audio")} variant="ghost" size="icon" className="h-10 w-10 rounded-lg hover:bg-accent">
            <Phone className="h-4 w-4" />
          </Button>
          <Button disabled={loading} aria-label="Video call" onClick={() => call("video")} variant="ghost" size="icon" className="h-10 w-10 rounded-lg hover:bg-accent">
            <Video className="h-4 w-4" />
          </Button></>}
          <ChatOptionsMenu onQuickSwitch={onQuickSwitch} historyAvailable={historyAvailable} onClear={onClear} onSelectMessages={onSelectMessages} chat={selectedChat} preview={preview} onWallpaper={() => setShowWallpaper(true)} />

        </div>
      </div>
      <Dialog open={showPhoto} onOpenChange={setShowPhoto}>
        <DialogContent className="max-w-sm">
          <DialogHeader><DialogTitle className="break-all">{selectedChat.name}</DialogTitle><DialogDescription>{statusText}</DialogDescription></DialogHeader>
          <Avatar className="mx-auto h-64 w-64 rounded-2xl">
            <AvatarImage src={selectedChat.avatar} alt={`Photo of ${selectedChat.name}`} className="object-cover" />
            <AvatarFallback name={selectedChat.name} className="rounded-2xl text-4xl">{selectedChat.self ? <NotebookPen className="h-5 w-5" aria-hidden="true" /> : selectedChat.name.split(' ').map(n => n[0]).join('')}</AvatarFallback>
          </Avatar>
        </DialogContent>
      </Dialog>
      <Dialog open={showWallpaper} onOpenChange={setShowWallpaper}>
        <DialogContent className="max-h-[90dvh] overflow-y-auto">
          <DialogHeader><DialogTitle>Chat appearance</DialogTitle><DialogDescription>Wallpaper and bubble colour saved only for you. Other chats keep your defaults.</DialogDescription></DialogHeader>
          <WallpaperPicker chatId={selectedChat.id} signedIn={!preview} />
        </DialogContent>
      </Dialog>
    </div>
  );
}
