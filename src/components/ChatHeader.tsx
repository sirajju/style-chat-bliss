
import { Button } from "@/components/ui/button";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Phone, Video, MoreVertical } from "lucide-react";
import { useAxios } from "@/hooks/use-axios";
import { useRef } from "react";
import { useNavigate, useLocation } from "react-router-dom";
import { useToast } from "@/hooks/use-toast";
import { Chat } from "@/pages/Index";

interface ChatHeaderProps {
  selectedChat: Chat;
  typing?: boolean;
}

export function ChatHeader({ selectedChat, typing = false }: ChatHeaderProps) {
  const navigate = useNavigate();
  const { toast } = useToast();
  const {fetch,loading}=useAxios();
  const location=useLocation();
  const pending=useRef(false);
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
          <div className="relative">
            <Avatar className="h-10 w-10">
              <AvatarImage src={selectedChat.avatar} alt={selectedChat.name} />
              <AvatarFallback>
                {selectedChat.name.split(' ').map(n => n[0]).join('')}
              </AvatarFallback>
            </Avatar>
            {selectedChat.isOnline && (
              <div className="absolute -bottom-1 -right-1 w-3 h-3 bg-green-500 border-2 border-background rounded-full"></div>
            )}
          </div>
          <div className="min-w-0">
            <h3 className="font-semibold text-foreground truncate">{selectedChat.name}</h3>
            <p role="status" className={typing ? "text-sm text-emerald-600 dark:text-emerald-400" : "text-sm text-muted-foreground"}>
              {typing ? "Typing…" : location.pathname === "/preview" ? (selectedChat.isOnline ? "Online" : "Last seen recently") : "Direct conversation"}
            </p>
          </div>
        </div>
        <div className="flex shrink-0 items-center gap-1 sm:gap-2">
          <Button disabled={loading} aria-label="Audio call" onClick={() => call("audio")} variant="ghost" size="icon" className="h-9 w-9 hover:bg-accent">
            <Phone className="h-4 w-4" />
          </Button>
          <Button disabled={loading} aria-label="Video call" onClick={() => call("video")} variant="ghost" size="icon" className="h-9 w-9 hover:bg-accent">
            <Video className="h-4 w-4" />
          </Button>
          <Button aria-label="Contact information" onClick={() => toast({title: selectedChat.name, description: selectedChat.isOnline ? "Online (sample data)" : "Last seen recently (sample data)"})} variant="ghost" size="icon" className="h-9 w-9 hover:bg-accent">
            <MoreVertical className="h-4 w-4" />
          </Button>
        </div>
      </div>
    </div>
  );
}
