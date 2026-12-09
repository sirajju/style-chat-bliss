
import { Button } from "@/components/ui/button";
import { Avatar, AvatarFallback, AvatarImage } from "@/components/ui/avatar";
import { Phone, Video, MoreVertical } from "lucide-react";
import { useNavigate } from "react-router-dom";
import { useToast } from "@/hooks/use-toast";
import { Chat } from "@/pages/Index";

interface ChatHeaderProps {
  selectedChat: Chat;
}

export function ChatHeader({ selectedChat }: ChatHeaderProps) {
  const navigate = useNavigate();
  const { toast } = useToast();
  const call = (type: string) => navigate("/call?" + new URLSearchParams({type, contact: selectedChat.name}));
  return (
    <div className="shrink-0 border-b border-border bg-background/70 backdrop-blur-sm p-2 sm:p-4">
      <div className="flex items-center justify-between">
        <div className="flex min-w-0 items-center gap-2 sm:gap-3">
          <div className="relative">
            <Avatar className="h-10 w-10">
              <AvatarImage src={selectedChat.avatar} alt={selectedChat.name} />
              <AvatarFallback className="bg-gradient-to-br from-emerald-400 to-teal-500 text-white font-medium">
                {selectedChat.name.split(' ').map(n => n[0]).join('')}
              </AvatarFallback>
            </Avatar>
            {selectedChat.isOnline && (
              <div className="absolute -bottom-1 -right-1 w-3 h-3 bg-green-500 border-2 border-background rounded-full"></div>
            )}
          </div>
          <div className="min-w-0">
            <h3 className="font-semibold text-foreground truncate">{selectedChat.name}</h3>
            <p className="text-sm text-muted-foreground">
              {selectedChat.isOnline ? 'Online' : 'Last seen recently'}
            </p>
          </div>
        </div>
        <div className="flex shrink-0 items-center gap-1 sm:gap-2">
          <Button aria-label="Audio call preview" onClick={() => call("audio")} variant="ghost" size="icon" className="h-9 w-9 hover:bg-accent">
            <Phone className="h-4 w-4" />
          </Button>
          <Button aria-label="Video call preview" onClick={() => call("video")} variant="ghost" size="icon" className="h-9 w-9 hover:bg-accent">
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
