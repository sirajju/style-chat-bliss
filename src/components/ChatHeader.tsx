
import { Button } from "@/components/ui/button";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { ArrowLeft, Phone, Video, Wallpaper as WallpaperIcon } from "lucide-react";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { WallpaperPicker } from "./appearance/WallpaperPicker";
import { ChatOptionsMenu } from "./ChatOptionsMenu";
import { timerLabel } from "@/lib/disappearing";
import { Timer } from "lucide-react";
import { useAxios } from "@/hooks/use-axios";
import { useEffect, useRef, useState } from "react";
import { useNavigate, useLocation } from "react-router-dom";
import { useToast } from "@/hooks/use-toast";
import { ConversationSearch } from "./ConversationSearch";
import { Chat, Message } from "@/pages/Index";

import { GroupSettings } from "./GroupSettings";
interface ChatHeaderProps {
  selectedChat: Chat;
  typing?: boolean;
  previewMessages?: Message[];
  onBack: () => void;
}

export function ChatHeader({ previewMessages, onBack, selectedChat, typing = false }: ChatHeaderProps) {
  const navigate = useNavigate();
  const { toast } = useToast();
  const {fetch,loading}=useAxios();
  const location=useLocation();
  const pending=useRef(false);
  const { fetch: fetchPresence } = useAxios();
  const preview = location.pathname === "/preview";
  const [presence, setPresence] = useState<{chatId: string; connected: boolean | null} | null>(null);
  const [showPhoto, setShowPhoto] = useState(false);
  const [showWallpaper, setShowWallpaper] = useState(false);
  useEffect(() => {
    if (preview || selectedChat.group) return;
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
  }, [selectedChat.id, preview, fetchPresence]);
  const connected = preview ? selectedChat.isOnline : presence?.chatId === selectedChat.id ? presence.connected : null;
  const statusText = selectedChat.group ? "Group chat" : preview ? (connected ? "Online" : "Last seen recently") : connected === true ? "Connected" : connected === false ? "Disconnected" : "Connection status unavailable";
  const call=async(type:string)=>{
    if(location.pathname==="/preview"){toast({title:"Calls require a signed-in account"});return;}
    if(pending.current)return;pending.current=true;
    try{const {status,data}=await fetch("/chats/"+encodeURIComponent(selectedChat.id)+"/calls",{method:"POST",data:{mode:type}});
    if(status===201)navigate("/call?"+new URLSearchParams({id:data.id,contact:selectedChat.name}));
    else toast({title:"Unable to start call",description:data?.code==="CALL_BUSY"?"A participant is busy.":"Please try again.",variant:"destructive"});}
    finally{pending.current=false;}
  };
  return (
    <div className="shrink-0 border-b border-border bg-background/70 backdrop-blur-sm p-2 sm:p-4">
      <div className="flex items-center justify-between">
        <div className="flex min-w-0 items-center gap-2 sm:gap-3">
          <Button aria-label="Back to conversations" variant="ghost" size="icon" className="h-10 w-9 shrink-0 md:hidden" onClick={onBack}>
            <ArrowLeft className="h-5 w-5" />
          </Button>
          <button type="button" aria-label="Contact information"
            className="relative shrink-0 rounded-full focus-visible:ring-2 focus-visible:ring-ring"
            onClick={() => selectedChat.avatar ? setShowPhoto(true) : toast({title: selectedChat.name, description: preview ? statusText + " (sample data)" : statusText})}>
            <Avatar className="h-10 w-10">
              <AvatarImage src={selectedChat.avatar} alt={selectedChat.name} />
              <AvatarFallback>
                {selectedChat.name.split(' ').map(n => n[0]).join('')}
              </AvatarFallback>
            </Avatar>
            {connected === true && (
              <span className="absolute -bottom-1 -right-1 w-3 h-3 bg-green-500 border-2 border-background rounded-full" />
            )}
          </button>
          <div className="min-w-0">
            <h3 className="font-semibold text-foreground truncate">{selectedChat.name}</h3>
            <p role="status" className={typing ? "text-sm text-emerald-600 dark:text-emerald-400" : "truncate text-sm text-muted-foreground"}>
              {typing ? "Typing…" : statusText}
              {!typing && timerLabel(selectedChat.disappearing) && <span className="ml-1 inline-flex items-center gap-0.5 align-middle" title="Disappearing messages"><Timer className="h-3 w-3" aria-hidden="true" />{timerLabel(selectedChat.disappearing)}</span>}
            </p>
          </div>
        </div>
        <div className="flex shrink-0 items-center gap-1 sm:gap-2">
          <ConversationSearch chat={selectedChat} previewMessages={previewMessages} />
          <Button aria-label="Chat wallpaper" title="Chat wallpaper" onClick={() => setShowWallpaper(true)} variant="ghost" size="icon" className="h-9 w-9 hover:bg-accent">
            <WallpaperIcon className="h-4 w-4" />
          </Button>
          <ChatOptionsMenu chat={selectedChat} preview={preview} />
          {selectedChat.group ? <GroupSettings chat={selectedChat} onBack={onBack}/> : <>
          <Button disabled={loading} aria-label="Audio call" onClick={() => call("audio")} variant="ghost" size="icon" className="h-9 w-9 hover:bg-accent">
            <Phone className="h-4 w-4" />
          </Button>
          <Button disabled={loading} aria-label="Video call" onClick={() => call("video")} variant="ghost" size="icon" className="h-9 w-9 hover:bg-accent">
            <Video className="h-4 w-4" />
          </Button></>}

        </div>
      </div>
      <Dialog open={showPhoto} onOpenChange={setShowPhoto}>
        <DialogContent className="max-w-sm">
          <DialogHeader><DialogTitle className="break-all">{selectedChat.name}</DialogTitle><DialogDescription>{statusText}</DialogDescription></DialogHeader>
          <Avatar className="mx-auto h-64 w-64 rounded-2xl">
            <AvatarImage src={selectedChat.avatar} alt={`Photo of ${selectedChat.name}`} className="object-cover" />
            <AvatarFallback className="rounded-2xl text-4xl">{selectedChat.name.split(' ').map(n => n[0]).join('')}</AvatarFallback>
          </Avatar>
        </DialogContent>
      </Dialog>
      <Dialog open={showWallpaper} onOpenChange={setShowWallpaper}>
        <DialogContent className="max-h-[90dvh] overflow-y-auto">
          <DialogHeader><DialogTitle>Wallpaper for this chat</DialogTitle><DialogDescription>Only you see it. Other chats keep your default wallpaper.</DialogDescription></DialogHeader>
          <WallpaperPicker chatId={selectedChat.id} signedIn={!preview} />
        </DialogContent>
      </Dialog>
    </div>
  );
}
